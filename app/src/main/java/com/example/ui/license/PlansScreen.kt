package com.example.ui.license

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.license.LicenseSnapshot
import com.example.data.plans.RemotePlan
import com.example.data.plans.fetchRemotePlans
import com.example.data.plans.formatPlanDuration
import com.example.data.plans.formatPlanPrice

// (1.3.9) Lo que se compra es solo la licencia de uso de la
// aplicación y su tiempo de uso: todos los planes incluyen TODAS las
// funciones de Stock+ y solo se diferencian por la duración (las
// duraciones que existen en LicenseHub son Mensual —30 días— y
// permanente). Por eso aquí ya no se listan funciones por plan.
private data class StockPlusPlan(
  val name: String,
  val duration: String,
  val description: String,
  val recommended: Boolean = false,
  /** Precio en CUP («10 CUP»); null cuando el plan no trae precio. */
  val priceText: String? = null,
)

private val stockPlusPlans = listOf(
  StockPlusPlan(
    name = "Mensual",
    duration = "30 días",
    description = "Licencia de uso de Stock+ por 30 días, con todas las funciones incluidas.",
  ),
  StockPlusPlan(
    name = "Permanente",
    duration = "De por vida",
    description = "Licencia de uso de Stock+ para siempre, sin renovar, con todas las funciones incluidas.",
    recommended = true,
  ),
)

@Composable
fun PlansScreen(
  snapshot: LicenseSnapshot,
  onActivate: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val planStatus = snapshot.plan()
  val statusText = if (com.example.data.license.PlanLimits.FREE_ACCESS_MODE) {
    "Acceso completo gratuito — no requiere licencia"
  } else when (planStatus) {
    com.example.data.license.PlanStatus.LICENSED -> "Licencia activa"
    com.example.data.license.PlanStatus.TRIAL -> "Prueba gratuita: ${snapshot.trialDaysRemaining()} días restantes"
    com.example.data.license.PlanStatus.FREE -> "Plan gratuito"
  }

  // (1.3.10) Planes y precios desde LicenseHub: si la lectura falla
  // o no devuelve planes, se usa el fallback estático (sin precios).
  var remotePlans by remember { mutableStateOf<List<RemotePlan>?>(null) }
  LaunchedEffect(Unit) {
    remotePlans = fetchRemotePlans()?.takeIf { it.isNotEmpty() }
  }
  val displayPlans = remotePlans?.map { remote ->
    StockPlusPlan(
      name = remote.name,
      duration = formatPlanDuration(remote.durationDays),
      description = remote.description ?: if (remote.durationDays == null) {
        "Licencia de uso de Stock+ para siempre, sin renovar, con todas las funciones incluidas."
      } else {
        "Licencia de uso de Stock+ por ${remote.durationDays} días, con todas las funciones incluidas."
      },
      priceText = formatPlanPrice(remote.priceCup),
      recommended = remote.durationDays == null,
    )
  } ?: stockPlusPlans

  Column(
    modifier = modifier.fillMaxSize(),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Column(
      modifier = Modifier
        .widthIn(max = 760.dp)
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(20.dp),
      ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Planes de Stock+", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
          Text("Todos los planes incluyen todas las funciones de Stock+: lo que cambia es el tiempo de uso.", style = MaterialTheme.typography.bodyMedium)
          Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)) {
            Text(statusText, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), style = MaterialTheme.typography.labelLarge)
          }
          Text("Todos los planes se vinculan al dispositivo autorizado. Consulta disponibilidad y activa tu licencia con PedritoTech.", style = MaterialTheme.typography.bodySmall)
        }
      }

      Text("ELIGE EL TIEMPO DE USO", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
      displayPlans.forEach { plan ->
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(18.dp),
          colors = CardDefaults.cardColors(
            containerColor = if (plan.recommended) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
          ),
          elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        ) {
          Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(plan.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
              if (plan.recommended) {
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary) {
                  Row(Modifier.padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(Icons.Filled.Star, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                    Text("Recomendado", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall)
                  }
                }
              }
            }
            Text(plan.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(plan.duration, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
              Text("de uso", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 5.dp))
            }
            if (plan.priceText != null) {
              Text("Precio: ${plan.priceText}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              androidx.compose.material3.Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              Text("Todas las funciones de Stock+ incluidas", style = MaterialTheme.typography.bodyMedium)
            }
            Button(
              onClick = {
                val priceSuffix = plan.priceText?.let { " — $it" } ?: ""
                val message = Uri.encode("Hola, deseo información y activar la licencia ${plan.name} (${plan.duration}$priceSuffix) de Stock+.")
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/5353274074?text=$message")))
              },
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(12.dp),
            ) { Text("Solicitar plan ${plan.name}") }
          }
        }
      }

      Card(shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("¿Ya tienes una licencia?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          Text("Valida tu licencia desde aquí. La activación se realiza con la clave de licencia y el ID de este dispositivo.", style = MaterialTheme.typography.bodyMedium)
          OutlinedButton(onClick = onActivate, modifier = Modifier.fillMaxWidth()) { Text("Activar o validar licencia") }
        }
      }
      Spacer(Modifier.height(8.dp))
      Text("Precios de referencia sujetos a confirmación con PedritoTech. La app no procesa pagos dentro de esta pantalla.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
  }
}
