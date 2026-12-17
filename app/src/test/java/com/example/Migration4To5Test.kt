package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AppDatabase
import com.example.data.local.db.Migrations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * (DINERO) Migración Room 4 → 5 (v1.3.21): acumulados de caja
 * (totalCashPurchasesBase/totalCashRefundsBase) e índice único de
 * recibos renumerando duplicados por encima del máximo. Sin perder
 * datos al actualizar encima.
 *
 * Nota: el esquema exportado 5.json lo genera el compilador de Room
 * en CI (room.schemaLocation); hay que commitear el generado tras la
 * primera compilación, porque en esta VM no se puede compilar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Migration4To5Test {

  private val v1Ddl = listOf(
    """CREATE TABLE IF NOT EXISTS `businesses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `businessType` TEXT NOT NULL, `logoUri` TEXT, `phone` TEXT NOT NULL, `email` TEXT NOT NULL, `address` TEXT NOT NULL, `taxId` TEXT NOT NULL, `primaryCurrency` TEXT NOT NULL, `isActive` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)""",
    """CREATE TABLE IF NOT EXISTS `roles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `code` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `isSystemDefault` INTEGER NOT NULL)""",
    """CREATE TABLE IF NOT EXISTS `permissions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `code` TEXT NOT NULL, `name` TEXT NOT NULL, `module` TEXT NOT NULL)""",
    """CREATE TABLE IF NOT EXISTS `role_permissions` (`roleId` INTEGER NOT NULL, `permissionId` INTEGER NOT NULL, PRIMARY KEY(`roleId`, `permissionId`), FOREIGN KEY(`roleId`) REFERENCES `roles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`permissionId`) REFERENCES `permissions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""",
    """CREATE TABLE IF NOT EXISTS `users` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `roleId` INTEGER NOT NULL, `fullName` TEXT NOT NULL, `username` TEXT NOT NULL, `pinHash` TEXT, `isActive` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`roleId`) REFERENCES `roles`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )""",
    """CREATE TABLE IF NOT EXISTS `app_settings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `languageCode` TEXT NOT NULL, `gramsPerPound` TEXT NOT NULL, `allowNegativeStock` INTEGER NOT NULL, `defaultLowStockUnits` TEXT NOT NULL, `defaultLowStockGrams` TEXT NOT NULL, `defaultCostMethod` TEXT NOT NULL, `enabledPaymentMethods` TEXT NOT NULL, `backupReminderIntervalDays` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""",
    """CREATE TABLE IF NOT EXISTS `exchange_rates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `currencyCode` TEXT NOT NULL, `currencyName` TEXT NOT NULL, `symbol` TEXT NOT NULL, `rateToBase` TEXT NOT NULL, `isBaseCurrency` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""",
    """CREATE TABLE IF NOT EXISTS `audit_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `userId` INTEGER, `action` TEXT NOT NULL, `entityType` TEXT NOT NULL, `entityId` INTEGER, `details` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`userId`) REFERENCES `users`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )""",
    """CREATE TABLE IF NOT EXISTS `categories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `colorHex` TEXT NOT NULL, `isActive` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""",
    """CREATE TABLE IF NOT EXISTS `products` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `categoryId` INTEGER, `name` TEXT NOT NULL, `sku` TEXT NOT NULL, `modality` TEXT NOT NULL, `baseUnit` TEXT NOT NULL, `stockBaseQty` TEXT NOT NULL, `avgCostPerSaleUnit` TEXT NOT NULL, `salePrice` TEXT NOT NULL, `defaultSaleUnit` TEXT NOT NULL, `lowStockThresholdBase` TEXT NOT NULL, `trackInventory` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )""",
    """CREATE TABLE IF NOT EXISTS `product_presentations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `productId` INTEGER NOT NULL, `name` TEXT NOT NULL, `baseUnitsPerPresentation` TEXT NOT NULL, `salePrice` TEXT, `isBuyPresentation` INTEGER NOT NULL, `isSellPresentation` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""",
    """CREATE TABLE IF NOT EXISTS `inventory_movements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `productId` INTEGER NOT NULL, `userId` INTEGER, `movementType` TEXT NOT NULL, `quantityBaseDelta` TEXT NOT NULL, `stockAfterBase` TEXT NOT NULL, `enteredQuantity` TEXT NOT NULL, `enteredUnitLabel` TEXT NOT NULL, `appliedEquivalence` TEXT NOT NULL, `unitCostSnapshot` TEXT NOT NULL, `referenceType` TEXT NOT NULL, `referenceId` INTEGER, `note` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`userId`) REFERENCES `users`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )""",
    """CREATE TABLE IF NOT EXISTS `inventory_adjustments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `productId` INTEGER NOT NULL, `userId` INTEGER, `previousStockBase` TEXT NOT NULL, `newStockBase` TEXT NOT NULL, `deltaBase` TEXT NOT NULL, `reason` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`userId`) REFERENCES `users`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )""",
    """CREATE TABLE IF NOT EXISTS `suppliers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `name` TEXT NOT NULL, `phone` TEXT NOT NULL, `address` TEXT NOT NULL, `notes` TEXT NOT NULL, `balanceOwedBase` TEXT NOT NULL, `isActive` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""",
    """CREATE TABLE IF NOT EXISTS `purchases` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `supplierId` INTEGER, `userId` INTEGER, `invoiceNumber` TEXT NOT NULL, `purchaseDate` INTEGER NOT NULL, `currencyCode` TEXT NOT NULL, `exchangeRateToBase` TEXT NOT NULL, `subtotalOriginal` TEXT NOT NULL, `discountOriginal` TEXT NOT NULL, `transportCostOriginal` TEXT NOT NULL, `extraExpensesOriginal` TEXT NOT NULL, `totalOriginal` TEXT NOT NULL, `totalConvertedBase` TEXT NOT NULL, `paidAmountBase` TEXT NOT NULL, `pendingDebtBase` TEXT NOT NULL, `paymentMethod` TEXT NOT NULL, `status` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`supplierId`) REFERENCES `suppliers`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`userId`) REFERENCES `users`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )""",
    """CREATE TABLE IF NOT EXISTS `purchase_details` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `purchaseId` INTEGER NOT NULL, `productId` INTEGER NOT NULL, `presentationLabel` TEXT NOT NULL, `enteredQuantity` TEXT NOT NULL, `appliedEquivalence` TEXT NOT NULL, `baseQuantityAdded` TEXT NOT NULL, `unitPriceOriginal` TEXT NOT NULL, `allocatedExtraCostBase` TEXT NOT NULL, `realUnitCostBase` TEXT NOT NULL, `lineTotalBase` TEXT NOT NULL, FOREIGN KEY(`purchaseId`) REFERENCES `purchases`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )""",
    """CREATE TABLE IF NOT EXISTS `customers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `name` TEXT NOT NULL, `phone` TEXT NOT NULL, `address` TEXT NOT NULL, `notes` TEXT NOT NULL, `debtBalanceBase` TEXT NOT NULL, `isActive` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""",
    """CREATE TABLE IF NOT EXISTS `sales` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `customerId` INTEGER, `userId` INTEGER, `cashSessionId` INTEGER, `receiptNumber` TEXT NOT NULL, `clientRequestId` TEXT NOT NULL, `saleDate` INTEGER NOT NULL, `currencyCode` TEXT NOT NULL, `exchangeRateToBase` TEXT NOT NULL, `subtotalBase` TEXT NOT NULL, `discountBase` TEXT NOT NULL, `totalBase` TEXT NOT NULL, `totalOriginal` TEXT NOT NULL, `paidBase` TEXT NOT NULL, `pendingDebtBase` TEXT NOT NULL, `totalCostOfGoodsBase` TEXT NOT NULL, `grossProfitBase` TEXT NOT NULL, `isCreditSale` INTEGER NOT NULL, `status` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`customerId`) REFERENCES `customers`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`userId`) REFERENCES `users`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )""",
    """CREATE TABLE IF NOT EXISTS `sale_details` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `saleId` INTEGER NOT NULL, `productId` INTEGER NOT NULL, `productNameSnapshot` TEXT NOT NULL, `unitLabel` TEXT NOT NULL, `enteredQuantity` TEXT NOT NULL, `appliedEquivalence` TEXT NOT NULL, `baseQuantityDeducted` TEXT NOT NULL, `returnedBaseQuantity` TEXT NOT NULL, `unitSalePriceBase` TEXT NOT NULL, `historicalUnitCostBase` TEXT NOT NULL, `lineTotalBase` TEXT NOT NULL, `lineCostBase` TEXT NOT NULL, `lineGrossProfitBase` TEXT NOT NULL, FOREIGN KEY(`saleId`) REFERENCES `sales`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )""",
    """CREATE TABLE IF NOT EXISTS `payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `userId` INTEGER, `referenceType` TEXT NOT NULL, `referenceId` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `currencyCode` TEXT NOT NULL, `originalAmount` TEXT NOT NULL, `exchangeRateToBase` TEXT NOT NULL, `convertedAmountBase` TEXT NOT NULL, `isPhysicalCash` INTEGER NOT NULL, `paymentDate` INTEGER NOT NULL, `note` TEXT NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`userId`) REFERENCES `users`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )""",
    """CREATE TABLE IF NOT EXISTS `debts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `partyType` TEXT NOT NULL, `partyId` INTEGER NOT NULL, `referenceType` TEXT NOT NULL, `referenceId` INTEGER NOT NULL, `currencyCode` TEXT NOT NULL, `originalAmount` TEXT NOT NULL, `exchangeRateToBase` TEXT NOT NULL, `totalBase` TEXT NOT NULL, `paidBase` TEXT NOT NULL, `remainingBase` TEXT NOT NULL, `status` TEXT NOT NULL, `dueDate` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""",
    """CREATE TABLE IF NOT EXISTS `expense_categories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `name` TEXT NOT NULL, `isSystemDefault` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )""",
    """CREATE TABLE IF NOT EXISTS `expenses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `expenseCategoryId` INTEGER NOT NULL, `userId` INTEGER, `cashSessionId` INTEGER, `description` TEXT NOT NULL, `currencyCode` TEXT NOT NULL, `originalAmount` TEXT NOT NULL, `exchangeRateToBase` TEXT NOT NULL, `convertedAmountBase` TEXT NOT NULL, `paymentMethod` TEXT NOT NULL, `paidFromCashDrawer` INTEGER NOT NULL, `expenseDate` INTEGER NOT NULL, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`expenseCategoryId`) REFERENCES `expense_categories`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , FOREIGN KEY(`userId`) REFERENCES `users`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )""",
    """CREATE TABLE IF NOT EXISTS `cash_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `openedByUserId` INTEGER, `closedByUserId` INTEGER, `openedAt` INTEGER NOT NULL, `closedAt` INTEGER, `openingCashBase` TEXT NOT NULL, `expectedCashBase` TEXT NOT NULL, `countedCashBase` TEXT, `differenceBase` TEXT, `totalCashSalesBase` TEXT NOT NULL, `totalTransferSalesBase` TEXT NOT NULL, `totalCashInflowsBase` TEXT NOT NULL, `totalCashExpensesBase` TEXT NOT NULL, `totalOwnerWithdrawalsBase` TEXT NOT NULL, `status` TEXT NOT NULL, `notes` TEXT NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`openedByUserId`) REFERENCES `users`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )""",
    """CREATE TABLE IF NOT EXISTS `cash_movements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `businessId` INTEGER NOT NULL, `cashSessionId` INTEGER NOT NULL, `userId` INTEGER, `movementType` TEXT NOT NULL, `affectsPhysicalCash` INTEGER NOT NULL, `currencyCode` TEXT NOT NULL, `originalAmount` TEXT NOT NULL, `exchangeRateToBase` TEXT NOT NULL, `signedAmountBase` TEXT NOT NULL, `description` TEXT NOT NULL, `referenceType` TEXT, `referenceId` INTEGER, `timestamp` INTEGER NOT NULL, FOREIGN KEY(`businessId`) REFERENCES `businesses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`cashSessionId`) REFERENCES `cash_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`userId`) REFERENCES `users`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )""",
    """CREATE UNIQUE INDEX IF NOT EXISTS `index_roles_code` ON `roles` (`code`)""",
    """CREATE UNIQUE INDEX IF NOT EXISTS `index_permissions_code` ON `permissions` (`code`)""",
    """CREATE INDEX IF NOT EXISTS `index_role_permissions_permissionId` ON `role_permissions` (`permissionId`)""",
    """CREATE INDEX IF NOT EXISTS `index_users_businessId` ON `users` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_users_roleId` ON `users` (`roleId`)""",
    """CREATE UNIQUE INDEX IF NOT EXISTS `index_users_businessId_username` ON `users` (`businessId`, `username`)""",
    """CREATE UNIQUE INDEX IF NOT EXISTS `index_app_settings_businessId` ON `app_settings` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_exchange_rates_businessId` ON `exchange_rates` (`businessId`)""",
    """CREATE UNIQUE INDEX IF NOT EXISTS `index_exchange_rates_businessId_currencyCode` ON `exchange_rates` (`businessId`, `currencyCode`)""",
    """CREATE INDEX IF NOT EXISTS `index_audit_logs_businessId` ON `audit_logs` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_audit_logs_userId` ON `audit_logs` (`userId`)""",
    """CREATE INDEX IF NOT EXISTS `index_audit_logs_timestamp` ON `audit_logs` (`timestamp`)""",
    """CREATE INDEX IF NOT EXISTS `index_categories_businessId` ON `categories` (`businessId`)""",
    """CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_businessId_name` ON `categories` (`businessId`, `name`)""",
    """CREATE INDEX IF NOT EXISTS `index_products_businessId` ON `products` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_products_categoryId` ON `products` (`categoryId`)""",
    """CREATE INDEX IF NOT EXISTS `index_products_businessId_sku` ON `products` (`businessId`, `sku`)""",
    """CREATE INDEX IF NOT EXISTS `index_products_businessId_name` ON `products` (`businessId`, `name`)""",
    """CREATE INDEX IF NOT EXISTS `index_product_presentations_productId` ON `product_presentations` (`productId`)""",
    """CREATE INDEX IF NOT EXISTS `index_inventory_movements_businessId` ON `inventory_movements` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_inventory_movements_productId` ON `inventory_movements` (`productId`)""",
    """CREATE INDEX IF NOT EXISTS `index_inventory_movements_userId` ON `inventory_movements` (`userId`)""",
    """CREATE INDEX IF NOT EXISTS `index_inventory_movements_timestamp` ON `inventory_movements` (`timestamp`)""",
    """CREATE INDEX IF NOT EXISTS `index_inventory_movements_referenceType_referenceId` ON `inventory_movements` (`referenceType`, `referenceId`)""",
    """CREATE INDEX IF NOT EXISTS `index_inventory_adjustments_businessId` ON `inventory_adjustments` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_inventory_adjustments_productId` ON `inventory_adjustments` (`productId`)""",
    """CREATE INDEX IF NOT EXISTS `index_inventory_adjustments_userId` ON `inventory_adjustments` (`userId`)""",
    """CREATE INDEX IF NOT EXISTS `index_inventory_adjustments_timestamp` ON `inventory_adjustments` (`timestamp`)""",
    """CREATE INDEX IF NOT EXISTS `index_suppliers_businessId` ON `suppliers` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_suppliers_businessId_name` ON `suppliers` (`businessId`, `name`)""",
    """CREATE INDEX IF NOT EXISTS `index_purchases_businessId` ON `purchases` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_purchases_supplierId` ON `purchases` (`supplierId`)""",
    """CREATE INDEX IF NOT EXISTS `index_purchases_userId` ON `purchases` (`userId`)""",
    """CREATE INDEX IF NOT EXISTS `index_purchases_purchaseDate` ON `purchases` (`purchaseDate`)""",
    """CREATE INDEX IF NOT EXISTS `index_purchase_details_purchaseId` ON `purchase_details` (`purchaseId`)""",
    """CREATE INDEX IF NOT EXISTS `index_purchase_details_productId` ON `purchase_details` (`productId`)""",
    """CREATE INDEX IF NOT EXISTS `index_customers_businessId` ON `customers` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_customers_businessId_name` ON `customers` (`businessId`, `name`)""",
    """CREATE INDEX IF NOT EXISTS `index_sales_businessId` ON `sales` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_sales_customerId` ON `sales` (`customerId`)""",
    """CREATE INDEX IF NOT EXISTS `index_sales_userId` ON `sales` (`userId`)""",
    """CREATE INDEX IF NOT EXISTS `index_sales_saleDate` ON `sales` (`saleDate`)""",
    """CREATE UNIQUE INDEX IF NOT EXISTS `index_sales_clientRequestId` ON `sales` (`clientRequestId`)""",
    """CREATE INDEX IF NOT EXISTS `index_sale_details_saleId` ON `sale_details` (`saleId`)""",
    """CREATE INDEX IF NOT EXISTS `index_sale_details_productId` ON `sale_details` (`productId`)""",
    """CREATE INDEX IF NOT EXISTS `index_payments_businessId` ON `payments` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_payments_userId` ON `payments` (`userId`)""",
    """CREATE INDEX IF NOT EXISTS `index_payments_referenceType_referenceId` ON `payments` (`referenceType`, `referenceId`)""",
    """CREATE INDEX IF NOT EXISTS `index_payments_paymentDate` ON `payments` (`paymentDate`)""",
    """CREATE INDEX IF NOT EXISTS `index_debts_businessId` ON `debts` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_debts_partyType_partyId` ON `debts` (`partyType`, `partyId`)""",
    """CREATE INDEX IF NOT EXISTS `index_debts_status` ON `debts` (`status`)""",
    """CREATE INDEX IF NOT EXISTS `index_expense_categories_businessId` ON `expense_categories` (`businessId`)""",
    """CREATE UNIQUE INDEX IF NOT EXISTS `index_expense_categories_businessId_name` ON `expense_categories` (`businessId`, `name`)""",
    """CREATE INDEX IF NOT EXISTS `index_expenses_businessId` ON `expenses` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_expenses_expenseCategoryId` ON `expenses` (`expenseCategoryId`)""",
    """CREATE INDEX IF NOT EXISTS `index_expenses_userId` ON `expenses` (`userId`)""",
    """CREATE INDEX IF NOT EXISTS `index_expenses_expenseDate` ON `expenses` (`expenseDate`)""",
    """CREATE INDEX IF NOT EXISTS `index_cash_sessions_businessId` ON `cash_sessions` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_cash_sessions_openedByUserId` ON `cash_sessions` (`openedByUserId`)""",
    """CREATE INDEX IF NOT EXISTS `index_cash_sessions_status` ON `cash_sessions` (`status`)""",
    """CREATE INDEX IF NOT EXISTS `index_cash_movements_businessId` ON `cash_movements` (`businessId`)""",
    """CREATE INDEX IF NOT EXISTS `index_cash_movements_cashSessionId` ON `cash_movements` (`cashSessionId`)""",
    """CREATE INDEX IF NOT EXISTS `index_cash_movements_userId` ON `cash_movements` (`userId`)""",
    """CREATE INDEX IF NOT EXISTS `index_cash_movements_timestamp` ON `cash_movements` (`timestamp`)"""
  )

  private val finalMigration12 = listOf(
    "ALTER TABLE products ADD COLUMN wholesalePricePerSaleUnit TEXT",
    "ALTER TABLE products ADD COLUMN wholesaleMinSaleUnits TEXT",
    "ALTER TABLE products ADD COLUMN usdReferencePrice TEXT",
    "ALTER TABLE sale_details ADD COLUMN isWholesale INTEGER NOT NULL DEFAULT 0",
  )

  private val migration34 = listOf(
    "ALTER TABLE products ADD COLUMN imagePath TEXT",
    "ALTER TABLE products ADD COLUMN barcode TEXT NOT NULL DEFAULT ''",
    "CREATE INDEX IF NOT EXISTS `index_products_businessId_barcode` ON `products` (`businessId`, `barcode`)",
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
    "CREATE INDEX IF NOT EXISTS `index_cash_counts_businessId` ON `cash_counts` (`businessId`)",
    "CREATE INDEX IF NOT EXISTS `index_cash_counts_cashSessionId` ON `cash_counts` (`cashSessionId`)",
  )

  private fun buildV4Database(file: File) {
    if (file.exists()) file.delete()
    val db = SQLiteDatabase.openOrCreateDatabase(file, null)
    db.beginTransaction()
    try {
      for (sql in v1Ddl) db.execSQL(sql)
      for (sql in finalMigration12) db.execSQL(sql)
      for (sql in migration34) db.execSQL(sql)
      db.execSQL(
        "INSERT INTO businesses (id, name, businessType, logoUri, phone, email, address, taxId, primaryCurrency, isActive, createdAt, updatedAt) " +
          "VALUES (1, 'Tienda Prueba', 'Tienda / Bodega', NULL, '', '', '', '', 'CUP', 1, 0, 0)",
      )
      db.execSQL(
        "INSERT INTO cash_sessions (id, businessId, openedByUserId, closedByUserId, openedAt, closedAt, openingCashBase, expectedCashBase, countedCashBase, differenceBase, totalCashSalesBase, totalTransferSalesBase, totalCashInflowsBase, totalCashExpensesBase, totalOwnerWithdrawalsBase, status, notes) " +
          "VALUES (1, 1, NULL, NULL, 0, NULL, '1000', '1000', NULL, NULL, '0', '0', '0', '0', '0', 'OPEN', '')",
      )
      // Recibos con duplicado (V-00002 dos veces) y hueco: la
      // migración renumera el duplicado por encima del máximo (5).
      for ((id, receipt) in listOf(1L to "V-00002", 2L to "V-00002", 3L to "V-00005")) {
        db.execSQL(
          "INSERT INTO sales (id, businessId, customerId, userId, cashSessionId, receiptNumber, clientRequestId, saleDate, currencyCode, exchangeRateToBase, subtotalBase, discountBase, totalBase, totalOriginal, paidBase, pendingDebtBase, totalCostOfGoodsBase, grossProfitBase, isCreditSale, status, notes, createdAt) " +
            "VALUES ($id, 1, NULL, NULL, 1, '$receipt', 'req-$id', 0, 'CUP', '1.0000', '500', '0', '500', '500', '500', '0', '300', '200', 0, 'CONFIRMED', '', 0)",
        )
      }
      db.version = 4
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
      db.close()
    }
  }

  @Test
  fun `la migracion 4 a 5 renumera duplicados y crea columnas e indice`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.cacheDir, "migration-4-to-5-test.db")
    buildV4Database(file)

    val db = Room.databaseBuilder(context, AppDatabase::class.java, file.absolutePath)
      .addMigrations(*Migrations.ALL_MIGRATIONS)
      .allowMainThreadQueries()
      .build()
    try {
      val readable = db.openHelper.readableDatabase

      // Columnas nuevas de caja con valor por defecto 0.
      val sessionCursor = readable.query(
        "SELECT totalCashPurchasesBase, totalCashRefundsBase, openingCashBase FROM cash_sessions WHERE id = 1",
      )
      assertTrue(sessionCursor.moveToFirst())
      assertEquals("0", sessionCursor.getString(0))
      assertEquals("0", sessionCursor.getString(1))
      assertEquals("1000", sessionCursor.getString(2))
      sessionCursor.close()

      // Duplicado renumerado por encima del máximo; el resto intacto.
      val receipts = mutableListOf<String>()
      val saleCursor = readable.query("SELECT receiptNumber FROM sales ORDER BY id ASC")
      while (saleCursor.moveToNext()) receipts += saleCursor.getString(0)
      saleCursor.close()
      assertEquals(listOf("V-00002", "V-00006", "V-00005"), receipts)

      // Índice único de recibos creado.
      val indexCursor = readable.query(
        "SELECT name FROM sqlite_master WHERE type = 'index' AND name = 'index_sales_businessId_receiptNumber'",
      )
      assertTrue(indexCursor.moveToFirst())
      indexCursor.close()

      // Y el índice se cumple: otro V-00002 en el negocio falla.
      val duplicate = runCatching {
        db.openHelper.writableDatabase.execSQL(
          "INSERT INTO sales (businessId, customerId, userId, cashSessionId, receiptNumber, clientRequestId, saleDate, currencyCode, exchangeRateToBase, subtotalBase, discountBase, totalBase, totalOriginal, paidBase, pendingDebtBase, totalCostOfGoodsBase, grossProfitBase, isCreditSale, status, notes, createdAt) " +
            "VALUES (1, NULL, NULL, 1, 'V-00002', 'req-dup', 0, 'CUP', '1.0000', '1', '0', '1', '1', '1', '0', '0', '1', 0, 'CONFIRMED', '', 0)",
        )
      }
      assertTrue(duplicate.isFailure)
    } finally {
      db.close()
      file.delete()
    }
  }
}
