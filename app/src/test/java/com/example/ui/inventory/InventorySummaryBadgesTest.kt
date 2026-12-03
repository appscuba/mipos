package com.example.ui.inventory

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Chips de «Valor del Inventario» (1.3.19): el chip «9 productos» se
 * montaba sobre «2 agotados» porque el FlowRow no tenía separación vertical
 * entre filas (0 dp). Ningún chip debe montarse sobre otro y la fila de
 * abajo debe quedar al menos 8 dp por debajo de la de arriba.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InventorySummaryBadgesTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun setBadges(width: Dp = 200.dp) {
    composeRule.setContent {
      Box(Modifier.width(width)) {
        InventorySummaryBadges(
          productCount = 9,
          gramsPerPoundText = "1 lb = 453.59237 g",
          lowStockCount = 1,
          outOfStockCount = 2,
        )
      }
    }
  }

  @Test
  fun todosLosChipsVisibles() {
    setBadges()
    composeRule.onNodeWithText("9 productos").assertIsDisplayed()
    composeRule.onNodeWithText("1 lb = 453.59237 g").assertIsDisplayed()
    composeRule.onNodeWithText("1 stock bajo").assertIsDisplayed()
    composeRule.onNodeWithText("2 agotados").assertIsDisplayed()
  }

  @Test
  fun ningunChipSeMontaSobreOtro() {
    setBadges()
    val badges = composeRule.onAllNodesWithTag("summary_badge").fetchSemanticsNodes()
    assertEquals(4, badges.size)
    val rects = badges.map { it.boundsInRoot }
    for (i in rects.indices) {
      for (j in i + 1 until rects.size) {
        assertFalse("los chips $i y $j se solapan", rects[i].overlaps(rects[j]))
      }
    }
  }

  @Test
  fun chipProductosSeparadoDelChipAgotados() {
    setBadges()
    val badges = composeRule.onAllNodesWithTag("summary_badge").fetchSemanticsNodes()
      .map { it.boundsInRoot }
    val products = composeRule.onNodeWithText("9 productos").fetchSemanticsNode().boundsInRoot
    val outOfStock = composeRule.onNodeWithText("2 agotados").fetchSemanticsNode().boundsInRoot
    val minGapPx = with(composeRule.density) { 8.dp.toPx() }
    // Están en filas distintas: el chip de abajo empieza al menos 8 dp
    // después de que termina el de arriba (la separación vertical del FlowRow).
    assertTrue(
      "DIAG badges=$badges products=$products outOfStock=$outOfStock gap=${outOfStock.top - products.bottom} minGap=$minGapPx",
      outOfStock.top - products.bottom >= minGapPx,
    )
  }
}
