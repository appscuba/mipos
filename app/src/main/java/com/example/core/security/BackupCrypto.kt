package com.example.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class BackupFileEnvelope(
  val magic: String = MAGIC_HEADER,
  val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
  val createdAt: Long = System.currentTimeMillis(),
  val businessName: String,
  val requiresPassphrase: Boolean,
  val saltBase64: String,
  val ivBase64: String,
  val payloadSha256: String,
  val cipherTextBase64: String,
  /** (1.3.23) Iteraciones PBKDF2 usadas; los respaldos viejos no traen el campo y valen 10.000. */
  val kdfIterations: Int = LEGACY_PBKDF2_ITERATIONS,
  /** (1.3.23) "passphrase", "device" (clave del teléfono) o "standard" (respaldos viejos sin contraseña). */
  val keySource: String = KEY_SOURCE_PASSPHRASE,
) {
  companion object {
    const val MAGIC_HEADER = "GESTOR_COMERCIAL_BACKUP_V1"
    const val CURRENT_SCHEMA_VERSION = 2
    const val LEGACY_PBKDF2_ITERATIONS = 10_000
    const val KEY_SOURCE_PASSPHRASE = "passphrase"
    const val KEY_SOURCE_DEVICE = "device"
    const val KEY_SOURCE_STANDARD = "standard"
  }
}

/**
 * Offline AES-256-GCM encryption + PBKDF2WithHmacSHA256 + SHA-256 integrity checksum
 * for portable encrypted backups stored via Storage Access Framework.
 */
object BackupCrypto {
  private const val STANDARD_BACKUP_SECRET = "GestorComercial-Offline-Portable-Key-2026"
  private const val PBKDF2_ITERATIONS = 210_000
  private const val DEVICE_KEY_ALIAS = "stockplus_auto_backup_key"
  const val MAX_BACKUP_BYTES = 64 * 1024 * 1024
  private const val KEY_LENGTH_BITS = 256
  private const val GCM_TAG_BITS = 128

  private val secureRandom = SecureRandom()
  private val json = Json { ignoreUnknownKeys = true }

  fun encryptBackup(
    plaintextJson: String,
    businessName: String,
    passphrase: String?,
  ): ByteArray {
    val cleanPass = passphrase?.trim().orEmpty()
    require(cleanPass.length >= 6) {
      "El respaldo exportado necesita una contraseña de al menos 6 caracteres."
    }
    val requiresPassphrase = true
    val secretChars = cleanPass.toCharArray()

    val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
    val iv = ByteArray(12).also { secureRandom.nextBytes(it) }

    val keySpec = deriveKey(secretChars, salt, PBKDF2_ITERATIONS)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))

    val plainBytes = plaintextJson.toByteArray(Charsets.UTF_8)
    val checksum = sha256Hex(plainBytes)
    val cipherBytes = cipher.doFinal(plainBytes)

    val encoder = Base64.getEncoder()
    val envelope = BackupFileEnvelope(
      businessName = businessName,
      requiresPassphrase = requiresPassphrase,
      saltBase64 = encoder.encodeToString(salt),
      ivBase64 = encoder.encodeToString(iv),
      payloadSha256 = checksum,
      cipherTextBase64 = encoder.encodeToString(cipherBytes),
      kdfIterations = PBKDF2_ITERATIONS,
      keySource = BackupFileEnvelope.KEY_SOURCE_PASSPHRASE,
    )
    return json.encodeToString(envelope).toByteArray(Charsets.UTF_8)
  }


  /**
   * (1.3.23) Cifra con una clave AES del AndroidKeyStore de ESTE
   * teléfono: las copias automáticas y la previa a restaurar ya no
   * dependen de un secreto dentro del APK. Solo se pueden abrir en
   * este dispositivo (para llevar el respaldo a otro, exportar con
   * contraseña).
   */
  fun encryptBackupDeviceBound(plaintextJson: String, businessName: String, context: Context? = null): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, deviceKey(context))
    val iv = cipher.iv
    val plainBytes = plaintextJson.toByteArray(Charsets.UTF_8)
    val cipherBytes = cipher.doFinal(plainBytes)
    val encoder = Base64.getEncoder()
    val envelope = BackupFileEnvelope(
      businessName = businessName,
      requiresPassphrase = false,
      saltBase64 = "",
      ivBase64 = encoder.encodeToString(iv),
      payloadSha256 = sha256Hex(plainBytes),
      cipherTextBase64 = encoder.encodeToString(cipherBytes),
      kdfIterations = 0,
      keySource = BackupFileEnvelope.KEY_SOURCE_DEVICE,
    )
    return json.encodeToString(envelope).toByteArray(Charsets.UTF_8)
  }

  private fun deviceKey(context: Context?): javax.crypto.SecretKey {
    try {
      val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
      (keyStore.getEntry(DEVICE_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
        return it.secretKey
      }
      val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
      generator.init(
        KeyGenParameterSpec.Builder(
          DEVICE_KEY_ALIAS,
          KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
          .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
          .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
          .setKeySize(256)
          .build(),
      )
      return generator.generateKey()
    } catch (e: Exception) {
      // Sin AndroidKeyStore (tests Robolectric o equipo raro): clave
      // aleatoria por dispositivo en almacenamiento privado, fuera de
      // la copia del sistema. Sigue sin ser un secreto del APK.
      val ctx = context ?: throw e
      val keyFile = java.io.File(ctx.filesDir, "device_backup_key.bin")
      val raw = if (keyFile.exists() && keyFile.length() == 32L) {
        keyFile.readBytes()
      } else {
        ByteArray(32).also { secureRandom.nextBytes(it) }.also { keyFile.writeBytes(it) }
      }
      return SecretKeySpec(raw, "AES")
    }
  }

  fun inspectEnvelope(fileBytes: ByteArray): BackupFileEnvelope {
    require(fileBytes.size in 1..MAX_BACKUP_BYTES) {
      "El archivo de respaldo es demasiado grande o está vacío."
    }
    val raw = try {
      fileBytes.toString(Charsets.UTF_8)
    } catch (e: Exception) {
      throw IllegalArgumentException("El archivo no es un respaldo válido.", e)
    }
    val envelope = try {
      json.decodeFromString<BackupFileEnvelope>(raw)
    } catch (e: Exception) {
      throw IllegalArgumentException("Formato de respaldo inválido o archivo dañado.", e)
    }
    require(envelope.magic == BackupFileEnvelope.MAGIC_HEADER) {
      "Este archivo no corresponde a un respaldo de Stock+."
    }
    require(envelope.schemaVersion in 1..BackupFileEnvelope.CURRENT_SCHEMA_VERSION) {
      "Versión de respaldo incompatible (${envelope.schemaVersion})."
    }
    return envelope
  }

  fun decryptBackup(fileBytes: ByteArray, passphrase: String?, context: Context? = null): String {
    val envelope = inspectEnvelope(fileBytes)
    val cleanPass = passphrase?.trim().orEmpty()
    if (envelope.requiresPassphrase && cleanPass.isEmpty()) {
      throw IllegalArgumentException("Este respaldo está protegido con contraseña. Ingrésala para continuar.")
    }

    val decoder = Base64.getDecoder()
    val iv = decoder.decode(envelope.ivBase64)
    val cipherBytes = decoder.decode(envelope.cipherTextBase64)

    val plainBytes = try {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      if (envelope.keySource == BackupFileEnvelope.KEY_SOURCE_DEVICE) {
        cipher.init(Cipher.DECRYPT_MODE, deviceKey(context), GCMParameterSpec(GCM_TAG_BITS, iv))
      } else {
        // Respaldos viejos sin contraseña usaban el secreto estándar;
        // se siguen pudiendo restaurar, pero ya no se crean nuevos así.
        val secretChars = if (envelope.requiresPassphrase) {
          cleanPass.toCharArray()
        } else {
          STANDARD_BACKUP_SECRET.toCharArray()
        }
        val salt = decoder.decode(envelope.saltBase64)
        val iterations = envelope.kdfIterations.takeIf { it > 0 }
          ?: BackupFileEnvelope.LEGACY_PBKDF2_ITERATIONS
        val keySpec = deriveKey(secretChars, salt, iterations)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
      }
      cipher.doFinal(cipherBytes)
    } catch (e: Exception) {
      if (envelope.keySource == BackupFileEnvelope.KEY_SOURCE_DEVICE) {
        throw IllegalArgumentException(
          "Esta copia automática solo se puede abrir en el teléfono donde se creó.",
          e,
        )
      }
      throw IllegalArgumentException("Contraseña incorrecta o archivo de respaldo alterado.", e)
    }

    val actualChecksum = sha256Hex(plainBytes)
    require(actualChecksum == envelope.payloadSha256) {
      "Fallo de verificación de integridad (checksum) en el respaldo."
    }
    return plainBytes.toString(Charsets.UTF_8)
  }

  private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
    val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
    val spec = PBEKeySpec(password, salt, iterations, KEY_LENGTH_BITS)
    val tmp = factory.generateSecret(spec)
    return SecretKeySpec(tmp.encoded, "AES")
  }

  private fun sha256Hex(data: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(data)
    return digest.joinToString("") { "%02x".format(it) }
  }
}
