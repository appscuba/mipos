package com.example.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.res.ResourcesCompat
import com.example.R
import java.io.File
import java.io.FileOutputStream

/**
 * Dibuja un [PdfDocumentModel] con android.graphics.pdf.PdfDocument
 * (sin dependencias nuevas). Página A4 (595 x 842 pt), márgenes de 36 pt,
 * JetBrains Mono para los importes y el cuerpo — cifras tabulares, como en
 * la app — y negrita para títulos y totales. Salto de página automático:
 * el encabezado de la tabla se repite en cada página nueva y el pie
 * «Generado con Stock+» aparece en todas.
 */
object PdfRenderer {

  private const val PAGE_WIDTH = 595f
  private const val PAGE_HEIGHT = 842f
  private const val MARGIN = 36f
  private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN * 2

  private val HEADER_BG = Color.rgb(0xE8, 0xEC, 0xEF)
  private val ROW_ALT_BG = Color.rgb(0xF7, 0xF8, 0xF9)
  private val LINE_COLOR = Color.rgb(0xC9, 0xCD, 0xD3)
  private val MUTED_COLOR = Color.rgb(0x5A, 0x62, 0x6B)

  fun render(context: Context, model: PdfDocumentModel, fileName: String): File {
    val mono = ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      typeface = Typeface.create(mono, Typeface.BOLD)
      textSize = 16f
      color = Color.BLACK
    }
    val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      typeface = mono
      textSize = 10f
      color = MUTED_COLOR
    }
    val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      typeface = Typeface.create(mono, Typeface.BOLD)
      textSize = 12f
      color = Color.BLACK
    }
    val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      typeface = mono
      textSize = 9.5f
      color = Color.BLACK
    }
    val cellBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      typeface = Typeface.create(mono, Typeface.BOLD)
      textSize = 9.5f
      color = Color.BLACK
    }
    val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      typeface = mono
      textSize = 8f
      color = MUTED_COLOR
    }
    val linePaint = Paint().apply {
      color = LINE_COLOR
      strokeWidth = 0.75f
    }
    val headerBgPaint = Paint().apply { color = HEADER_BG }
    val altBgPaint = Paint().apply { color = ROW_ALT_BG }

    val document = PdfDocument()
    var pageNumber = 1
    var page = document.startPage(
      PdfDocument.PageInfo.Builder(PAGE_WIDTH.toInt(), PAGE_HEIGHT.toInt(), pageNumber).create(),
    )
    var canvas = page.canvas
    var y = MARGIN

    fun drawFooter() {
      val footerY = PAGE_HEIGHT - 24f
      canvas.drawText(model.footerText, MARGIN, footerY, footerPaint)
      val pageLabel = "Página $pageNumber"
      val pageLabelWidth = footerPaint.measureText(pageLabel)
      canvas.drawText(pageLabel, PAGE_WIDTH - MARGIN - pageLabelWidth, footerY, footerPaint)
      canvas.drawLine(MARGIN, footerY - 12f, PAGE_WIDTH - MARGIN, footerY - 12f, linePaint)
    }

    fun newPage() {
      drawFooter()
      document.finishPage(page)
      pageNumber++
      page = document.startPage(
        PdfDocument.PageInfo.Builder(PAGE_WIDTH.toInt(), PAGE_HEIGHT.toInt(), pageNumber).create(),
      )
      canvas = page.canvas
      y = MARGIN
    }

    fun ensureSpace(needed: Float) {
      if (y + needed > PAGE_HEIGHT - 48f) newPage()
    }

    // Título + encabezado (con el logo del negocio arriba a la derecha,
    // si el negocio tiene uno guardado en el almacenamiento privado).
    canvas.drawText(model.title, MARGIN, y + 14f, titlePaint)
    y += 30f
    model.logoPath?.let { path ->
      try {
        val logo = BitmapFactory.decodeFile(path)
        if (logo != null) {
          val targetHeight = 44f
          val scale = targetHeight / logo.height.toFloat()
          val targetWidth = logo.width.toFloat() * scale
          val dst = RectF(
            PAGE_WIDTH - MARGIN - targetWidth,
            MARGIN,
            PAGE_WIDTH - MARGIN,
            MARGIN + targetHeight,
          )
          canvas.drawBitmap(logo, null, dst, null)
          logo.recycle()
        }
      } catch (_: Exception) {
        // Sin logo: el encabezado sigue igual, solo con el nombre.
      }
    }
    for (line in model.headerLines) {
      canvas.drawText(line, MARGIN, y, headerPaint)
      y += 14f
    }
    y += 4f
    canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
    y += 16f

    for (section in model.sections) {
      ensureSpace(40f)
      canvas.drawText(section.title, MARGIN, y, sectionPaint)
      y += 10f
      canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
      y += 8f

      for (line in section.lines) {
        ensureSpace(16f)
        canvas.drawText(line, MARGIN, y, cellPaint)
        y += 14f
      }

      val table = section.table
      if (table != null) {
        val widths = computeColumnWidths(table, cellPaint, cellBoldPaint)
        val rowHeight = { row: List<String>, paint: Paint ->
          var maxLines = 1
          for ((index, cell) in row.withIndex()) {
            val lines = wrapText(cell, widths[index] - 8f, paint).size
            if (lines > maxLines) maxLines = lines
          }
          maxLines * 13f + 8f
        }

        fun drawRow(row: List<String>, paint: Paint, bg: Paint?, isHeader: Boolean) {
          val height = rowHeight(row, paint)
          ensureSpace(height)
          if (bg != null) {
            canvas.drawRect(MARGIN, y - 10f, PAGE_WIDTH - MARGIN, y - 10f + height, bg)
          }
          var x = MARGIN + 4f
          for ((index, cell) in row.withIndex()) {
            val lines = wrapText(cell, widths[index] - 8f, paint)
            var lineY = y
            for (textLine in lines) {
              canvas.drawText(textLine, x, lineY, paint)
              lineY += 13f
            }
            x += widths[index]
          }
          if (isHeader) {
            canvas.drawLine(MARGIN, y - 10f + height, PAGE_WIDTH - MARGIN, y - 10f + height, linePaint)
          }
          y += height
        }

        // Encabezado de la tabla
        drawRow(table.headers, cellBoldPaint, headerBgPaint, isHeader = true)
        table.rows.forEachIndexed { index, row ->
          drawRow(row, cellPaint, if (index % 2 == 1) altBgPaint else null, isHeader = false)
        }
        table.footer?.let { footer ->
          canvas.drawLine(MARGIN, y - 2f, PAGE_WIDTH - MARGIN, y - 2f, linePaint)
          drawRow(footer, cellBoldPaint, null, isHeader = false)
        }
      }
      y += 18f
    }

    drawFooter()
    document.finishPage(page)

    val outDir = File(context.cacheDir, "pdf").apply { mkdirs() }
    val outFile = File(outDir, fileName)
    FileOutputStream(outFile).use { document.writeTo(it) }
    document.close()
    return outFile
  }

  /** Ancho de cada columna: el máximo entre encabezado y celdas, escalado al ancho útil. */
  private fun computeColumnWidths(table: PdfTable, cellPaint: Paint, boldPaint: Paint): List<Float> {
    val allRows = listOf(table.headers) + table.rows + listOfNotNull(table.footer)
    val maxWidths = MutableList(table.headers.size) { 0f }
    for (row in allRows) {
      for ((index, cell) in row.withIndex()) {
        val paint = if (row === table.headers) boldPaint else cellPaint
        // La celda puede tener varias líneas (\n): mide la más larga.
        val longest = cell.split("\n").maxOfOrNull { paint.measureText(it) } ?: 0f
        if (longest > maxWidths[index]) maxWidths[index] = longest
      }
    }
    val total = maxWidths.sum() + 8f * maxWidths.size
    if (total <= CONTENT_WIDTH) return maxWidths.map { it + 8f }
    val scale = CONTENT_WIDTH / total
    return maxWidths.map { it * scale + 8f * scale }
  }

  /** Parte el texto en líneas que caben en [maxWidth]; respeta los saltos \n. */
  private fun wrapText(text: String, maxWidth: Float, paint: Paint): List<String> {
    val result = mutableListOf<String>()
    for (paragraph in text.split("\n")) {
      if (paint.measureText(paragraph) <= maxWidth || paragraph.isEmpty()) {
        result += paragraph
        continue
      }
      var remaining = paragraph
      while (remaining.isNotEmpty()) {
        val count = paint.breakText(remaining, true, maxWidth, null)
        if (count <= 0) {
          result += remaining
          break
        }
        var cut = count
        // Corta en el último espacio dentro del trozo, si lo hay.
        val chunk = remaining.substring(0, cut)
        val lastSpace = chunk.lastIndexOf(' ')
        if (lastSpace > 0 && cut < remaining.length) cut = lastSpace
        result += remaining.substring(0, cut).trim()
        remaining = remaining.substring(cut).trimStart()
      }
    }
    return result.ifEmpty { listOf("") }
  }
}
