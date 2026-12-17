package com.example.ui.home

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.data.local.db.entity.AppSettingsEntity
import com.example.data.local.db.entity.BusinessEntity
import com.example.data.repository.BusinessWorkspaceSnapshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Aviso de stock mínimo en Inicio (1.3.23) con los conteos existentes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeLowStockCardTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun snapshot(low: Int, out: Int) = BusinessWorkspaceSnapshot(
    business = BusinessEntity(id = 1, name = "Maná Shop", businessType = "Tienda / Bodega"),
    settings = AppSettingsEntity(businessId = 1),
    exchangeRates = emptyList(),
    activeProductCount = 10,
    confirmedSaleCount = 0,
    categoriesCount = 5,
    expenseCategoriesCount = 0,
    lowStockCount = low,
    outOfStockCount = out,
  )

  @Test
  fun inicioAvisaCuandoHayStockBajoYAgotados() {
    composeRule.setContent {
      HomeScreen(workspace = snapshot(low = 3, out = 1), onOpenSettings = {})
    }
    composeRule.onNodeWithTag("home_low_stock_card").assertExists()
    composeRule.onNodeWithText("Aviso de stock mínimo").assertExists()
    composeRule.onNodeWithText(
      "3 productos están bajo su stock mínimo y 1 está agotado. Revisa el inventario para reponer.",
    ).assertExists()
    composeRule.onNodeWithText("Ver inventario").assertExists()
  }

  @Test
  fun inicioNoAvisaSinProblemasDeStock() {
    composeRule.setContent {
      HomeScreen(workspace = snapshot(low = 0, out = 0), onOpenSettings = {})
    }
    composeRule.onNodeWithTag("home_low_stock_card").assertDoesNotExist()
  }
}
