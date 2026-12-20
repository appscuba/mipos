package com.example.core.security

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * PBKDF2-HMAC-SHA256 implemented with platform primitives available on every
 * supported Android version. SecretKeyFactory's PBKDF2WithHmacSHA256 is not
 * available on Android 7, which Stock+ still supports.
 */
internal object Pbkdf2 {
  fun derive(password: ByteArray, salt: ByteArray, iterations: Int, length: Int): ByteArray {
    require(password.isNotEmpty())
    require(salt.isNotEmpty())
    require(iterations > 0)
    require(length > 0)
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(password, "HmacSHA256"))
    val result = ByteArray(length)
    var offset = 0
    var block = 1
    while (offset < length) {
      mac.update(salt)
      mac.update(
        byteArrayOf(
          (block ushr 24).toByte(),
          (block ushr 16).toByte(),
          (block ushr 8).toByte(),
          block.toByte(),
        ),
      )
      var u = mac.doFinal()
      val t = u.copyOf()
      repeat(iterations - 1) {
        u = mac.doFinal(u)
        for (i in t.indices) t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
      }
      val count = minOf(t.size, length - offset)
      t.copyInto(result, offset, 0, count)
      offset += count
      block++
    }
    return result
  }
}
