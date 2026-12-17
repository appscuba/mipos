package com.example.core.money

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Exact decimal monetary engine using BigDecimal exclusively.
 * Never uses Float or Double for currency amounts or exchange rates.
 */
object MoneyMath {
  val ZERO: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
  val ONE: BigDecimal = BigDecimal.ONE.setScale(2, RoundingMode.HALF_UP)
  val MATH_CONTEXT: MathContext = MathContext(16, RoundingMode.HALF_UP)
  const val MONEY_SCALE = 2
  const val RATE_SCALE = 4
  const val QUANTITY_SCALE = 4

  /** Tolerancia de redondeo al saldar: un centavo de la moneda base. */
  val CENT_TOLERANCE: BigDecimal = BigDecimal("0.01")

  /**
   * (DINERO) Normaliza un importe tecleado o pegado con separador de
   * miles. Antes «1,000.50» se convertía en «1.000.50», no parseaba y
   * los formularios lo tomaban como 0 en silencio. Reglas:
   * - Con «.» y «,» presentes, el último separador es el decimal y el
   *   otro es de miles: «1,000.50» y «1.000,50» valen 1000.50.
   * - Con un solo tipo de separador repetido en grupos de 3 es de
   *   miles («1.000.000», «1,000,000»); si el último grupo no tiene 3
   *   dígitos, el último separador es el decimal («1.000,50» ya va por
   *   la regla anterior; «1,000,50» vale 1000.50).
   * - Un solo separador es decimal, como siempre: «1,500» sigue
   *   valiendo 1.5 (cantidad en libras) y «1.000» vale 1.
   * - Se aceptan espacios como separador de miles («1 000,50») y un
   *   «$» inicial al pegar importes.
   * Devuelve null si el texto no es un número válido, para que el
   * formulario avise en vez de guardar 0.
   */
  fun normalizeNumberText(value: String): String? {
    var text = value.trim().replace("\u00A0", " ").replace(" ", "")
    if (text.startsWith("$")) text = text.removePrefix("$")
    if (text.isEmpty()) return null
    val sign = when {
      text.startsWith("-") -> "-"
      text.startsWith("+") -> ""
      else -> ""
    }
    val body = text.removePrefix("-").removePrefix("+")
    if (body.isEmpty() || body.any { !it.isDigit() && it != '.' && it != ',' }) return null
    if (body.none { it.isDigit() }) return null

    val hasDot = body.contains('.')
    val hasComma = body.contains(',')
    val normalizedBody = when {
      hasDot && hasComma -> {
        val decimalSep = if (body.lastIndexOf('.') > body.lastIndexOf(',')) '.' else ','
        val thousandsSep = if (decimalSep == '.') ',' else '.'
        val withoutThousands = body.replace(thousandsSep.toString(), "")
        if (withoutThousands.count { it == decimalSep } != 1) return null
        withoutThousands.replace(decimalSep, '.')
      }
      hasDot || hasComma -> {
        val sep = if (hasDot) '.' else ','
        val parts = body.split(sep)
        when {
          parts.size == 1 -> body
          parts.size == 2 -> body.replace(sep, '.')
          // Repetido: miles si todos los grupos tras el primero tienen
          // 3 dígitos; si no, el último separador es el decimal.
          parts.drop(1).all { it.length == 3 } -> parts.joinToString("")
          parts.last().length in 1..2 && parts.drop(1).dropLast(1).all { it.length == 3 } ->
            parts.dropLast(1).joinToString("") + "." + parts.last()
          else -> return null
        }
      }
      else -> body
    }
    // «.5» y «5.» son válidos para BigDecimal; «.» solo ya se filtró.
    return sign + normalizedBody
  }

  fun money(value: String): BigDecimal {
    if (value.isBlank()) return ZERO
    val normalized = normalizeNumberText(value)
      ?: throw NumberFormatException("Importe no válido: «$value»")
    return BigDecimal(normalized).setScale(MONEY_SCALE, RoundingMode.HALF_UP)
  }

  fun parseMoneyOrNull(value: String): BigDecimal? {
    val normalized = normalizeNumberText(value) ?: return null
    return normalized.toBigDecimalOrNull()?.setScale(MONEY_SCALE, RoundingMode.HALF_UP)
  }

  fun decimal(value: String, scale: Int = QUANTITY_SCALE): BigDecimal {
    if (value.isBlank()) return BigDecimal.ZERO.setScale(scale, RoundingMode.HALF_UP)
    val normalized = normalizeNumberText(value)
      ?: throw NumberFormatException("Cantidad no válida: «$value»")
    return BigDecimal(normalized).setScale(scale, RoundingMode.HALF_UP)
  }

  fun parseDecimalOrNull(value: String): BigDecimal? {
    val normalized = normalizeNumberText(value) ?: return null
    return normalized.toBigDecimalOrNull()
  }

  fun rate(value: String): BigDecimal {
    if (value.isBlank()) return BigDecimal.ONE.setScale(RATE_SCALE, RoundingMode.HALF_UP)
    val normalized = normalizeNumberText(value)
      ?: throw NumberFormatException("Tasa no válida: «$value»")
    return BigDecimal(normalized).setScale(RATE_SCALE, RoundingMode.HALF_UP)
  }

  /**
   * (DINERO) Saldo pendiente tras un pago con tolerancia de un
   * centavo: si falta (o sobra) como máximo 0.01 de la moneda base
   * por redondeo de la conversión, la deuda queda saldada en vez de
   * dejar centavos colgando que exigen cliente y bloquean el cierre.
   */
  fun pendingAfterPayment(totalBase: BigDecimal, paidBase: BigDecimal): BigDecimal {
    val pending = subtract(totalBase, paidBase)
    return if (pending.abs() <= CENT_TOLERANCE) ZERO else pending.max(ZERO)
  }

  /**
   * (DINERO) Tasa efectiva de un cobro exacto en moneda extranjera:
   * el importe exacto en USD se redondea a centavos de USD y al
   * reconvertirlo faltaban centavos de CUP que quedaban como deuda.
   * Con la tasa efectiva total/importe, ese pago cubre el total
   * exacto sin inventar importe: el redondeo lo absorbe la tasa
   * registrada del pago (difiere de la tasa del día en menos de
   * medio centavo de USD convertido).
   */
  fun exactForeignRate(totalBase: BigDecimal, foreignAmount: BigDecimal): BigDecimal {
    require(foreignAmount > BigDecimal.ZERO) { "El importe en moneda extranjera debe ser positivo." }
    return totalBase.divide(foreignAmount, 8, RoundingMode.HALF_UP)
  }

  /** Importe exacto en moneda extranjera para cubrir [totalBase]. */
  fun exactForeignAmount(totalBase: BigDecimal, rateToBase: BigDecimal): BigDecimal {
    require(rateToBase > BigDecimal.ZERO) { "La tasa de cambio debe ser positiva." }
    return totalBase.divide(rateToBase, MONEY_SCALE, RoundingMode.HALF_UP)
  }

  /**
   * (DINERO) ¿El método de pago es dinero físico en el cajón? El USD
   * en billetes también: antes se marcaba como no físico y quedaba
   * fuera del arqueo esperado.
   */
  fun isPhysicalCashMethod(paymentMethod: String): Boolean =
    paymentMethod == "CASH" || paymentMethod == "USD"

  fun add(a: BigDecimal, b: BigDecimal): BigDecimal =
    a.add(b).setScale(MONEY_SCALE, RoundingMode.HALF_UP)

  fun subtract(a: BigDecimal, b: BigDecimal): BigDecimal =
    a.subtract(b).setScale(MONEY_SCALE, RoundingMode.HALF_UP)

  fun multiply(amount: BigDecimal, factor: BigDecimal): BigDecimal =
    amount.multiply(factor, MATH_CONTEXT).setScale(MONEY_SCALE, RoundingMode.HALF_UP)

  fun divide(total: BigDecimal, divisor: BigDecimal, scale: Int = MONEY_SCALE): BigDecimal {
    require(divisor.compareTo(BigDecimal.ZERO) != 0) { "Divisor cannot be zero" }
    return total.divide(divisor, scale, RoundingMode.HALF_UP)
  }

  /**
   * Explicitly converts an amount between currencies using exact BigDecimal rates
   * relative to the business base currency (where base currency rate = 1.0000).
   */
  fun convertToBase(amount: BigDecimal, sourceRateToBase: BigDecimal): BigDecimal {
    require(sourceRateToBase > BigDecimal.ZERO) { "Exchange rate must be positive" }
    return amount.multiply(sourceRateToBase, MATH_CONTEXT).setScale(MONEY_SCALE, RoundingMode.HALF_UP)
  }

  fun convertBetween(
    amount: BigDecimal,
    sourceRateToBase: BigDecimal,
    targetRateToBase: BigDecimal,
  ): BigDecimal {
    require(sourceRateToBase > BigDecimal.ZERO && targetRateToBase > BigDecimal.ZERO) {
      "Exchange rates must be positive"
    }
    if (sourceRateToBase.compareTo(targetRateToBase) == 0) {
      return amount.setScale(MONEY_SCALE, RoundingMode.HALF_UP)
    }
    val inBase = amount.multiply(sourceRateToBase, MATH_CONTEXT)
    return inBase.divide(targetRateToBase, MONEY_SCALE, RoundingMode.HALF_UP)
  }

  fun format(amount: BigDecimal, currencyCode: String): String {
    val symbols = DecimalFormatSymbols(Locale.US).apply {
      groupingSeparator = ','
      decimalSeparator = '.'
    }
    val formatter = DecimalFormat("#,##0.00", symbols)
    return "${formatter.format(amount.setScale(MONEY_SCALE, RoundingMode.HALF_UP))} $currencyCode"
  }

  fun formatQuantity(quantity: BigDecimal): String {
    val stripped = quantity.stripTrailingZeros()
    val display = if (stripped.scale() < 0) stripped.setScale(0) else stripped
    return display.toPlainString()
  }
}
