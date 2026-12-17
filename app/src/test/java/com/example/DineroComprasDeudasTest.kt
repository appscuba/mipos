package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AppDatabase
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.BusinessRepository
import com.example.data.repository.ConfirmPurchaseRequest
import com.example.data.repository.ConfirmSaleRequest
import com.example.data.repository.FinanceRepository
import com.example.data.repository.InitialBusinessSetupRequest
import com.example.data.repository.InventoryRepository
import com.example.data.repository.ProductModality
import com.example.data.repository.PurchaseLineInput
import com.example.data.repository.PurchaseRepository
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
 * (DINERO) Anular compra devuelve el efectivo pagado y los abonos a
 * deudas actualizan el saldo de la venta/compra original.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DineroComprasDeudasTest {

  private lateinit var db: AppDatabase
  private lateinit var inventoryRepo: InventoryRepository
  private lateinit var saleRepo: SaleRepository
  private lateinit var financeRepo: FinanceRepository
  private lateinit var purchaseRepo: PurchaseRepository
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
    purchaseRepo = PurchaseRepository(db = db)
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
    financeRepo.openCashSession(businessId, BigDecimal("5000.00"))
  }

  }

  @After
  fun tearDown() {
    db.close()
  }

  private suspend fun createProduct(stock: String = "0"): Long = inventoryRepo.saveProduct(
    SaveProductRequest(
      businessId = businessId,
      categoryId = null,
      name = "Arroz",
      sku = "ARR",
      modality = ProductModality.UNIT,
      defaultSaleUnit = "UNIT",
      salePrice = BigDecimal("500.00"),
      avgCostPerSaleUnit = BigDecimal("300.00"),
      initialStockEnteredQty = BigDecimal(stock),
      initialStockUnitLabel = "u",
      initialStockFactorToBase = BigDecimal.ONE,
    ),
  )

  private suspend fun openSession() = financeRepo.observeOpenCashSession(businessId).first()!!

  private suspend fun purchase(
    productId: Long,
    supplierId: Long?,
    paid: String,
    method: String = "CASH",
  ): Long = purchaseRepo.confirmPurchase(
    ConfirmPurchaseRequest(
      businessId = businessId,
      supplierId = supplierId,
      currencyCode = "CUP",
      exchangeRateToBase = BigDecimal.ONE,
      paidAmountOriginal = BigDecimal(paid),
      paymentMethod = method,
      lines = listOf(
        PurchaseLineInput(productId, "Arroz", "u", BigDecimal("10"), BigDecimal.ONE, BigDecimal("100.00")),
      ),
    ),
  )

  @Test
  fun `anular compra en efectivo devuelve el dinero al cajon`() = runBlocking {
    val productId = createProduct()
    val purchaseId = purchase(productId, supplierId = null, paid = "1000.00")
    assertEquals(0, BigDecimal("4000.00").compareTo(openSession().expectedCashBase))

    purchaseRepo.annulPurchase(businessId, purchaseId, "Compra errónea")

    assertEquals(0, BigDecimal("5000.00").compareTo(openSession().expectedCashBase))
    val saved = db.purchaseDao().getPurchaseById(purchaseId)!!
    assertEquals("ANNULLED", saved.status)
    assertEquals(0, BigDecimal.ZERO.compareTo(saved.paidAmountBase))
    val movements = db.financeDao().observeAllCashMovements(businessId).first()
    assertTrue(
      movements.any {
        it.movementType == "PURCHASE_ANNUL_CASH" && it.affectsPhysicalCash &&
          it.signedAmountBase.compareTo(BigDecimal("1000.00")) == 0
      },
    )
  }

  @Test
  fun `anular compra con abono a proveedor devuelve pago inicial y abono`() = runBlocking {
    val productId = createProduct()
    val supplierId = purchaseRepo.saveSupplier(businessId = businessId, name = "Proveedor")
    // Compra 1000: 400 al contado, 600 a deuda; abono 600 en efectivo.
    val purchaseId = purchase(productId, supplierId = supplierId, paid = "400.00")
    val debt = db.purchaseDao().getDebtByReference("PURCHASE", purchaseId)!!
    purchaseRepo.paySupplierDebt(
      businessId, debt.id, BigDecimal("600.00"), "CUP", BigDecimal.ONE, "CASH",
    )
    assertEquals(0, BigDecimal("4000.00").compareTo(openSession().expectedCashBase))

    // El abono ya actualizó el saldo de la compra original.
    var saved = db.purchaseDao().getPurchaseById(purchaseId)!!
    assertEquals(0, BigDecimal("1000.00").compareTo(saved.paidAmountBase))
    assertEquals(0, BigDecimal.ZERO.compareTo(saved.pendingDebtBase))

    purchaseRepo.annulPurchase(businessId, purchaseId, "Anulación")
    assertEquals(0, BigDecimal("5000.00").compareTo(openSession().expectedCashBase))
    saved = db.purchaseDao().getPurchaseById(purchaseId)!!
    assertEquals(0, BigDecimal.ZERO.compareTo(saved.paidAmountBase))
  }

  @Test
  fun `anular compra por transferencia no toca el cajon`() = runBlocking {
    val productId = createProduct()
    val purchaseId = purchase(productId, supplierId = null, paid = "1000.00", method = "TRANSFER")
    assertEquals(0, BigDecimal("5000.00").compareTo(openSession().expectedCashBase))

    purchaseRepo.annulPurchase(businessId, purchaseId, "Anulación")

    assertEquals(0, BigDecimal("5000.00").compareTo(openSession().expectedCashBase))
    val movements = db.financeDao().observeAllCashMovements(businessId).first()
    assertTrue(
      movements.any {
        it.movementType == "PURCHASE_ANNUL_TRANSFER" && !it.affectsPhysicalCash
      },
    )
  }

  @Test
  fun `cobrar deuda actualiza saldo de la venta y el comprobante incluye el abono`() = runBlocking {
    val productId = createProduct(stock = "20")
    val customerId = financeRepo.saveCustomer(businessId = businessId, name = "Marta")
    val saleId = saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        customerId = customerId,
        payments = listOf(SalePaymentInput("CASH", "CUP", BigDecimal("400.00"), BigDecimal.ONE)),
        lines = listOf(SaleLineInput(productId, "Arroz", "u", BigDecimal("2"), BigDecimal.ONE)),
      ),
    )
    var sale = db.saleDao().getSaleById(saleId)!!
    assertEquals(0, BigDecimal("600.00").compareTo(sale.pendingDebtBase))

    val debt = db.financeDao().getDebtsForCustomerSync(businessId, customerId).single()
    financeRepo.collectCustomerDebt(businessId, debt.id, BigDecimal("600.00"), "CUP", BigDecimal.ONE, "CASH")

    sale = db.saleDao().getSaleById(saleId)!!
    assertEquals(0, BigDecimal("1000.00").compareTo(sale.paidBase))
    assertEquals(0, BigDecimal.ZERO.compareTo(sale.pendingDebtBase))
    assertTrue(!sale.isCreditSale)

    // Comprobante: pago inicial + abono.
    val withDetails = saleRepo.getSaleWithDetails(saleId)!!
    assertEquals(2, withDetails.payments.size)
    assertTrue(withDetails.payments.any { it.referenceType == "DEBT_CUSTOMER" })
  }

  @Test
  fun `reducir la deuda a mano actualiza el pendiente de la venta`() = runBlocking {
    val productId = createProduct(stock = "20")
    val customerId = financeRepo.saveCustomer(businessId = businessId, name = "Luis")
    val saleId = saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        customerId = customerId,
        payments = emptyList(),
        lines = listOf(SaleLineInput(productId, "Arroz", "u", BigDecimal("2"), BigDecimal.ONE)),
      ),
    )
    val debt = db.financeDao().getDebtsForCustomerSync(businessId, customerId).single()
    financeRepo.reduceOrRemoveCustomerDebt(
      businessId = businessId,
      debtId = debt.id,
      reduceAmountOriginal = BigDecimal("400.00"),
      reason = "Descuento acordado",
    )
    val sale = db.saleDao().getSaleById(saleId)!!
    assertEquals(0, BigDecimal("600.00").compareTo(sale.pendingDebtBase))
    assertTrue(sale.isCreditSale)
  }
}
