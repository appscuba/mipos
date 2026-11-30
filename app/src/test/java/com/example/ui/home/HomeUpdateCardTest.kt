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
 * Aviso de actualización persistente en Inicio (1.3.12): mientras
 * pedritotech.cu publique una versión más nueva que la instalada, la
 * tarjeta «Nueva versión X.Y.Z disponible» con «Ver descarga» debe
 * mostrarse en Inicio; desaparece solo cuando la app ya está
 * actualizada (updateAvailable == null). Además, el chip informativo
 * de la libra usa la equivalencia internacional fija (453,59237 g).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeUpdateCardTest {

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
  fun homeMuestraLaTarjetaDeActualizacionCuandoHayVersionNueva() {
    composeRule.setContent {
      HomeScreen(
        workspace = snapshot(),
        onOpenSettings = {},
        updateAvailable = "1.3.13",
        onOpenUpdatePage = {},
      )
    }
    composeRule.onNodeWithText("Nueva versión 1.3.13 disponible").assertIsDisplayed()
    composeRule.onNodeWithText("Ver descarga").assertIsDisplayed()
  }

  @Test
  fun homeNoMuestraLaTarjetaDeActualizacionCuandoEstaActualizado() {
    composeRule.setContent {
      HomeScreen(
        workspace = snapshot(),
        onOpenSettings = {},
        updateAvailable = null,
        onOpenUpdatePage = {},
      )
    }
    composeRule.onNodeWithText("Nueva versión 1.3.13 disponible").assertDoesNotExist()
    composeRule.onNodeWithText("Ver descarga").assertDoesNotExist()
  }

  @Test
  fun homeMuestraLaEquivalenciaInternacionalDeLaLibra() {
    composeRule.setContent {
      HomeScreen(workspace = snapshot(), onOpenSettings = {})
    }
    composeRule.onNodeWithText("1 lb = 453.59237 g").assertIsDisplayed()
  }
}
