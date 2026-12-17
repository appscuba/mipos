package com.example.core.money

import com.example.data.local.db.entity.CashMovementEntity
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Arqueo de caja (1.3.17): conteo de billetes CUP por denominación.
 *
 * Las denominaciones son las del peso cubano en circulación. El conteo
 * se guarda como texto compacto «denominación=cantidad;...» (solo las
 * denominaciones con cantidad mayor que cero, de mayor a menor) y el
 * total se calcula siempre desde ese conteo, en un solo sitio.
 * Todo es lógica pura y tiene tests unitarios.
 */
object CashCount {

  /** Denominaciones de billetes CUP, de mayor a menor. */
  val DENOMINATIONS_CUP: List<Int> = listOf(1000, 500, 200, 100, 50, 20, 10, 5, 3, 1)

  /** (DINERO) Denominaciones de billetes USD, de mayor a menor. */
  val DENOMINATIONS_USD: List<Int> = listOf(100, 50, 20, 10, 5, 2, 1)

  fun denominationsFor(currencyCode: String): List<Int> =
    if (currencyCode.uppercase() == "USD") DENOMINATIONS_USD else DENOMINATIONS_CUP

  /** Total contado = suma de denominación × cantidad. */
  fun total(counts: Map<Int, Int>): BigDecimal {
    var result = BigDecimal.ZERO
    for ((denomination, quantity) in counts) {
      require(denomination > 0) { "La denominación debe ser positiva." }
      require(quantity >= 0) { "La cantidad de billetes no puede ser negativa." }
      result = result.add(BigDecimal(denomination * quantity))
    }
    return result.setScale(MoneyMath.MONEY_SCALE, java.math.RoundingMode.HALF_UP)
  }

  /**
   * Serializa el conteo a «1000=1;500=2;100=5». Solo guarda
   * denominaciones con cantidad mayor que cero, de mayor a menor.
   */
  fun serialize(counts: Map<Int, Int>): String =
    counts.entries
      .filter { it.value > 0 }
      .sortedByDescending { it.key }
      .joinToString(";") { "${it.key}=${it.value}" }

  /**
   * Parsea el texto del conteo. Ignora entradas mal formadas y
   * denominaciones o cantidades no válidas (nunca rompe al leer un
   * arqueo guardado).
   */
  fun parse(text: String): Map<Int, Int> {
    val result = mutableMapOf<Int, Int>()
    if (text.isBlank()) return result
    for (part in text.split(";")) {
      val kv = part.split("=")
      if (kv.size != 2) continue
      val denomination = kv[0].trim().toIntOrNull() ?: continue
      val quantity = kv[1].trim().toIntOrNull() ?: continue
      if (denomination <= 0 || quantity < 0) continue
      result[denomination] = quantity
    }
    return result
  }

  /** Diferencia contado − esperado: positivo = sobrante, negativo = faltante. */
  fun difference(counted: BigDecimal, expected: BigDecimal): BigDecimal =
    MoneyMath.subtract(counted, expected)

  /**
   * (DINERO) Arqueo por moneda sin migración: el conteo se guarda en
   * el mismo countsText con formato «CUP:1000=1;500=2|USD:100=1».
   * Los arqueos viejos («1000=1;500=2») se leen como CUP.
   */
  fun serializeByCurrency(countsByCurrency: Map<String, Map<Int, Int>>): String =
    countsByCurrency.entries
      .map { (currency, counts) -> currency.uppercase() to serialize(counts) }
      .filter { (_, text) -> text.isNotEmpty() }
      .sortedBy { (currency, _) -> currency }
      .joinToString("|") { (currency, text) -> "$currency:$text" }

  fun parseByCurrency(text: String): Map<String, Map<Int, Int>> {
    if (text.isBlank()) return emptyMap()
    if (!text.contains(':')) {
      val cup = parse(text)
      return if (cup.isEmpty()) emptyMap() else mapOf("CUP" to cup)
    }
    val result = mutableMapOf<String, Map<Int, Int>>()
    for (part in text.split("|")) {
      val currency = part.substringBefore(':', "").trim().uppercase()
      val countsText = part.substringAfter(':', "")
      if (currency.isEmpty()) continue
      val counts = parse(countsText)
      if (counts.isNotEmpty()) result[currency] = counts
    }
    return result
  }

  /** Total contado por moneda (en la moneda de cada conteo). */
  fun totalByCurrency(
    countsByCurrency: Map<String, Map<Int, Int>>,
  ): Map<String, BigDecimal> =
    countsByCurrency.mapValues { (_, counts) -> total(counts) }

  /**
   * (DINERO) Efectivo esperado por moneda desde los movimientos
   * físicos de la sesión. El esperado en moneda base de la sesión
   * (expectedCashBase) solo cubre esa moneda; el USD en billetes
   * quedaba fuera del arqueo. Aquí se suma por moneda el importe
   * original con el signo del movimiento, y su equivalente en base.
   *
   * Ventas viejas en USD quedaron como SALE_TRANSFER no físico con
   * «(USD)» en la descripción: se cuentan como físico para que el
   * arqueo de sesiones ya abiertas también cuadre.
   */
  fun expectedByCurrency(
    movements: List<CashMovementEntity>,
    primaryCurrency: String,
  ): Map<String, ExpectedCashByCurrency> {
    val byCurrency = linkedMapOf<String, ExpectedCashByCurrency>()
    for (movement in movements) {
      val legacyUsdSale = !movement.affectsPhysicalCash &&
        movement.movementType == "SALE_TRANSFER" &&
        movement.currencyCode != primaryCurrency &&
        movement.description.contains("(USD)")
      if (!movement.affectsPhysicalCash && !legacyUsdSale) continue
      val sign = if (movement.signedAmountBase < BigDecimal.ZERO) BigDecimal("-1") else BigDecimal.ONE
      val signedOriginal = movement.originalAmount.abs().multiply(sign)
        .setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)
      val current = byCurrency[movement.currencyCode]
      byCurrency[movement.currencyCode] = ExpectedCashByCurrency(
        currencyCode = movement.currencyCode,
        expectedOriginal = MoneyMath.add(current?.expectedOriginal ?: MoneyMath.ZERO, signedOriginal),
        expectedBase = MoneyMath.add(current?.expectedBase ?: MoneyMath.ZERO, movement.signedAmountBase),
        lastRateToBase = movement.exchangeRateToBase,
      )
    }
    return byCurrency
  }
}

/** (DINERO) Esperado de una moneda en el cajón al cerrar. */
data class ExpectedCashByCurrency(
  val currencyCode: String,
  val expectedOriginal: BigDecimal,
  val expectedBase: BigDecimal,
  val lastRateToBase: BigDecimal,
)
