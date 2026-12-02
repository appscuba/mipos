package com.example.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
 * (aviso + entrada manual). La cámara real solo se abre cuando el permiso
 * está concedido, y el escaneo continuo llama a onCode igual que la entrada
 * manual.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BarcodeScannerSheetTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun hojaMuestraTituloAvisoEntradaManualYLintern() {
    composeRule.setContent {
      BarcodeScannerSheet(onCode = {}, onDismiss = {})
    }
    composeRule.onNodeWithText("Escanear código de barras").assertIsDisplayed()
    composeRule.onNodeWithText("La cámara es necesaria para escanear. Puedes permitirla o escribir el código a mano.").assertIsDisplayed()
    composeRule.onNodeWithText("Código de barras").assertIsDisplayed()
    composeRule.onNodeWithText("Buscar").assertIsDisplayed()
    composeRule.onNodeWithContentDescription("Linterna").assertIsDisplayed()
    composeRule.onNodeWithContentDescription("Cerrar").assertIsDisplayed()
  }

  @Test
  fun entradaManualLlamaOnCodeConElCodigoEscrito() {
    val recibidos = mutableListOf<String>()
    composeRule.setContent {
      BarcodeScannerSheet(onCode = { recibidos += it }, onDismiss = {})
    }
    composeRule.onNodeWithText("Código de barras").performTextInput("5901234123457")
    composeRule.onNodeWithText("Buscar").performClick()
    assertEquals(listOf("5901234123457"), recibidos)
  }

  @Test
  fun buscarConCodigoVacioNoLlamaOnCode() {
    val recibidos = mutableListOf<String>()
    composeRule.setContent {
      BarcodeScannerSheet(onCode = { recibidos += it }, onDismiss = {})
    }
    composeRule.onNodeWithText("Buscar").performClick()
    assertTrue(recibidos.isEmpty())
  }

  @Test
  fun botonCerrarLlamaOnDismiss() {
    var cerrado = false
    composeRule.setContent {
      BarcodeScannerSheet(onCode = {}, onDismiss = { cerrado = true })
    }
    composeRule.onNodeWithContentDescription("Cerrar").performClick()
    assertTrue(cerrado)
  }
}
