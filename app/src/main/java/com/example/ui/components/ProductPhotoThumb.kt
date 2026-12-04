package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Scale
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.io.File

/**
 * Miniatura de la foto de un producto (1.3.17).
 *
 * Si el producto tiene foto, muestra la foto recortada; si no, muestra
 * el icono de la modalidad (balanza para peso, caja para unidades). Se
 * usa igual en Inventario, en el POS y en el detalle del producto.
 *
 * (1.3.21, B3) Sin `File.exists()` durante la composición: antes se
 * hacía I/O de disco en cada recomposición de cada fila. Ahora la
 * carga la resuelve Coil y, si falla (archivo ausente o foto corrupta),
 * `onError` cambia al icono de la modalidad en vez de dejar un hueco
 * vacío. Mientras carga, el fondo del contenedor actúa como
 * placeholder visible. El resultado se recuerda por `imagePath` para
 * no reintentar en cada recomposición.
 */
@Composable
fun ProductPhotoThumb(
  imagePath: String?,
  isWeight: Boolean,
  size: Dp = 48.dp,
  modifier: Modifier = Modifier,
) {
  var loadFailed by remember(imagePath) { mutableStateOf(false) }
  val hasPath = !imagePath.isNullOrBlank()
  if (hasPath && !loadFailed) {
    Box(
      modifier = modifier
        .size(size)
        .clip(RoundedCornerShape(10.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant),
      contentAlignment = Alignment.Center,
    ) {
      AsyncImage(
        model = File(imagePath!!),
        contentDescription = "Foto del producto",
        contentScale = ContentScale.Crop,
        onError = { loadFailed = true },
        modifier = Modifier.fillMaxSize(),
      )
    }
  } else {
    Box(
      modifier = modifier
        .size(size)
        .clip(RoundedCornerShape(10.dp))
        .background(MaterialTheme.colorScheme.primaryContainer),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = if (isWeight) Icons.Filled.Scale else Icons.Filled.Inventory2,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(size * 0.5f),
      )
    }
  }
}
