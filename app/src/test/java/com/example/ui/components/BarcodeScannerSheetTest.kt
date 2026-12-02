package com.example.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Hoja inferior del escáner de código de barras (1.3.18): vista compacta en
 * vez de pantalla completa, con linterna y entrada manual del código.
 *
 * Bajo Robolectric no hay cámara: los tests cubren la ruta sin permiso
 * (aviso + botón de permiso + entrada manual). La cámara real solo se abre
 * cuando el permiso está concedido, y el escaneo continuo llama a onCode
 * igual que la entrada manual. Sin permiso no hay botón de linterna: la
 * vista de cámara no existe en ese estado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BarcodeScannerSheetTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun hojaSinPermisoMuestraTituloAvisoYEntradaManual() {
    composeRule.setContent {
      BarcodeScannerSheet(onCode = {}, onDismiss = {})
    }
    composeRule.onNodeWithText("Escanear código de barras").assertIsDisplayed()
    composeRule.onNodeWithText("Sin permiso de cámara no se puede escanear. Puedes escribir el código a mano o dar el permiso.").assertIsDisplayed()
    composeRule.onNodeWithTag("barcode_scanner_permission_button").assertIsDisplayed()
    composeRule.onNodeWithText("Dar permiso de cámara").assertIsDisplayed()
    composeRule.onNodeWithTag("barcode_scanner_manual_input").assertIsDisplayed()
    composeRule.onNodeWithText("Código").assertIsDisplayed()
    composeRule.onNodeWithText("Buscar").assertIsDisplayed()
    composeRule.onNodeWithTag("barcode_scanner_close").assertIsDisplayed()
  }

  @Test
  fun hojaSinPermisoNoMuestraLinterna() {
    composeRule.setContent {
      BarcodeScannerSheet(onCode = {}, onDismiss = {})
    }
    assertTrue(composeRule.onAllNodesWithTag("barcode_scanner_torch").fetchSemanticsNodes().isEmpty())
  }

  @Test
  fun entradaManualLlamaOnCodeConElCodigoEscrito() {
    val recibidos = mutableListOf<String>()
    composeRule.setContent {
      BarcodeScannerSheet(onCode = { recibidos += it }, onDismiss = {})
    }
    composeRule.onNodeWithTag("barcode_scanner_manual_input").performTextInput("5901234123457")
    composeRule.onNodeWithTag("barcode_scanner_manual_button").performClick()
    assertEquals(listOf("5901234123457"), recibidos)
  }

  @Test
  fun buscarConCodigoVacioEstaDeshabilitado() {
    composeRule.setContent {
      BarcodeScannerSheet(onCode = {}, onDismiss = {})
    }
    composeRule.onNodeWithTag("barcode_scanner_manual_button").assertIsNotEnabled()
  }

  @Test
  fun botonCerrarLlamaOnDismiss() {
    var cerrado = false
    composeRule.setContent {
      BarcodeScannerSheet(onCode = {}, onDismiss = { cerrado = true })
    }
    composeRule.onNodeWithTag("barcode_scanner_close").performClick()
    assertTrue(cerrado)
  }
}
