package com.example.core.xlsx

import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Escritor mínimo de .xlsx en Kotlin puro, SIN Apache POI ni librerías
 * pesadas. Un .xlsx es un ZIP con XML: [Content_Types].xml, _rels/.rels,
 * xl/workbook.xml (+ sus relaciones), xl/worksheets/sheetN.xml,
 * xl/sharedStrings.xml y xl/styles.xml. El archivo resultante se abre
 * directamente en Excel (y en LibreOffice / Google Sheets).
 *
 * Los textos van a la tabla de cadenas compartidas; los importes van como
 * números (para que Excel pueda sumarlos) con formato #,##0.00.
 */
enum class XlsxStyle {
  NORMAL,
  BOLD,
  HEADER,
  MONEY,
  BOLD_MONEY,
}

data class XlsxCell(
  val text: String? = null,
  val number: BigDecimal? = null,
  val style: XlsxStyle = XlsxStyle.NORMAL,
) {
  companion object {
    fun text(value: String, style: XlsxStyle = XlsxStyle.NORMAL) = XlsxCell(text = value, style = style)
    fun money(value: BigDecimal, bold: Boolean = false) =
      XlsxCell(number = value, style = if (bold) XlsxStyle.BOLD_MONEY else XlsxStyle.MONEY)
    fun count(value: Int) = XlsxCell(number = BigDecimal(value))
    fun header(value: String) = XlsxCell(text = value, style = XlsxStyle.HEADER)
  }
}

data class XlsxSheet(
  val name: String,
  val rows: List<List<XlsxCell>>,
)

data class XlsxWorkbook(
  val sheets: List<XlsxSheet>,
)

object XlsxWriter {

  // Índices de xf en styles.xml (ver buildStyles()).
  private const val STYLE_NORMAL = 0
  private const val STYLE_BOLD = 1
  private const val STYLE_HEADER = 2
  private const val STYLE_MONEY = 3
  private const val STYLE_BOLD_MONEY = 4

  fun write(workbook: XlsxWorkbook): ByteArray {
    require(workbook.sheets.isNotEmpty()) { "El libro necesita al menos una hoja" }
    val sharedStrings = LinkedHashMap<String, Int>()
    fun stringIndex(text: String): Int =
      sharedStrings.getOrPut(text) { sharedStrings.size }

    // Primera pasada: registrar todas las cadenas compartidas.
    for (sheet in workbook.sheets) {
      for (row in sheet.rows) {
        for (cell in row) {
          cell.text?.let { stringIndex(it) }
        }
      }
    }

    val out = ByteArrayOutputStream()
    ZipOutputStream(out).apply {
      setLevel(Deflater.DEFAULT_COMPRESSION)
      putEntry("[Content_Types].xml", buildContentTypes(workbook))
      putEntry("_rels/.rels", buildRootRels())
      putEntry("xl/workbook.xml", buildWorkbook(workbook))
      putEntry("xl/_rels/workbook.xml.rels", buildWorkbookRels(workbook))
      putEntry("xl/sharedStrings.xml", buildSharedStrings(sharedStrings))
      putEntry("xl/styles.xml", buildStyles())
      workbook.sheets.forEachIndexed { index, sheet ->
        putEntry("xl/worksheets/sheet${index + 1}.xml", buildSheet(sheet, sharedStrings))
      }
      close()
    }
    return out.toByteArray()
  }

  private fun ZipOutputStream.putEntry(name: String, content: String) {
    putNextEntry(ZipEntry(name))
    write(content.toByteArray(Charsets.UTF_8))
    closeEntry()
  }

  private fun styleIndex(style: XlsxStyle): Int = when (style) {
    XlsxStyle.NORMAL -> STYLE_NORMAL
    XlsxStyle.BOLD -> STYLE_BOLD
    XlsxStyle.HEADER -> STYLE_HEADER
    XlsxStyle.MONEY -> STYLE_MONEY
    XlsxStyle.BOLD_MONEY -> STYLE_BOLD_MONEY
  }

  private fun colName(index: Int): String {
    var n = index
    val sb = StringBuilder()
    do {
      sb.append(('A'.code + (n % 26)).toChar())
      n = n / 26 - 1
    } while (n >= 0)
    return sb.reverse().toString()
  }

  private fun escape(text: String): String = text
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

  private fun sanitizeSheetName(name: String): String {
    val clean = name.replace(Regex("[\\[\\]:*?/\\\\]"), " ").trim()
    return clean.ifEmpty { "Hoja" }.take(31)
  }

  private fun buildContentTypes(workbook: XlsxWorkbook): String = buildString {
    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
    append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
    append("""<Default Extension="xml" ContentType="application/xml"/>""")
    append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
    workbook.sheets.forEachIndexed { index, _ ->
      append("""<Override PartName="/xl/worksheets/sheet${index + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
    }
    append("""<Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>""")
    append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
    append("</Types>")
  }

  private fun buildRootRels(): String =
    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
      """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
      """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
      "</Relationships>"

  private fun buildWorkbook(workbook: XlsxWorkbook): String = buildString {
    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
    append("<sheets>")
    workbook.sheets.forEachIndexed { index, sheet ->
      append("""<sheet name="${escape(sanitizeSheetName(sheet.name))}" sheetId="${index + 1}" r:id="rId${index + 1}"/>""")
    }
    append("</sheets>")
    append("</workbook>")
  }

  private fun buildWorkbookRels(workbook: XlsxWorkbook): String = buildString {
    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
    workbook.sheets.forEachIndexed { index, _ ->
      append("""<Relationship Id="rId${index + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${index + 1}.xml"/>""")
    }
    val stringsId = workbook.sheets.size + 1
    val stylesId = workbook.sheets.size + 2
    append("""<Relationship Id="rId$stringsId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>""")
    append("""<Relationship Id="rId$stylesId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
    append("</Relationships>")
  }

  private fun buildSharedStrings(sharedStrings: Map<String, Int>): String = buildString {
    val total = sharedStrings.size
    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    append("""<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="$total" uniqueCount="$total">""")
    for (text in sharedStrings.keys) {
      append("""<si><t xml:space="preserve">${escape(text)}</t></si>""")
    }
    append("</sst>")
  }

  private fun buildStyles(): String =
    """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
      """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
      """<numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.00"/></numFmts>""" +
      """<fonts count="2">""" +
      """<font><sz val="11"/><name val="Calibri"/></font>""" +
      """<font><b/><sz val="11"/><name val="Calibri"/></font>""" +
      "</fonts>" +
      """<fills count="2">""" +
      """<fill><patternFill patternType="none"/></fill>""" +
      """<fill><patternFill patternType="solid"><fgColor rgb="FFD9D9D9"/><bgColor rgb="FFD9D9D9"/></patternFill></fill>""" +
      "</fills>" +
      """<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>""" +
      """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
      """<cellXfs count="5">""" +
      """<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>""" +
      """<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>""" +
      """<xf numFmtId="0" fontId="1" fillId="1" borderId="0" xfId="0" applyFont="1" applyFill="1"/>""" +
      """<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" +
      """<xf numFmtId="164" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1" applyNumberFormat="1"/>""" +
      "</cellXfs>" +
      """<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>""" +
      "</styleSheet>"

  private fun buildSheet(sheet: XlsxSheet, sharedStrings: Map<String, Int>): String = buildString {
    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
    // Ancho de columna según el contenido más largo (máx. 42).
    val colCount = sheet.rows.maxOfOrNull { it.size } ?: 0
    if (colCount > 0) {
      append("<cols>")
      for (col in 0 until colCount) {
        var maxLen = 0
        for (row in sheet.rows) {
          val cell = row.getOrNull(col) ?: continue
          val len = when {
            cell.text != null -> cell.text.length
            cell.number != null -> cell.number.toPlainString().length + 2
            else -> 0
          }
          if (len > maxLen) maxLen = len
        }
        val width = (maxLen + 2).coerceIn(10, 42)
        append("""<col min="${col + 1}" max="${col + 1}" width="$width" customWidth="1"/>""")
      }
      append("</cols>")
    }
    append("<sheetData>")
    sheet.rows.forEachIndexed { rowIndex, row ->
      val rowNumber = rowIndex + 1
      append("""<row r="$rowNumber">""")
      row.forEachIndexed { colIndex, cell ->
        val ref = "${colName(colIndex)}$rowNumber"
        val style = styleIndex(cell.style)
        when {
          cell.text != null -> {
            val idx = sharedStrings.getValue(cell.text)
            append("""<c r="$ref" t="s" s="$style"><v>$idx</v></c>""")
          }
          cell.number != null -> {
            append("""<c r="$ref" s="$style"><v>${cell.number.toPlainString()}</v></c>""")
          }
          else -> {
            append("""<c r="$ref" s="$style"/>""")
          }
        }
      }
      append("</row>")
    }
    append("</sheetData>")
    append("</worksheet>")
  }
}
