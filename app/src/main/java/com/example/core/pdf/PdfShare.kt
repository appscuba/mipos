package com.example.core.pdf

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Comparte un PDF generado por [PdfRenderer] con otras apps
 * (WhatsApp, correo, visor de PDF) mediante FileProvider.
 * El archivo vive en cacheDir/pdf y se sirve solo para lectura.
 */
object PdfShare {

  fun shareIntent(context: Context, file: File, title: String = "Compartir PDF"): Intent {
    val uri = FileProvider.getUriForFile(
      context,
      "${context.packageName}.fileprovider",
      file,
    )
    return Intent(Intent.ACTION_SEND).apply {
      type = "application/pdf"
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
    return "reporte-$safePeriod-$date.pdf"
  }

  fun receiptFileName(receiptNumber: String): String {
    val safe = receiptNumber.replace(Regex("[^A-Za-z0-9-]+"), "-").trim('-')
    return "comprobante-$safe.pdf"
  }
}
