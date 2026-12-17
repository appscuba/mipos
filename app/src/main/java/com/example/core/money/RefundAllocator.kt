package com.example.core.money

import java.math.BigDecimal
import java.math.RoundingMode

/** Una parte ya cobrada de una venta o compra, por método y moneda. */
data class RefundSource(
  val paymentMethod: String,
  val currencyCode: String,
  val isPhysicalCash: Boolean,
  val originalAmount: BigDecimal,
  val baseAmount: BigDecimal,
)

/** Una parte a devolver (o ya devuelta) por método y moneda. */
data class RefundSlice(
  val paymentMethod: String,
  val currencyCode: String,
  val isPhysicalCash: Boolean,
  val originalAmount: BigDecimal,
  val baseAmount: BigDecimal,
)

/**
 * (DINERO) Reparte un reembolso por el método original de cobro.
 *
 * Antes toda devolución/anulación suponía efectivo en moneda base:
 * una venta cobrada por transferencia o en USD «devolvía» CUP del
 * cajón que nunca entraron, y el arqueo quedaba descuadrado.
 *
 * El reparto es proporcional a lo que queda por devolver de cada
 * método/moneda (cobrado menos ya devuelto en devoluciones
 * anteriores), con el ajuste de redondeo en la parte mayor. Anular
 * es el caso extremo: se devuelve todo lo que queda, método a método.
 * Lógica pura, con tests.
 */
object RefundAllocator {

  private data class Key(val method: String, val currency: String, val physical: Boolean)

  /** Lo que queda por devolver de cada método/moneda. */
  fun remaining(
    sources: List<RefundSource>,
    alreadyRefunded: List<RefundSlice>,
  ): List<RefundSlice> {
    val refundedByKey = alreadyRefunded.groupBy { Key(it.paymentMethod, it.currencyCode, it.isPhysicalCash) }
    return sources
      .groupBy { Key(it.paymentMethod, it.currencyCode, it.isPhysicalCash) }
      .map { (key, group) ->
        val paidBase = group.fold(MoneyMath.ZERO) { acc, s -> MoneyMath.add(acc, s.baseAmount) }
        val paidOriginal = group.fold(MoneyMath.ZERO) { acc, s -> MoneyMath.add(acc, s.originalAmount) }
        val refunded = refundedByKey[key].orEmpty()
        val refundedBase = refunded.fold(MoneyMath.ZERO) { acc, s -> MoneyMath.add(acc, s.baseAmount) }
        val refundedOriginal = refunded.fold(MoneyMath.ZERO) { acc, s -> MoneyMath.add(acc, s.originalAmount) }
        RefundSlice(
          paymentMethod = key.method,
          currencyCode = key.currency,
          isPhysicalCash = key.physical,
          originalAmount = MoneyMath.subtract(paidOriginal, refundedOriginal).max(MoneyMath.ZERO),
          baseAmount = MoneyMath.subtract(paidBase, refundedBase).max(MoneyMath.ZERO),
        )
      }
      .filter { it.baseAmount > BigDecimal.ZERO }
  }

  /**
   * Reparte [refundBase] entre los métodos originales en proporción
   * a lo que queda de cada uno. Nunca devuelve más de lo que queda
   * por método ni más que [refundBase] en total.
   */
  fun allocate(
    sources: List<RefundSource>,
    alreadyRefunded: List<RefundSlice>,
    refundBase: BigDecimal,
  ): List<RefundSlice> {
    if (refundBase <= BigDecimal.ZERO) return emptyList()
    val remaining = remaining(sources, alreadyRefunded)
    val totalRemaining = remaining.fold(MoneyMath.ZERO) { acc, s -> MoneyMath.add(acc, s.baseAmount) }
    if (totalRemaining <= BigDecimal.ZERO) return emptyList()
    if (refundBase >= totalRemaining) return remaining

    val shares = remaining.map { slice ->
      val shareBase = refundBase
        .multiply(slice.baseAmount, MoneyMath.MATH_CONTEXT)
        .divide(totalRemaining, MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)
        .min(slice.baseAmount)
      slice to shareBase
    }.toMutableList()

    // Ajuste de redondeo: la diferencia (centavos) va a la parte mayor.
    var diff = MoneyMath.subtract(refundBase, shares.fold(MoneyMath.ZERO) { acc, (_, share) ->
      MoneyMath.add(acc, share)
    })
    if (diff.compareTo(BigDecimal.ZERO) != 0 && shares.isNotEmpty()) {
      val idx = shares.indices.maxByOrNull { shares[it].first.baseAmount } ?: 0
      val (slice, share) = shares[idx]
      val adjusted = MoneyMath.add(share, diff).coerceIn(MoneyMath.ZERO, slice.baseAmount)
      diff = MoneyMath.subtract(diff, MoneyMath.subtract(adjusted, share))
      shares[idx] = slice to adjusted
    }

    return shares
      .filter { (_, share) -> share > BigDecimal.ZERO }
      .map { (slice, shareBase) ->
        val original = when {
          shareBase.compareTo(slice.baseAmount) == 0 -> slice.originalAmount
          slice.baseAmount > BigDecimal.ZERO -> shareBase
            .multiply(slice.originalAmount, MoneyMath.MATH_CONTEXT)
            .divide(slice.baseAmount, MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)
          else -> MoneyMath.ZERO
        }
        slice.copy(originalAmount = original, baseAmount = shareBase)
      }
  }
}
