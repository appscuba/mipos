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

  val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
}
