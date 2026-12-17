package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.math.BigDecimal

data class UserPreferences(
  val themeMode: ThemeMode = ThemeMode.DARK,
  val isOnboardingCompleted: Boolean = false,
  val activeBusinessId: Long = 0L,
  val activeUserId: Long = 0L,
  val lastBackupTimestamp: Long = 0L,
  /** (1.3.17) Última copia de seguridad automática diaria (0 = nunca). */
  val lastAutoBackupTimestamp: Long = 0L,
  val ratesAutoUpdateEnabled: Boolean = false,
  val lastRatesSyncAt: Long = 0L,
  val lastRatesSyncSource: String? = null,
  val lastRatesSyncError: String? = null,
  val lastRatesSyncCodes: List<String> = emptyList(),
  /**
   * Últimas tasas de referencia publicadas por elTOQUE, en CUP por
   * unidad (USD/EUR/MLC según lo publicado). Son SOLO información:
   * nunca se usan como tasa efectiva de la app.
   */
  val eltoqueReferenceRates: Map<String, BigDecimal> = emptyMap(),
  /**
   * Monedas cuyo precio definió el usuario a mano en Monedas. La
   * sincronización de elTOQUE nunca sobrescribe estas tasas: el
   * precio efectivo es siempre el definido por el usuario.
   */
  val userDefinedRateCodes: Set<String> = emptySet(),
  /** Última comprobación de nueva versión (0 = nunca) y versión disponible detectada, si la hay. */
  val lastUpdateCheckAt: Long = 0L,
  val availableUpdateVersion: String? = null,
)

class AppPreferencesDataStore(context: Context) {
  private val appContext = context.applicationContext
  private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
    produceFile = { appContext.preferencesDataStoreFile("gestor_comercial_prefs") },
  )

  init {
    // (1.3.23) Limpieza de claves del antiguo sistema de licencias,
    // en la propia instancia (crear otra rompería DataStore).
    CoroutineScope(Dispatchers.IO).launch {
      runCatching { clearLegacyLicenseData() }
    }
  }

  private object Keys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    val ACTIVE_BUSINESS_ID = longPreferencesKey("active_business_id")
    val ACTIVE_USER_ID = longPreferencesKey("active_user_id")
    val LAST_BACKUP_TIMESTAMP = longPreferencesKey("last_backup_timestamp")
    /** (1.3.17) Última copia de seguridad automática diaria. */
    val LAST_AUTO_BACKUP_TIMESTAMP = longPreferencesKey("last_auto_backup_timestamp")
    val RATES_AUTO_UPDATE_ENABLED = booleanPreferencesKey("rates_auto_update_enabled")
    val RATES_LAST_SYNC_AT = longPreferencesKey("rates_last_sync_at")
    val RATES_LAST_SYNC_SOURCE = stringPreferencesKey("rates_last_sync_source")
    val RATES_LAST_SYNC_ERROR = stringPreferencesKey("rates_last_sync_error")
    val RATES_LAST_SYNC_CODES = stringPreferencesKey("rates_last_sync_codes")
    val RATES_ELTOQUE_REFERENCE = stringPreferencesKey("rates_eltoque_reference")
    val USER_DEFINED_RATE_CODES = stringSetPreferencesKey("user_defined_rate_codes")
    val UPDATE_LAST_CHECK_AT = longPreferencesKey("update_last_check_at")
    val UPDATE_AVAILABLE_VERSION = stringPreferencesKey("update_available_version")
  }

  val preferencesFlow: Flow<UserPreferences> = dataStore.data.map { prefs ->
    val themeName = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
    val theme = ThemeMode.entries.firstOrNull { it.name == themeName } ?: ThemeMode.DARK
    UserPreferences(
      themeMode = theme,
      isOnboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
      activeBusinessId = prefs[Keys.ACTIVE_BUSINESS_ID] ?: 0L,
      activeUserId = prefs[Keys.ACTIVE_USER_ID] ?: 0L,
      lastBackupTimestamp = prefs[Keys.LAST_BACKUP_TIMESTAMP] ?: 0L,
      lastAutoBackupTimestamp = prefs[Keys.LAST_AUTO_BACKUP_TIMESTAMP] ?: 0L,
      ratesAutoUpdateEnabled = prefs[Keys.RATES_AUTO_UPDATE_ENABLED] ?: false,
      lastRatesSyncAt = prefs[Keys.RATES_LAST_SYNC_AT] ?: 0L,
      lastRatesSyncSource = prefs[Keys.RATES_LAST_SYNC_SOURCE],
      lastRatesSyncError = prefs[Keys.RATES_LAST_SYNC_ERROR],
      lastRatesSyncCodes = prefs[Keys.RATES_LAST_SYNC_CODES]
        ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
      eltoqueReferenceRates = parseReferenceRates(prefs[Keys.RATES_ELTOQUE_REFERENCE]),
      userDefinedRateCodes = prefs[Keys.USER_DEFINED_RATE_CODES] ?: emptySet(),
      lastUpdateCheckAt = prefs[Keys.UPDATE_LAST_CHECK_AT] ?: 0L,
      availableUpdateVersion = prefs[Keys.UPDATE_AVAILABLE_VERSION],
    )
  }

  suspend fun setThemeMode(mode: ThemeMode) {
    dataStore.edit { prefs -> prefs[Keys.THEME_MODE] = mode.name }
  }

  suspend fun markOnboardingCompleted(businessId: Long, userId: Long) {
    dataStore.edit { prefs ->
      prefs[Keys.ONBOARDING_COMPLETED] = true
      prefs[Keys.ACTIVE_BUSINESS_ID] = businessId
      prefs[Keys.ACTIVE_USER_ID] = userId
    }
  }

  suspend fun setActiveUser(userId: Long) {
    dataStore.edit { prefs -> prefs[Keys.ACTIVE_USER_ID] = userId }
  }

  suspend fun updateLastBackupTimestamp(timestamp: Long) {
    dataStore.edit { prefs -> prefs[Keys.LAST_BACKUP_TIMESTAMP] = timestamp }
  }

  /** (1.3.17) Registra la última copia de seguridad automática diaria. */
  suspend fun updateLastAutoBackupTimestamp(timestamp: Long) {
    dataStore.edit { prefs -> prefs[Keys.LAST_AUTO_BACKUP_TIMESTAMP] = timestamp }
  }

  suspend fun setRatesAutoUpdateEnabled(enabled: Boolean) {
    dataStore.edit { prefs -> prefs[Keys.RATES_AUTO_UPDATE_ENABLED] = enabled }
  }

  suspend fun recordRatesSync(
    atEpochMillis: Long,
    source: String,
    codes: List<String>,
    error: String?,
  ) {
    dataStore.edit { prefs ->
      prefs[Keys.RATES_LAST_SYNC_AT] = atEpochMillis
      prefs[Keys.RATES_LAST_SYNC_SOURCE] = source
      prefs[Keys.RATES_LAST_SYNC_CODES] = codes.joinToString(",")
      if (error == null) {
        prefs.remove(Keys.RATES_LAST_SYNC_ERROR)
      } else {
        prefs[Keys.RATES_LAST_SYNC_ERROR] = error
      }
    }
  }

  /**
   * Guarda las tasas publicadas por elTOQUE como referencia
   * informativa (en CUP por unidad). No cambia ninguna tasa efectiva.
   */
  suspend fun recordElToqueReferenceRates(rates: Map<String, BigDecimal>) {
    if (rates.isEmpty()) return
    val encoded = rates.entries
      .sortedBy { it.key }
      .joinToString(";") { (code, value) -> "$code=${value.toPlainString()}" }
    dataStore.edit { prefs -> prefs[Keys.RATES_ELTOQUE_REFERENCE] = encoded }
  }

  /** Marca una moneda como precio definido por el usuario: elTOQUE ya no la toca. */
  suspend fun markRateAsUserDefined(code: String) {
    val normalized = code.trim().uppercase()
    if (normalized.isEmpty()) return
    dataStore.edit { prefs ->
      val current = prefs[Keys.USER_DEFINED_RATE_CODES] ?: emptySet()
      prefs[Keys.USER_DEFINED_RATE_CODES] = current + normalized
    }
  }

  /**
   * Quita la marca de precio definido por el usuario (1.3.16): la
   * moneda vuelve a actualizarse con elTOQUE en cada sincronización.
   */
  suspend fun clearRateAsUserDefined(code: String) {
    val normalized = code.trim().uppercase()
    if (normalized.isEmpty()) return
    dataStore.edit { prefs ->
      val current = prefs[Keys.USER_DEFINED_RATE_CODES] ?: emptySet()
      prefs[Keys.USER_DEFINED_RATE_CODES] = current - normalized
    }
  }

  suspend fun currentUserDefinedRateCodes(): Set<String> =
    dataStore.data.map { it[Keys.USER_DEFINED_RATE_CODES] ?: emptySet() }.first()

  /**
   * Guarda el resultado de una comprobación de nueva versión: cuándo se
   * hizo y qué versión nueva se detectó (null = no hay ninguna más nueva
   * que la instalada, o no se pudo comprobar).
   */
  suspend fun recordUpdateCheck(atEpochMillis: Long, availableVersion: String?) {
    dataStore.edit { prefs ->
      prefs[Keys.UPDATE_LAST_CHECK_AT] = atEpochMillis
      if (availableVersion.isNullOrBlank()) prefs.remove(Keys.UPDATE_AVAILABLE_VERSION)
      else prefs[Keys.UPDATE_AVAILABLE_VERSION] = availableVersion
    }
  }


  /**
   * (1.3.23) Borra las claves guardadas por el antiguo sistema de
   * licencias, ya retirado de la app. Idempotente.
   */
  suspend fun clearLegacyLicenseData() {
    dataStore.edit { prefs ->
      prefs.remove(stringPreferencesKey("license_installation_id"))
      prefs.remove(stringPreferencesKey("license_key"))
      prefs.remove(stringPreferencesKey("license_status"))
      prefs.remove(longPreferencesKey("license_expires_at"))
      prefs.remove(longPreferencesKey("last_license_validation"))
      prefs.remove(longPreferencesKey("license_activated_at"))
    }
  }

  suspend fun resetAllWorkspaceData() {
    dataStore.edit { prefs ->
      prefs[Keys.ONBOARDING_COMPLETED] = false
      prefs[Keys.ACTIVE_BUSINESS_ID] = 0L
      prefs[Keys.ACTIVE_USER_ID] = 0L
      prefs[Keys.LAST_BACKUP_TIMESTAMP] = 0L
    }
  }
}

/** Decodifica la referencia elTOQUE guardada («USD=980.00;EUR=1050.00»). */
fun parseReferenceRates(raw: String?): Map<String, BigDecimal> {
  if (raw.isNullOrBlank()) return emptyMap()
  val result = linkedMapOf<String, BigDecimal>()
  for (part in raw.split(";")) {
    val code = part.substringBefore("=").trim().uppercase()
    val value = part.substringAfter("=", "").trim()
    if (code.isEmpty() || value.isEmpty()) continue
    runCatching { BigDecimal(value) }.getOrNull()?.let { result[code] = it }
  }
  return result
}
