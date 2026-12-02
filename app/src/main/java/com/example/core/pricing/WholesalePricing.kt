package com.example.core.pricing

import com.example.data.local.db.entity.ProductEntity
import java.math.BigDecimal

/**
 * Precio mayorista por producto (v1.3.15).
 *
 * Reglas decididas por el dueño:
 * - Un solo precio mayorista por producto, sin tramos.
 * - La cantidad mínima se mide en UNIDADES DE VENTA (lb, kg, g o u según
 *   la unidad de venta del producto), no en gramos ni en la venta total:
 *   5 lb de azúcar + 5 lb de arroz no suman 10 lb de nada.
 * - Cualquiera que compre la cantidad mínima paga mayorista, sin
 *   clientes fijos.
 */
object WholesalePricing {
  /** true si el producto tiene mayorista configurado y la cantidad lo alcanza. */
  fun applies(product: ProductEntity, saleUnitsQty: BigDecimal): Boolean {
    val price = product.wholesalePricePerSaleUnit ?: return false
    val min = product.wholesaleMinSaleUnits ?: return false
    if (price <= BigDecimal.ZERO || min <= BigDecimal.ZERO) return false
    return saleUnitsQty >= min
  }

  /**
   * Precio mayorista por unidad de venta si aplica, o null si la línea
   * se cobra a precio minorista.
   */
  fun resolveWholesalePrice(product: ProductEntity, saleUnitsQty: BigDecimal): BigDecimal? =
    if (applies(product, saleUnitsQty)) product.wholesalePricePerSaleUnit else null
}
