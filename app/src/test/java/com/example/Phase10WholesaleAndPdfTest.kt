package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.receipt.ReceiptFormatter
import com.example.data.local.db.AppDatabase
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.BusinessRepository
import com.example.data.repository.ConfirmSaleRequest
import com.example.data.repository.FinanceRepository
import com.example.data.repository.InitialBusinessSetupRequest
import com.example.data.repository.InventoryRepository
import com.example.data.repository.PresentationDraft
import com.example.data.repository.ProductModality
import com.example.data.repository.SaleLineInput
import com.example.data.repository.SalePaymentInput
import com.example.data.repository.SaleRepository
import com.example.data.repository.SaveProductRequest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

/**
 * 1.3.15 de punta a punta: venta mayorista y venta por saco a través de
 * confirmSale, con el precio, el distintivo y el descuento de stock
 * correctos, y el comprobante de texto con la marca de mayorista.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase10WholesaleAndPdfTest {

  private lateinit var context: Context
  private lateinit var db: AppDatabase
  private lateinit var businessRepo: BusinessRepository
  private lateinit var inventoryRepo: InventoryRepository
  private lateinit var saleRepo: SaleRepository
  private lateinit var financeRepo: FinanceRepository
  private var businessId: Long = 0L

  @Before
  fun setUp() {
    runBlocking {
      context = ApplicationProvider.getApplicationContext()
      db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
      val prefs = AppPreferencesDataStore(context)
      businessRepo = BusinessRepository(db = db, preferences = prefs)
      inventoryRepo = InventoryRepository(db = db)
      saleRepo = SaleRepository(db = db)
      financeRepo = FinanceRepository(db = db)

      businessId = businessRepo.completeInitialSetup(
        InitialBusinessSetupRequest(
          businessName = "Maná Shop",
          businessType = "Tienda / Bodega",
          logoUri = null,
          phone = "555-1234",
          email = "",
          address = "Calle 10 #45",
          primaryCurrency = "CUP",
          secondaryCurrencyCode = "USD",
          secondaryCurrencyRate = BigDecimal("380.00"),
          allowNegativeStock = false,
        ),
      )
      financeRepo.openCashSession(businessId, BigDecimal.ZERO, "Caja de pruebas")
    }
  }

  @After
  fun tearDown() {
    db.close()
  }

  private suspend fun saveSugar(): Long = inventoryRepo.saveProduct(
    SaveProductRequest(
      businessId = businessId,
      categoryId = null,
      name = "Azúcar",
      sku = "AZU-1",
      modality = ProductModality.WEIGHT,
      defaultSaleUnit = "POUND",
      salePrice = BigDecimal("500.00"),
      avgCostPerSaleUnit = BigDecimal("400.00"),
      initialStockEnteredQty = BigDecimal("100"),
      initialStockUnitLabel = "lb",
      initialStockFactorToBase = BigDecimal("453.59237"),
      wholesalePricePerSaleUnit = BigDecimal("470"),
      wholesaleMinSaleUnits = BigDecimal("10"),
      presentations = listOf(
        PresentationDraft(
          name = "Saco",
          baseUnitsPerPresentation = BigDecimal("25000"),
          salePrice = BigDecimal("25904.32"),
        ),
      ),
    ),
  )

  private fun cashPayment(amount: BigDecimal) = listOf(
    SalePaymentInput(
      paymentMethod = "CASH",
      currencyCode = "CUP",
      originalAmount = amount,
      exchangeRateToBase = BigDecimal("1.0000"),
    ),
  )

  @Test
  fun `12 libras se cobran a 470 mayorista, quedan marcadas y descuentan 5443,1084 g`() = runBlocking {
    val sugarId = saveSugar()

    val saleId = saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        clientRequestId = "req-mayorista-12",
        payments = cashPayment(BigDecimal("5640.00")),
        lines = listOf(
          SaleLineInput(
            productId = sugarId,
            productName = "Azúcar",
            unitLabel = "lb",
            enteredQuantity = BigDecimal("12"),
            conversionFactorToBase = BigDecimal("453.59237"),
            isWholesale = true,
            wholesalePricePerSaleUnit = BigDecimal("470"),
            effectiveSalePrice = BigDecimal("500"),
          ),
        ),
      ),
    )

    val sale = db.saleDao().getSaleById(saleId)!!
    assertEquals(0, BigDecimal("5640.00").compareTo(sale.totalBase))
    val details = db.saleDao().getSaleDetails(saleId)
    assertEquals(1, details.size)
    assertTrue(details[0].isWholesale)
    assertEquals(0, BigDecimal("470.00").compareTo(details[0].unitSalePriceBase))

    // 100 lb = 45 359.2370 g; menos 12 lb (5 443.1084 g) = 39 916.1286 g.
    val sugar = db.inventoryDao().getProductById(sugarId)!!
    assertEquals(0, BigDecimal("39916.1286").compareTo(sugar.stockBaseQty))

    // El comprobante de texto marca la línea como mayorista.
    val business = db.businessConfigDao().getBusinessById(businessId)
    val receipt = ReceiptFormatter.buildTextReceipt(
      business = business,
      sale = sale,
      details = details,
      payments = emptyList(),
      customerName = null,
    )
    assertTrue(receipt.contains("(Mayorista)"))
  }

  @Test
  fun `9 libras se cobran a 500 minorista y no quedan marcadas`() = runBlocking {
    val sugarId = saveSugar()

    val saleId = saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        clientRequestId = "req-minorista-9",
        payments = cashPayment(BigDecimal("4500.00")),
        lines = listOf(
          SaleLineInput(
            productId = sugarId,
            productName = "Azúcar",
            unitLabel = "lb",
            enteredQuantity = BigDecimal("9"),
            conversionFactorToBase = BigDecimal("453.59237"),
            isWholesale = false,
            effectiveSalePrice = BigDecimal("500"),
          ),
        ),
      ),
    )

    val sale = db.saleDao().getSaleById(saleId)!!
    assertEquals(0, BigDecimal("4500.00").compareTo(sale.totalBase))
    val details = db.saleDao().getSaleDetails(saleId)
    assertFalse(details[0].isWholesale)
  }

  @Test
  fun `1 saco se cobra a 25904,32 y descuenta exactamente 25000 g sin stock fantasma`() = runBlocking {
    val sugarId = saveSugar()

    val saleId = saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        clientRequestId = "req-saco-1",
        payments = cashPayment(BigDecimal("25904.32")),
        lines = listOf(
          SaleLineInput(
            productId = sugarId,
            productName = "Azúcar",
            unitLabel = "Saco",
            enteredQuantity = BigDecimal.ONE,
            conversionFactorToBase = BigDecimal("25000"),
            overrideUnitSalePriceBase = BigDecimal("25904.32"),
            effectiveSalePrice = BigDecimal("500"),
          ),
        ),
      ),
    )

    val sale = db.saleDao().getSaleById(saleId)!!
    assertEquals(0, BigDecimal("25904.32").compareTo(sale.totalBase))
    val details = db.saleDao().getSaleDetails(saleId)
    assertEquals(0, BigDecimal("25904.32").compareTo(details[0].unitSalePriceBase))

    // 45 359.2370 g − 25 000 g exactos = 20 359.2370 g (ni un gramo fantasma).
    val sugar = db.inventoryDao().getProductById(sugarId)!!
    assertEquals(0, BigDecimal("20359.2370").compareTo(sugar.stockBaseQty))
  }
}
