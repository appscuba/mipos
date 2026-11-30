package com.example.data.plans

import com.example.data.update.defaultFetchPage
import org.json.JSONObject

/**
 * Planes y precios leídos de LicenseHub (1.3.10).
 *
 * La pantalla de Planes ya no lleva los precios escritos en la app:
 * se leen de `GET /api/v1/plans?application_slug=mipos` (endpoint
 * público de solo lectura de LicenseHub), con el mismo User-Agent de
 * navegador que el comprobador de actualizaciones para evitar
 * bloqueos. Los precios en LicenseHub están en CUP.
 *
 * Si no hay internet, el endpoint falla o no devuelve planes, la
 * pantalla usa el fallback estático (Mensual 30 días / Permanente
 * de por vida, sin precios). Nunca se inventan precios.
 */
const val PLANS_API_URL = "https://appscuba.vercel.app/api/v1/plans?application_slug=mipos"

data class RemotePlan(
  val id: Long?,
  val name: String,
  val description: String?,
  /** Precio en CUP; null si el plan no trae precio. */
  val priceCup: Double?,
  /** Duración en días; null = permanente (de por vida). */
  val durationDays: Int?,
  val maxDevices: Int?,
)

/**
 * Parsea la respuesta de `GET /api/v1/plans`:
 * `{application_slug, plans: [{id, name, description, price_cup,
 * duration_days, max_devices}]}`. Devuelve lista vacía si el JSON no
 * trae planes o no se puede parsear; nunca lanza excepciones.
 */
fun parseRemotePlans(json: String): List<RemotePlan> {
  val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
  val array = root.optJSONArray("plans") ?: return emptyList()
  val plans = mutableListOf<RemotePlan>()
  for (i in 0 until array.length()) {
    val obj = array.optJSONObject(i) ?: continue
    val name = obj.optString("name").trim()
    if (name.isEmpty()) continue
    plans.add(
      RemotePlan(
        id = if (obj.isNull("id")) null else obj.optLong("id"),
        name = name,
        description = if (obj.isNull("description")) null else obj.optString("description").takeIf { it.isNotBlank() },
        priceCup = if (obj.isNull("price_cup")) null else obj.optDouble("price_cup"),
        durationDays = if (obj.isNull("duration_days")) null else obj.optInt("duration_days"),
        maxDevices = if (obj.isNull("max_devices")) null else obj.optInt("max_devices"),
      ),
    )
  }
  return plans
}

/** Duración en texto: «30 días» o «De por vida» (duration_days null). */
fun formatPlanDuration(durationDays: Int?): String =
  if (durationDays == null) "De por vida" else "$durationDays días"

/** Precio en CUP («10 CUP»), o null si el plan no trae precio. */
fun formatPlanPrice(priceCup: Double?): String? {
  if (priceCup == null) return null
  val whole = priceCup.toLong()
  return if (priceCup == whole.toDouble()) "$whole CUP" else "$priceCup CUP"
}

/**
 * Lee los planes de LicenseHub. Devuelve null si no hay internet o el
 * endpoint falla (la pantalla usa entonces el fallback estático).
 */
suspend fun fetchRemotePlans(
  fetcher: suspend (String) -> String = ::defaultFetchPage,
): List<RemotePlan>? = runCatching {
  parseRemotePlans(fetcher(PLANS_API_URL))
}.getOrNull()
