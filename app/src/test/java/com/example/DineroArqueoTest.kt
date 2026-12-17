package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.money.CashCount
import com.example.data.local.db.AppDatabase
import com.example.data.local.db.entity.CashMovementEntity
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.BusinessRepository
import com.example.data.repository.ConfirmSaleRequest
import com.example.data.repository.FinanceRepository
import com.example.data.repository.InitialBusinessSetupRequest
import com.example.data.repository.InventoryRepository
import com.example.data.repository.ProductModality
import com.example.data.repository.SaleLineInput
import com.example.data.repository.SalePaymentInput
import com.example.data.repository.SaleRepository
import com.example.data.repository.SaveProductRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

/**
 * (DINERO) Arqueo por moneda: el USD físico entra en el esperado y se
 * cuenta por denominación, sin migración (countsText multi-moneda).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DineroArqueoTest {

  private lateinit var db: AppDatabase
  private lateinit var inventoryRepo: InventoryRepository
  private lateinit var saleRepo: SaleRepository
  private lateinit var financeRepo: FinanceRepository
  private var businessId: Long = 0L

  @Before
  fun setUp() { runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val businessRepo = BusinessRepository(db = db, preferences = AppPreferencesDataStore(context))
    inventoryRepo = InventoryRepository(db = db)
    saleRepo = SaleRepository(db = db)
    financeRepo = FinanceRepository(db = db)
    businessId = businessRepo.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Bodega Dinero",
        businessType = "Tienda",
        logoUri = null,
        phone = "",
        email = "",
        address = "",
        primaryCurrency = "CUP",
        secondaryCurrencyCode = "USD",
        secondaryCurrencyRate = BigDecimal("320.00"),
        allowNegativeStock = false,
      ),
    )
  }

  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `conteo por moneda serializa y parsea con compatibilidad vieja`() {
    val counts = mapOf(
      "CUP" to mapOf(1000 to 1, 500 to 2),
      "USD" to mapOf(100 to 1, 20 to 3),
    )
    val text = CashCount.serializeByCurrency(counts)
    assertEquals("CUP:1000=1;500=2|USD:100=1;20=3", text)
    assertEquals(counts, CashCount.parseByCurrency(text))
    // Arqueo viejo sin moneda se lee como CUP.
    assertEquals(
      mapOf("CUP" to mapOf(1000 to 1, 500 to 2)),
      CashCount.parseByCurrency("1000=1;500=2"),
    )
    assertEquals(listOf(100, 50, 20, 10, 5, 2, 1), CashCount.DENOMINATIONS_USD)
  }

  @Test
  fun `esperado por moneda suma movimientos fisicos y venta USD vieja`() {
    fun movement(
      type: String,
      physical: Boolean,
      currency: String,
      original: String,
      base: String,
      description: String = "",
    ) = CashMovementEntity(
      businessId = 1L,
      cashSessionId = 1L,
      movementType = type,
      affectsPhysicalCash = physical,
      currencyCode = currency,
      originalAmount = BigDecimal(original),
      exchangeRateToBase = if (currency == "USD") BigDecimal("320") else BigDecimal.ONE,
      signedAmountBase = BigDecimal(base),
      description = description,
    )
    val expected = CashCount.expectedByCurrency(
      listOf(
        movement("OPENING", true, "CUP", "1000", "1000"),
        movement("SALE_CASH", true, "USD", "10", "3200"),
        // Venta USD vieja marcada como transferencia no física.
        movement("SALE_TRANSFER", false, "USD", "5", "1600", "Venta V-00001 (USD)"),
        movement("SALE_TRANSFER", false, "CUP", "500", "500", "Venta V-00002 (TRANSFER)"),
        movement("REFUND_CASH", true, "USD", "2", "-640"),
      ),
      primaryCurrency = "CUP",
    )
    assertEquals(0, BigDecimal("1000").compareTo(expected.getValue("CUP").expectedOriginal))
    assertEquals(0, BigDecimal("13").compareTo(expected.getValue("USD").expectedOriginal))
    assertEquals(0, BigDecimal("4160").compareTo(expected.getValue("USD").expectedBase))
  }

  @Test
  fun `cierre contando CUP y USD cuadra sin diferencia`() = runBlocking {
    val sessionId = financeRepo.openCashSession(businessId, BigDecimal("1000.00"))
    val productId = inventoryRepo.saveProduct(
      SaveProductRequest(
        businessId = businessId,
        categoryId = null,
        name = "Café",
        sku = "CAF",
        modality = ProductModality.UNIT,
        defaultSaleUnit = "UNIT",
        salePrice = BigDecimal("3200.00"),
        avgCostPerSaleUnit = BigDecimal("2000.00"),
        initialStockEnteredQty = BigDecimal("5"),
        initialStockUnitLabel = "u",
        initialStockFactorToBase = BigDecimal.ONE,
      ),
    )
    // Venta cobrada con 10 USD físicos (3200 CUP a 320).
    saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        payments = listOf(
          SalePaymentInput("USD", "USD", BigDecimal("10.00"), BigDecimal("320.0000")),
        ),
        lines = listOf(SaleLineInput(productId, "Café", "u", BigDecimal("1"), BigDecimal.ONE)),
      ),
    )
    // Esperado CUP sigue en 1000: el USD no lo infla.
    val open = financeRepo.observeOpenCashSession(businessId).first()!!
    assertEquals(0, BigDecimal("1000.00").compareTo(open.expectedCashBase))

    val closed = financeRepo.closeCashSessionWithCounts(
      businessId = businessId,
      sessionId = sessionId,
      countsByCurrency = mapOf(
        "CUP" to mapOf(1000 to 1),
        "USD" to mapOf(10 to 1),
      ),
    )
    // Esperado total equivalente: 1000 CUP + 10 USD×320 = 4200.
    assertEquals(0, BigDecimal("4200.00").compareTo(closed.expectedCashBase))
    assertEquals(0, BigDecimal("4200.00").compareTo(closed.countedCashBase!!))
    assertEquals(0, BigDecimal.ZERO.compareTo(closed.differenceBase!!))

    val counts = financeRepo.observeCashCountsForSession(sessionId).first()
    assertEquals(1, counts.size)
    assertEquals(
      mapOf("CUP" to mapOf(1000 to 1), "USD" to mapOf(10 to 1)),
      CashCount.parseByCurrency(counts.single().countsText),
    )
    assertTrue(counts.single().countsText.contains("USD:10=1"))
  }

  @Test
  fun `cierre sin contar el USD muestra el faltante`() = runBlocking {
    val sessionId = financeRepo.openCashSession(businessId, BigDecimal("1000.00"))
    val productId = inventoryRepo.saveProduct(
      SaveProductRequest(
        businessId = businessId,
        categoryId = null,
        name = "Café",
        sku = "CAF",
        modality = ProductModality.UNIT,
        defaultSaleUnit = "UNIT",
        salePrice = BigDecimal("3200.00"),
        avgCostPerSaleUnit = BigDecimal("2000.00"),
        initialStockEnteredQty = BigDecimal("5"),
        initialStockUnitLabel = "u",
        initialStockFactorToBase = BigDecimal.ONE,
      ),
    )
    saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        payments = listOf(
          SalePaymentInput("USD", "USD", BigDecimal("10.00"), BigDecimal("320.0000")),
        ),
        lines = listOf(SaleLineInput(productId, "Café", "u", BigDecimal("1"), BigDecimal.ONE)),
      ),
    )
    // Solo se cuenta el CUP: faltan los 3200 equivalentes del USD.
    val closed = financeRepo.closeCashSessionWithCount(
      businessId = businessId,
      sessionId = sessionId,
      counts = mapOf(1000 to 1),
    )
    assertEquals(0, BigDecimal("-3200.00").compareTo(closed.differenceBase!!))
  }
}
