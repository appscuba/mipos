package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.ui.reports.ReportsHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * El encabezado de Reportes tiene UN SOLO botón «Exportar» (1.3.15):
 * no hay botón PDF directo; el formato se elige en el diálogo.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReportsHeaderTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `con reporte muestra el titulo y un solo boton Exportar, sin boton PDF`() {
    var clicked = false
    composeTestRule.setContent {
      ReportsHeader(hasReport = true, onExportClick = { clicked = true })
    }
    composeTestRule.onNodeWithText("Período de Análisis").assertIsDisplayed()
    composeTestRule.onNodeWithTag("reports_share_button").assertIsDisplayed()
    // No existe botón PDF directo: ni su tag ni un texto «PDF».
    assertTrue(
      composeTestRule.onAllNodesWithTag("reports_pdf_button")
        .fetchSemanticsNodes().isEmpty(),
    )
    assertTrue(
      composeTestRule.onAllNodesWithText("PDF")
        .fetchSemanticsNodes().isEmpty(),
    )
    composeTestRule.onNodeWithTag("reports_share_button").performClick()
    assertEquals(true, clicked)
  }

  @Test
  fun `sin reporte no muestra el boton Exportar`() {
    composeTestRule.setContent {
      ReportsHeader(hasReport = false, onExportClick = {})
    }
    composeTestRule.onNodeWithText("Período de Análisis").assertIsDisplayed()
    assertTrue(
      composeTestRule.onAllNodesWithTag("reports_share_button")
        .fetchSemanticsNodes().isEmpty(),
    )
  }
}
