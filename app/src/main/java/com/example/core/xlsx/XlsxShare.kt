package com.example.core.xlsx

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Guarda un .xlsx generado por [XlsxWriter] y lo comparte con otras apps
 * (Excel, correo, WhatsApp) mediante FileProvider, igual que el PDF.
 * El archivo vive en cacheDir/xlsx y se sirve solo para lectura.
 */
object XlsxShare {

  const val MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

  fun writeFile(context: Context, bytes: ByteArray, fileName: String): File {
    val outDir = File(context.cacheDir, "xlsx").apply { mkdirs() }
    val outFile = File(outDir, fileName)
    outFile.writeBytes(bytes)
    return outFile
  }

  fun shareIntent(context: Context, file: File, title: String = "Compartir Excel"): Intent {
    val uri = FileProvider.getUriForFile(
      context,
      "${context.packageName}.fileprovider",
      file,
    )
    return Intent(Intent.ACTION_SEND).apply {
      type = MIME_TYPE
      putExtra(Intent.EXTRA_STREAM, uri)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }.let { Intent.createChooser(it, title) }
  }

  fun reportFileName(periodLabel: String, nowMillis: Long = System.currentTimeMillis()): String {
    val date = SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault()).format(Date(nowMillis))
    val safePeriod = periodLabel.lowercase(Locale.ROOT)
      .replace(Regex("[^a-z0-9]+"), "-")
      .trim('-')
      .ifEmpty { "reporte" }
    return "reporte-$safePeriod-$date.xlsx"
  }
}
