package com.example.core.pricing

import com.example.core.money.MoneyMath
import com.example.data.local.db.entity.ExchangeRateEntity
import com.example.data.local.db.entity.ProductEntity
import java.math.BigDecimal

/**
 * Precio de venta efectivo en la moneda base del negocio (v1.3.15).
 *
 * Si el dueño activó «actualizar con elTOQUE» en el producto y fijó un
 * precio de referencia en USD, el precio en CUP es:
 *   precio USD × tasa USD vigente
 * y cambia EN LOS DOS SENTIDOS (si la tasa sube, sube; si baja, baja).
 *
 * La tasa usada es la tasa USD EFECTIVA del negocio (la que ya usa la app
 * para convertir): cuando el usuario nunca definió el USD a mano, esa tasa
 * ES la de elTOQUE (sincronizada cada hora o con «Actualizar ahora»); si
 * el dueño fijó su propio precio del USD («TU PRECIO» en Monedas), manda
 * su precio — el dueño tiene el control total. Sin tasa USD disponible
 * (nunca sincronizada) se usa el precio fijo guardado.
 *
 * Sin el interruptor, el precio sigue fijo como hasta ahora: la tasa de
 * elTOQUE es solo informativa y nunca sobrescribe un precio definido por
 * el usuario (regla de la 1.3.5).
 */
object EffectivePrice {
  /** Tasa USD → moneda base vigente, o null si no hay USD activo. */
  fun usdRateToBase(rates: List<ExchangeRateEntity>): BigDecimal? =
    rates.firstOrNull { it.currencyCode == "USD" && it.isActive }
      ?.rateToBase
      ?.takeIf { it > BigDecimal.ZERO }

  /** Precio de venta efectivo en moneda base. */
  fun resolve(product: ProductEntity, usdRateToBase: BigDecimal?): BigDecimal {
    if (!product.autoUpdatePriceWithRate) return product.salePrice
    val usdPrice = product.usdReferencePrice ?: return product.salePrice
    if (usdPrice <= BigDecimal.ZERO) return product.salePrice
    val rate = usdRateToBase ?: return product.salePrice
    if (rate <= BigDecimal.ZERO) return product.salePrice
    return MoneyMath.convertToBase(usdPrice, rate)
  }

  fun resolve(product: ProductEntity, rates: List<ExchangeRateEntity>): BigDecimal =
    resolve(product, usdRateToBase(rates))
}
