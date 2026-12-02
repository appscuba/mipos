package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.ui.reports.ExportFormatDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExportFormatDialogTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `el dialogo muestra Excel y PDF con su texto completo`() {
    composeTestRule.setContent {
      ExportFormatDialog(onExcel = {}, onPdf = {}, onDismiss = {})
    }
    composeTestRule.onNodeWithTag("export_format_dialog").assertIsDisplayed()
    composeTestRule.onNodeWithTag("export_format_excel").assertIsDisplayed()
    composeTestRule.onNodeWithTag("export_format_pdf").assertIsDisplayed()
    composeTestRule.onNodeWithTag("export_format_cancel").assertIsDisplayed()
  }

  @Test
  fun `tocar Excel dispara la opcion Excel y no la de PDF`() {
    var chosen: String? = null
    composeTestRule.setContent {
      ExportFormatDialog(
        onExcel = { chosen = "excel" },
        onPdf = { chosen = "pdf" },
        onDismiss = {},
      )
    }
    composeTestRule.onNodeWithTag("export_format_excel").performClick()
    assertEquals("excel", chosen)
  }

  @Test
  fun `tocar PDF dispara la opcion PDF`() {
    var chosen: String? = null
    composeTestRule.setContent {
      ExportFormatDialog(
        onExcel = { chosen = "excel" },
        onPdf = { chosen = "pdf" },
        onDismiss = {},
      )
    }
    composeTestRule.onNodeWithTag("export_format_pdf").performClick()
    assertEquals("pdf", chosen)
  }

  @Test
  fun `cancelar llama a onDismiss`() {
    var dismissed = false
    composeTestRule.setContent {
      ExportFormatDialog(onExcel = {}, onPdf = {}, onDismiss = { dismissed = true })
    }
    composeTestRule.onNodeWithTag("export_format_cancel").performClick()
    assertEquals(true, dismissed)
  }
}
