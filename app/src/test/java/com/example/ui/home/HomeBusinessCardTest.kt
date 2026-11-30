package com.example.ui.home

import android.util.Base64
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.data.local.db.entity.AppSettingsEntity
import com.example.data.local.db.entity.BusinessEntity
import com.example.data.repository.BusinessWorkspaceSnapshot
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tarjeta del negocio en Inicio (1.3.13): más estrecha y compacta, y el
 * logotipo solo se muestra cuando la URI guardada es una URI interna
 * válida (file:// con el archivo presente). Una URI content:// vieja o
 * un archivo que ya no existe no dejan el círculo vacío: se muestra el
 * icono. El círculo naranja sin imagen es el estado sin logo, no el bug.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeBusinessCardTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun snapshot(logoUri: String?) = BusinessWorkspaceSnapshot(
    business = BusinessEntity(id = 1, name = "Maná Shop", businessType = "Tienda / Bodega", logoUri = logoUri),
    settings = AppSettingsEntity(businessId = 1),
    exchangeRates = emptyList(),
    activeProductCount = 0,
    confirmedSaleCount = 0,
    categoriesCount = 5,
    expenseCategoriesCount = 0,
  )

  @Test
  fun homeMuestraLaTarjetaDelNegocioConNombreYChips() {
    composeRule.setContent {
      HomeScreen(workspace = snapshot(null), onOpenSettings = {})
    }
    composeRule.onNodeWithTag("home_business_card").assertIsDisplayed()
    composeRule.onNodeWithTag("home_business_name").assertIsDisplayed()
    composeRule.onNodeWithText("Maná Shop").assertIsDisplayed()
    composeRule.onNodeWithText("Moneda: CUP").assertIsDisplayed()
    composeRule.onNodeWithText("1 lb = 453.59237 g").assertIsDisplayed()
  }

  @Test
  fun homeSinLogoNoMuestraImagen() {
    composeRule.setContent {
      HomeScreen(workspace = snapshot(null), onOpenSettings = {})
    }
    composeRule.onNodeWithContentDescription("Logotipo del negocio").assertDoesNotExist()
  }

  @Test
  fun homeConUriContentViejaNoMuestraImagen() {
    composeRule.setContent {
      HomeScreen(
        workspace = snapshot("content://com.android.providers.media.documents/document/image%3A123"),
        onOpenSettings = {},
      )
    }
    composeRule.onNodeWithContentDescription("Logotipo del negocio").assertDoesNotExist()
    composeRule.onNodeWithText("Maná Shop").assertIsDisplayed()
  }

  @Test
  fun homeConArchivoInternoInexistenteNoMuestraImagen() {
    composeRule.setContent {
      HomeScreen(
        workspace = snapshot("file:///no/existe/store_logo.jpg"),
        onOpenSettings = {},
      )
    }
    composeRule.onNodeWithContentDescription("Logotipo del negocio").assertDoesNotExist()
  }

  @Test
  fun homeConArchivoInternoExistenteMuestraLaImagen() {
    val png1x1 = Base64.decode(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
      Base64.DEFAULT,
    )
    val logoFile = File.createTempFile("store_logo", ".png").apply { writeBytes(png1x1) }
    try {
      composeRule.setContent {
        HomeScreen(
          workspace = snapshot(android.net.Uri.fromFile(logoFile).toString()),
          onOpenSettings = {},
        )
      }
      composeRule.onNodeWithContentDescription("Logotipo del negocio").assertIsDisplayed()
    } finally {
      logoFile.delete()
    }
  }
}
