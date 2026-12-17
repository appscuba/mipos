package com.example.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.MessageDigest

/** (1.3.23) PIN PBKDF2 con migración y respaldo con contraseña obligatoria. */
class SeguridadV1323Test {

  @Test
  fun `pin nuevo usa pbkdf2 y verifica`() {
    val hash = PinHasher.hashPin("1234")
    assertTrue(hash.startsWith("pbkdf2\$${PinHasher.PBKDF2_ITERATIONS}\$"))
    assertTrue(PinHasher.verifyPin("1234", hash))
    assertFalse(PinHasher.verifyPin("9999", hash))
    assertFalse(PinHasher.needsUpgrade(hash))
  }

  @Test
  fun `pin viejo sha256 sigue verificando y pide upgrade`() {
    val salt = ByteArray(16) { it.toByte() }
    val md = MessageDigest.getInstance("SHA-256")
    md.update(salt)
    md.update("5678".toByteArray(Charsets.UTF_8))
    fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    val legacy = "${salt.hex()}:${md.digest().hex()}"
    assertTrue(PinHasher.verifyPin("5678", legacy))
    assertFalse(PinHasher.verifyPin("0000", legacy))
    assertTrue(PinHasher.needsUpgrade(legacy))
  }

  @Test
  fun `respaldo exportado exige contrasena`() {
    try {
      BackupCrypto.encryptBackup("{}", "Negocio", null)
      fail("sin contraseña debe fallar")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("contraseña"))
    }
    try {
      BackupCrypto.encryptBackup("{}", "Negocio", "corta")
      fail("contraseña corta debe fallar")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("contraseña"))
    }
  }

  @Test
  fun `respaldo nuevo usa 210k iteraciones y descifra`() {
    val bytes = BackupCrypto.encryptBackup("{\"hola\":1}", "Negocio", "clave123")
    val envelope = BackupCrypto.inspectEnvelope(bytes)
    assertEquals(210_000, envelope.kdfIterations)
    assertEquals(BackupFileEnvelope.KEY_SOURCE_PASSPHRASE, envelope.keySource)
    assertEquals("{\"hola\":1}", BackupCrypto.decryptBackup(bytes, "clave123"))
    try {
      BackupCrypto.decryptBackup(bytes, "otra-clave")
      fail("contraseña incorrecta debe fallar")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("Contraseña incorrecta"))
    }
  }

  @Test
  fun `archivo demasiado grande se rechaza`() {
    try {
      BackupCrypto.inspectEnvelope(ByteArray(BackupCrypto.MAX_BACKUP_BYTES + 1))
      fail("debe rechazar por tamaño")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("demasiado grande"))
    }
  }
}
