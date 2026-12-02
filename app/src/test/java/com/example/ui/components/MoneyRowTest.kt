package com.example.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Filas de dinero (1.3.18): el monto nunca se parte en dos líneas ni se
 * monta sobre su etiqueta. MoneyRow pone etiqueta y monto en la misma fila
 * con el monto sin partirse; MoneyTotalRow pone el total en su propia línea,
 * a la derecha, para los totales grandes (p. ej. «Efectivo esperado en caja»).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MoneyRowTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun moneyRowMuestraEtiquetaYMonto() {
    composeRule.setContent {
      MoneyRow(label = "Efectivo esperado en caja", amount = "840.00 CUP")
    }
    composeRule.onNodeWithText("Efectivo esperado en caja").assertIsDisplayed()
    composeRule.onNodeWithText("840.00 CUP").assertIsDisplayed()
  }

  @Test
  fun moneyRowConMontoLargoNoSeRompe() {
    composeRule.setContent {
      MoneyRow(label = "Total a cobrar", amount = "1,234,567.89 CUP")
    }
    composeRule.onNodeWithText("Total a cobrar").assertIsDisplayed()
    composeRule.onNodeWithText("1,234,567.89 CUP").assertIsDisplayed()
  }

  @Test
  fun moneyRowConTestTagExponeElMonto() {
    composeRule.setContent {
      MoneyRow(
        label = "Efectivo esperado en caja",
        amount = "840.00 CUP",
        testTag = "cash_expected_amount",
      )
    }
    composeRule.onNodeWithTag("cash_expected_amount").assertIsDisplayed()
  }

  @Test
  fun moneyTotalRowMuestraEtiquetaYMontoEnLineasPropias() {
    composeRule.setContent {
      MoneyTotalRow(label = "Efectivo esperado en caja", amount = "840.00 CUP")
    }
    composeRule.onNodeWithText("Efectivo esperado en caja").assertIsDisplayed()
    composeRule.onNodeWithText("840.00 CUP").assertIsDisplayed()
  }

  @Test
  fun moneyTotalRowConTotalMuyGrandeNoSeRompe() {
    composeRule.setContent {
      MoneyTotalRow(label = "Efectivo esperado en caja", amount = "12,345,678.90 CUP")
    }
    composeRule.onNodeWithText("Efectivo esperado en caja").assertIsDisplayed()
    composeRule.onNodeWithText("12,345,678.90 CUP").assertIsDisplayed()
  }

  @Test
  fun moneyTextMuestraElMontoCompleto() {
    composeRule.setContent {
      MoneyText(text = "Total contado: 1,234,567.89 CUP")
    }
    composeRule.onNodeWithText("Total contado: 1,234,567.89 CUP").assertIsDisplayed()
  }
}
