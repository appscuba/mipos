package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AppDatabase
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.BusinessRepository
import com.example.data.repository.CashAdjustmentType
import com.example.data.repository.ConfirmPurchaseRequest
import com.example.data.repository.ConfirmSaleRequest
import com.example.data.repository.FinanceRepository
import com.example.data.repository.InitialBusinessSetupRequest
import com.example.data.repository.InventoryRepository
import com.example.data.repository.ProductModality
import com.example.data.repository.PurchaseLineInput
import com.example.data.repository.PurchaseRepository
import com.example.data.repository.ReportPeriodPreset
import com.example.data.repository.ReportsRepository
import com.example.data.repository.SaleLineInput
import com.example.data.repository.SalePaymentInput
import com.example.data.repository.SaleRepository
import com.example.data.repository.SaveProductRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

/**
 * Regresión de caja/dinero de la v1.3.21 (auditoría sobre la 1.3.19).
 * Cada test abre su propia caja y verifica el efectivo esperado, los
 * acumulados de la sesión y los movimientos generados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CashAuditV1321Test {

  private lateinit var context: Context
  private lateinit var db: AppDatabase
  private lateinit var prefs: AppPreferencesDataStore
  private lateinit var businessRepo: BusinessRepository
  private lateinit var inventoryRepo: InventoryRepository
  private lateinit var saleRepo: SaleRepository
  private lateinit var financeRepo: FinanceRepository
  private lateinit var purchaseRepo: PurchaseRepository
  private lateinit var reportsRepo: ReportsRepository
  private var businessId: Long = 0L

  @Before
  fun setUp() = runBlocking {
    context = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    prefs = AppPreferencesDataStore(context)
    businessRepo = BusinessRepository(db = db, preferences = prefs)
    inventoryRepo = InventoryRepository(db = db)
    saleRepo = SaleRepository(db = db)
    financeRepo = FinanceRepository(db = db)
    purchaseRepo = PurchaseRepository(db = db)
    reportsRepo = ReportsRepository(db = db)

    businessId = businessRepo.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Bodega Caja 1321",
        businessType = "Tienda",
        logoUri = null,
        phone = "555-1234",
        email = "",
        address = "Centro",
        primaryCurrency = "CUP",
        secondaryCurrencyCode = "USD",
        secondaryCurrencyRate = BigDecimal("320.00"),
        allowNegativeStock = false,
      ),
    )
  }

  @After
  fun tearDown() {
    db.close()
  }

  private suspend fun createCafe(stock: BigDecimal = BigDecimal("10")): Long =
    inventoryRepo.saveProduct(
      SaveProductRequest(
        businessId = businessId,
        categoryId = null,
        name = "Café",
        sku = "CAF",
        modality = ProductModality.UNIT,
        defaultSaleUnit = "UNIT",
        salePrice = BigDecimal("500.00"),
        avgCostPerSaleUnit = BigDecimal("300.00"),
        initialStockEnteredQty = stock,
        initialStockUnitLabel = "u",
        initialStockFactorToBase = BigDecimal.ONE,
      ),
    )

  private suspend fun createArrozSinStock(): Long =
    inventoryRepo.saveProduct(
      SaveProductRequest(
        businessId = businessId,
        categoryId = null,
        name = "Arroz",
        sku = "ARR",
        modality = ProductModality.UNIT,
        defaultSaleUnit = "UNIT",
        salePrice = BigDecimal("550.00"),
        avgCostPerSaleUnit = BigDecimal.ZERO,
        initialStockEnteredQty = BigDecimal.ZERO,
        initialStockUnitLabel = "u",
        initialStockFactorToBase = BigDecimal.ONE,
      ),
    )

  private suspend fun openSession(opening: BigDecimal): Long =
    financeRepo.openCashSession(businessId, opening)

  private suspend fun openSession(): CashSessionState =
    CashSessionState(financeRepo.observeOpenCashSession(businessId).first()!!)

  private suspend fun cashSale(productId: Long, qty: BigDecimal, method: String = "CASH"): Long =
    saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        payments = listOf(SalePaymentInput(method, "CUP", BigDecimal("500.00").multiply(qty), BigDecimal.ONE)),
        lines = listOf(SaleLineInput(productId, "Café", "u", qty, BigDecimal.ONE)),
      ),
    )

  @Test
  fun `H1 compra en efectivo descuenta la caja y abono a proveedor tambien`() = runBlocking {
    val arrozId = createArrozSinStock()
    val supplierId = purchaseRepo.saveSupplier(businessId = businessId, name = "Importadora Caribe")
    openSession(BigDecimal("5000.00"))

    // Compra 10 u a 100 CUP, paga 1000 en efectivo -> caja 4000
    purchaseRepo.confirmPurchase(
      ConfirmPurchaseRequest(
        businessId = businessId,
        supplierId = null,
        invoiceNumber = "FAC-1",
        currencyCode = "CUP",
        exchangeRateToBase = BigDecimal("1.0000"),
        paidAmountOriginal = BigDecimal("1000.00"),
        paymentMethod = "CASH",
        lines = listOf(
          PurchaseLineInput(arrozId, "Arroz", "u", BigDecimal("10"), BigDecimal.ONE, BigDecimal("100.00")),
        ),
      ),
    )
    var session = openSession()
    assertEquals(0, BigDecimal("4000.00").compareTo(session.expectedCashBase))
    assertEquals(0, BigDecimal("1000.00").compareTo(session.totalCashPurchasesBase))
    assertEquals(0, BigDecimal("100.0000").compareTo(db.inventoryDao().getProductById(arrozId)!!.avgCostPerSaleUnit))

    // Compra a crédito 10 u a 200 CUP (2000) sin pagar -> la caja no se mueve
    val creditId = purchaseRepo.confirmPurchase(
      ConfirmPurchaseRequest(
        businessId = businessId,
        supplierId = supplierId,
        invoiceNumber = "FAC-2",
        currencyCode = "CUP",
        exchangeRateToBase = BigDecimal("1.0000"),
        paidAmountOriginal = BigDecimal.ZERO,
        paymentMethod = "CASH",
        lines = listOf(
          PurchaseLineInput(arrozId, "Arroz", "u", BigDecimal("10"), BigDecimal.ONE, BigDecimal("200.00")),
        ),
      ),
    )
    session = openSession()
    assertEquals(0, BigDecimal("4000.00").compareTo(session.expectedCashBase))

    // Abono en efectivo de 500 a esa deuda -> caja 3500
    val debt = db.purchaseDao().getDebtByReference("PURCHASE", creditId)!!
    purchaseRepo.paySupplierDebt(
      businessId = businessId,
      debtId = debt.id,
      amountOriginal = BigDecimal("500.00"),
      currencyCode = "CUP",
      exchangeRateToBase = BigDecimal.ONE,
      paymentMethod = "CASH",
    )
    session = openSession()
    assertEquals(0, BigDecimal("3500.00").compareTo(session.expectedCashBase))
    assertEquals(0, BigDecimal("1500.00").compareTo(session.totalCashPurchasesBase))
    assertEquals("PARTIAL", db.purchaseDao().getDebtById(debt.id)!!.status)

    val movements = db.financeDao().observeAllCashMovements(businessId).first()
    assertTrue(movements.any { it.movementType == "PURCHASE_CASH" && it.signedAmountBase.compareTo(BigDecimal("-1000.00")) == 0 })
    assertTrue(movements.any { it.movementType == "SUPPLIER_PAYMENT_CASH" && it.signedAmountBase.compareTo(BigDecimal("-500.00")) == 0 })
  }

  @Test
  fun `H1 compra en efectivo sin caja abierta falla en voz alta`() = runBlocking {
    val arrozId = createArrozSinStock()
    var failed = false
    try {
      purchaseRepo.confirmPurchase(
        ConfirmPurchaseRequest(
          businessId = businessId,
          supplierId = null,
          invoiceNumber = "FAC-SIN-CAJA",
          currencyCode = "CUP",
          exchangeRateToBase = BigDecimal("1.0000"),
          paidAmountOriginal = BigDecimal("1000.00"),
          paymentMethod = "CASH",
          lines = listOf(
            PurchaseLineInput(arrozId, "Arroz", "u", BigDecimal("10"), BigDecimal.ONE, BigDecimal("100.00")),
          ),
        ),
      )
    } catch (_: IllegalStateException) {
      failed = true
    }
    assertTrue(failed)
    // La compra no quedó registrada: ni stock ni pago fantasma.
    assertEquals(0, BigDecimal.ZERO.compareTo(db.inventoryDao().getProductById(arrozId)!!.stockBaseQty))

    // La misma compra por transferencia no necesita caja y sí pasa.
    purchaseRepo.confirmPurchase(
      ConfirmPurchaseRequest(
        businessId = businessId,
        supplierId = null,
        invoiceNumber = "FAC-TRANSF",
        currencyCode = "CUP",
        exchangeRateToBase = BigDecimal("1.0000"),
        paidAmountOriginal = BigDecimal("1000.00"),
        paymentMethod = "TRANSFER",
        lines = listOf(
          PurchaseLineInput(arrozId, "Arroz", "u", BigDecimal("10"), BigDecimal.ONE, BigDecimal("100.00")),
        ),
      ),
    )
    assertEquals(0, BigDecimal("10").compareTo(db.inventoryDao().getProductById(arrozId)!!.stockBaseQty))
  }

  @Test
  fun `H2 devolucion parcial sobrevive al cierre de caja`() = runBlocking {
    val cafeId = createCafe()
    val sessionId = openSession(BigDecimal("1000.00"))

    // Venta en efectivo 2 u x 500 = 1000 -> caja 2000
    val saleId = cashSale(cafeId, BigDecimal("2"))
    assertEquals(0, BigDecimal("2000.00").compareTo(openSession().expectedCashBase))

    // Devolver 1 u -> reembolso 500, caja 1500
    val detailId = db.saleDao().getSaleDetails(saleId).first().id
    saleRepo.returnSaleItem(businessId, saleId, detailId, BigDecimal("1"), "Cliente arrepentido")
    var session = openSession()
    assertEquals(0, BigDecimal("1500.00").compareTo(session.expectedCashBase))
    assertEquals(0, BigDecimal("500.00").compareTo(session.totalCashRefundsBase))
    assertEquals(0, BigDecimal("1000.00").compareTo(session.totalCashSalesBase))
    assertEquals(0, BigDecimal("500.00").compareTo(db.saleDao().getSaleById(saleId)!!.paidBase))

    // Cerrar contando 1500: el esperado NO vuelve a 2000, diferencia 0
    val closed = financeRepo.closeCashSession(businessId, sessionId, BigDecimal("1500.00"), "Cierre exacto")
    assertEquals("CLOSED", closed.status)
    assertEquals(0, BigDecimal("1500.00").compareTo(closed.expectedCashBase))
    assertEquals(0, BigDecimal("500.00").compareTo(closed.totalCashRefundsBase))
    assertEquals(0, BigDecimal.ZERO.compareTo(closed.differenceBase!!))
  }

  @Test
  fun `H3 anular venta devuelve efectivo y transferencia y limpia reportes`() = runBlocking {
    val cafeId = createCafe()
    openSession(BigDecimal("1000.00"))

    // Venta A en efectivo 1000 y venta B por transferencia 500
    val saleA = cashSale(cafeId, BigDecimal("2"), "CASH")
    val saleB = cashSale(cafeId, BigDecimal("1"), "TRANSFER")
    val receiptA = db.saleDao().getSaleById(saleA)!!.receiptNumber
    val receiptB = db.saleDao().getSaleById(saleB)!!.receiptNumber
    assertTrue(receiptA != receiptB)

    var session = openSession()
    assertEquals(0, BigDecimal("2000.00").compareTo(session.expectedCashBase))
    assertEquals(0, BigDecimal("500.00").compareTo(session.totalTransferSalesBase))

    // Anular A: el efectivo vuelve al cliente, caja 1000
    saleRepo.annulSale(businessId, saleA, "Error de cobro")
    session = openSession()
    assertEquals(0, BigDecimal("1000.00").compareTo(session.expectedCashBase))
    assertEquals(0, BigDecimal("1000.00").compareTo(session.totalCashRefundsBase))
    assertEquals(0, BigDecimal("1000.00").compareTo(session.totalCashSalesBase))
    val annulledA = db.saleDao().getSaleById(saleA)!!
    assertEquals("ANNULLED", annulledA.status)
    assertEquals(0, BigDecimal.ZERO.compareTo(annulledA.paidBase))

    // Anular B: la transferencia se reversa sin tocar el cajón
    saleRepo.annulSale(businessId, saleB, "Error de cobro")
    session = openSession()
    assertEquals(0, BigDecimal("1000.00").compareTo(session.expectedCashBase))
    assertEquals(0, BigDecimal.ZERO.compareTo(session.totalTransferSalesBase))

    // Stock restaurado completo y movimientos de reversión auditables
    assertEquals(0, BigDecimal("10").compareTo(db.inventoryDao().getProductById(cafeId)!!.stockBaseQty))
    val movements = db.financeDao().observeAllCashMovements(businessId).first()
    assertTrue(movements.any { it.movementType == "REFUND_CASH" && it.referenceType == "SALE_ANNUL" })
    assertTrue(movements.any { it.movementType == "SALE_ANNUL_TRANSFER" })

    // Reportes: ninguna de las dos ventas cuenta ya (ni totales ni pagos)
    val (start, end) = ReportsRepository.dateRangeForPreset(ReportPeriodPreset.ALL)
    val report = reportsRepo.observeReport(businessId, start, end).first()
    assertEquals(0, report.salesCount)
    assertEquals(0, BigDecimal.ZERO.compareTo(report.netSalesBase))
    assertNull(report.paymentMethodTotals["CASH"])
    assertNull(report.paymentMethodTotals["TRANSFER"])
  }

  @Test
  fun `H3 anular venta a credito con abono en efectivo devuelve tambien el abono`() = runBlocking {
    val cafeId = createCafe()
    val customerId = financeRepo.saveCustomer(businessId = businessId, name = "Marta Ruiz")
    openSession(BigDecimal("1000.00"))

    // Venta a crédito 1000 (2 u) y abono en efectivo de 400 -> caja 1400
    val saleId = saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        customerId = customerId,
        payments = emptyList(),
        lines = listOf(SaleLineInput(cafeId, "Café", "u", BigDecimal("2"), BigDecimal.ONE)),
      ),
    )
    val debt = db.financeDao().getDebtsForCustomerSync(businessId, customerId).single()
    financeRepo.collectCustomerDebt(businessId, debt.id, BigDecimal("400.00"), "CUP", BigDecimal.ONE, "CASH")
    assertEquals(0, BigDecimal("1400.00").compareTo(openSession().expectedCashBase))

    // Anular: se devuelven los 400 cobrados, la deuda se cancela
    saleRepo.annulSale(businessId, saleId, "Venta cancelada")
    assertEquals(0, BigDecimal("1000.00").compareTo(openSession().expectedCashBase))
    assertEquals("ANNULLED", db.financeDao().getDebtById(debt.id)!!.status)
    assertEquals(0, BigDecimal.ZERO.compareTo(db.financeDao().getCustomerById(customerId)!!.debtBalanceBase))
    assertEquals(0, BigDecimal("10").compareTo(db.inventoryDao().getProductById(cafeId)!!.stockBaseQty))
  }

  @Test
  fun `M1 cobro en efectivo sin caja falla y con caja suma al arqueo`() = runBlocking {
    val cafeId = createCafe()
    val customerId = financeRepo.saveCustomer(businessId = businessId, name = "Luis Gómez")
    val sessionId = openSession(BigDecimal("1000.00"))
    saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        customerId = customerId,
        payments = emptyList(),
        lines = listOf(SaleLineInput(cafeId, "Café", "u", BigDecimal("2"), BigDecimal.ONE)),
      ),
    )
    val debt = db.financeDao().getDebtsForCustomerSync(businessId, customerId).single()
    financeRepo.closeCashSession(businessId, sessionId, BigDecimal("1000.00"), "Cierre del día")

    var failed = false
    try {
      financeRepo.collectCustomerDebt(businessId, debt.id, BigDecimal("400.00"), "CUP", BigDecimal.ONE, "CASH")
    } catch (_: IllegalStateException) {
      failed = true
    }
    assertTrue(failed)
    assertEquals("OPEN", db.financeDao().getDebtById(debt.id)!!.status)

    // Con caja nueva abierta el mismo cobro sí entra al arqueo
    openSession(BigDecimal.ZERO)
    financeRepo.collectCustomerDebt(businessId, debt.id, BigDecimal("400.00"), "CUP", BigDecimal.ONE, "CASH")
    assertEquals(0, BigDecimal("400.00").compareTo(openSession().expectedCashBase))
    assertEquals("PARTIAL", db.financeDao().getDebtById(debt.id)!!.status)
  }

  @Test
  fun `M4 anular compra recomputa el costo promedio ponderado`() = runBlocking {
    val arrozId = createArrozSinStock()
    openSession(BigDecimal("5000.00"))

    // Compra 1: 10 u a 100 -> promedio 100; compra 2: 10 u a 200 -> promedio 150
    val purchase1 = purchaseRepo.confirmPurchase(
      ConfirmPurchaseRequest(
        businessId = businessId,
        supplierId = null,
        invoiceNumber = "FAC-M4-1",
        currencyCode = "CUP",
        exchangeRateToBase = BigDecimal("1.0000"),
        paidAmountOriginal = BigDecimal("1000.00"),
        paymentMethod = "CASH",
        lines = listOf(PurchaseLineInput(arrozId, "Arroz", "u", BigDecimal("10"), BigDecimal.ONE, BigDecimal("100.00"))),
      ),
    )
    assertEquals(0, BigDecimal("100.0000").compareTo(db.inventoryDao().getProductById(arrozId)!!.avgCostPerSaleUnit))
    val purchase2 = purchaseRepo.confirmPurchase(
      ConfirmPurchaseRequest(
        businessId = businessId,
        supplierId = null,
        invoiceNumber = "FAC-M4-2",
        currencyCode = "CUP",
        exchangeRateToBase = BigDecimal("1.0000"),
        paidAmountOriginal = BigDecimal("2000.00"),
        paymentMethod = "CASH",
        lines = listOf(PurchaseLineInput(arrozId, "Arroz", "u", BigDecimal("10"), BigDecimal.ONE, BigDecimal("200.00"))),
      ),
    )
    assertEquals(0, BigDecimal("150.0000").compareTo(db.inventoryDao().getProductById(arrozId)!!.avgCostPerSaleUnit))

    // Anular la segunda: el promedio vuelve a 100 y el stock a 10
    purchaseRepo.annulPurchase(businessId, purchase2, "Factura duplicada")
    var arroz = db.inventoryDao().getProductById(arrozId)!!
    assertEquals(0, BigDecimal("10").compareTo(arroz.stockBaseQty))
    assertEquals(0, BigDecimal("100.0000").compareTo(arroz.avgCostPerSaleUnit))

    // Anular la primera: sin stock el promedio vuelve a cero
    purchaseRepo.annulPurchase(businessId, purchase1, "Factura duplicada")
    arroz = db.inventoryDao().getProductById(arrozId)!!
    assertEquals(0, BigDecimal.ZERO.compareTo(arroz.stockBaseQty))
    assertEquals(0, BigDecimal.ZERO.compareTo(arroz.avgCostPerSaleUnit))
  }

  @Test
  fun `M5 anular gasto no crea ingreso extra fantasma`() = runBlocking {
    openSession(BigDecimal("500.00"))
    financeRepo.observeFinanceOverview(businessId).first()
    val cat = db.financeDao().observeActiveExpenseCategories(businessId).first().first()
    val expenseId = financeRepo.recordExpense(
      businessId = businessId,
      expenseCategoryId = cat.id,
      description = "Electricidad",
      currencyCode = "CUP",
      originalAmount = BigDecimal("150.00"),
      exchangeRateToBase = BigDecimal.ONE,
      paymentMethod = "CASH",
      paidFromCashDrawer = true,
    )
    assertEquals(0, BigDecimal("350.00").compareTo(openSession().expectedCashBase))

    financeRepo.annulExpense(businessId, expenseId, "Error de monto")
    val overview = financeRepo.observeFinanceOverview(businessId).first()
    assertEquals(0, BigDecimal("500.00").compareTo(overview.openCashSession!!.expectedCashBase))
    assertEquals(0, BigDecimal.ZERO.compareTo(overview.totalExtraIncomeBase))
    val movements = db.financeDao().observeAllCashMovements(businessId).first()
    assertTrue(movements.any { it.movementType == "EXPENSE_REVERSAL" && it.referenceType == "EXPENSE_ANNUL" })
    assertTrue(movements.none { it.movementType == "EXTRA_INCOME" && it.referenceType == "EXPENSE_ANNUL" })

    val (start, end) = ReportsRepository.dateRangeForPreset(ReportPeriodPreset.ALL)
    val report = reportsRepo.observeReport(businessId, start, end).first()
    assertEquals(0, BigDecimal.ZERO.compareTo(report.extraIncomeBase))
  }

  @Test
  fun `B4 totales de Finanzas respetan affectsPhysicalCash`() = runBlocking {
    openSession(BigDecimal.ZERO)
    financeRepo.recordCashAdjustment(
      businessId = businessId,
      type = CashAdjustmentType.INVESTMENT,
      amountOriginal = BigDecimal("500.00"),
      currencyCode = "CUP",
      exchangeRateToBase = BigDecimal.ONE,
      affectsPhysicalCash = false,
      description = "Aporte por transferencia",
    )
    financeRepo.recordCashAdjustment(
      businessId = businessId,
      type = CashAdjustmentType.EXTRA_INCOME,
      amountOriginal = BigDecimal("300.00"),
      currencyCode = "CUP",
      exchangeRateToBase = BigDecimal.ONE,
      affectsPhysicalCash = false,
      description = "Ingreso por transferencia",
    )
    financeRepo.recordCashAdjustment(
      businessId = businessId,
      type = CashAdjustmentType.OWNER_WITHDRAWAL,
      amountOriginal = BigDecimal("200.00"),
      currencyCode = "CUP",
      exchangeRateToBase = BigDecimal.ONE,
      affectsPhysicalCash = false,
      description = "Retiro por transferencia",
    )
    // Nada de lo anterior tocó el cajón: los totales son cero y el esperado sigue en cero.
    var overview = financeRepo.observeFinanceOverview(businessId).first()
    assertEquals(0, BigDecimal.ZERO.compareTo(overview.totalInvestmentsBase))
    assertEquals(0, BigDecimal.ZERO.compareTo(overview.totalExtraIncomeBase))
    assertEquals(0, BigDecimal.ZERO.compareTo(overview.totalOwnerWithdrawalsBase))
    assertEquals(0, BigDecimal.ZERO.compareTo(overview.openCashSession!!.expectedCashBase))

    // El mismo ajuste con efectivo físico sí cuenta.
    financeRepo.recordCashAdjustment(
      businessId = businessId,
      type = CashAdjustmentType.INVESTMENT,
      amountOriginal = BigDecimal("700.00"),
      currencyCode = "CUP",
      exchangeRateToBase = BigDecimal.ONE,
      affectsPhysicalCash = true,
      description = "Aporte en efectivo",
    )
    overview = financeRepo.observeFinanceOverview(businessId).first()
    assertEquals(0, BigDecimal("700.00").compareTo(overview.totalInvestmentsBase))
    assertEquals(0, BigDecimal("700.00").compareTo(overview.openCashSession!!.expectedCashBase))
  }

  @Test
  fun `H2 devolucion sin caja abierta falla en vez de perder el reembolso`() = runBlocking {
    val cafeId = createCafe()
    val sessionId = openSession(BigDecimal("1000.00"))
    val saleId = cashSale(cafeId, BigDecimal("2"))
    financeRepo.closeCashSession(businessId, sessionId, BigDecimal("2000.00"), "Cierre")

    val detailId = db.saleDao().getSaleDetails(saleId).first().id
    var failed = false
    try {
      saleRepo.returnSaleItem(businessId, saleId, detailId, BigDecimal("1"), "Devolución tardía")
    } catch (_: IllegalStateException) {
      failed = true
    }
    assertTrue(failed)
    // La venta sigue intacta: nada devuelto a medias.
    assertEquals(0, BigDecimal("1000.00").compareTo(db.saleDao().getSaleById(saleId)!!.paidBase))
  }

  // Acceso cómodo a los acumulados de la sesión abierta en los tests.
  private data class CashSessionState(val session: com.example.data.local.db.entity.CashSessionEntity) {
    val expectedCashBase get() = session.expectedCashBase
    val totalCashPurchasesBase get() = session.totalCashPurchasesBase
    val totalCashRefundsBase get() = session.totalCashRefundsBase
    val totalCashSalesBase get() = session.totalCashSalesBase
    val totalTransferSalesBase get() = session.totalTransferSalesBase
  }
}
