package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AppDatabase
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.BusinessRepository
import com.example.data.repository.ConfirmSaleRequest
import com.example.data.repository.FinanceRepository
import com.example.data.repository.InitialBusinessSetupRequest
import com.example.data.repository.InventoryRepository
import com.example.data.repository.ProductModality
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

/**
 * (DINERO) La rentabilidad por producto no resta la devolución dos
 * veces y el reporte filtra el período en SQL.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DineroReportesTest {

  private lateinit var db: AppDatabase
  private lateinit var inventoryRepo: InventoryRepository
  private lateinit var saleRepo: SaleRepository
  private lateinit var financeRepo: FinanceRepository
  private lateinit var reportsRepo: ReportsRepository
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
    reportsRepo = ReportsRepository(db = db)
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

  @Test
  fun `rentabilidad tras devolucion parcial no resta dos veces`() = runBlocking {
    val productId = inventoryRepo.saveProduct(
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
    // Venta 2 u = 1000 (costo 600); devolución de 1 u.
    // Neto real: ingreso 500, costo 300, ganancia 200.
    // Antes la proporción restante daba 250/150/100 (doble resta).
    val saleId = saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        payments = listOf(SalePaymentInput("CASH", "CUP", BigDecimal("1000.00"), BigDecimal.ONE)),
        lines = listOf(SaleLineInput(productId, "Café", "u", BigDecimal("2"), BigDecimal.ONE)),
      ),
    )
    val detailId = db.saleDao().getSaleDetails(saleId).first().id
    saleRepo.returnSaleItem(businessId, saleId, detailId, BigDecimal("1"), "Devolución")

    val (start, end) = ReportsRepository.dateRangeForPreset(ReportPeriodPreset.ALL)
    val report = reportsRepo.observeReport(businessId, start, end).first()
    assertEquals(0, BigDecimal("500.00").compareTo(report.netSalesBase))
    val row = report.productProfitability.single()
    assertEquals(0, BigDecimal("500.00").compareTo(row.revenueBase))
    assertEquals(0, BigDecimal("300.00").compareTo(row.costBase))
    assertEquals(0, BigDecimal("200.00").compareTo(row.grossProfitBase))
  }

  @Test
  fun `reporte de un periodo sin ventas no trae el historial`() = runBlocking {
    val productId = inventoryRepo.saveProduct(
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
    saleRepo.confirmSale(
      ConfirmSaleRequest(
        businessId = businessId,
        payments = listOf(SalePaymentInput("CASH", "CUP", BigDecimal("500.00"), BigDecimal.ONE)),
        lines = listOf(SaleLineInput(productId, "Café", "u", BigDecimal("1"), BigDecimal.ONE)),
      ),
    )
    // Período en el pasado: la venta de hoy queda fuera (SQL).
    val report = reportsRepo.observeReport(businessId, 0L, 1L).first()
    assertEquals(0, report.salesCount)
    assertEquals(0, BigDecimal.ZERO.compareTo(report.netSalesBase))
    assertTrue(report.productProfitability.isEmpty())
  }
}
