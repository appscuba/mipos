package com.example.ui.inventory

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.core.common.ProductPhotoStorage
import com.example.core.money.MoneyMath
import com.example.core.pricing.ElToquePrice
import com.example.core.units.UnitConverter
import com.example.data.local.db.entity.CategoryEntity
import com.example.data.repository.PresentationDraft
import com.example.data.repository.ProductModality
import com.example.data.repository.ProductWithDetails
import com.example.data.repository.SaveProductRequest
import com.example.ui.components.BarcodeScannerSheet
import com.example.ui.components.SelectedGreenChipColors
import java.io.File
import java.math.BigDecimal
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductFormDialog(
  businessId: Long,
  categories: List<CategoryEntity>,
  gramsPerPound: BigDecimal,
  primaryCurrency: String,
  editingItem: ProductWithDetails? = null,
  /** Tasa USD actual de elTOQUE (referencia del último sync), o null si no hay. */
  eltoqueUsdRate: BigDecimal? = null,
  /** (1.3.17) Umbral de stock bajo por defecto para productos nuevos. */
  defaultLowStockGrams: BigDecimal = BigDecimal.ZERO,
  defaultLowStockUnits: BigDecimal = BigDecimal.ZERO,
  onSave: (SaveProductRequest) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val isEditing = editingItem != null
  val initialModality = editingItem?.let { ProductModality.fromCode(it.product.modality) } ?: ProductModality.WEIGHT

  fun defaultLowStockFor(modality: ProductModality): BigDecimal =
    if (modality == ProductModality.WEIGHT) defaultLowStockGrams else defaultLowStockUnits

  var name by remember { mutableStateOf(editingItem?.product?.name.orEmpty()) }
  var sku by remember { mutableStateOf(editingItem?.product?.sku.orEmpty()) }
  // (1.3.17) Código de barras (manual o escaneado con la cámara).
  var barcode by remember { mutableStateOf(editingItem?.product?.barcode.orEmpty()) }
  // (1.3.17) Foto: ruta temporal recién copiada o ruta ya guardada; null = sin foto.
  var photoPath by remember { mutableStateOf(editingItem?.product?.imagePath) }
  var removePhoto by remember { mutableStateOf(false) }
  var errorText by remember { mutableStateOf<String?>(null) }
  // (1.3.21, M6) La copia de la foto es asíncrona: mientras está en
  // curso, Guardar queda deshabilitado para no guardar el photoPath
  // anterior y perder la foto nueva.
  var isCopyingPhoto by remember { mutableStateOf(false) }

  fun copyPhoto(uri: android.net.Uri, sourceFileToDelete: File? = null) {
    isCopyingPhoto = true
    scope.launch {
      try {
        photoPath = ProductPhotoStorage.saveTempPhoto(context, uri)
        removePhoto = false
        errorText = null
      } catch (e: Exception) {
        errorText = e.message ?: "No se pudo leer la imagen."
      } finally {
        isCopyingPhoto = false
        // (1.3.21, B2) El archivo de la cámara ya se copió (o falló):
        // no dejar huérfanos en cacheDir/images.
        sourceFileToDelete?.let { runCatching { it.delete() } }
      }
    }
  }

  // (1.3.17) Cámara y escáner necesitan el permiso; si no está dado se
  // pide y, al concederlo, se lanza la acción que lo pidió.
  var pendingCameraAction by remember { mutableStateOf<String?>(null) }
  var pendingCameraUri by remember { mutableStateOf<android.net.Uri?>(null) }
  // (1.3.21, B2) Archivo temporal de la cámara, para borrarlo si se
  // cancela la foto o después de copiarla.
  var pendingCameraFile by remember { mutableStateOf<File?>(null) }
  val takePictureLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.TakePicture(),
  ) { success ->
    if (success) {
      val uri = pendingCameraUri
      val file = pendingCameraFile
      pendingCameraUri = null
      pendingCameraFile = null
      uri?.let { copyPhoto(it, file) }
    } else {
      // (1.3.21, B2) Foto cancelada o fallida: borrar el temporal.
      pendingCameraFile?.let { runCatching { it.delete() } }
      pendingCameraUri = null
      pendingCameraFile = null
    }
  }
  // (1.3.18) Escáner en hoja inferior (no a pantalla completa).
  var showScanner by remember { mutableStateOf(false) }
  fun launchCameraPhoto() {
    val imagesDir = File(context.cacheDir, "images").apply { mkdirs() }
    val file = File(imagesDir, "product_photo_${System.currentTimeMillis()}.jpg")
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    pendingCameraUri = uri
    pendingCameraFile = file
    takePictureLauncher.launch(uri)
  }
  val cameraPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { granted ->
    if (granted) {
      if (pendingCameraAction == "photo") launchCameraPhoto()
    } else {
      errorText = "Sin permiso de cámara no se puede tomar la foto."
    }
    pendingCameraAction = null
  }
  fun withCamera(action: String, run: () -> Unit) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
      PackageManager.PERMISSION_GRANTED
    ) {
      run()
    } else {
      pendingCameraAction = action
      cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }
  }
  val galleryLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.GetContent(),
  ) { uri -> uri?.let { copyPhoto(it) } }
  var selectedCategoryId by remember { mutableStateOf(editingItem?.product?.categoryId ?: categories.firstOrNull()?.id) }
  var modality by remember { mutableStateOf(initialModality) }
  var defaultSaleUnit by remember {
    mutableStateOf(
      editingItem?.product?.defaultSaleUnit
        ?: if (initialModality == ProductModality.WEIGHT) "POUND" else "UNIT",
    )
  }
  var salePriceText by remember {
    mutableStateOf(editingItem?.product?.salePrice?.let { MoneyMath.formatQuantity(it) }.orEmpty())
  }
  var avgCostText by remember {
    mutableStateOf(editingItem?.product?.avgCostPerSaleUnit?.let { MoneyMath.formatQuantity(it) }.orEmpty())
  }
  // (1.3.15) Venta mayorista: precio + mínima por producto, los define el dueño.
  var wholesalePriceText by remember {
    mutableStateOf(editingItem?.product?.wholesalePricePerSaleUnit?.let { MoneyMath.formatQuantity(it) }.orEmpty())
  }
  var wholesaleMinText by remember {
    mutableStateOf(editingItem?.product?.wholesaleMinSaleUnits?.let { MoneyMath.formatQuantity(it) }.orEmpty())
  }
  // (1.3.15) Precio de referencia en USD (editable). El precio en CUP NO
  // se actualiza solo: el dueño lo pone a mano, o toca «Usar elTOQUE».
  var usdReferenceText by remember {
    mutableStateOf(editingItem?.product?.usdReferencePrice?.let { MoneyMath.formatQuantity(it) }.orEmpty())
  }
  var initialStockText by remember { mutableStateOf("") }
  var initialUnitOption by remember {
    mutableStateOf(if (initialModality == ProductModality.WEIGHT) "lb" else "u")
  }
  var lowStockText by remember {
    mutableStateOf(
      editingItem?.product?.lowStockThresholdBase?.let {
        if (it > BigDecimal.ZERO) MoneyMath.formatQuantity(it) else ""
      } ?: run {
        // (1.3.17) Producto nuevo: umbral por defecto de Ajustes.
        val def = defaultLowStockFor(initialModality)
        if (def > BigDecimal.ZERO) MoneyMath.formatQuantity(def) else ""
      },
    )
  }
  var trackInventory by remember { mutableStateOf(editingItem?.product?.trackInventory ?: true) }

  LaunchedEffect(categories) {
    if (selectedCategoryId == null && categories.isNotEmpty()) {
      selectedCategoryId = categories.first().id
    }
  }

  val presentations = remember {
    mutableStateListOf<PresentationDraft>().apply {
      editingItem?.presentations?.forEach {
        add(
          PresentationDraft(
            id = it.id,
            name = it.name,
            baseUnitsPerPresentation = it.baseUnitsPerPresentation,
            salePrice = it.salePrice,
            isBuyPresentation = it.isBuyPresentation,
            isSellPresentation = it.isSellPresentation,
          ),
        )
      }
    }
  }

  var presName by remember { mutableStateOf("") }
  var presQtyText by remember { mutableStateOf("") }
  var presPriceText by remember { mutableStateOf("") }
  // (1.3.15) Unidad en la que se teclea la equivalencia del saco/paquete.
  var presUnitOption by remember { mutableStateOf(if (initialModality == ProductModality.WEIGHT) "kg" else "u") }

  val saleUnitLabel = when {
    modality != ProductModality.WEIGHT -> "unidad"
    defaultSaleUnit == "POUND" -> "libra"
    defaultSaleUnit == "KG" -> "kg"
    else -> "gramo"
  }

  val initialFactor = when (initialUnitOption) {
    "lb" -> gramsPerPound
    "kg" -> UnitConverter.GRAMS_PER_KILOGRAM
    "g", "u" -> BigDecimal.ONE
    else -> presentations.firstOrNull { it.name == initialUnitOption }?.baseUnitsPerPresentation ?: BigDecimal.ONE
  }

  val parsedInitialQty = MoneyMath.parseDecimalOrNull(initialStockText)
  val convertedInitialBase = if (parsedInitialQty != null && parsedInitialQty > BigDecimal.ZERO) {
    UnitConverter.toBaseUnits(parsedInitialQty, initialFactor)
  } else null

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .fillMaxHeight(0.92f)
        .heightIn(max = 640.dp)
        .padding(16.dp)
        .widthIn(max = 600.dp)
        .imePadding(),
      shape = MaterialTheme.shapes.large,
      // (1.3.10) Fondo azul oscuro como «Registrar Gasto Operativo»:
      // ese diálogo es un AlertDialog (surfaceContainerHigh) y el
      // surface con elevación tonal 6.dp aplicaba el tinte ámbar de
      // primary y dejaba el fondo gris cálido/marronoso. Sin elevación
      // tonal el fondo queda navy puro (SlateSurface).
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      tonalElevation = 0.dp,
    ) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(16.dp),
      ) {
        // Header
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = if (isEditing) "Editar Producto" else "Nuevo Producto",
            style = MaterialTheme.typography.titleLarge,
          )
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Icon(Icons.Filled.Close, contentDescription = "Cerrar formulario de producto")
          }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        // Scrollable Body
        Column(
          modifier = Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          OutlinedTextField(
            value = name,
            onValueChange = {
              name = it
              errorText = null
            },
            label = { Text("Nombre del producto *") },
            placeholder = { Text("Ej. Arroz criollo, Jugo caja") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("product_name_input"),
          )

          OutlinedTextField(
            value = sku,
            onValueChange = { sku = it },
            label = { Text("SKU", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )

          // (1.3.17) Código de barras: manual o escaneado con la cámara.
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = barcode,
              onValueChange = { barcode = it },
              label = { Text("Código de barras", maxLines = 1, overflow = TextOverflow.Ellipsis) },
              placeholder = { Text("Ej. 8500123456789") },
              singleLine = true,
              modifier = Modifier.weight(1f).testTag("product_barcode_input"),
            )
            IconButton(
              onClick = { showScanner = true },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("product_barcode_scan_button"),
            ) {
              Icon(Icons.Filled.QrCodeScanner, contentDescription = "Escanear código de barras")
            }
          }

          // (1.3.17) Foto del producto: cámara o galería. Se guarda
          // reducida en el teléfono y se ve en inventario y en la venta.
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Foto del producto (opcional)", style = MaterialTheme.typography.labelLarge)
            Row(
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (photoPath != null) {
                AsyncImage(
                  model = File(photoPath!!),
                  contentDescription = "Foto del producto",
                  contentScale = ContentScale.Crop,
                  modifier = Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .testTag("product_photo_preview"),
                )
              } else {
                Surface(
                  color = MaterialTheme.colorScheme.surfaceVariant,
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier.size(96.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(
                      Icons.Filled.PhotoCamera,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(32.dp),
                    )
                  }
                }
              }
              Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                // Mantener ambos botones en una fila con el mismo ancho evita
                // que "Galería" se comprima y parta el texto letra por letra
                // en teléfonos estrechos.
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  OutlinedButton(
                    onClick = { withCamera("photo") { launchCameraPhoto() } },
                    enabled = !isCopyingPhoto,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("product_photo_camera_button"),
                  ) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Cámara", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                  }
                  OutlinedButton(
                    onClick = { galleryLauncher.launch("image/*") },
                    enabled = !isCopyingPhoto,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("product_photo_gallery_button"),
                  ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Galería", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                  }
                }
                // (1.3.21, M6) Indicador visible mientras la foto se copia.
                if (isCopyingPhoto) {
                  Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag("product_photo_copying_indicator"),
                  ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp))
                    Text(
                      "Copiando foto…",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
                if (photoPath != null) {
                  TextButton(
                    onClick = {
                      photoPath = null
                      removePhoto = true
                    },
                    enabled = !isCopyingPhoto,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("product_photo_remove_button"),
                  ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Quitar foto")
                  }
                }
              }
            }
          }

          if (categories.isNotEmpty()) {
            Text("Categoría", style = MaterialTheme.typography.labelLarge)
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              categories.forEach { cat ->
                FilterChip(
                  colors = SelectedGreenChipColors(),
                  selected = selectedCategoryId == cat.id,
                  onClick = { selectedCategoryId = cat.id },
                  label = { Text(cat.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
              }
            }
          }

          Text("Modalidad de inventario", style = MaterialTheme.typography.labelLarge)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            ProductModality.entries.forEach { entry ->
              FilterChip(
                colors = SelectedGreenChipColors(),
                selected = modality == entry,
                onClick = {
                  if (!isEditing && modality != entry) {
                    // A quantity/presentation entered as grams cannot be reused as units (or vice versa).
                    initialStockText = ""
                    presentations.clear()
                    presName = ""
                    presQtyText = ""
                    presPriceText = ""
                    presUnitOption = if (entry == ProductModality.WEIGHT) "kg" else "u"
                    // (1.3.17) Al cambiar de modalidad, el umbral vuelve al
                    // valor por defecto de esa modalidad.
                    val def = defaultLowStockFor(entry)
                    lowStockText = if (def > BigDecimal.ZERO) MoneyMath.formatQuantity(def) else ""
                    modality = entry
                    if (entry == ProductModality.WEIGHT) {
                      defaultSaleUnit = "POUND"
                      initialUnitOption = "lb"
                    } else {
                      defaultSaleUnit = "UNIT"
                      initialUnitOption = "u"
                    }
                    errorText = null
                  }
                },
                enabled = !isEditing,
                label = { Text(entry.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag("product_modality_${entry.code}"),
              )
            }
          }

          if (modality == ProductModality.WEIGHT) {
            Text("Precio expresado por", style = MaterialTheme.typography.labelLarge)
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              listOf(
                "POUND" to "Libra (${MoneyMath.formatQuantity(gramsPerPound)} g)",
                "KG" to "Kilogramo",
                "GRAM" to "Gramo",
              ).forEach { (code, label) ->
                FilterChip(
                  colors = SelectedGreenChipColors(),
                  selected = defaultSaleUnit == code,
                  onClick = { defaultSaleUnit = code },
                  label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
              }
            }
          }

          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = "Precios en $primaryCurrency (por $saleUnitLabel)",
              style = MaterialTheme.typography.labelLarge,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              OutlinedTextField(
                value = salePriceText,
                onValueChange = {
                  salePriceText = it
                  errorText = null
                },
                label = { Text("Precio venta *", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("product_sale_price_input"),
              )
              OutlinedTextField(
                value = avgCostText,
                onValueChange = {
                  avgCostText = it
                  errorText = null
                },
                label = { Text("Costo prom.", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("product_cost_input"),
              )
            }
          }

          // (1.3.15) Venta mayorista: un solo precio por producto + mínima.
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = "Venta mayorista (opcional)",
              style = MaterialTheme.typography.labelLarge,
            )
            Text(
              text = "Si la cantidad alcanza la mínima, la $saleUnitLabel se cobra al precio mayorista. Lo define el dueño; cualquiera que compre la cantidad paga mayorista.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              OutlinedTextField(
                value = wholesalePriceText,
                onValueChange = {
                  wholesalePriceText = it
                  errorText = null
                },
                label = { Text("Precio mayorista", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("product_wholesale_price_input"),
              )
              OutlinedTextField(
                value = wholesaleMinText,
                onValueChange = {
                  wholesaleMinText = it
                  errorText = null
                },
                label = { Text("Mínima ($saleUnitLabel)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("product_wholesale_min_input"),
              )
            }
          }

          // (1.3.15) Precio en dólares con elTOQUE: referencia manual.
          // El precio en CUP no cambia solo: el dueño lo pone a mano, o
          // toca «Usar elTOQUE» para calcular USD × tasa actual y revisarlo.
          if (primaryCurrency == "CUP") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = "Precio en dólares con elTOQUE (opcional)",
                style = MaterialTheme.typography.labelLarge,
              )
              OutlinedTextField(
                value = usdReferenceText,
                onValueChange = {
                  usdReferenceText = it
                  errorText = null
                },
                label = { Text("Precio de referencia en USD (por $saleUnitLabel)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("product_usd_price_input"),
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                OutlinedButton(
                  onClick = {
                    val usd = MoneyMath.parseMoneyOrNull(usdReferenceText)
                    val cup = ElToquePrice.computeCupPrice(usd, eltoqueUsdRate)
                    if (cup != null) {
                      salePriceText = MoneyMath.formatQuantity(cup)
                      errorText = null
                    }
                  },
                  enabled = eltoqueUsdRate != null &&
                    (MoneyMath.parseMoneyOrNull(usdReferenceText) ?: BigDecimal.ZERO) > BigDecimal.ZERO,
                  modifier = Modifier.testTag("product_use_eltoque_button"),
                ) {
                  Text("Usar elTOQUE")
                }
                if (eltoqueUsdRate != null) {
                  Text(
                    text = "Tasa actual: ${MoneyMath.format(eltoqueUsdRate, "CUP")} por USD",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              Text(
                text = if (eltoqueUsdRate != null) {
                  "El precio en CUP no cambia solo: lo defines tú a mano. Con «Usar elTOQUE» se calcula como precio en USD × tasa actual de elTOQUE y se pone en el campo de precio para que lo revises y lo ajustes si quieres."
                } else {
                  "Sin tasa USD de elTOQUE: actualiza las tasas en Monedas para poder usar «Usar elTOQUE»."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }

          // Presentations builder
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = MaterialTheme.shapes.small,
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "Presentaciones / Paquetes (opcional)",
                style = MaterialTheme.typography.labelLarge,
              )
              Text(
                text = if (modality == ProductModality.WEIGHT) {
                  // (1.3.15) 25 000 g son 55.12 lb, no 50 lb: 50 lb son 22 679.6185 g.
                  "Ej: Saco = 25000 g (55.12 lb). Permite comprar o vender por saco y fraccionar."
                } else {
                  "Ej: Caja = 12 unidades. Permite comprar 10 cajas (120 u) y vender por unidad."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              OutlinedTextField(
                value = presName,
                onValueChange = { presName = it },
                label = { Text("Nombre de presentación") },
                placeholder = { Text(if (modality == ProductModality.WEIGHT) "Ej. Saco, Paquete" else "Ej. Caja, Display") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("pres_name_input"),
              )
              // (1.3.15) La equivalencia se teclea en la unidad que elija el
              // dueño (g / kg / lb) y se guarda siempre en gramos exactos.
              if (modality == ProductModality.WEIGHT) {
                Text("Equivalencia en", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  listOf("g", "kg", "lb").forEach { unit ->
                    FilterChip(
                      colors = SelectedGreenChipColors(),
                      selected = presUnitOption == unit,
                      onClick = { presUnitOption = unit },
                      label = { Text(unit, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                      modifier = Modifier.testTag("pres_unit_$unit"),
                    )
                  }
                }
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                OutlinedTextField(
                  value = presQtyText,
                  onValueChange = { presQtyText = it },
                  label = {
                    Text(
                      text = if (modality == ProductModality.WEIGHT) {
                        when (presUnitOption) {
                          "kg" -> "Kilogramos"
                          "lb" -> "Libras"
                          else -> "Gramos"
                        }
                      } else {
                        "Unidades"
                      },
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  },
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                  singleLine = true,
                  modifier = Modifier.weight(1f).testTag("pres_qty_input"),
                )
                OutlinedTextField(
                  value = presPriceText,
                  onValueChange = { presPriceText = it },
                  label = {
                    Text(
                      text = "Precio ($primaryCurrency)",
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  },
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
              }
              OutlinedButton(
                onClick = {
                  val qty = MoneyMath.parseDecimalOrNull(presQtyText)
                  if (presName.isNotBlank() && qty != null && qty > BigDecimal.ZERO) {
                    // Se guarda en gramos exactos: 25 kg = 25 000 g (55.12 lb).
                    // Nunca se redondea el saco a 55 lb: dejaría 52.42 g de
                    // stock fantasma por saco.
                    val baseQty = if (modality == ProductModality.WEIGHT) {
                      when (presUnitOption) {
                        "kg" -> UnitConverter.kilogramsToGrams(qty)
                        "lb" -> UnitConverter.poundsToGrams(qty)
                        else -> qty.setScale(MoneyMath.QUANTITY_SCALE, java.math.RoundingMode.HALF_UP)
                      }
                    } else {
                      qty
                    }
                    val draft = PresentationDraft(
                      name = presName.trim(),
                      baseUnitsPerPresentation = baseQty,
                      salePrice = MoneyMath.parseMoneyOrNull(presPriceText),
                    )
                    presentations.add(draft)
                    if (!isEditing) {
                      initialUnitOption = draft.name
                    }
                    presName = ""
                    presQtyText = ""
                    presPriceText = ""
                  } else {
                    errorText = "Completa nombre y equivalencia (> 0) de la presentación."
                  }
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pres_add_button"),
              ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Añadir Presentación")
              }

              presentations.forEachIndexed { idx, draft ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  val equivText = if (modality == ProductModality.WEIGHT) {
                    // 1 Saco = 25 000 g (55.12 lb): se muestra la equivalencia
                    // en libras con 2 decimales, junto a los gramos exactos.
                    val lb = UnitConverter.gramsToPounds(draft.baseUnitsPerPresentation, gramsPerPound)
                      .setScale(2, java.math.RoundingMode.HALF_UP)
                    "${MoneyMath.formatQuantity(draft.baseUnitsPerPresentation)} g (${MoneyMath.formatQuantity(lb)} lb)"
                  } else {
                    "${MoneyMath.formatQuantity(draft.baseUnitsPerPresentation)} u"
                  }
                  val priceStr = draft.salePrice?.let { " • ${MoneyMath.format(it, primaryCurrency)}" }.orEmpty()
                  Text(
                    text = "${draft.name} = $equivText$priceStr",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                  )
                  IconButton(onClick = { presentations.removeAt(idx) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Quitar presentación", modifier = Modifier.size(16.dp))
                  }
                }
              }
            }
          }

          if (!isEditing) {
            Text("Existencia inicial", style = MaterialTheme.typography.labelLarge)
            val initialOptions = buildList {
              if (modality == ProductModality.WEIGHT) {
                add("lb")
                add("g")
                add("kg")
              } else {
                add("u")
              }
              presentations.forEach { add(it.name) }
            }
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              initialOptions.forEach { opt ->
                FilterChip(
                  colors = SelectedGreenChipColors(),
                  selected = initialUnitOption == opt,
                  onClick = { initialUnitOption = opt },
                  label = { Text(opt, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                  modifier = Modifier.testTag("initial_unit_$opt"),
                )
              }
            }
            OutlinedTextField(
              value = initialStockText,
              onValueChange = { initialStockText = it },
              label = { Text("Cantidad inicial en $initialUnitOption (opcional)") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("product_initial_stock_input"),
            )
            if (convertedInitialBase != null) {
              val baseUnitStr = if (modality == ProductModality.WEIGHT) "g" else "u"
              Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.small,
              ) {
                Text(
                  text = "Se registrarán ${MoneyMath.formatQuantity(convertedInitialBase)} $baseUnitStr en inventario",
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.padding(8.dp),
                )
              }
            }
          }

          OutlinedTextField(
            value = lowStockText,
            onValueChange = { lowStockText = it },
            label = {
              Text(
                if (modality == ProductModality.WEIGHT) "Alerta stock bajo (en gramos)" else "Alerta stock bajo (en unidades)",
              )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Controlar existencias", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = trackInventory, onCheckedChange = { trackInventory = it })
          }

          if (errorText != null) {
            Text(
              text = errorText.orEmpty(),
              color = MaterialTheme.colorScheme.error,
              style = MaterialTheme.typography.bodySmall,
            )
          }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        // Fixed Footer Actions (always visible & accessible even with keyboard open)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TextButton(
            onClick = onDismiss,
            modifier = Modifier.heightIn(min = 48.dp),
          ) {
            Text("Cancelar")
          }
          Spacer(Modifier.width(8.dp))
          Button(
            onClick = {
              // (1.3.21, M6) Doble seguro: el botón ya está deshabilitado
              // mientras se copia la foto, pero si se llega aquí, no
              // guardar con el photoPath anterior.
              if (isCopyingPhoto) return@Button
              if (name.isBlank()) {
                errorText = "El nombre del producto es obligatorio."
                return@Button
              }
              val price = MoneyMath.parseMoneyOrNull(salePriceText)
              // (DINERO) El costo va a 4 decimales: parsearlo como dinero lo redondeaba a 2 al editar.
              val cost = if (avgCostText.isBlank()) MoneyMath.ZERO else MoneyMath.parseDecimalOrNull(avgCostText)
              val initQty = if (initialStockText.isBlank()) BigDecimal.ZERO else MoneyMath.parseDecimalOrNull(initialStockText)
              val lowThreshold = if (lowStockText.isBlank()) BigDecimal.ZERO else MoneyMath.parseDecimalOrNull(lowStockText)
              val wholesalePrice = if (wholesalePriceText.isBlank()) null else MoneyMath.parseMoneyOrNull(wholesalePriceText)
              val wholesaleMin = if (wholesaleMinText.isBlank()) null else MoneyMath.parseDecimalOrNull(wholesaleMinText)
              val usdRef = if (usdReferenceText.isBlank()) null else MoneyMath.parseMoneyOrNull(usdReferenceText)

              when {
                price == null || price <= BigDecimal.ZERO -> {
                  errorText = "Introduce un precio de venta válido mayor que cero."
                  return@Button
                }
                cost == null || cost < BigDecimal.ZERO -> {
                  errorText = "Introduce un costo válido o deja el campo vacío."
                  return@Button
                }
                initQty == null || initQty < BigDecimal.ZERO -> {
                  errorText = "La existencia inicial debe ser una cantidad válida y no negativa."
                  return@Button
                }
                lowThreshold == null || lowThreshold < BigDecimal.ZERO -> {
                  errorText = "El umbral de stock debe ser válido y no negativo."
                  return@Button
                }
                wholesalePrice != null && wholesalePrice < BigDecimal.ZERO -> {
                  errorText = "El precio mayorista no puede ser negativo."
                  return@Button
                }
                wholesaleMin != null && wholesaleMin < BigDecimal.ZERO -> {
                  errorText = "La cantidad mínima mayorista no puede ser negativa."
                  return@Button
                }
                (wholesalePrice != null && wholesalePrice > BigDecimal.ZERO) !=
                  (wholesaleMin != null && wholesaleMin > BigDecimal.ZERO) -> {
                  errorText = "Para el mayorista define el precio y la cantidad mínima juntos."
                  return@Button
                }
                usdRef != null && usdRef < BigDecimal.ZERO -> {
                  errorText = "El precio de referencia en USD no puede ser negativo."
                  return@Button
                }
              }
              onSave(
                SaveProductRequest(
                  productId = editingItem?.product?.id,
                  businessId = businessId,
                  categoryId = selectedCategoryId,
                  name = name.trim(),
                  sku = sku.trim(),
                  modality = modality,
                  defaultSaleUnit = defaultSaleUnit,
                  salePrice = price,
                  avgCostPerSaleUnit = cost ?: MoneyMath.ZERO,
                  initialStockEnteredQty = initQty ?: BigDecimal.ZERO,
                  initialStockUnitLabel = initialUnitOption,
                  initialStockFactorToBase = initialFactor,
                  lowStockThresholdBase = lowThreshold ?: BigDecimal.ZERO,
                  trackInventory = trackInventory,
                  presentations = presentations.toList(),
                  wholesalePricePerSaleUnit = wholesalePrice,
                  wholesaleMinSaleUnits = wholesaleMin,
                  usdReferencePrice = usdRef,
                  imagePath = photoPath,
                  removeImage = removePhoto,
                  barcode = barcode.trim(),
                ),
              )
            },
            shape = RoundedCornerShape(10.dp),
            enabled = !isCopyingPhoto,
            modifier = Modifier.heightIn(min = 48.dp).testTag("product_save_button"),
          ) {
            Text("Guardar")
          }
        }
      }
    }
  }

  // (1.3.18) Escáner en hoja inferior: el código escaneado o escrito
  // a mano rellena el campo de código de barras.
  if (showScanner) {
    BarcodeScannerSheet(
      onCode = { code ->
        barcode = code
        showScanner = false
      },
      onDismiss = { showScanner = false },
    )
  }
}
