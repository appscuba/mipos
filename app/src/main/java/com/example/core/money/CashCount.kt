package com.example.core.money

import java.math.BigDecimal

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
}
