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

enum class PlanStatus { LICENSED, TRIAL, FREE }

data class LicenseSnapshot(
  val deviceId: String,
  val licenseKey: String,
  val serverStatus: String,
  val expiresAt: Long,
  val lastSuccessfulValidation: Long,
  val firstLaunchAt: Long,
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
