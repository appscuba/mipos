package com.example.ui.customers

import java.net.URLEncoder

/**
 * Recordatorio de deuda por WhatsApp (1.3.23), sin API ni servidor: se
 * abre un enlace wa.me con el texto ya escrito y el usuario lo envía
 * desde su propio WhatsApp. Si el teléfono no sirve para wa.me, la UI
 * comparte el mismo texto con el selector de Android.
 */

/**
 * Normaliza un teléfono guardado en la ficha al formato internacional
 * que exige wa.me (solo dígitos, con código de país). Un número local
 * cubano de 8 dígitos recibe el 53; un número ya internacional se deja
 * tal cual. Devuelve null si no parece un teléfono utilizable.
 */
fun normalizePhoneForWhatsApp(rawPhone: String): String? {
  var digits = rawPhone.filter { it.isDigit() }
  if (digits.startsWith("00")) digits = digits.drop(2)
  return when {
    digits.length == 8 -> "53$digits"
    digits.length in 10..15 -> digits
    else -> null
  }
}

/** Texto listo para enviar; [amountFormatted] ya viene con su moneda. */
fun buildDebtReminderMessage(customerName: String, amountFormatted: String): String {
  val greeting = if (customerName.isBlank()) "Hola." else "Hola, ${customerName.trim()}."
  return "$greeting Te escribo para recordarte que tienes un saldo " +
    "pendiente de $amountFormatted. Cuando puedas, por favor acércate " +
    "a liquidarlo o avísame. ¡Gracias!"
}

/** URL wa.me con el mensaje codificado, o null si el teléfono no sirve. */
fun whatsAppDebtReminderUrl(rawPhone: String, message: String): String? {
  val phone = normalizePhoneForWhatsApp(rawPhone) ?: return null
  val encoded = URLEncoder.encode(message, "UTF-8").replace("+", "%20")
  return "https://wa.me/$phone?text=$encoded"
}
