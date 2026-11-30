package com.example.ui.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.example.data.local.db.entity.AppSettingsEntity
import com.example.data.local.db.entity.BusinessEntity
import com.example.data.repository.BusinessWorkspaceSnapshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Inicio sin licencia (1.3.11): en la pantalla principal no debe aparecer
 * nada referente a la licencia, ni siquiera con licencia activa validada.
 * La licencia solo se muestra en Configuración y en la pantalla de
 * Activación.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeScreenNoLicenseTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun snapshot() = BusinessWorkspaceSnapshot(
    business = BusinessEntity(id = 1, name = "Maná Shop", businessType = "Tienda / Bodega"),
    settings = AppSettingsEntity(businessId = 1),
    exchangeRates = emptyList(),
    activeProductCount = 0,
    confirmedSaleCount = 0,
    categoriesCount = 5,
    expenseCategoriesCount = 0,
  )

  @Test
  fun homeNoMuestraNadaDeLaLicencia() {
    composeRule.setContent {
      HomeScreen(workspace = snapshot(), onOpenSettings = {})
    }
    composeRule.onNodeWithText("Maná Shop").assertIsDisplayed()
    composeRule.onNodeWithText("Licencia activa").assertDoesNotExist()
    composeRule.onNodeWithText("De por vida").assertDoesNotExist()
  }
}
