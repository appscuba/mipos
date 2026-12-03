package com.example.ui.pos

import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.fetchSemanticsNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Barra de búsqueda del POS (1.3.19): el placeholder «Buscar producto…» se
 * cortaba verticalmente porque la 1.3.18 forzaba `.height(48.dp)` en un
 * OutlinedTextField de Material 3 que necesita 56 dp de alto mínimo. El
 * placeholder y el texto escrito deben quedar completos dentro del campo.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PosSearchFieldTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun placeholderVisibleYCompletoDentroDelCampo() {
    composeRule.setContent {
      PosSearchField(
        query = "",
        onQueryChange = {},
        modifier = Modifier.widthIn(max = 420.dp).testTag("pos_search_input"),
      )
    }
    composeRule.onNodeWithText("Buscar producto…").assertIsDisplayed()
    val field = composeRule.onNodeWithTag("pos_search_input").fetchSemanticsNode()
    val placeholder = composeRule.onNodeWithText("Buscar producto…").fetchSemanticsNode()
    assertTrue(placeholder.boundsInRoot.left >= field.boundsInRoot.left)
    assertTrue(placeholder.boundsInRoot.right <= field.boundsInRoot.right)
    assertTrue(placeholder.boundsInRoot.top >= field.boundsInRoot.top)
    assertTrue(placeholder.boundsInRoot.bottom <= field.boundsInRoot.bottom)
    val minHeightPx = with(composeRule.density) { 48.dp.toPx() }
    assertTrue(field.boundsInRoot.height >= minHeightPx)
  }

  @Test
  fun textoEscritoCompletoDentroDelCampo() {
    composeRule.setContent {
      PosSearchField(
        query = "Arroz blanco",
        onQueryChange = {},
        modifier = Modifier.widthIn(max = 420.dp).testTag("pos_search_input"),
      )
    }
    composeRule.onNodeWithText("Arroz blanco").assertIsDisplayed()
    val field = composeRule.onNodeWithTag("pos_search_input").fetchSemanticsNode()
    val text = composeRule.onNodeWithText("Arroz blanco").fetchSemanticsNode()
    assertTrue(text.boundsInRoot.left >= field.boundsInRoot.left)
    assertTrue(text.boundsInRoot.right <= field.boundsInRoot.right)
    assertTrue(text.boundsInRoot.top >= field.boundsInRoot.top)
    assertTrue(text.boundsInRoot.bottom <= field.boundsInRoot.bottom)
  }
}
