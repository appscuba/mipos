package com.example.ui.license

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.license.LicenseErrorCodes
import com.example.data.license.LicenseProgress
import com.example.data.license.LicenseRepository
import com.example.data.license.isValidLicenseKeyFormat
import kotlinx.coroutines.launch

@Composable
fun LicenseActivationScreen(
  repository: LicenseRepository,
  deviceId: String,
  savedKey: String = "",
  licenseProgress: LicenseProgress? = null,
  onActivated: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val scope = rememberCoroutineScope()
  var key by remember(savedKey) { mutableStateOf(savedKey) }
  // (1.3.9) La clave se muestra enmascarada cuando la licencia ya está
  // activa (o se acaba de validar): que cualquiera vea la pantalla no
  // debe exponer la clave. Al escribir una clave nueva se muestra en
  // texto plano para poder verificarla; al validar con éxito se oculta
  // sola de nuevo.
  var keyVisible by remember { mutableStateOf(licenseProgress == null) }
  var message by remember { mutableStateOf<String?>(null) }
  var loading by remember { mutableStateOf(false) }
  var currentStatus by remember { mutableStateOf("") }
  var currentCode by remember { mutableStateOf<String?>(null) }
  var currentActivationAttempted by remember { mutableStateOf(false) }
  // La activación correcta se queda visible en esta pantalla: antes la app
  // volvía sola a Configuración y esa pantalla dice siempre lo mismo, así
  // que una validación correcta parecía que no había activado nada.
  var activated by remember { mutableStateOf(false) }
  // (1.3.10) Con licencia activa los detalles quedan ocultos y solo se
  // muestran si el usuario pulsa «Ver detalles de activación».
  var showDetails by remember { mutableStateOf(false) }
  // Diagnóstico visible: qué ID se envió y qué respondió exactamente el
  // servidor en la última comprobación, para no tener que adivinar si una
  // licencia falla (ID distinto, clave atada a otro equipo, sin internet…).
  var lastCheckDetail by remember { mutableStateOf<String?>(null) }

  Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Text("Activación de Stock+", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    // Tarjeta de vigencia (1.3.8): en lugar del párrafo, la pantalla muestra
    // el tiempo que queda de la licencia con barra de progreso. Sin licencia
    // activa queda una sola línea corta con qué hacer.
    if (licenseProgress != null) {
      Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Filled.CheckCircle,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
            )
            Spacer(Modifier.width(8.dp))
            Text("Licencia activa", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          }
          Text(
            licenseProgress.expiresText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          // Permanente: remainingText es null y «De por vida» sale una
          // sola vez (en expiresText); con vencimiento sale la fecha en
          // gris y los días restantes en verde.
          if (licenseProgress.remainingText != null) {
            Text(
              licenseProgress.remainingText,
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.tertiary,
            )
          }
          if (licenseProgress.fractionRemaining != null) {
            LinearProgressIndicator(
              progress = { licenseProgress.fractionRemaining },
              modifier = Modifier.fillMaxWidth(),
              color = MaterialTheme.colorScheme.tertiary,
            )
          }
          if (licenseProgress.usedDays != null && licenseProgress.remainingDays != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(
                "Usado: ${licenseProgress.usedDays} ${if (licenseProgress.usedDays == 1) "día" else "días"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                "Restan: ${licenseProgress.remainingDays} ${if (licenseProgress.remainingDays == 1) "día" else "días"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    } else {
      Text("Introduce la clave que te enviamos para activar Stock+ en este equipo.")
    }
    // (1.3.10) Con licencia activa la pantalla muestra SOLO la tarjeta
    // de vigencia: el ID, la clave, los mensajes y el diagnóstico quedan
    // ocultos y se muestran solo si el usuario los despliega, para poder
    // validar otra licencia desde ahí. Sin licencia activa, la pantalla
    // se muestra completa como siempre.
    val isLicenseActive = licenseProgress != null || activated
    val showDetailsSection = shouldShowActivationDetails(isLicenseActive, showDetails)
    if (isLicenseActive && !showDetails) {
      TextButton(onClick = { showDetails = true }, modifier = Modifier.fillMaxWidth()) {
        Text("Ver detalles de activación")
      }
    }
    if (showDetailsSection) {
      if (isLicenseActive) {
        TextButton(onClick = { showDetails = false }, modifier = Modifier.fillMaxWidth()) {
          Text("Ocultar detalles")
        }
      }
    Card(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("ID ÚNICO DE INSTALACIÓN", style = MaterialTheme.typography.labelMedium)
        Text(deviceId, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        OutlinedButton(onClick = { clipboard.setText(AnnotatedString(deviceId)) }) { Text("Copiar ID del dispositivo") }
      }
    }
    OutlinedTextField(
      value = key,
      onValueChange = { key = it.uppercase(); message = null; currentCode = null; currentActivationAttempted = false; lastCheckDetail = null; activated = false; keyVisible = true },
      modifier = Modifier.fillMaxWidth(),
      label = { Text("Clave de licencia") },
      placeholder = { Text("Ej. LH-AB12-CD34-EF56") },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
      singleLine = true,
      visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
      trailingIcon = {
        IconButton(onClick = { keyVisible = !keyVisible }) {
          Icon(
            imageVector = if (keyVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
            contentDescription = if (keyVisible) "Ocultar clave" else "Mostrar clave",
          )
        }
      },
    )
    if (currentStatus.isNotBlank()) {
      Text(
        when (currentStatus) {
          "active" -> "Licencia activa. Stock+ está autorizado."
          // «Inválida» no es un solo caso: una licencia pendiente sin
          // activar, una clave inexistente y una clave atada a otro
          // equipo muestran mensajes distintos.
          "invalid" -> when (currentCode) {
            LicenseErrorCodes.DEVICE_MISMATCH ->
              if (currentActivationAttempted) {
                "Licencia vinculada a otro dispositivo. Pide que la desvinculen desde el panel o genera una nueva con este ID."
              } else {
                "Licencia aún no activada en este equipo. Pulsa «Activar en este equipo»."
              }
            LicenseErrorCodes.LICENSE_NOT_FOUND -> "La licencia no existe. Verifica la clave escrita."
            else -> "La clave no es válida en este equipo. Revísala o contacta con PedritoTech."
          }
          "revoked" -> "Esta licencia fue revocada. Contacta con PedritoTech."
          "expired" -> "Tu licencia ha vencido. Solicita una renovación."
          "no_internet" -> "Sin internet en el teléfono."
          else -> "No se pudo verificar la licencia."
        },
        color = if (currentStatus == "active") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
      )
    }
    if (lastCheckDetail != null) {
      Text(
        lastCheckDetail!!,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (message != null) Text(
      message!!,
      color = if (activated) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
    if (activated) {
      Button(
        onClick = onActivated,
        modifier = Modifier.fillMaxWidth(),
      ) { Text("Volver") }
    }
    Button(
      onClick = {
        loading = true
        message = null
        currentCode = null
        currentActivationAttempted = false
        activated = false
        scope.launch {
          val result = repository.requestApproval(key)
          loading = false
          currentStatus = result.status
          currentCode = result.code
          currentActivationAttempted = result.activationAttempted
          lastCheckDetail = "ID enviado: $deviceId · Respuesta del servidor: ${result.status}" +
            (result.code?.let { " ($it)" } ?: "") +
            (result.message?.let { " — $it" } ?: "")
          when (result.status) {
            "active" -> { message = "Licencia validada correctamente."; activated = true; keyVisible = false }
            "invalid" -> message = result.message ?: "La clave no es válida en este equipo. Revísala."
            "revoked" -> message = result.message ?: "La licencia está revocada."
            "expired" -> message = result.message ?: "La licencia ha vencido. Solicita renovación."
            "no_internet" -> message = result.message ?: "Sin internet en el teléfono."
            else -> message = result.message ?: "No se pudo consultar el servidor."
          }
        }
      },
      enabled = !loading && isValidLicenseKeyFormat(key),
      modifier = Modifier.fillMaxWidth(),
    ) {
      if (loading) CircularProgressIndicator() else Text("Validar licencia")
    }
    // El botón solo aparece cuando /activate aún no se intentó: si la
    // activación ya se intentó y el servidor sigue diciendo
    // DEVICE_MISMATCH, la clave está atada a otro equipo y pulsar de
    // nuevo daría lo mismo; ahí el mensaje dice que hay que desvincularla
    // desde el panel o generar otra con este ID.
    if (currentCode == LicenseErrorCodes.DEVICE_MISMATCH && !currentActivationAttempted) {
      OutlinedButton(
        onClick = {
          loading = true
          message = null
          scope.launch {
            val result = repository.activateOnThisDevice(key)
            loading = false
            currentStatus = result.status
            currentCode = result.code
            currentActivationAttempted = result.activationAttempted
            lastCheckDetail = "ID enviado: $deviceId · Respuesta del servidor: ${result.status}" +
              (result.code?.let { " ($it)" } ?: "") +
              (result.message?.let { " — $it" } ?: "")
            when (result.status) {
              "active" -> { message = "Licencia activada en este equipo."; activated = true; keyVisible = false }
              "invalid" -> message = result.message ?: "La clave no es válida en este equipo."
              "revoked" -> message = result.message ?: "La licencia está revocada."
              "expired" -> message = result.message ?: "La licencia ha vencido. Solicita renovación."
              "no_internet" -> message = result.message ?: "Sin internet en el teléfono."
              else -> message = result.message ?: "No se pudo consultar el servidor."
            }
          }
        },
        enabled = !loading,
        modifier = Modifier.fillMaxWidth(),
      ) { Text("Activar en este equipo") }
    }
    OutlinedButton(
      onClick = {
        val text = Uri.encode("Hola, quiero activar mi plan de Stock+.\nID único del dispositivo: $deviceId\nClave de licencia: $key")
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/5353274074?text=$text")))
      },
      modifier = Modifier.fillMaxWidth(),
    ) { Text("Enviar datos por WhatsApp") }
    }
  }
}

/**
 * (1.3.10) Visibilidad de la sección de activación: con licencia activa
 * la pantalla muestra solo la tarjeta de vigencia y los detalles (ID,
 * clave, mensajes, diagnóstico) quedan ocultos hasta que el usuario los
 * despliega. Sin licencia activa la pantalla se muestra completa.
 */
fun shouldShowActivationDetails(isLicenseActive: Boolean, detailsExpanded: Boolean): Boolean =
  !isLicenseActive || detailsExpanded
