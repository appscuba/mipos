package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Scale
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.common.ProductPhotoStorage
import java.io.File

/**
 * Miniatura de la foto de un producto (1.3.17).
 *
 * Si el producto tiene foto y el archivo existe, muestra la foto
 * recortada; si no, muestra el icono de la modalidad (balanza para
 * peso, caja para unidades). Se usa igual en Inventario, en el POS y
 * en el detalle del producto.
 */
@Composable
fun ProductPhotoThumb(
  imagePath: String?,
  isWeight: Boolean,
  size: Dp = 48.dp,
  modifier: Modifier = Modifier,
) {
  val hasPhoto = ProductPhotoStorage.exists(imagePath)
  if (hasPhoto) {
    AsyncImage(
      model = File(imagePath!!),
      contentDescription = "Foto del producto",
      contentScale = ContentScale.Crop,
      modifier = modifier
        .size(size)
        .clip(RoundedCornerShape(10.dp)),
    )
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
