package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.money.MoneyMath
import com.example.core.pdf.ReportPdfModel
import com.example.core.receipt.ReceiptFormatter
import com.example.data.local.db.AppDatabase
import com.example.data.local.db.entity.SaleEntity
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
import java.util.UUID

/**
 * (DINERO) Numeración de recibos con hueco, tolerancia de un centavo,
 * «Atendido por» y devoluciones/anulaciones por el método original.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DineroVentasTest {

  private lateinit var db: AppDatabase
  private lateinit var businessRepo: BusinessRepository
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
    businessRepo = BusinessRepository(db = db, preferences = AppPreferencesDataStore(context))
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
    financeRepo.openCashSession(businessId, BigDecimal("1000.00"))
  }

  }

  @After
  fun tearDown() {
    db.close()
  }

  private suspend fun createCafe(): Long = inventoryRepo.saveProduct(
    SaveProductRequest(
      businessId = businessId,
      categoryId = null,
      name = "Café",
      sku = "CAF",
      modality = ProductModality.UNIT,
      defaultSaleUnit = "UNIT",
      salePrice = BigDecimal("500.00"),
      avgCostPerSaleUnit = BigDecimal("300.00"),
      initialStockEnteredQty = BigDecimal("20"),
      initialStockUnitLabel = "u",
      initialStockFactorToBase = BigDecimal.ONE,
    ),
  )

  private suspend fun sale(
    productId: Long,
    qty: String,
    payments: List<SalePaymentInput>,
    customerId: Long? = null,
    userId: Long? = null,
  ): Long = saleRepo.confirmSale(
    ConfirmSaleRequest(
      businessId = businessId,
      customerId = customerId,
      userId = userId,
      payments = payments,
      lines = listOf(SaleLineInput(productId, "Café", "u", BigDecimal(qty), BigDecimal.ONE)),
    ),
  )

  private suspend fun openSession() = financeRepo.observeOpenCashSession(businessId).first()!!

  @Test
  fun `hueco en la numeracion no bloquea la venta siguiente`() = runBlocking {
    // Recibos V-00001 y V-00003 (hueco en el 2): con count+1 la
    // siguiente venta intentaba V-00003 y chocaba con el índice único.
    for (receipt in listOf("V-00001", "V-00003")) {
      db.saleDao().insertSale(
        SaleEntity(
          businessId = businessId,
          receiptNumber = receipt,
          clientRequestId = UUID.randomUUID().toString(),
          subtotalBase = MoneyMath.ZERO,
          totalBase = MoneyMath.ZERO,
          totalOriginal = MoneyMath.ZERO,
          paidBase = MoneyMath.ZERO,
          totalCostOfGoodsBase = MoneyMath.ZERO,
          grossProfitBase = MoneyMath.ZERO,
        ),
      )
    }
    val cafeId = createCafe()
    val saleId = sale(
      cafeId, "1",
      listOf(SalePaymentInput("CASH", "CUP", BigDecimal("500.00"), BigDecimal.ONE)),
    )
    assertEquals("V-00004", db.saleDao().getSaleById(saleId)!!.receiptNumber)
    assertEquals("V-00001", SaleRepository.nextReceiptNumber(0))
    assertEquals("V-100000", SaleRepository.nextReceiptNumber(99999))
  }

  @Test
  fun `pago un centavo por debajo no deja deuda ni exige cliente`() = runBlocking {
    val cafeId = createCafe()
    val saleId = sale(
      cafeId, "1",
      listOf(SalePaymentInput("CASH", "CUP", BigDecimal("499.99"), BigDecimal.ONE)),
    )
    val saved = db.saleDao().getSaleById(saleId)!!
    assertEquals(0, BigDecimal.ZERO.compareTo(saved.pendingDebtBase))
    assertEquals(0, BigDecimal("500.00").compareTo(saved.paidBase))
    assertTrue(!saved.isCreditSale)
  }

  @Test
  fun `comprobante muestra atendido por nombre y rol en texto y PDF`() = runBlocking {
    val cafeId = createCafe()
    val user = db.securityDao().observeAllUsers(businessId).first().first()
    val saleId = sale(
      cafeId, "1",
      listOf(SalePaymentInput("CASH", "CUP", BigDecimal("500.00"), BigDecimal.ONE)),
      userId = user.id,
    )
    val withDetails = saleRepo.getSaleWithDetails(saleId)!!
    val label = withDetails.attendedByLabel!!
    assertTrue(label.startsWith(user.fullName))
    assertTrue(label.contains("("))

    val text = ReceiptFormatter.buildTextReceipt(
      business = null,
      sale = withDetails.sale,
      details = withDetails.details,
      payments = withDetails.payments,
      customerName = null,
      attendedByLabel = label,
    )
    assertTrue(text.contains("Atendido por: $label"))

    val pdf = ReportPdfModel.buildReceipt(
      business = null,
      sale = withDetails.sale,
      details = withDetails.details,
      payments = withDetails.payments,
      customerName = null,
      attendedByLabel = label,
    )
    assertTrue(pdf.headerLines.any { it == "Atendido por: $label" })
  }

  @Test
  fun `devolucion de venta por transferencia no saca efectivo del cajon`() = runBlocking {
    val cafeId = createCafe()
    val saleId = sale(
      cafeId, "2",
      listOf(SalePaymentInput("TRANSFER", "CUP", BigDecimal("1000.00"), BigDecimal.ONE)),
    )
    assertEquals(0, BigDecimal("1000.00").compareTo(openSession().expectedCashBase))

    val detailId = db.saleDao().getSaleDetails(saleId).first().id
    saleRepo.returnSaleItem(businessId, saleId, detailId, BigDecimal("1"), "Devolución")

    val session = openSession()
    assertEquals(0, BigDecimal("1000.00").compareTo(session.expectedCashBase))
    assertEquals(0, BigDecimal.ZERO.compareTo(session.totalCashRefundsBase))
    val movements = db.financeDao().observeAllCashMovements(businessId).first()
    assertTrue(
      movements.any {
        it.movementType == "REFUND_TRANSFER" && !it.affectsPhysicalCash &&
          it.signedAmountBase.compareTo(BigDecimal("-500.00")) == 0
      },
    )
  }

  @Test
  fun `devolucion de venta en USD devuelve USD y no infla el esperado CUP`() = runBlocking {
    val cafeId = createCafe()
    // 2 u = 1000 CUP pagados con 3.125 USD a 320.
    val saleId = sale(
      cafeId, "2",
      listOf(SalePaymentInput("USD", "USD", BigDecimal("3.13"), MoneyMath.exactForeignRate(BigDecimal("1000.00"), BigDecimal("3.13")))),
    )
    // El USD físico no suma al esperado en CUP (apertura 1000).
    assertEquals(0, BigDecimal("1000.00").compareTo(openSession().expectedCashBase))

    val detailId = db.saleDao().getSaleDetails(saleId).first().id
    saleRepo.returnSaleItem(businessId, saleId, detailId, BigDecimal("1"), "Devolución")

    assertEquals(0, BigDecimal("1000.00").compareTo(openSession().expectedCashBase))
    val movements = db.financeDao().observeAllCashMovements(businessId).first()
    val refund = movements.first { it.referenceType == "SALE_RETURN" }
    assertEquals("USD", refund.currencyCode)
    assertTrue(refund.affectsPhysicalCash)
    assertEquals(0, BigDecimal("-500.00").compareTo(refund.signedAmountBase))
  }

  @Test
  fun `anular venta mixta con abono por transferencia reversa cada metodo`() = runBlocking {
    val cafeId = createCafe()
    val customerId = financeRepo.saveCustomer(businessId = businessId, name = "Marta")
    // Venta 1000: 400 efectivo, 600 a crédito; abono 600 por transferencia.
    val saleId = sale(
      cafeId, "2",
      listOf(SalePaymentInput("CASH", "CUP", BigDecimal("400.00"), BigDecimal.ONE)),
      customerId = customerId,
    )
    val debt = db.financeDao().getDebtsForCustomerSync(businessId, customerId).single()
    financeRepo.collectCustomerDebt(businessId, debt.id, BigDecimal("600.00"), "CUP", BigDecimal.ONE, "TRANSFER")
    assertEquals(0, BigDecimal("1400.00").compareTo(openSession().expectedCashBase))

    saleRepo.annulSale(businessId, saleId, "Anulación")

    // Solo salen del cajón los 400 en efectivo; la transferencia se reversa aparte.
    assertEquals(0, BigDecimal("1000.00").compareTo(openSession().expectedCashBase))
    val movements = db.financeDao().observeAllCashMovements(businessId).first()
    assertTrue(
      movements.any {
        it.movementType == "SALE_ANNUL_TRANSFER" &&
          it.signedAmountBase.compareTo(BigDecimal("-600.00")) == 0
      },
    )
    assertTrue(
      movements.any {
        it.movementType == "REFUND_CASH" && it.referenceType == "SALE_ANNUL" &&
          it.signedAmountBase.compareTo(BigDecimal("-400.00")) == 0
      },
    )
  }
}
