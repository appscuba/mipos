package com.example.ui.currencies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.entity.ExchangeRateEntity
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.preferences.UserPreferences
import com.example.data.rates.RateSyncRepository
import com.example.data.rates.RateSyncResult
import com.example.data.rates.RateSyncSource
import com.example.data.rates.RatesSyncScheduler
import com.example.data.repository.BusinessRepository
import com.example.ui.MODULE_UI_STATE_KEEP_ALIVE_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import java.math.BigDecimal

/** Monedas que publica elTOQUE y que se pueden actualizar con sus tasas (1.3.16). */
internal val ELTOQUE_RATE_CODES = setOf("USD", "EUR", "MLC")

data class CurrenciesUiState(
  val businessId: Long = 0L,
  val primaryCurrency: String = "CUP",
  val rates: List<ExchangeRateEntity> = emptyList(),
  val isSaving: Boolean = false,
  val feedbackMessage: String? = null,
  // Tasas automáticas desde elTOQUE (función con licencia).
  val licenseActive: Boolean = false,
  val autoUpdateEnabled: Boolean = false,
  val isSyncing: Boolean = false,
  val lastSyncAt: Long = 0L,
  val lastSyncSource: String? = null,
  val lastSyncError: String? = null,
  val lastSyncCodes: List<String> = emptyList(),
  /** Tasas de referencia de elTOQUE (solo información, en CUP por unidad). */
  val eltoqueReferenceRates: Map<String, BigDecimal> = emptyMap(),
  /** Monedas con precio definido por el usuario: elTOQUE no las toca. */
  val userDefinedRateCodes: Set<String> = emptySet(),
)

class CurrenciesViewModel(
  private val businessIdFlow: StateFlow<Long>,
  private val businessRepository: BusinessRepository,
  private val currentUserIdProvider: () -> Long? = { null },
  private val preferences: AppPreferencesDataStore? = null,
  private val rateSyncRepository: RateSyncRepository? = null,
  // Estado del plan de Stock+ (licencia activa) en esta rama.
  private val licenseActiveFlow: Flow<Boolean> = flowOf(false),
  private val ratesSyncScheduler: RatesSyncScheduler? = null,
) : ViewModel() {

  private val isSaving = MutableStateFlow(false)
  private val feedbackMessage = MutableStateFlow<String?>(null)
  private val isSyncing = MutableStateFlow(false)
  private val licenseActive = MutableStateFlow(false)

  init {
    viewModelScope.launch {
      licenseActiveFlow.collect { licenseActive.value = it }
    }
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  private val domainFlow = businessIdFlow.flatMapLatest { bizId ->
    if (bizId <= 0L) {
      flowOf(null)
    } else {
      combine(
        businessRepository.observeWorkspaceSnapshot(),
        businessRepository.observeAllExchangeRates(bizId),
      ) { workspace, rates ->
        Triple(bizId, workspace.business?.primaryCurrency ?: "CUP", rates)
      }
    }
  }

  private val prefsFlow: Flow<UserPreferences?> =
    preferences?.preferencesFlow ?: flowOf(null)

  // Banderas de la pantalla en un solo flujo: el combine de 6 flujos
  // no resolvía su sobrecarga tipada en este módulo (el compilador
  // elegía la variante vararg y no infería los parámetros), así que
  // se combina en dos pasos con sobrecargas de 3 y 4 flujos, que son
  // las que usan los demás ViewModels de la app.
  private data class RatesFlags(
    val isSaving: Boolean,
    val feedbackMessage: String?,
    val isSyncing: Boolean,
    val licenseActive: Boolean,
  )

  private val flagsFlow: Flow<RatesFlags> = combine(
    isSaving,
    feedbackMessage,
    isSyncing,
    licenseActive,
  ) { saving, msg, syncing, licensed ->
    RatesFlags(saving, msg, syncing, licensed)
  }

  val uiState: StateFlow<CurrenciesUiState> = combine(
    domainFlow,
    flagsFlow,
    prefsFlow,
  ) { triple, flags, prefs ->
    if (triple == null) {
      CurrenciesUiState(
        isSaving = flags.isSaving,
        feedbackMessage = flags.feedbackMessage,
        isSyncing = flags.isSyncing,
        licenseActive = flags.licenseActive,
        autoUpdateEnabled = prefs?.ratesAutoUpdateEnabled ?: false,
        lastSyncAt = prefs?.lastRatesSyncAt ?: 0L,
        lastSyncSource = prefs?.lastRatesSyncSource,
        lastSyncError = prefs?.lastRatesSyncError,
        lastSyncCodes = prefs?.lastRatesSyncCodes ?: emptyList(),
        eltoqueReferenceRates = prefs?.eltoqueReferenceRates ?: emptyMap(),
        userDefinedRateCodes = prefs?.userDefinedRateCodes ?: emptySet(),
      )
    } else {
      CurrenciesUiState(
        businessId = triple.first,
        primaryCurrency = triple.second,
        rates = triple.third,
        isSaving = flags.isSaving,
        feedbackMessage = flags.feedbackMessage,
        isSyncing = flags.isSyncing,
        licenseActive = flags.licenseActive,
        autoUpdateEnabled = prefs?.ratesAutoUpdateEnabled ?: false,
        lastSyncAt = prefs?.lastRatesSyncAt ?: 0L,
        lastSyncSource = prefs?.lastRatesSyncSource,
        lastSyncError = prefs?.lastRatesSyncError,
        lastSyncCodes = prefs?.lastRatesSyncCodes ?: emptyList(),
        eltoqueReferenceRates = prefs?.eltoqueReferenceRates ?: emptyMap(),
        userDefinedRateCodes = prefs?.userDefinedRateCodes ?: emptySet(),
      )
    }
  }.flowOn(Dispatchers.Default).stateIn(
    scope = viewModelScope,
    // (1.3.21) El cálculo pesado (filtros, totales, agregados de
    // Room) corre en Default, no en el hilo principal, y el flujo
    // sigue vivo 5 min tras salir del módulo: volver a él no
    // re-suscribe ni recalcula nada durante la transición.
    started = SharingStarted.WhileSubscribed(MODULE_UI_STATE_KEEP_ALIVE_MS),
    initialValue = CurrenciesUiState(),
  )

  fun clearFeedback() {
    feedbackMessage.value = null
  }

  /**
   * Guarda la tasa de una moneda.
   *
   * (1.3.16) Con `updateWithEltoque` la moneda se actualiza sola con
   * elTOQUE en cada sincronización: se quita la marca de precio
   * definido por el usuario y se guarda la referencia actual de
   * elTOQUE si ya se descargó (si no, se guarda la tasa escrita y
   * la próxima sincronización la pone al día). Sin la opción, el
   * comportamiento es el de siempre: precio fijo del usuario y
   * elTOQUE ya no lo toca. Solo con licencia activa.
   */
  fun saveCurrencyRate(
    code: String,
    name: String,
    symbol: String,
    rateToBase: BigDecimal,
    updateWithEltoque: Boolean = false,
    onSuccess: () -> Unit,
  ) {
    val bizId = uiState.value.businessId
    if (bizId <= 0L) return
    viewModelScope.launch {
      isSaving.value = true
      try {
        val cleanCode = code.trim().uppercase()
        val useEltoque = updateWithEltoque &&
          uiState.value.licenseActive &&
          cleanCode in ELTOQUE_RATE_CODES
        val effectiveRate = if (useEltoque) {
          uiState.value.eltoqueReferenceRates[cleanCode] ?: rateToBase
        } else {
          rateToBase
        }
        businessRepository.saveCustomExchangeRate(
          businessId = bizId,
          currencyCode = cleanCode,
          currencyName = name,
          symbol = symbol,
          rateToBase = effectiveRate,
          userId = currentUserIdProvider(),
        )
        if (useEltoque) {
          // La moneda vuelve a actualizarse con elTOQUE.
          preferences?.clearRateAsUserDefined(cleanCode)
          feedbackMessage.value = "Tasa de $cleanCode guardada. Se actualizará sola con elTOQUE."
        } else {
          // El usuario definió su precio: a partir de ahora elTOQUE
          // solo lo muestra como referencia y nunca lo sobrescribe.
          preferences?.markRateAsUserDefined(cleanCode)
          feedbackMessage.value = "Tasa de $cleanCode guardada. Tu precio queda fijo: elTOQUE ya no lo cambiará."
        }
        onSuccess()
      } catch (e: Exception) {
        feedbackMessage.value = e.message ?: "No se pudo guardar la moneda."
      } finally {
        isSaving.value = false
      }
    }
  }

  fun toggleCurrencyActive(code: String, isActive: Boolean) {
    val bizId = uiState.value.businessId
    if (bizId <= 0L) return
    viewModelScope.launch {
      isSaving.value = true
      try {
        businessRepository.setExchangeRateActive(
          businessId = bizId,
          currencyCode = code,
          isActive = isActive,
          userId = currentUserIdProvider(),
        )
        feedbackMessage.value = if (isActive) "Moneda $code activada" else "Moneda $code desactivada"
      } catch (e: Exception) {
        feedbackMessage.value = e.message ?: "Operación no permitida."
      } finally {
        isSaving.value = false
      }
    }
  }

  /** Actualización manual desde elTOQUE. Solo con licencia activa. */
  fun refreshRatesNow() {
    val bizId = uiState.value.businessId
    if (bizId <= 0L) return
    if (!uiState.value.licenseActive) {
      feedbackMessage.value =
        "La actualización desde elTOQUE requiere licencia activa."
      return
    }
    val repo = rateSyncRepository ?: run {
      feedbackMessage.value = "Actualización desde elTOQUE no disponible."
      return
    }
    viewModelScope.launch {
      isSyncing.value = true
      try {
        when (val result = repo.sync(bizId, currentUserIdProvider(), RateSyncSource.MANUAL)) {
          is RateSyncResult.Success -> {
            feedbackMessage.value = if (result.updatedCodes.isEmpty()) {
              "Referencia elTOQUE actualizada. Tus precios definidos no cambiaron."
            } else {
              "Referencia elTOQUE actualizada (${result.updatedCodes.joinToString(", ")}). Tus precios definidos no cambiaron."
            }
          }
          RateSyncResult.LicenseRequired ->
            feedbackMessage.value = "La actualización desde elTOQUE requiere licencia activa."
          RateSyncResult.NoNetwork ->
            feedbackMessage.value = "Sin conexión a internet. Se conservan las tasas manuales."
          is RateSyncResult.ServerRejected ->
            feedbackMessage.value = "elTOQUE no respondió, inténtalo más tarde. Se conservan las tasas manuales."
          RateSyncResult.UnsupportedBaseCurrency ->
            feedbackMessage.value = "La moneda base no permite derivar tasas desde elTOQUE."
          is RateSyncResult.Failed ->
            feedbackMessage.value = result.reason
        }
      } catch (e: Exception) {
        feedbackMessage.value = e.message ?: "No se pudieron actualizar las tasas."
      } finally {
        isSyncing.value = false
      }
    }
  }

  /** Activa/desactiva la actualización automática cada hora. Solo con licencia. */
  fun setAutoUpdateEnabled(enabled: Boolean) {
    if (enabled && !uiState.value.licenseActive) {
      feedbackMessage.value =
        "La actualización automática desde elTOQUE requiere licencia activa."
      return
    }
    viewModelScope.launch {
      preferences?.setRatesAutoUpdateEnabled(enabled)
      if (enabled) {
        ratesSyncScheduler?.schedule()
        feedbackMessage.value = "Actualización automática cada hora activada (elTOQUE)."
      } else {
        ratesSyncScheduler?.cancel()
        feedbackMessage.value = "Actualización automática desactivada."
      }
    }
  }

  class Factory(
    private val businessIdFlow: StateFlow<Long>,
    private val businessRepository: BusinessRepository,
    private val currentUserIdProvider: () -> Long? = { null },
    private val preferences: AppPreferencesDataStore? = null,
    private val rateSyncRepository: RateSyncRepository? = null,
    private val licenseActiveFlow: Flow<Boolean> = flowOf(false),
    private val ratesSyncScheduler: RatesSyncScheduler? = null,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      CurrenciesViewModel(
        businessIdFlow,
        businessRepository,
        currentUserIdProvider,
        preferences,
        rateSyncRepository,
        licenseActiveFlow,
        ratesSyncScheduler,
      ) as T
  }
}
