package com.example.data.local.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object Migrations {
  /**
   * Migración 1→2 (v1.3.15, primera migración de la app):
   * - Ventas mayoristas: precio mayorista + cantidad mínima por producto.
   * - Precio de referencia en USD por producto (para «Usar elTOQUE» en la
   *   edición: el precio en CUP sigue manual, nunca se actualiza solo).
   * - Indicador mayorista por línea de venta (para reportes).
   *
   * Los BigDecimal se guardan como TEXT (ver Converters), por eso las
   * columnas nuevas de precios son TEXT y admiten NULL (= sin configurar).
   * Los Boolean son INTEGER NOT NULL DEFAULT 0. Sin esta migración Room
   * rechaza abrir una base v1 y la app no arranca tras actualizar.
   */
  val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
      db.execSQL("ALTER TABLE products ADD COLUMN wholesalePricePerSaleUnit TEXT")
      db.execSQL("ALTER TABLE products ADD COLUMN wholesaleMinSaleUnits TEXT")
      db.execSQL("ALTER TABLE products ADD COLUMN usdReferencePrice TEXT")
      db.execSQL("ALTER TABLE sale_details ADD COLUMN isWholesale INTEGER NOT NULL DEFAULT 0")
    }
  }

  /**
   * Migración 2→3 (v1.3.15 corregida): quita la columna sobrante
   * `autoUpdatePriceWithRate` de products, sin tocar ningún dato.
   *
   * Las primeras builds de prueba de la 1.3.15 añadían esa columna: la
   * migración 1→2 la creaba y la entidad la tenía (el precio del producto
   * se actualizaba solo con la tasa). La 1.3.15 final la quitó de la
   * entidad y de la migración, porque el precio sigue manual. Pero la
   * base de quien instaló una build de prueba quedó en v2 CON la columna,
   * y Room valida el esquema al abrir: como la columna sobra, rechaza la
   * base y la app se cierra al arrancar. Esta migración la elimina.
   *
   * Si la columna no existe (base v2 de la 1.3.15 final, o actualización
   * directa v1→v3), no hace nada. DROP COLUMN necesita SQLite 3.35+; la
   * única base v2 con la columna es la del teléfono de Pedrito (Galaxy
   * A17, Android 15, SQLite 3.44+), así que es seguro.
   */
  val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
      val cursor = db.query("PRAGMA table_info(`products`)")
      var hasColumn = false
      val nameIndex = cursor.getColumnIndex("name")
      while (cursor.moveToNext()) {
        if (cursor.getString(nameIndex) == "autoUpdatePriceWithRate") {
          hasColumn = true
          break
        }
      }
      cursor.close()
      if (hasColumn) {
        db.execSQL("ALTER TABLE `products` DROP COLUMN `autoUpdatePriceWithRate`")
      }
    }
  }

  /**
   * Migración 3→4 (v1.3.17):
   * - Foto del producto: columna `imagePath` (ruta en almacenamiento
   *   interno, null = sin foto).
   * - Código de barras: columna `barcode` (vacío = sin código) + índice
   *   por negocio para el escaneo en el POS.
   * - Arqueo de caja: tabla nueva `cash_counts` con el conteo de billetes
   *   por denominación, el total contado, el esperado y la diferencia.
   *
   * Todo con valores por defecto: ningún dato existente se pierde ni se
   * modifica; una base v1/v2/v3 llega a v4 por la cadena 1→2→3→4.
   */
  val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
      db.execSQL("ALTER TABLE products ADD COLUMN imagePath TEXT")
      db.execSQL("ALTER TABLE products ADD COLUMN barcode TEXT NOT NULL DEFAULT ''")
      db.execSQL("CREATE INDEX IF NOT EXISTS `index_products_businessId_barcode` ON `products` (`businessId`, `barcode`)")
      db.execSQL(
        """CREATE TABLE IF NOT EXISTS `cash_counts` (
          `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
          `businessId` INTEGER NOT NULL,
          `cashSessionId` INTEGER NOT NULL,
          `userId` INTEGER,
          `countsText` TEXT NOT NULL,
          `countedTotalBase` TEXT NOT NULL,
          `expectedTotalBase` TEXT NOT NULL,
          `differenceBase` TEXT NOT NULL,
          `notes` TEXT NOT NULL,
          `createdAt` INTEGER NOT NULL,
          FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
          FOREIGN KEY(`cashSessionId`) REFERENCES `cash_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
        )""",
      )
      db.execSQL("CREATE INDEX IF NOT EXISTS `index_cash_counts_businessId` ON `cash_counts` (`businessId`)")
      db.execSQL("CREATE INDEX IF NOT EXISTS `index_cash_counts_cashSessionId` ON `cash_counts` (`cashSessionId`)")
    }
  }

  /**
   * Migración 4→5 (v1.3.21, auditoría):
   * - Caja: acumulados nuevos en `cash_sessions` para que el arqueo
   *   cuadre — `totalCashPurchasesBase` (H1: compras en efectivo y
   *   abonos a proveedores) y `totalCashRefundsBase` (H2/H3:
   *   devoluciones parciales y anulaciones de venta). BigDecimal se
   *   guarda como TEXT (ver Converters), por eso son TEXT '0'.
   * - Recibos únicos (B1): índice único `index_sales_businessId_
   *   receiptNumber` sobre `sales (businessId, receiptNumber)`. El
   *   nº de recibo se generaba como count+1 dentro de una transacción,
   *   así que en la práctica no hay duplicados; aun así, antes de
   *   crear el índice se renumera cualquier duplicado existente
   *   (se conserva la venta más antigua y las demás pasan a
   *   V-xxxxx por encima del máximo del negocio) para que la
   *   migración no falle en ninguna base.
   * - Sin cambio para M2 (código de barras): el duplicado se controla
   *   a nivel de app en `saveProduct()`; un índice único en BD
   *   exigiría `barcode` nullable y reconstruir la tabla, fuera del
   *   alcance seguro de esta versión.
   */
  val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
      db.execSQL("ALTER TABLE `cash_sessions` ADD COLUMN `totalCashPurchasesBase` TEXT NOT NULL DEFAULT '0'")
      db.execSQL("ALTER TABLE `cash_sessions` ADD COLUMN `totalCashRefundsBase` TEXT NOT NULL DEFAULT '0'")
      dedupeReceiptNumbers(db)
      db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sales_businessId_receiptNumber` ON `sales` (`businessId`, `receiptNumber`)")
    }

    private fun dedupeReceiptNumbers(db: SupportSQLiteDatabase) {
      val cursor = db.query("SELECT `id`, `businessId`, `receiptNumber` FROM `sales` ORDER BY `businessId`, `id`")
      val idIndex = cursor.getColumnIndex("id")
      val bizIndex = cursor.getColumnIndex("businessId")
      val receiptIndex = cursor.getColumnIndex("receiptNumber")
      val rows = mutableListOf<Triple<Long, Long, String>>()
      while (cursor.moveToNext()) {
        rows.add(Triple(cursor.getLong(idIndex), cursor.getLong(bizIndex), cursor.getString(receiptIndex)))
      }
      cursor.close()
      if (rows.isEmpty()) return
      val seen = HashSet<Pair<Long, String>>()
      val maxSuffix = HashMap<Long, Int>()
      for ((_, bizId, receipt) in rows) {
        val n = receipt.removePrefix("V-").toIntOrNull() ?: 0
        maxSuffix[bizId] = maxOf(maxSuffix[bizId] ?: 0, n)
      }
      for ((id, bizId, receipt) in rows) {
        if (!seen.add(bizId to receipt)) {
          val next = (maxSuffix[bizId] ?: 0) + 1
          maxSuffix[bizId] = next
          val newReceipt = "V-" + next.toString().padStart(5, '0')
          db.execSQL("UPDATE `sales` SET `receiptNumber` = ? WHERE `id` = ?", arrayOf<Any?>(newReceipt, id))
          seen.add(bizId to newReceipt)
        }
      }
    }
  }

  val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
}
