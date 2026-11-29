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
 */
class NetworkChecker(context: Context) {
  private val appContext = context.applicationContext

  /** True solo si hay una red activa con internet validado por el sistema. */
  fun isOnline(): Boolean {
    val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
      ?: return false
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
      capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
  }
}
