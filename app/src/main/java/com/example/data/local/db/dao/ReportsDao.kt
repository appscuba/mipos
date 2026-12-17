package com.example.data.local.db.dao

import androidx.room.Dao
import androidx.room.Query
import com.example.data.local.db.entity.CashMovementEntity
import com.example.data.local.db.entity.ExpenseEntity
import com.example.data.local.db.entity.PaymentEntity
import com.example.data.local.db.entity.PurchaseEntity
import com.example.data.local.db.entity.SaleDetailEntity
import com.example.data.local.db.entity.SaleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReportsDao {
  @Query("SELECT * FROM sales WHERE businessId = :businessId AND status != 'ANNULLED' ORDER BY saleDate DESC")
  fun observeValidSales(businessId: Long): Flow<List<SaleEntity>>

  @Query(
    """
    SELECT sd.* FROM sale_details sd
    INNER JOIN sales s ON sd.saleId = s.id
    WHERE s.businessId = :businessId AND s.status != 'ANNULLED'
    """
  )
  fun observeValidSaleDetails(businessId: Long): Flow<List<SaleDetailEntity>>

  @Query("SELECT * FROM purchases WHERE businessId = :businessId AND status = 'CONFIRMED' ORDER BY purchaseDate DESC")
  fun observeConfirmedPurchases(businessId: Long): Flow<List<PurchaseEntity>>

  @Query("SELECT * FROM payments WHERE businessId = :businessId ORDER BY paymentDate DESC")
  fun observePayments(businessId: Long): Flow<List<PaymentEntity>>

  // (DINERO, velocidad) Variantes filtradas por período en SQL: el
  // reporte ya no trae todo el historial para filtrar en memoria.
  @Query(
    "SELECT * FROM sales WHERE businessId = :businessId AND status != 'ANNULLED' " +
      "AND saleDate BETWEEN :startMillis AND :endMillis ORDER BY saleDate DESC",
  )
  fun observeValidSalesInPeriod(
    businessId: Long,
    startMillis: Long,
    endMillis: Long,
  ): Flow<List<SaleEntity>>

  @Query(
    """
    SELECT sd.* FROM sale_details sd
    INNER JOIN sales s ON sd.saleId = s.id
    WHERE s.businessId = :businessId AND s.status != 'ANNULLED'
      AND s.saleDate BETWEEN :startMillis AND :endMillis
    """
  )
  fun observeValidSaleDetailsInPeriod(
    businessId: Long,
    startMillis: Long,
    endMillis: Long,
  ): Flow<List<SaleDetailEntity>>

  @Query(
    "SELECT * FROM purchases WHERE businessId = :businessId AND status = 'CONFIRMED' " +
      "AND purchaseDate BETWEEN :startMillis AND :endMillis ORDER BY purchaseDate DESC",
  )
  fun observeConfirmedPurchasesInPeriod(
    businessId: Long,
    startMillis: Long,
    endMillis: Long,
  ): Flow<List<PurchaseEntity>>

  @Query(
    "SELECT * FROM payments WHERE businessId = :businessId " +
      "AND paymentDate BETWEEN :startMillis AND :endMillis ORDER BY paymentDate DESC",
  )
  fun observePaymentsInPeriod(
    businessId: Long,
    startMillis: Long,
    endMillis: Long,
  ): Flow<List<PaymentEntity>>

  @Query(
    "SELECT * FROM expenses WHERE businessId = :businessId AND status = 'CONFIRMED' " +
      "AND expenseDate BETWEEN :startMillis AND :endMillis ORDER BY expenseDate DESC",
  )
  fun observeConfirmedExpensesInPeriod(
    businessId: Long,
    startMillis: Long,
    endMillis: Long,
  ): Flow<List<ExpenseEntity>>

  @Query(
    "SELECT * FROM cash_movements WHERE businessId = :businessId " +
      "AND timestamp BETWEEN :startMillis AND :endMillis ORDER BY timestamp DESC",
  )
  fun observeCashMovementsInPeriod(
    businessId: Long,
    startMillis: Long,
    endMillis: Long,
  ): Flow<List<CashMovementEntity>>
}
