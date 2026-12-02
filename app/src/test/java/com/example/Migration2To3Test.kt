package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AppDatabase
import com.example.data.local.db.Migrations
import com.example.data.local.db.entity.ProductEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal

/**
 * Migración Room 2 → 3 (1.3.15 corregida): quita la columna sobrante
 * `autoUpdatePriceWithRate` de products, sin tocar ningún dato.
 *
 * Las primeras builds de prueba de la 1.3.15 añadían esa columna (la
 * migración 1→2 la creaba y la entidad la tenía). La 1.3.15 final la quitó,
 * pero la base de quien instaló una build de prueba quedó en v2 CON la
 * columna, y Room rechazaba abrirla: la app se cerraba al arrancar.
 * Estos tests reproducen esa base tal cual y comprueban que la 2→3 la abre
 * y deja los datos intactos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Migration2To3Test {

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

  /** ALTERs de la migración 1→2 de las primeras builds de prueba (con la columna sobrante). */
  private val earlyMigration12 = listOf(
    "ALTER TABLE products ADD COLUMN wholesalePricePerSaleUnit TEXT",
    "ALTER TABLE products ADD COLUMN wholesaleMinSaleUnits TEXT",
    "ALTER TABLE products ADD COLUMN usdReferencePrice TEXT",
    "ALTER TABLE products ADD COLUMN autoUpdatePriceWithRate INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE sale_details ADD COLUMN isWholesale INTEGER NOT NULL DEFAULT 0",
  )

  /** ALTERs de la migración 1→2 de la 1.3.15 final (sin la columna sobrante). */
  private val finalMigration12 = listOf(
    "ALTER TABLE products ADD COLUMN wholesalePricePerSaleUnit TEXT",
    "ALTER TABLE products ADD COLUMN wholesaleMinSaleUnits TEXT",
    "ALTER TABLE products ADD COLUMN usdReferencePrice TEXT",
    "ALTER TABLE sale_details ADD COLUMN isWholesale INTEGER NOT NULL DEFAULT 0",
  )

  private fun buildDatabase(
    context: Context,
    file: File,
    version: Int,
    extraSql: List<String>,
    productColumns: String,
    productValues: String,
  ) {
    if (file.exists()) file.delete()
    val db = SQLiteDatabase.openOrCreateDatabase(file, null)
    db.beginTransaction()
    try {
      for (sql in v1Ddl) db.execSQL(sql)
      for (sql in extraSql) db.execSQL(sql)
      db.execSQL(
        "INSERT INTO businesses (id, name, businessType, logoUri, phone, email, address, taxId, primaryCurrency, isActive, createdAt, updatedAt) " +
          "VALUES (1, 'Tienda Prueba', 'Tienda / Bodega', NULL, '', '', '', '', 'CUP', 1, 0, 0)",
      )
      db.execSQL(
        "INSERT INTO sales (id, businessId, customerId, userId, cashSessionId, receiptNumber, clientRequestId, saleDate, currencyCode, exchangeRateToBase, subtotalBase, discountBase, totalBase, totalOriginal, paidBase, pendingDebtBase, totalCostOfGoodsBase, grossProfitBase, isCreditSale, status, notes, createdAt) " +
          "VALUES (1, 1, NULL, NULL, NULL, 'V-00001', 'test-1', 0, 'CUP', '1', '5000', '0', '5000', '5000', '5000', '0', '4000', '1000', 0, 'COMPLETED', '', 0)",
      )
      db.execSQL(
        "INSERT INTO products ($productColumns) VALUES ($productValues)",
      )
      db.execSQL(
        "INSERT INTO sale_details (id, saleId, productId, productNameSnapshot, unitLabel, enteredQuantity, appliedEquivalence, baseQuantityDeducted, returnedBaseQuantity, unitSalePriceBase, historicalUnitCostBase, lineTotalBase, lineCostBase, lineGrossProfitBase) " +
          "VALUES (1, 1, 1, 'Azúcar', 'lb', '10', '453.59237', '4535.9237', '0', '500', '400', '5000', '4000', '1000')",
      )
      db.version = version
      db.setTransactionSuccessful()
    } finally {
      db.endTransaction()
      db.close()
    }
  }

  private fun productColumnNames(db: AppDatabase): List<String> {
    val cursor = db.openHelper.readableDatabase.query("PRAGMA table_info(`products`)")
    val names = mutableListOf<String>()
    val nameIndex = cursor.getColumnIndex("name")
    while (cursor.moveToNext()) names += cursor.getString(nameIndex)
    cursor.close()
    return names
  }

  private fun openMigrated(file: File): AppDatabase =
    Room.databaseBuilder(
      ApplicationProvider.getApplicationContext<Context>(),
      AppDatabase::class.java,
      file.absolutePath,
    )
      .addMigrations(*Migrations.ALL_MIGRATIONS)
      .allowMainThreadQueries()
      .build()

  @Test
  fun `la migracion 2 a 3 abre la base v2 de prueba y quita la columna sobrante`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.cacheDir, "migration-2-to-3-test.db")
    buildDatabase(
      context, file, 2, earlyMigration12,
      "id, businessId, categoryId, name, sku, modality, baseUnit, stockBaseQty, avgCostPerSaleUnit, salePrice, defaultSaleUnit, lowStockThresholdBase, trackInventory, isActive, createdAt, updatedAt, wholesalePricePerSaleUnit, wholesaleMinSaleUnits, usdReferencePrice, autoUpdatePriceWithRate",
      "1, 1, NULL, 'Azúcar', '', 'WEIGHT', 'g', '25000', '400', '500', 'POUND', '0', 1, 1, 0, 0, NULL, NULL, NULL, 1",
    )

    val db = openMigrated(file)
    try {
      // Los datos siguen intactos y la columna sobrante ya no existe.
      val cursor = db.openHelper.readableDatabase.query(
        "SELECT name, stockBaseQty, wholesalePricePerSaleUnit FROM products WHERE id = 1",
      )
      assertTrue(cursor.moveToFirst())
      assertEquals("Azúcar", cursor.getString(0))
      assertEquals("25000", cursor.getString(1))
      assertTrue(cursor.isNull(2))
      cursor.close()

      val columns = productColumnNames(db)
      assertFalse(columns.contains("autoUpdatePriceWithRate"))
      assertTrue(columns.contains("wholesalePricePerSaleUnit"))
      assertTrue(columns.contains("usdReferencePrice"))

      // Y la app ya puede guardar y leer los campos nuevos.
      val newId = db.inventoryDao().insertProduct(
        ProductEntity(
          businessId = 1L,
          name = "Arroz",
          modality = "WEIGHT",
          baseUnit = "g",
          salePrice = BigDecimal("500"),
          defaultSaleUnit = "POUND",
          wholesalePricePerSaleUnit = BigDecimal("470"),
          wholesaleMinSaleUnits = BigDecimal("10"),
          usdReferencePrice = BigDecimal("1.25"),
        ),
      )
      val saved = db.inventoryDao().getProductById(newId)
      assertEquals("Arroz", saved?.name)
      assertEquals(0, BigDecimal("470").compareTo(saved?.wholesalePricePerSaleUnit))
    } finally {
      db.close()
      file.delete()
    }
  }

  @Test
  fun `la migracion 2 a 3 no hace nada si la columna ya no existe`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.cacheDir, "migration-2-to-3-noop-test.db")
    buildDatabase(
      context, file, 2, finalMigration12,
      "id, businessId, categoryId, name, sku, modality, baseUnit, stockBaseQty, avgCostPerSaleUnit, salePrice, defaultSaleUnit, lowStockThresholdBase, trackInventory, isActive, createdAt, updatedAt",
      "1, 1, NULL, 'Azúcar', '', 'WEIGHT', 'g', '25000', '400', '500', 'POUND', '0', 1, 1, 0, 0",
    )

    val db = openMigrated(file)
    try {
      val saved = db.inventoryDao().getProductById(1L)
      assertEquals("Azúcar", saved?.name)
      assertEquals("25000", saved?.stockBaseQty?.toPlainString())
      assertFalse(productColumnNames(db).contains("autoUpdatePriceWithRate"))
    } finally {
      db.close()
      file.delete()
    }
  }

  @Test
  fun `la actualizacion directa de v1 a v3 conserva los datos`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val file = File(context.cacheDir, "migration-1-to-3-test.db")
    buildDatabase(
      context, file, 1, emptyList(),
      "id, businessId, categoryId, name, sku, modality, baseUnit, stockBaseQty, avgCostPerSaleUnit, salePrice, defaultSaleUnit, lowStockThresholdBase, trackInventory, isActive, createdAt, updatedAt",
      "1, 1, NULL, 'Azúcar', '', 'WEIGHT', 'g', '25000', '400', '500', 'POUND', '0', 1, 1, 0, 0",
    )

    val db = openMigrated(file)
    try {
      val saved = db.inventoryDao().getProductById(1L)
      assertEquals("Azúcar", saved?.name)
      assertEquals("25000", saved?.stockBaseQty?.toPlainString())
      assertFalse(productColumnNames(db).contains("autoUpdatePriceWithRate"))
      assertTrue(productColumnNames(db).contains("wholesalePricePerSaleUnit"))
    } finally {
      db.close()
      file.delete()
    }
  }
}
