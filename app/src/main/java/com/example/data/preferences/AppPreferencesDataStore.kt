package com.example.data.preferences

import android.content.Context
import android.provider.Settings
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.math.BigDecimal
import java.security.MessageDigest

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
  val installationId: String = "",
  val licenseKey: String = "",
  val licenseStatus: String = "",
  val licenseExpiresAt: Long = 0L,
  val lastLicenseValidation: Long = 0L,
  val firstLaunchAt: Long = 0L,
  /** Cuándo se activó la licencia actual (0 si se activó antes de la 1.3.8). */
  val licenseActivatedAt: Long = 0L,
  /** Última comprobación de nueva versión (0 = nunca) y versión disponible detectada, si la hay. */
  val lastUpdateCheckAt: Long = 0L,
  val availableUpdateVersion: String? = null,
)

class AppPreferencesDataStore(context: Context) {
  private val appContext = context.applicationContext
  private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
    produceFile = { appContext.preferencesDataStoreFile("gestor_comercial_prefs") },
  )

  /**
   * Fingerprint estable de Android para esta app, firma, usuario y dispositivo.
   * Se mantiene tras reinstalar la app en el mismo dispositivo (Android 8+).
   */
  fun deviceIdentityFingerprint(): String {
    val androidId = Settings.Secure.getString(
      appContext.contentResolver,
      Settings.Secure.ANDROID_ID,
    ).orEmpty()
    if (androidId.isBlank() || androidId == "9774d56d682e549c") return ""
    val seed = "${appContext.packageName}:$androidId"
    return MessageDigest.getInstance("SHA-256")
      .digest(seed.toByteArray(Charsets.UTF_8))
      .joinToString("") { byte ->
        (byte.toInt() and 0xff).toString(16).padStart(2, '0')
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
    val INSTALLATION_ID = stringPreferencesKey("license_installation_id")
    val LICENSE_KEY = stringPreferencesKey("license_key")
    val LICENSE_STATUS = stringPreferencesKey("license_status")
    val LICENSE_EXPIRES_AT = longPreferencesKey("license_expires_at")
    val LAST_LICENSE_VALIDATION = longPreferencesKey("last_license_validation")
    val FIRST_LAUNCH_AT = longPreferencesKey("first_launch_at")
    val LICENSE_ACTIVATED_AT = longPreferencesKey("license_activated_at")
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
      installationId = prefs[Keys.INSTALLATION_ID] ?: "",
      licenseKey = prefs[Keys.LICENSE_KEY] ?: "",
      licenseStatus = prefs[Keys.LICENSE_STATUS] ?: "",
      licenseExpiresAt = prefs[Keys.LICENSE_EXPIRES_AT] ?: 0L,
      lastLicenseValidation = prefs[Keys.LAST_LICENSE_VALIDATION] ?: 0L,
      firstLaunchAt = prefs[Keys.FIRST_LAUNCH_AT] ?: 0L,
      licenseActivatedAt = prefs[Keys.LICENSE_ACTIVATED_AT] ?: 0L,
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

  suspend fun ensureLicenseIdentity(installationId: String, firstLaunchAt: Long) {
    dataStore.edit { prefs ->
      if (prefs[Keys.INSTALLATION_ID].isNullOrBlank()) prefs[Keys.INSTALLATION_ID] = installationId
      if ((prefs[Keys.FIRST_LAUNCH_AT] ?: 0L) <= 0L) prefs[Keys.FIRST_LAUNCH_AT] = firstLaunchAt
    }
  }

  suspend fun saveLicenseKey(licenseKey: String) {
    dataStore.edit { prefs -> prefs[Keys.LICENSE_KEY] = licenseKey.trim() }
  }

  suspend fun currentInstallationId(): String =
    dataStore.data.map { it[Keys.INSTALLATION_ID] ?: "" }.first()

  suspend fun saveLicenseResult(licenseKey: String, status: String, expiresAt: Long, validatedAt: Long) {
    dataStore.edit { prefs ->
      // Leer ANTES de sobrescribir: la fecha de activación se conserva
      // solo si esta misma clave ya estaba activa.
      val previousKey = prefs[Keys.LICENSE_KEY] ?: ""
      val previousStatus = prefs[Keys.LICENSE_STATUS] ?: ""
      val previousActivatedAt = prefs[Keys.LICENSE_ACTIVATED_AT] ?: 0L
      prefs[Keys.LICENSE_KEY] = licenseKey
      prefs[Keys.LICENSE_STATUS] = status
      prefs[Keys.LICENSE_EXPIRES_AT] = expiresAt
      prefs[Keys.LAST_LICENSE_VALIDATION] = validatedAt
      // La fecha de activación alimenta la barra de vigencia de la
      // tarjeta de licencia: se guarda la primera vez que la clave se
      // activa y se conserva en las revalidaciones; al cambiar de clave
      // o perder la licencia se limpia (0 = sin fecha conocida, la
      // tarjeta muestra el texto sin barra hasta la próxima activación).
      prefs[Keys.LICENSE_ACTIVATED_AT] = when {
        status == "active" && previousKey == licenseKey && previousStatus == "active" && previousActivatedAt > 0L -> previousActivatedAt
        status == "active" -> validatedAt
        else -> 0L
      }
    }
  }

  suspend fun currentLicenseValues(): UserPreferences = dataStore.data.map { prefs ->
    UserPreferences(
      installationId = prefs[Keys.INSTALLATION_ID] ?: "",
      licenseKey = prefs[Keys.LICENSE_KEY] ?: "",
      licenseStatus = prefs[Keys.LICENSE_STATUS] ?: "",
      licenseExpiresAt = prefs[Keys.LICENSE_EXPIRES_AT] ?: 0L,
      lastLicenseValidation = prefs[Keys.LAST_LICENSE_VALIDATION] ?: 0L,
      firstLaunchAt = prefs[Keys.FIRST_LAUNCH_AT] ?: 0L,
      licenseActivatedAt = prefs[Keys.LICENSE_ACTIVATED_AT] ?: 0L,
    )
  }.first()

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

  suspend fun resetAllWorkspaceData() {
    dataStore.edit { prefs ->
      prefs[Keys.ONBOARDING_COMPLETED] = false
      prefs[Keys.ACTIVE_BUSINESS_ID] = 0L
      prefs[Keys.ACTIVE_USER_ID] = 0L
      prefs[Keys.LAST_BACKUP_TIMESTAMP] = 0L
      // No borrar INSTALLATION_ID, licencia ni FIRST_LAUNCH_AT.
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
