package com.example.ui.customers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Recordatorio de deuda por WhatsApp (1.3.23): wa.me sin API. */
class WhatsAppDebtReminderTest {

  @Test
  fun telefonoLocalCubanoRecibeCodigo53() {
    assertEquals("5351234567", normalizePhoneForWhatsApp("5123 4567"))
    assertEquals("5351234567", normalizePhoneForWhatsApp("+53 5123-4567"))
    assertEquals("5351234567", normalizePhoneForWhatsApp("0053 51234567"))
  }

  @Test
  fun telefonoInternacionalSeRespetaYElInvalidoSeDescarta() {
    assertEquals("14155550123", normalizePhoneForWhatsApp("+1 (415) 555-0123"))
    assertNull(normalizePhoneForWhatsApp(""))
    assertNull(normalizePhoneForWhatsApp("12345"))
  }

  @Test
  fun mensajeIncluyeNombreYMonto() {
    val message = buildDebtReminderMessage("Ana", "1,250.00 CUP")
    assertTrue(message.startsWith("Hola, Ana."))
    assertTrue(message.contains("saldo pendiente de 1,250.00 CUP"))
  }

  @Test
  fun urlWaMeLlevaElTextoCodificado() {
    val url = whatsAppDebtReminderUrl("51234567", "Hola, Ana. Saldo: 10.00 CUP")
    assertTrue(url!!.startsWith("https://wa.me/5351234567?text="))
    assertTrue(url.contains("Hola%2C%20Ana."))
    assertNull(whatsAppDebtReminderUrl("123", "Hola"))
  }
}
