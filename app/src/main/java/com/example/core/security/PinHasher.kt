package com.example.core.security

import java.security.MessageDigest
import java.security.SecureRandom

/** Per-user salted PBKDF2 PIN hasher. Legacy salted SHA-256 hashes still verify. */
object PinHasher {
  private const val ITERATIONS = 120_000
  private val secureRandom = SecureRandom()

  fun hashPin(pin: String): String {
    val clean = pin.trim()
    require(clean.length in 4..8 && clean.all { it.isDigit() }) {
      "El PIN debe tener entre 4 y 8 dígitos numéricos."
    }
    val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
    val digest = Pbkdf2.derive(clean.toByteArray(Charsets.UTF_8), salt, ITERATIONS, 32)
    return "pbkdf2-sha256$ITERATIONS:${salt.toHex()}:${digest.toHex()}"
  }

  fun verifyPin(pin: String, storedHash: String?): Boolean {
    if (storedHash.isNullOrBlank()) return true
    val parts = storedHash.split(":")
    val input = pin.trim().toByteArray(Charsets.UTF_8)
    return when {
      parts.size == 3 && parts[0].startsWith("pbkdf2-sha256") -> {
        val iterations = parts[0].removePrefix("pbkdf2-sha256").toIntOrNull() ?: return false
        if (iterations !in 10_000..1_000_000) return false
        val salt = parts[1].fromHexOrNull()?.takeIf { it.size == 16 } ?: return false
        val expected = parts[2].fromHexOrNull()?.takeIf { it.size == 32 } ?: return false
        MessageDigest.isEqual(expected, Pbkdf2.derive(input, salt, iterations, 32))
      }
      parts.size == 2 -> {
        val salt = parts[0].fromHexOrNull() ?: return false
        val expected = parts[1].fromHexOrNull() ?: return false
        MessageDigest.isEqual(expected, computeSha256(salt, input))
      }
      else -> false
    }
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
      ByteArray(length / 2) { i -> substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    } catch (_: NumberFormatException) {
      null
    }
  }
}
