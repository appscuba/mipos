package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.zxing.BarcodeFormat
import com.google.zxing.ResultPoint
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory

/**
 * Escáner de código de barras en hoja inferior (1.3.18): NO sale a
 * pantalla completa. La vista de cámara es compacta (280 dp) con su
 * marco de escaneo centrado, la pantalla del POS queda visible detrás
 * al cerrar, y abre/cierra rápido. Incluye linterna y entrada manual
 * del código. Usa ZXing embebido, 100% offline, igual que antes.
 *
 * El llamador debe cerrar la hoja al recibir el código ([onCode]):
 * tras un escaneo válido la cámara se pausa y no se vuelve a escanear
 * hasta reabrir la hoja.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarcodeScannerSheet(
  onCode: (String) -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  var hasPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED,
    )
  }
  var torchOn by remember { mutableStateOf(false) }
  var manualCode by remember { mutableStateOf("") }
  var handled by remember { mutableStateOf(false) }
  var scannerView by remember { mutableStateOf<DecoratedBarcodeView?>(null) }

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted -> hasPermission = granted }

  fun handleCode(code: String) {
    val clean = code.trim()
    if (clean.isEmpty() || handled) return
    handled = true
    scannerView?.pause()
    onCode(clean)
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    modifier = modifier.testTag("barcode_scanner_sheet"),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          Icons.Filled.QrCodeScanner,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(8.dp))
        Text(
          "Escanear código de barras",
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.weight(1f),
        )
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("barcode_scanner_close"),
        ) {
          Icon(Icons.Filled.Close, contentDescription = "Cerrar escáner")
        }
      }

      if (hasPermission) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(280.dp)
            .clip(RoundedCornerShape(16.dp))
            .testTag("barcode_scanner_preview"),
        ) {
          AndroidView(
            factory = { ctx ->
              DecoratedBarcodeView(ctx).apply {
                barcodeView.decoderFactory = DefaultDecoderFactory(SCAN_FORMATS)
                decodeContinuous(object : BarcodeCallback {
                  override fun barcodeResult(result: BarcodeResult) {
                    result.text?.let { handleCode(it) }
                  }

                  override fun possibleResultPoints(resultPoints: List<ResultPoint>) {}
                })
                setStatusText("")
                resume()
              }.also { scannerView = it }
            },
            onRelease = { view ->
              view.pause()
              if (scannerView === view) scannerView = null
            },
            modifier = Modifier.fillMaxSize(),
          )
          IconButton(
            onClick = {
              val view = scannerView ?: return@IconButton
              torchOn = !torchOn
              if (torchOn) view.setTorchOn() else view.setTorchOff()
            },
            modifier = Modifier
              .align(Alignment.TopEnd)
              .padding(8.dp)
              .testTag("barcode_scanner_torch"),
          ) {
            Icon(
              if (torchOn) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
              contentDescription = if (torchOn) "Apagar linterna" else "Encender linterna",
            )
          }
        }
        // La cámara se pausa/reanuda con el ciclo de vida mientras la
        // hoja está abierta (p. ej. al volver de otra pantalla).
        DisposableEffect(lifecycleOwner) {
          val observer = LifecycleEventObserver { _, event ->
            when (event) {
              Lifecycle.Event.ON_RESUME -> if (!handled) scannerView?.resume()
              Lifecycle.Event.ON_PAUSE -> scannerView?.pause()
              else -> {}
            }
          }
          lifecycleOwner.lifecycle.addObserver(observer)
          onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        Text(
          "Apunta la cámara al código de barras.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        Text(
          "Sin permiso de cámara no se puede escanear. Puedes escribir el código a mano o dar el permiso.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
          onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("barcode_scanner_permission_button"),
        ) {
          Text("Dar permiso de cámara")
        }
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedTextField(
          value = manualCode,
          onValueChange = { manualCode = it },
          label = { Text("Código") },
          placeholder = { Text("Escribe el código a mano") },
          singleLine = true,
          modifier = Modifier
            .weight(1f)
            .testTag("barcode_scanner_manual_input"),
        )
        Button(
          onClick = { handleCode(manualCode) },
          enabled = manualCode.isNotBlank(),
          modifier = Modifier
            .heightIn(min = 52.dp)
            .testTag("barcode_scanner_manual_button"),
        ) {
          Text("Buscar")
        }
      }
    }
  }
}

/** Formatos que lee el escáner (los mismos de la 1.3.17). */
val SCAN_FORMATS: List<BarcodeFormat> = listOf(
  BarcodeFormat.EAN_13,
  BarcodeFormat.EAN_8,
  BarcodeFormat.UPC_A,
  BarcodeFormat.UPC_E,
  BarcodeFormat.CODE_128,
  BarcodeFormat.CODE_39,
  BarcodeFormat.ITF,
)
