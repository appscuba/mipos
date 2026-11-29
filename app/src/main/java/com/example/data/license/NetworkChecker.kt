package com.example.data.license

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * Detección real de red antes de llamar al servidor de licencias.
 * Sin esto, cualquier fallo (timeout, DNS, error del servidor) se
 * mostraba como «comprueba tu conexión», aunque el teléfono sí
 * tuviera internet. Requiere ACCESS_NETWORK_STATE (ya declarado
 * en el manifiesto para las tasas de elTOQUE).
 *
 * Solo se exige que la red activa declare capacidad de internet
 * (NET_CAPABILITY_INTERNET). NO se exige NET_CAPABILITY_VALIDATED:
 * con VPN lentas la validación del sistema (prueba HTTPS a Google)
 * puede fallar o tardar aunque el teléfono navegue bien, y la app
 * concluía «sin internet» sin intentar siquiera contactar al
 * servidor. Si la petición luego falla de verdad, el error real
 * se muestra en la pantalla de activación (no se finge «sin
 * internet»).
 */
class NetworkChecker(context: Context) {
  private val appContext = context.applicationContext

  /** True si hay una red activa con capacidad de internet. */
  fun isOnline(): Boolean {
    val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
      ?: return false
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
  }
}
