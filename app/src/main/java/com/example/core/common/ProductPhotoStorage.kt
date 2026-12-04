package com.example.core.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Fotos de producto (1.3.17).
 *
 * La foto se guarda en almacenamiento interno de la app (`filesDir/
 * product_photos/product_<id>.jpg`), nunca como `content://` temporal:
 * esa URI pierde el permiso al reiniciar y la foto se vería vacía.
 * La imagen se reduce a un máximo de 1024 px por lado y se comprime a
 * JPEG 85 para no inflar el tamaño de la app ni de los respaldos.
 *
 * Flujo: el formulario copia la imagen elegida (galería o cámara) a un
 * archivo temporal con [saveTempPhoto]; al guardar el producto, el
 * repositorio la mueve a su nombre final con [finalizePhoto]. Si el
 * usuario cancela, el temporal se limpia en la próxima copia.
 */
object ProductPhotoStorage {
  const val MAX_DIMENSION_PX = 1024
  const val JPEG_QUALITY = 85
  const val DIRECTORY_NAME = "product_photos"
  private const val TEMP_PREFIX = "tmp_"
  private const val TEMP_MAX_AGE_MS = 24L * 60L * 60L * 1000L

  fun photosDir(context: Context): File =
    File(context.filesDir, DIRECTORY_NAME)

  fun photoFileForProduct(context: Context, productId: Long): File =
    File(photosDir(context), "product_$productId.jpg")

  fun photoPathForProduct(context: Context, productId: Long): String =
    photoFileForProduct(context, productId).absolutePath

  /** Variante sin Context para el repositorio (recibe el directorio). */
  fun photoFileForProduct(photosDir: File, productId: Long): File =
    File(photosDir, "product_$productId.jpg")

  /**
   * Variante sin Context de [finalizePhoto].
   *
   * (1.3.21, M8) Copia atómica: la foto nueva se escribe primero en un
   * archivo temporal de staging dentro del mismo directorio y solo
   * después se renombra a `product_<id>.jpg`. La foto anterior NO se
   * borra nunca antes de que la nueva esté completa: si la copia o el
   * renombrado fallan, la foto anterior sigue intacta y el temporal de
   * staging se limpia. Si el origen ya es la ruta final, no hace nada.
   */
  fun finalizePhoto(photosDir: File, tempPath: String, productId: Long): String {
    photosDir.mkdirs()
    val finalFile = photoFileForProduct(photosDir, productId)
    val source = File(tempPath)
    // (1.3.21, M8) La fuente debe ser un archivo regular: File.copyTo
    // sobre un directorio "funciona" (crea un directorio vacío en el
    // destino) y borraría la foto anterior. Se falla antes de tocar
    // nada, así la foto anterior sobrevive y no queda staging.
    require(source.isFile) { "La foto a guardar no es un archivo válido." }
    if (source.absolutePath == finalFile.absolutePath) return finalFile.absolutePath
    // Staging con prefijo tmp_ para que pruneStaleTempFiles lo limpie
    // si algo deja un huérfano (p. ej. la app se cierra a mitad de copia).
    val staging = File(photosDir, TEMP_PREFIX + "finalize_${productId}_" + System.currentTimeMillis() + ".jpg")
    try {
      source.copyTo(staging, overwrite = true)
      check(staging.length() > 0L) { "La foto copiada está vacía." }
      if (!staging.renameTo(finalFile)) {
        // renameTo puede fallar entre sistemas de archivos: en ese caso
        // se copia encima, pero solo ahora que la nueva ya está completa
        // en staging, así que la anterior no se pierde a medias.
        staging.copyTo(finalFile, overwrite = true)
        staging.delete()
      }
      source.delete()
    } catch (e: Exception) {
      runCatching { staging.delete() }
      throw e
    }
    return finalFile.absolutePath
  }

  /** true si [path] es un temporal creado por [saveTempPhoto]. */
  fun isTempPhoto(path: String?): Boolean =
    !path.isNullOrBlank() && File(path).name.startsWith(TEMP_PREFIX)

  /**
   * Copia la imagen de [source] a un archivo temporal reducido y
   * comprimido. Devuelve la ruta absoluta del temporal.
   */
  suspend fun saveTempPhoto(context: Context, source: Uri): String =
    withContext(Dispatchers.IO) {
      val directory = photosDir(context).apply { mkdirs() }
      pruneStaleTempFiles(directory)
      val destination = File(directory, TEMP_PREFIX + System.currentTimeMillis() + ".jpg")
      val bitmap = decodeDownscaled(context, source)
        ?: error("No se pudo leer la imagen seleccionada.")
      try {
        FileOutputStream(destination).use { out ->
          check(bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
            "No se pudo guardar la foto del producto."
          }
        }
      } finally {
        bitmap.recycle()
      }
      check(destination.length() > 0L) { "La imagen seleccionada está vacía." }
      destination.absolutePath
    }

  /**
   * Mueve el temporal [tempPath] a su nombre final `product_<id>.jpg`
   * y devuelve la ruta final. Si [tempPath] ya es la ruta final del
   * producto, no hace nada y la devuelve tal cual. La foto anterior no
   * se toca hasta que la nueva está copiada por completo (ver
   * [finalizePhoto] sin Context).
   */
  fun finalizePhoto(context: Context, tempPath: String, productId: Long): String =
    finalizePhoto(photosDir(context), tempPath, productId)

  /** Borra la foto de [path] si existe (al quitar la foto del producto). */
  fun deletePhoto(path: String?) {
    if (path.isNullOrBlank()) return
    runCatching { File(path).takeIf { it.exists() }?.delete() }
  }

  fun exists(path: String?): Boolean =
    !path.isNullOrBlank() && File(path).exists()

  /**
   * Decodifica [source] reducida para que ningún lado supere
   * [MAX_DIMENSION_PX]. Devuelve null si no se puede leer.
   */
  fun decodeDownscaled(context: Context, source: Uri): Bitmap? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    // Con inJustDecodeBounds=true decodeStream devuelve null SIEMPRE
    // (solo rellena outWidth/outHeight): su valor de retorno no dice
    // si el stream se abrió. Antes, el `?: return null` sobre ese null
    // hacía que esta función devolviera null con CUALQUIER imagen, y
    // la foto del producto no se podía añadir nunca (1.3.20).
    val opened = resolver.openInputStream(source)?.use { input ->
      BitmapFactory.decodeStream(input, null, bounds)
      true
    } ?: false
    if (!opened) return null
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val sampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION_PX)
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val decoded = resolver.openInputStream(source)?.use {
      BitmapFactory.decodeStream(it, null, options)
    } ?: return null
    val width = decoded.width
    val height = decoded.height
    val maxSide = maxOf(width, height)
    if (maxSide <= MAX_DIMENSION_PX) return decoded
    val scale = MAX_DIMENSION_PX.toFloat() / maxSide.toFloat()
    val scaled = Bitmap.createScaledBitmap(
      decoded,
      (width * scale).toInt().coerceAtLeast(1),
      (height * scale).toInt().coerceAtLeast(1),
      true,
    )
    if (scaled != decoded) decoded.recycle()
    return scaled
  }

  /**
   * Factor de muestreo (potencia de 2) para que la imagen decodificada
   * no supere [maxDimension] por lado. Función pura, con tests.
   */
  fun computeSampleSize(width: Int, height: Int, maxDimension: Int): Int {
    var sample = 1
    while (width / sample > maxDimension || height / sample > maxDimension) {
      sample *= 2
    }
    return sample
  }

  private fun pruneStaleTempFiles(directory: File) {
    val cutoff = System.currentTimeMillis() - TEMP_MAX_AGE_MS
    directory.listFiles()?.forEach { file ->
      if (file.name.startsWith(TEMP_PREFIX) && file.lastModified() < cutoff) {
        runCatching { file.delete() }
      }
    }
  }
}
