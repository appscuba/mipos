package com.example.ui.home

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PointOfSale
import androidx.compose.material.icons.filled.Scale
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.money.MoneyMath
import com.example.core.units.UnitConverter
import com.example.data.repository.BusinessWorkspaceSnapshot
import com.example.ui.components.MoneyText
import com.example.ui.theme.MonoMetricLarge
import com.example.ui.theme.MonoMetricMedium
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
  workspace: BusinessWorkspaceSnapshot,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
  /** Versión más nueva publicada en pedritotech.cu; null si no hay ninguna. */
  updateAvailable: String? = null,
  onOpenUpdatePage: () -> Unit = {},
  onOpenInventory: () -> Unit = {},
) {
  val business = workspace.business
  val baseCurrency = business?.primaryCurrency ?: "CUP"
  // (1.3.12) Equivalencia fija internacional; el chip es solo informativo.
  val gramsPerPound = MoneyMath.formatQuantity(UnitConverter.GRAMS_PER_POUND)

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    Column(
      modifier = Modifier
        .widthIn(max = 920.dp)
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Nueva versión disponible (1.3.9, persistente desde la 1.3.12):
      // va PRIMERO para que se vea nada más abrir Inicio, sin tener que
      // bajar. Mientras pedritotech.cu publique una versión más nueva
      // que la instalada, la tarjeta queda fija aquí; desaparece solo
      // cuando la app ya está actualizada. Sin opción de descartarla.
      if (updateAvailable != null) {
        HomeAlertCard(
          icon = Icons.Filled.SystemUpdate,
          title = "Nueva versión $updateAvailable disponible",
          body = "Descárgala desde pedritotech.cu para tener las últimas mejoras.",
          buttonText = "Ver descarga",
          onButtonClick = onOpenUpdatePage,
          containerColor = MaterialTheme.colorScheme.tertiaryContainer,
          contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
          cardTestTag = "home_update_available_card",
        )
      }

      // Business Hero Status Card (1.3.13): más estrecha y compacta —
      // menos padding, logo más pequeño y chips en una sola línea cuando
      // caben. El contenido es el mismo; solo se aprovecha mejor el
      // espacio.
      Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.testTag("home_business_card"),
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .background(
              Brush.horizontalGradient(
                colors = listOf(
                  MaterialTheme.colorScheme.primaryContainer,
                  MaterialTheme.colorScheme.surface,
                ),
              ),
            )
            .padding(14.dp),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Box(
                modifier = Modifier
                  .size(48.dp)
                  .clip(CircleShape)
                  .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
              ) {
                // (1.3.13) Solo se muestra la imagen cuando la URI
                // guardada es una URI interna válida (file:// con el
                // archivo presente). Una URI content:// vieja (de antes
                // de la 1.3.11) o un archivo que ya no existe haría que
                // Coil no mostrara nada y el círculo quedara vacío: en
                // ese caso se muestra el icono, no un círculo vacío.
                val showLogo = remember(business?.logoUri) {
                  business?.logoUri?.let { uriString ->
                    uriString.startsWith("file://") &&
                      File(Uri.parse(uriString).path ?: "").exists()
                  } == true
                }
                if (showLogo) {
                  AsyncImage(
                    model = business?.logoUri,
                    contentDescription = "Logotipo del negocio",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                  )
                } else {
                  Icon(
                    imageVector = Icons.Filled.Storefront,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(24.dp),
                  )
                }
              }

              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = business?.name ?: "Stock+",
                  style = MaterialTheme.typography.headlineSmall,
                  modifier = Modifier.testTag("home_business_name"),
                )
                Text(
                  text = business?.businessType ?: "Configuración activa",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }

            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              AssistChip(
                onClick = onOpenSettings,
                label = { Text("Moneda: $baseCurrency", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = {
                  Icon(Icons.Filled.CurrencyExchange, contentDescription = null, modifier = Modifier.size(16.dp))
                },
              )
              AssistChip(
                onClick = onOpenSettings,
                label = { Text("1 lb = $gramsPerPound g", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = {
                  Icon(Icons.Filled.Scale, contentDescription = null, modifier = Modifier.size(16.dp))
                },
              )
            }
          }
        }
      }

      // (1.3.23) Aviso de stock mínimo con los conteos que ya calcula
      // el workspace (lowStockCount / outOfStockCount): solo aparece
      // cuando hay productos bajo su mínimo o agotados.
      if (workspace.lowStockCount > 0 || workspace.outOfStockCount > 0) {
        HomeAlertCard(
          icon = Icons.Filled.Inventory2,
          title = "Aviso de stock mínimo",
          body = buildString {
            if (workspace.lowStockCount > 0) {
              append(
                if (workspace.lowStockCount == 1) {
                  "1 producto está bajo su stock mínimo"
                } else {
                  "${workspace.lowStockCount} productos están bajo su stock mínimo"
                },
              )
            }
            if (workspace.outOfStockCount > 0) {
              if (isNotEmpty()) append(" y ")
              append(
                if (workspace.outOfStockCount == 1) {
                  "1 está agotado"
                } else {
                  "${workspace.outOfStockCount} están agotados"
                },
              )
            }
            append(". Revisa el inventario para reponer.")
          },
          buttonText = "Ver inventario",
          onButtonClick = onOpenInventory,
          containerColor = MaterialTheme.colorScheme.errorContainer,
          contentColor = MaterialTheme.colorScheme.onErrorContainer,
          cardTestTag = "home_low_stock_card",
          buttonTestTag = "home_low_stock_button",
        )
      }

      // Live DB Summary KPIs (Real database values, zero simulated numbers)
      Text(
        text = "Resumen del Sistema",
        style = MaterialTheme.typography.titleLarge,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        KpiStatCard(
          title = "Valor inventario",
          value = MoneyMath.format(workspace.inventoryValueBase, baseCurrency),
          subtitle = "${workspace.activeProductCount} productos • ${workspace.categoriesCount} cat.",
          icon = Icons.Filled.Inventory2,
          modifier = Modifier.weight(1f),
        )
        KpiStatCard(
          title = "Alertas stock",
          value = "${workspace.lowStockCount + workspace.outOfStockCount}",
          subtitle = "${workspace.outOfStockCount} agotados • ${workspace.lowStockCount} bajos",
          icon = Icons.Filled.PointOfSale,
          modifier = Modifier.weight(1f),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        KpiStatCard(
          title = "Compras / Ventas",
          value = "${workspace.confirmedPurchaseCount} / ${workspace.confirmedSaleCount}",
          subtitle = "Por pagar: ${MoneyMath.format(workspace.supplierPayableBase, baseCurrency)}",
          icon = Icons.Filled.AccountBalanceWallet,
          modifier = Modifier.weight(1f),
        )
        KpiStatCard(
          title = "Tasas configuradas",
          value = workspace.exchangeRates.size.toString(),
          subtitle = workspace.exchangeRates.joinToString(" • ") { it.currencyCode }.ifEmpty { baseCurrency },
          icon = Icons.Filled.Category,
          modifier = Modifier.weight(1f),
        )
      }

      if (workspace.exchangeRates.isNotEmpty()) {
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text("Tasas de Cambio Activas", style = MaterialTheme.typography.titleMedium)
            workspace.exchangeRates.forEach { rate ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "${rate.currencyCode} — ${rate.currencyName}",
                  style = MaterialTheme.typography.bodyMedium,
                  modifier = Modifier.weight(1f),
                )
                MoneyText(
                  text = if (rate.isBaseCurrency) {
                    "Base (1.0000)"
                  } else {
                    "1 ${rate.currencyCode} = ${MoneyMath.format(rate.rateToBase, baseCurrency)}"
                  },
                  style = MonoMetricMedium,
                  color = MaterialTheme.colorScheme.primary,
                  textAlign = androidx.compose.ui.text.style.TextAlign.End,
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }
        }
      }

      Spacer(Modifier.height(8.dp))
    }
  }
}

@Composable
private fun KpiStatCard(
  title: String,
  value: String,
  subtitle: String,
  icon: ImageVector,
  modifier: Modifier = Modifier,
) {
  Card(
    modifier = modifier,
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = title,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f),
        )
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primaryContainer,
          modifier = Modifier.size(30.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = icon,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(16.dp),
            )
          }
        }
      }
      MoneyText(
        text = value,
        style = MonoMetricLarge,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

/**
 * Tarjeta de aviso de Inicio (stock mínimo / nueva versión) con el ancho
 * optimizado: icono y título en fila, y debajo texto y botón en la misma
 * fila para que no quede media tarjeta vacía a la derecha del botón.
 * Con pantalla estrecha o fuente grande se apila (texto a ancho completo
 * y botón debajo) para que nada se monte ni se corte. Mismo diseño:
 * colores, radio, tipografía y botón de siempre.
 */
@Composable
private fun HomeAlertCard(
  icon: ImageVector,
  title: String,
  body: String,
  buttonText: String,
  onButtonClick: () -> Unit,
  containerColor: Color,
  contentColor: Color,
  cardTestTag: String,
  buttonTestTag: String? = null,
) {
  Card(
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = containerColor),
    modifier = Modifier.fillMaxWidth().testTag(cardTestTag),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(imageVector = icon, contentDescription = null, tint = contentColor)
        Spacer(Modifier.width(8.dp))
        Text(
          title,
          style = MaterialTheme.typography.titleMedium,
          color = contentColor,
          modifier = Modifier.weight(1f),
        )
      }
      BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        // En fila solo si el texto conserva un ancho legible junto al
        // botón y la fuente del sistema no es grande; si no, apilado.
        val sideBySide = maxWidth >= 280.dp && LocalDensity.current.fontScale <= 1.15f
        if (sideBySide) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = body,
              style = MaterialTheme.typography.bodyMedium,
              color = contentColor,
              modifier = Modifier.weight(1f),
            )
            Button(
              onClick = onButtonClick,
              modifier = Modifier
                .heightIn(min = 48.dp)
                .then(if (buttonTestTag != null) Modifier.testTag(buttonTestTag) else Modifier),
            ) {
              Text(buttonText, maxLines = 1, softWrap = false)
            }
          }
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
              text = body,
              style = MaterialTheme.typography.bodyMedium,
              color = contentColor,
              modifier = Modifier.fillMaxWidth(),
            )
            Button(
              onClick = onButtonClick,
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(if (buttonTestTag != null) Modifier.testTag(buttonTestTag) else Modifier),
            ) {
              Text(buttonText, maxLines = 1, softWrap = false)
            }
          }
        }
      }
    }
  }
}
