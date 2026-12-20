package com.example

import com.example.core.security.BackupCrypto
import com.example.core.security.PinHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.MessageDigest

class SecurityHardeningTest {
  @Test
  fun `new pin hashes use pbkdf2 and legacy hashes still verify`() {
    val current = PinHasher.hashPin("4821")
    assertTrue(current.startsWith("pbkdf2-sha256"))
    assertTrue(PinHasher.verifyPin("4821", current))
    assertFalse(PinHasher.verifyPin("9999", current))

    val salt = ByteArray(16) { it.toByte() }
    val digest = MessageDigest.getInstance("SHA-256").apply {
      update(salt)
      update("4821".toByteArray())
    }.digest()
    fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    assertTrue(PinHasher.verifyPin("4821", "${salt.hex()}:${digest.hex()}"))
  }

  @Test
  fun `backup round trip records stronger kdf and bounded reader rejects excess`() {
    val encrypted = BackupCrypto.encryptBackup("{\"ok\":true}", "Negocio", "clave-segura")
    assertEquals(120_000, BackupCrypto.inspectEnvelope(encrypted).pbkdf2Iterations)
    assertEquals("{\"ok\":true}", BackupCrypto.decryptBackup(encrypted, "clave-segura"))
    var rejected = false
    try {
      BackupCrypto.readLimited(ByteArrayInputStream(ByteArray(11)), maxBytes = 10)
    } catch (_: IllegalArgumentException) {
      rejected = true
    }
    assertTrue(rejected)
  }
}
