package com.example.data.local.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object Migrations {
  /**
   * Migración 1→2 (v1.3.15, primera migración de la app):
   * - Ventas mayoristas: precio mayorista + cantidad mínima por producto.
   * - Precio de referencia en USD + interruptor de actualización con elTOQUE.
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
      db.execSQL("ALTER TABLE products ADD COLUMN autoUpdatePriceWithRate INTEGER NOT NULL DEFAULT 0")
      db.execSQL("ALTER TABLE sale_details ADD COLUMN isWholesale INTEGER NOT NULL DEFAULT 0")
    }
  }

  val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)
}
