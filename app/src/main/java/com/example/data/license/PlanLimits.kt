package com.example.data.license

object PlanLimits {
  /** Acceso temporal abierto: todas las funciones están disponibles sin validar una licencia. */
  const val FREE_ACCESS_MODE = true

  const val TRIAL_DAYS = 15
  const val LICENSE_GRACE_DAYS = 7
  const val REVALIDATE_AFTER_HOURS = 24
  const val MAX_PRODUCTS = 30
  const val MAX_MONTHLY_SALES = 100
  const val MAX_CUSTOMERS = 10
  const val PRODUCT_WARNING_AT = 24
  const val SALES_WARNING_AT = 80
  const val PRODUCT_SLUG = "stockplus"
  /** LicenseHub: base de la API v1 de licencias y slug de esta app. */
  const val LICENSEHUB_URL = "https://appscuba.vercel.app"
  const val APPLICATION_SLUG = "mipos"
  const val WHATSAPP_NUMBER = "5353274074"
}

/**
 * Texto del plan que se muestra en Configuración. Una licencia activa real
 * siempre se muestra como tal, también con FREE_ACCESS_MODE: si no, una
 * activación correcta no se distingue de no tener licencia y parece que la
 * app «no se activa» aunque el servidor haya respondido válida.
 */
fun planSummary(snapshot: LicenseSnapshot, now: Long = System.currentTimeMillis()): String = when {
  snapshot.serverStatus == "active" && (snapshot.expiresAt == 0L || snapshot.expiresAt > now) ->
    if (snapshot.expiresAt == 0L) "Licencia activa — de por vida"
    else "Licencia activa — válida hasta " + java.text.SimpleDateFormat(
      "dd/MM/yyyy",
      java.util.Locale.getDefault(),
    ).format(java.util.Date(snapshot.expiresAt))

  PlanLimits.FREE_ACCESS_MODE -> "Acceso completo gratuito — todas las funciones desbloqueadas"
  else -> when (snapshot.plan(now)) {
    PlanStatus.LICENSED ->
      if (snapshot.expiresAt == 0L) "Licencia activa — de por vida"
      else "Licencia activa — válida hasta " + java.text.SimpleDateFormat(
        "dd/MM/yyyy",
        java.util.Locale.getDefault(),
      ).format(java.util.Date(snapshot.expiresAt))

    PlanStatus.TRIAL -> "Prueba gratuita — te quedan ${snapshot.trialDaysRemaining(now)} días"
    PlanStatus.FREE -> "Plan gratuito — 30 productos · 100 ventas/mes · 10 clientes"
  }
}

/**
 * Vigencia de la licencia activada, o null si no hay licencia activa: la
 * tarjeta de Inicio solo muestra la vigencia cuando la app está validada
 * con su licencia. Permanente: «De por vida». Con vencimiento: fecha y
 * días restantes, p. ej. «Válida hasta 29/12/2026 · te quedan 29 días».
 */
fun licenseValidityDetail(snapshot: LicenseSnapshot, now: Long = System.currentTimeMillis()): String? {
  if (snapshot.serverStatus != "active") return null
  if (snapshot.expiresAt == 0L) return "De por vida"
  if (snapshot.expiresAt <= now) return null
  val days = ((snapshot.expiresAt - now + 86_399_999L) / 86_400_000L).toInt()
  val date = java.text.SimpleDateFormat(
    "dd/MM/yyyy",
    java.util.Locale.getDefault(),
  ).format(java.util.Date(snapshot.expiresAt))
  return if (days == 1) "Válida hasta $date · te queda 1 día"
  else "Válida hasta $date · te quedan $days días"
}

/**
 * Datos de la tarjeta de licencia de la pantalla de activación, o null si
 * no hay licencia activa. Permanente: «De por vida» con la barra llena.
 * Con vencimiento: fecha larga («29 de diciembre de 2026»), días
 * restantes y la fracción que queda de la vigencia. Si la licencia se
 * activó antes de la 1.3.8 no hay fecha de activación guardada: la barra
 * y los días usados quedan en null y la tarjeta muestra solo el texto
 * hasta la próxima activación.
 */
data class LicenseProgress(
  val expiresText: String,
  /** Texto verde de días restantes; null en permanente (la tarjeta muestra «De por vida» una sola vez). */
  val remainingText: String?,
  val fractionRemaining: Float?,
  val usedDays: Int?,
  val remainingDays: Int?,
)

fun licenseProgress(snapshot: LicenseSnapshot, now: Long = System.currentTimeMillis()): LicenseProgress? {
  if (snapshot.serverStatus != "active") return null
  if (snapshot.expiresAt == 0L) {
    return LicenseProgress(
      expiresText = "De por vida",
      // (1.3.9) Antes remainingText también era «De por vida» y la
      // tarjeta lo mostraba duplicado (línea gris + línea verde).
      remainingText = null,
      fractionRemaining = 1f,
      usedDays = null,
      remainingDays = null,
    )
  }
  if (snapshot.expiresAt <= now) return null
  val remainingDays = ((snapshot.expiresAt - now + 86_399_999L) / 86_400_000L).toInt()
  val date = java.text.SimpleDateFormat(
    "d 'de' MMMM 'de' yyyy",
    java.util.Locale("es"),
  ).format(java.util.Date(snapshot.expiresAt))
  val remainingText = if (remainingDays == 1) "Te queda 1 día" else "Te quedan $remainingDays días"
  val activatedAt = snapshot.licenseActivatedAt
  if (activatedAt <= 0L || activatedAt >= snapshot.expiresAt) {
    return LicenseProgress("Válida hasta $date", remainingText, null, null, remainingDays)
  }
  val totalDays = ((snapshot.expiresAt - activatedAt + 86_399_999L) / 86_400_000L).toInt().coerceAtLeast(1)
  val usedDays = (totalDays - remainingDays).coerceAtLeast(0)
  val fraction = (remainingDays.toFloat() / totalDays).coerceIn(0f, 1f)
  return LicenseProgress("Válida hasta $date", remainingText, fraction, usedDays, remainingDays)
}

enum class PlanStatus { LICENSED, TRIAL, FREE }

data class LicenseSnapshot(
  val deviceId: String,
  val licenseKey: String,
  val serverStatus: String,
  val expiresAt: Long,
  val lastSuccessfulValidation: Long,
  val firstLaunchAt: Long,
  /** Cuándo se activó la licencia actual (0 si se activó antes de la 1.3.8). */
  val licenseActivatedAt: Long = 0L,
) {
  fun isUsable(now: Long = System.currentTimeMillis()): Boolean =
    serverStatus == "active" &&
      (expiresAt == 0L || expiresAt > now) &&
      lastSuccessfulValidation > 0L &&
      now - lastSuccessfulValidation <= PlanLimits.LICENSE_GRACE_DAYS * 24L * 60L * 60L * 1000L

  fun plan(now: Long = System.currentTimeMillis()): PlanStatus = when {
    PlanLimits.FREE_ACCESS_MODE -> PlanStatus.LICENSED
    isUsable(now) -> PlanStatus.LICENSED
    firstLaunchAt > 0L && now < firstLaunchAt + PlanLimits.TRIAL_DAYS * 24L * 60L * 60L * 1000L -> PlanStatus.TRIAL
    else -> PlanStatus.FREE
  }

  fun trialDaysRemaining(now: Long = System.currentTimeMillis()): Int =
    (((firstLaunchAt + PlanLimits.TRIAL_DAYS * 86_400_000L - now).coerceAtLeast(0L) + 86_399_999L) / 86_400_000L).toInt()
}
