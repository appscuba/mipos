package com.example

import com.example.data.license.Ed25519Verifier
import com.example.data.license.LicenseResponse
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests del verificador Ed25519 de LicenseHub.
 *
 * La respuesta de referencia es REAL: la devolvió el servidor
 * (POST /api/v1/licenses/validate, application_slug "mipos") el
 * 2026-11-29 para una clave inexistente, con kid "lh-2026-01". La
 * firma se verificó fuera de la app con OpenSSL contra la clave
 * pública incluida en la app: coincide. Si el servidor rota claves,
 * este test falla y hay que añadir la nueva clave con su kid.
 *
 * No contiene ninguna clave de licencia real: la clave probada era
 * un valor ficticio y el ID de instalación también («STP-PROB-E-TEST»).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Ed25519VerifierTest {

  private val serverResponse = """
    {
      "valid": false,
      "status": "not_found",
      "application": "mipos",
      "plan": null,
      "expires_at": null,
      "installation_id": "STP-PROB-E-TEST",
      "server_time": "2026-11-29T04:48:05.960Z",
      "message": "La licencia no existe. Verifica la clave e inténtalo de nuevo.",
      "code": "LICENSE_NOT_FOUND",
      "kid": "lh-2026-01",
      "signature": "LbndGBy+kUgJS2DUfda5zyWxYUdF9fq37A3mB+gPv/59cVvE92SVl7bOAppVwvHUNzAztBJnLIiwjJhPfq1eCQ=="
    }
  """.trimIndent()

  @Test
  fun `la firma del servidor verifica con la clave publica incluida`() {
    val response = LicenseResponse.fromJson(JSONObject(serverResponse))
    assertTrue(Ed25519Verifier.verifyResponse(response))
  }

  @Test
  fun `una respuesta manipulada no verifica`() {
    val tampered = JSONObject(serverResponse)
    tampered.put("message", "La licencia es válida. Adelante.")
    val response = LicenseResponse.fromJson(tampered)
    assertFalse(Ed25519Verifier.verifyResponse(response))
  }

  @Test
  fun `sin kid o sin firma no verifica`() {
    val noSignature = JSONObject(serverResponse)
    noSignature.remove("signature")
    assertFalse(Ed25519Verifier.verifyResponse(LicenseResponse.fromJson(noSignature)))
    val noKid = JSONObject(serverResponse)
    noKid.remove("kid")
    assertFalse(Ed25519Verifier.verifyResponse(LicenseResponse.fromJson(noKid)))
  }
}
