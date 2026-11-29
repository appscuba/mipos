package com.example.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.money.MoneyMath
import com.example.data.license.PlanRules
import com.example.data.license.LicenseErrorCodes
import com.example.data.license.LicenseManager
import com.example.data.license.PlanState
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.BusinessRepository
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal

data class BusinessSettingsUiState(
  val businessId: Long = 0L,
  val businessName: String = "",
  val businessType: String = "",
  val phone: String = "",
  val email: String = "",
  val address: String = "",
  val primaryCurrency: String = "CUP",
  val gramsPerPoundInput: String = "500",
  val allowNegativeStock: Boolean = false,
  val themeMode: ThemeMode = ThemeMode.DARK,
  val isSaving: Boolean = false,
  val isResetting: Boolean = false,
  val statusMessage: String? = null,
  val isError: Boolean = false,
  // Plan comercial (freemium): estado derivado de las preferencias.
  val planState: PlanState = PlanState.TRIAL,
  val planTrialDaysRemaining: Int = 0,
  val planLicenseExpiresAt: Long = 0L,
  // Resultado de la última validación manual contra LicenseHub.
  val isValidating: Boolean = false,
  val validationResult: LicenseValidationResult? = null,
)

/** Resultado de una validación manual de licencia contra LicenseHub. */
data class LicenseValidationResult(
  val state: String, // "valid" | "offline" | "none" | "expired" | "invalid" | "error"
  val message: String,
  val expiresAtMs: Long = 0L,
)

class BusinessSettingsViewModel(
  context: Context,
  private val businessRepository: BusinessRepository,
  private val preferences: AppPreferencesDataStore,
) : ViewModel() {

  private val licenseManager = LicenseManager(context.applicationContext, preferences)

  private val _uiState = MutableStateFlow(BusinessSettingsUiState())
  val uiState: StateFlow<BusinessSettingsUiState> = _uiState.asStateFlow()

  private var initialized = false

  init {
    viewModelScope.launch {
      combine(
        businessRepository.observeWorkspaceSnapshot(),
        preferences.preferencesFlow,
      ) { workspace, prefs -> workspace to prefs }.collect { (workspace, prefs) ->
        val b = workspace.business
        val s = workspace.settings
        if (b != null && !initialized) {
          initialized = true
          _uiState.update {
            it.copy(
              businessId = b.id,
              businessName = b.name,
              businessType = b.businessType,
              phone = b.phone,
              email = b.email,
              address = b.address,
              primaryCurrency = b.primaryCurrency,
              gramsPerPoundInput = s?.gramsPerPound?.stripTrailingZeros()?.toPlainString() ?: "500",
              allowNegativeStock = s?.allowNegativeStock ?: false,
              themeMode = prefs.themeMode,
            )
          }
        } else {
          _uiState.update { it.copy(themeMode = prefs.themeMode) }
        }
        // El plan se refresca con cada emisión de preferencias
        // (activación de licencia, paso de los días de prueba…).
        val nowMs = System.currentTimeMillis()
        _uiState.update {
          it.copy(
            planState = PlanRules.resolve(prefs, nowMs),
            planTrialDaysRemaining = PlanRules.trialDaysRemaining(prefs, nowMs),
            planLicenseExpiresAt = prefs.licenseExpiresAt,
          )
        }
      }
    }
  }

  fun updateBusinessName(v: String) = _uiState.update { it.copy(businessName = v, statusMessage = null) }
  fun updateBusinessType(v: String) = _uiState.update { it.copy(businessType = v, statusMessage = null) }
  fun updatePhone(v: String) = _uiState.update { it.copy(phone = v, statusMessage = null) }
  fun updateEmail(v: String) = _uiState.update { it.copy(email = v, statusMessage = null) }
  fun updateAddress(v: String) = _uiState.update { it.copy(address = v, statusMessage = null) }
  fun updatePrimaryCurrency(v: String) = _uiState.update { it.copy(primaryCurrency = v.uppercase(), statusMessage = null) }
  fun updateGramsPerPound(v: String) = _uiState.update { it.copy(gramsPerPoundInput = v, statusMessage = null) }
  fun updateAllowNegativeStock(v: Boolean) = _uiState.update { it.copy(allowNegativeStock = v, statusMessage = null) }

  fun setThemeMode(mode: ThemeMode) {
    viewModelScope.launch { preferences.setThemeMode(mode) }
  }

  /**
   * Valida la licencia guardada contra LicenseHub y muestra el estado
   * real (válida / inválida / vencida / sin licencia). Sin clave
   * guardada no hay nada que validar: se indica que hay que activar.
   * Sin conexión, LicenseManager usa la cuenta regresiva local y el
   * estado es OFFLINE_ACTIVE.
   */
  fun validateLicense() {
    viewModelScope.launch {
      if (_uiState.value.isValidating) return@launch
      _uiState.update { it.copy(isValidating = true, validationResult = null) }
      val result = licenseManager.check()
      val validation = when (result.state) {
        LicenseManager.State.ACTIVE -> LicenseValidationResult(
          state = "valid",
          message = result.message.ifBlank { "Licencia activa." },
          expiresAtMs = result.expiresAtMs,
        )
        LicenseManager.State.OFFLINE_ACTIVE -> LicenseValidationResult(
          state = "offline",
          message = "Sin conexión con LicenseHub. Se usa la cuenta regresiva local de la última validación.",
          expiresAtMs = _uiState.value.planLicenseExpiresAt,
        )
        LicenseManager.State.INACTIVE -> LicenseValidationResult(
          state = "none",
          message = "No hay ninguna licencia guardada en este equipo. Pulsa «Activar licencia» y escribe tu clave.",
        )
        LicenseManager.State.BLOCKED -> if (result.errorCode == LicenseErrorCodes.LICENSE_EXPIRED) {
          LicenseValidationResult(
            state = "expired",
            message = result.message.ifBlank { "Tu licencia venció." },
            expiresAtMs = result.expiresAtMs,
          )
        } else {
          LicenseValidationResult(
            state = "invalid",
            message = result.message.ifBlank { "La licencia no es válida en este equipo." },
            expiresAtMs = result.expiresAtMs,
          )
        }
        LicenseManager.State.ERROR -> LicenseValidationResult(
          state = "error",
          message = result.message.ifBlank { "No se pudo validar la licencia. Inténtalo de nuevo." },
        )
      }
      _uiState.update { it.copy(isValidating = false, validationResult = validation) }
    }
  }


  fun saveSettings() {
    val current = _uiState.value
    if (current.businessId <= 0L) return
    if (current.businessName.isBlank()) {
      _uiState.update { it.copy(statusMessage = "El nombre del negocio no puede estar vacío.", isError = true) }
      return
    }
    val grams = MoneyMath.parseDecimalOrNull(current.gramsPerPoundInput)
    if (grams == null || grams <= BigDecimal.ZERO) {
      _uiState.update { it.copy(statusMessage = "Ingresa gramos por libra válidos (> 0).", isError = true) }
      return
    }
    _uiState.update { it.copy(isSaving = true, statusMessage = null, isError = false) }
    viewModelScope.launch {
      try {
        businessRepository.updateBusinessSettings(
          businessId = current.businessId,
          businessName = current.businessName,
          businessType = current.businessType,
          phone = current.phone,
          email = current.email,
          address = current.address,
          primaryCurrency = current.primaryCurrency,
          gramsPerPound = grams,
          allowNegativeStock = current.allowNegativeStock,
        )
        _uiState.update {
          it.copy(
            isSaving = false,
            statusMessage = "Configuración guardada correctamente.",
            isError = false,
          )
        }
      } catch (e: Exception) {
        _uiState.update {
          it.copy(
            isSaving = false,
            statusMessage = e.message ?: "Error al guardar cambios.",
            isError = true,
          )
        }
      }
    }
  }

  fun resetAllSystemData(onComplete: () -> Unit = {}) {
    _uiState.update { it.copy(isResetting = true, statusMessage = null, isError = false) }
    viewModelScope.launch {
      try {
        businessRepository.resetAllSystemData()
        initialized = false
        _uiState.value = BusinessSettingsUiState()
        onComplete()
      } catch (e: Exception) {
        _uiState.update {
          it.copy(
            isResetting = false,
            statusMessage = e.message ?: "No se pudo restablecer el sistema.",
            isError = true,
          )
        }
      }
    }
  }

  class Factory(
    private val context: Context,
    private val businessRepository: BusinessRepository,
    private val preferences: AppPreferencesDataStore,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      BusinessSettingsViewModel(context, businessRepository, preferences) as T
  }
}
