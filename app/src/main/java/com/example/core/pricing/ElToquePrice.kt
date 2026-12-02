package com.example.core.pricing

import com.example.core.money.MoneyMath
import java.math.BigDecimal

/**
 * Cálculo manual «Usar elTOQUE» (v1.3.15, corrección de Pedrito).
 *
 * El precio del producto NO se actualiza solo con elTOQUE: sigue manual,
 * definido por el dueño. «Usar elTOQUE» (botón en la edición del producto)
 * calcula UNA sola vez:
 *   precio en CUP = precio de referencia en USD × tasa USD actual de elTOQUE
 * y lo pone en el campo de precio para que el dueño lo revise y lo ajuste
 * a mano si quiere.
 *
 * La tasa usada es la referencia de elTOQUE guardada en el último sync
 * (la que se ve en Monedas), no la tasa efectiva del negocio: si el dueño
 * fijó su propio precio del USD («TU PRECIO»), ese no es el precio de
 * elTOQUE. Sin referencia USD o sin tasa, devuelve null y el botón queda
 * inactivo. El sync de tasas (cada hora o «Actualizar ahora») nunca toca
 * ningún precio: solo actualiza las tasas.
 */
object ElToquePrice {
  fun computeCupPrice(usdReferencePrice: BigDecimal?, eltoqueUsdRate: BigDecimal?): BigDecimal? {
    val usd = usdReferencePrice ?: return null
    if (usd <= BigDecimal.ZERO) return null
    val rate = eltoqueUsdRate ?: return null
    if (rate <= BigDecimal.ZERO) return null
    return MoneyMath.convertToBase(usd, rate)
  }
}
