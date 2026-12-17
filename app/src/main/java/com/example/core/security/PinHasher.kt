package com.example.core.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN hasher con PBKDF2-HmacSHA256 (1.3.23).
 *
 * Formato nuevo: `pbkdf2$<iteraciones>$<saltHex>:<hashHex>`.
 * Formato viejo (SHA-256 de una pasada, `<saltHex>:<hashHex>`) se
 * sigue verificando para no dejar a nadie fuera; al verificar bien,
 * el repositorio lo reescribe en el formato nuevo ([needsUpgrade]).
 * Nunca se guarda el PIN en claro.
 */
object PinHasher {
  const val PBKDF2_ITERATIONS = 120_000
  private const val PREFIX = "pbkdf2"
  private val secureRandom = SecureRandom()

  fun hashPin(pin: String): String {
    val clean = pin.trim()
    require(clean.length in 4..8 && clean.all { it.isDigit() }) {
      "El PIN debe tener entre 4 y 8 dígitos numéricos."
    }
    val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
    val digest = pbkdf2(clean, salt, PBKDF2_ITERATIONS)
    return "$PREFIX\$$PBKDF2_ITERATIONS\$${salt.toHex()}:${digest.toHex()}"
  }

  fun verifyPin(pin: String, storedHash: String?): Boolean {
    if (storedHash.isNullOrBlank()) return true
    val clean = pin.trim()
    return if (storedHash.startsWith("$PREFIX\$")) {
      val parts = storedHash.split("$")
      if (parts.size != 3) return false
      val iterations = parts[1].toIntOrNull()?.takeIf { it > 0 } ?: return false
      val saltHash = parts[2].split(":")
      if (saltHash.size != 2) return false
      val salt = saltHash[0].fromHexOrNull() ?: return false
      val expected = saltHash[1].fromHexOrNull() ?: return false
      MessageDigest.isEqual(expected, pbkdf2(clean, salt, iterations))
    } else {
      // Formato heredado: SHA-256(salt + PIN) de una pasada.
      val parts = storedHash.split(":")
      if (parts.size != 2) return false
      val salt = parts[0].fromHexOrNull() ?: return false
      val expected = parts[1].fromHexOrNull() ?: return false
      val actual = computeSha256(salt, clean.toByteArray(Charsets.UTF_8))
      MessageDigest.isEqual(expected, actual)
    }
  }

  /** True si el hash guardado es del formato viejo o con pocas iteraciones. */
  fun needsUpgrade(storedHash: String?): Boolean {
    if (storedHash.isNullOrBlank()) return false
    if (!storedHash.startsWith("$PREFIX\$")) return true
    val iterations = storedHash.split("$").getOrNull(1)?.toIntOrNull() ?: return true
    return iterations < PBKDF2_ITERATIONS
  }

  private fun pbkdf2(pin: String, salt: ByteArray, iterations: Int): ByteArray {
    val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
    return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
  }

  private fun computeSha256(salt: ByteArray, input: ByteArray): ByteArray {
    val md = MessageDigest.getInstance("SHA-256")
    md.update(salt)
    md.update(input)
    return md.digest()
  }

  private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

  private fun String.fromHexOrNull(): ByteArray? {
    if (length % 2 != 0) return null
    return try {
      ByteArray(length / 2) { i ->
        substring(i * 2, i * 2 + 2).toInt(16).toByte()
      }
    } catch (_: NumberFormatException) {
      null
    }
  }
}
