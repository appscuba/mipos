package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.cost.CostEngine
import com.example.core.money.CashCount
import com.example.core.money.MoneyMath
import com.example.data.local.db.AppDatabase
import com.example.data.local.db.entity.AuditLogEntity
import com.example.data.local.db.entity.CashCountEntity
import com.example.data.local.db.entity.CashMovementEntity
import com.example.data.local.db.entity.CashSessionEntity
import com.example.data.local.db.entity.CustomerEntity
import com.example.data.local.db.entity.DebtEntity
import com.example.data.local.db.entity.ExpenseCategoryEntity
import com.example.data.local.db.entity.ExpenseEntity
import com.example.data.local.db.entity.PaymentEntity
import com.example.data.local.db.entity.SaleEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import java.math.BigDecimal
import java.math.RoundingMode

enum class CashAdjustmentType(val code: String, val label: String, val isInflow: Boolean) {
  EXTRA_INCOME("EXTRA_INCOME", "Ingreso adicional", true),
  INVESTMENT("INVESTMENT", "Inversión / Aporte de capital", true),
  OWNER_WITHDRAWAL("OWNER_WITHDRAWAL", "Retiro del propietario", false),
}

data class ExpenseWithCategory(
  val expense: ExpenseEntity,
  val categoryName: String,
)

data class FinanceOverviewSnapshot(
  val primaryCurrency: String,
  val expenseCategories: List<ExpenseCategoryEntity>,
  val expenses: List<ExpenseWithCategory>,
  val openCashSession: CashSessionEntity?,
  val allCashMovements: List<CashMovementEntity>,
  val netSalesBase: BigDecimal,
  val costOfGoodsSoldBase: BigDecimal,
  val grossProfitBase: BigDecimal,
  val operatingExpensesBase: BigDecimal,
  val netProfitBase: BigDecimal,
  val totalInvestmentsBase: BigDecimal,
  val totalExtraIncomeBase: BigDecimal,
  val totalOwnerWithdrawalsBase: BigDecimal,
  val customerReceivableBase: BigDecimal,
  val supplierPayableBase: BigDecimal,
)

data class CustomerDetailSnapshot(
  val customer: CustomerEntity?,
  val sales: List<SaleEntity>,
  val debts: List<DebtEntity>,
  /** (1.3.17) Historial de abonos por deuda (id de deuda → pagos, fecha y monto). */
  val debtPayments: Map<Long, List<PaymentEntity>> = emptyMap(),
)

class FinanceRepository(private val db: AppDatabase) {
  private val financeDao = db.financeDao()
  private val saleDao = db.saleDao()
  private val businessConfigDao = db.businessConfigDao()
  private val securityDao = db.securityDao()

  fun observeFinanceOverview(businessId: Long): Flow<FinanceOverviewSnapshot> = combine(
    businessConfigDao.observeActiveBusiness(),
    financeDao.observeActiveExpenseCategories(businessId),
    financeDao.observeExpenses(businessId),
    financeDao.observeOpenCashSession(businessId),
    financeDao.observeAllCashMovements(businessId),
    financeDao.observeActiveSalesForBusiness(businessId),
    financeDao.observeActiveCustomers(businessId),
    financeDao.observeActiveSuppliersForFinance(businessId),
  ) { values ->
    val business = values[0] as com.example.data.local.db.entity.BusinessEntity?
    @Suppress("UNCHECKED_CAST")
    val categories = values[1] as List<ExpenseCategoryEntity>
    @Suppress("UNCHECKED_CAST")
    val expenses = values[2] as List<ExpenseEntity>
    val openSession = values[3] as CashSessionEntity?
    @Suppress("UNCHECKED_CAST")
    val movements = values[4] as List<CashMovementEntity>
    @Suppress("UNCHECKED_CAST")
    val activeSales = values[5] as List<SaleEntity>
    @Suppress("UNCHECKED_CAST")
    val customers = values[6] as List<CustomerEntity>
    @Suppress("UNCHECKED_CAST")
    val suppliers = values[7] as List<com.example.data.local.db.entity.SupplierEntity>

    val catMap = categories.associateBy { it.id }
    val expenseItems = expenses.map { e ->
      ExpenseWithCategory(
        expense = e,
        categoryName = catMap[e.expenseCategoryId]?.name ?: "General",
      )
    }

    val netSales = activeSales.fold(MoneyMath.ZERO) { acc, s -> MoneyMath.add(acc, s.totalBase) }
    val cogs = activeSales.fold(MoneyMath.ZERO) { acc, s -> MoneyMath.add(acc, s.totalCostOfGoodsBase) }
    val grossProfit = CostEngine.computeGrossProfit(netSales, cogs)

    val operatingExpenses = expenses
      .filter { it.status == "CONFIRMED" }
      .fold(MoneyMath.ZERO) { acc, e -> MoneyMath.add(acc, e.convertedAmountBase) }

    val netProfit = CostEngine.computeNetProfit(grossProfit, operatingExpenses)

    val investments = movements
      .filter { it.movementType == "INVESTMENT" && it.affectsPhysicalCash }
      .fold(MoneyMath.ZERO) { acc, m -> MoneyMath.add(acc, m.signedAmountBase) }
    val extraIncome = movements
      .filter { it.movementType == "EXTRA_INCOME" && it.affectsPhysicalCash }
      .fold(MoneyMath.ZERO) { acc, m -> MoneyMath.add(acc, m.signedAmountBase) }
    val withdrawals = movements
      .filter { it.movementType == "OWNER_WITHDRAWAL" && it.affectsPhysicalCash }
      .fold(MoneyMath.ZERO) { acc, m -> MoneyMath.add(acc, m.signedAmountBase.abs()) }

    val receivable = customers.fold(MoneyMath.ZERO) { acc, c -> MoneyMath.add(acc, c.debtBalanceBase) }
    val payable = suppliers.fold(MoneyMath.ZERO) { acc, s -> MoneyMath.add(acc, s.balanceOwedBase) }

    FinanceOverviewSnapshot(
      primaryCurrency = business?.primaryCurrency ?: "CUP",
      expenseCategories = categories,
      expenses = expenseItems,
      openCashSession = openSession,
      allCashMovements = movements,
      netSalesBase = netSales,
      costOfGoodsSoldBase = cogs,
      grossProfitBase = grossProfit,
      operatingExpensesBase = operatingExpenses,
      netProfitBase = netProfit,
      totalInvestmentsBase = investments,
      totalExtraIncomeBase = extraIncome,
      totalOwnerWithdrawalsBase = withdrawals,
      customerReceivableBase = receivable,
      supplierPayableBase = payable,
    )
  }.onStart {
    ensureDefaultExpenseCategories(businessId)
  }

  private suspend fun ensureDefaultExpenseCategories(businessId: Long) {
    db.withTransaction {
      val defaults = listOf(
        "Transporte", "Combustible", "Entrega y domicilio", "Salarios", "Electricidad",
        "Agua", "Alquiler", "Internet y teléfono", "Alimentación del personal",
        "Mantenimiento", "Impuestos y tasas", "Gastos bancarios", "Materiales y suministros", "Otros",
      )
      for (name in defaults) {
        val existing = financeDao.getExpenseCategoryByName(businessId, name)
        when {
          existing == null -> financeDao.insertExpenseCategory(
            ExpenseCategoryEntity(businessId = businessId, name = name, isSystemDefault = true),
          )
          !existing.isActive -> financeDao.updateExpenseCategory(existing.copy(isActive = true, isSystemDefault = true))
        }
      }
    }
  }

  fun observeExchangeRates(businessId: Long) =
    businessConfigDao.observeExchangeRates(businessId)

  fun observeCashSessions(businessId: Long): Flow<List<CashSessionEntity>> =
    financeDao.observeCashSessions(businessId)

  fun observeOpenCashSession(businessId: Long): Flow<CashSessionEntity?> =
    financeDao.observeOpenCashSession(businessId)

  fun observeCashMovementsForSession(sessionId: Long): Flow<List<CashMovementEntity>> =
    financeDao.observeCashMovementsForSession(sessionId)

  fun observeCustomers(businessId: Long): Flow<List<CustomerEntity>> =
    financeDao.observeActiveCustomers(businessId)

  @OptIn(ExperimentalCoroutinesApi::class)
  fun observeCustomerDetail(businessId: Long, customerId: Long): Flow<CustomerDetailSnapshot> {
    val base = combine(
      financeDao.observeCustomerById(customerId),
      financeDao.observeSalesForCustomer(customerId),
      financeDao.observeDebtsForCustomer(businessId, customerId),
    ) { customer, sales, debts -> Triple(customer, sales, debts) }
    return base.flatMapLatest { (customer, sales, debts) ->
      if (debts.isEmpty()) {
        flowOf(CustomerDetailSnapshot(customer, sales, debts, emptyMap()))
      } else {
        combine(debts.map { financeDao.observePaymentsForDebt(it.id) }) { paymentsLists ->
          CustomerDetailSnapshot(
            customer = customer,
            sales = sales,
            debts = debts,
            debtPayments = debts.map { it.id }.zip(paymentsLists).toMap(),
          )
        }
      }
    }
  }

  /** (1.3.17) Historial de abonos de una deuda (fecha y monto). */
  fun observeDebtPayments(debtId: Long): Flow<List<PaymentEntity>> =
    financeDao.observePaymentsForDebt(debtId)

  /** (1.3.17) Arqueos guardados de una sesión de caja. */
  fun observeCashCountsForSession(sessionId: Long): Flow<List<CashCountEntity>> =
    financeDao.observeCashCountsForSession(sessionId)

  /** (1.3.17) Arqueos recientes del negocio (para el historial de caja). */
  fun observeRecentCashCounts(businessId: Long, limit: Int = 50): Flow<List<CashCountEntity>> =
    financeDao.observeRecentCashCounts(businessId, limit)

  // --- Expense Categories ---

  suspend fun saveExpenseCategory(businessId: Long, name: String): Long {
    val clean = name.trim()
    require(clean.isNotEmpty()) { "El nombre de la categoría es obligatorio." }

    return db.withTransaction {
      val existing = financeDao.getExpenseCategoryByName(businessId, clean)
      if (existing != null) {
        if (!existing.isActive) {
          financeDao.updateExpenseCategory(existing.copy(name = clean, isActive = true))
          return@withTransaction existing.id
        }
        error("Ya existe la categoría '$clean'.")
      }
      financeDao.insertExpenseCategory(
        ExpenseCategoryEntity(
          businessId = businessId,
          name = clean,
          isSystemDefault = false,
          isActive = true,
        ),
      )
    }
  }

  suspend fun archiveExpenseCategory(categoryId: Long) {
    db.withTransaction {
      val cat = financeDao.getExpenseCategoryById(categoryId) ?: return@withTransaction
      require(!cat.isSystemDefault) { "Las categorías base del sistema no se pueden eliminar." }
      financeDao.deactivateExpenseCategory(categoryId)
    }
  }

  // --- Operating Expenses ---

  suspend fun recordExpense(
    businessId: Long,
    expenseCategoryId: Long,
    description: String,
    currencyCode: String,
    originalAmount: BigDecimal,
    exchangeRateToBase: BigDecimal,
    paymentMethod: String,
    paidFromCashDrawer: Boolean,
    expenseDate: Long = System.currentTimeMillis(),
    userId: Long? = null,
  ): Long {
    val cleanDesc = description.trim()
    require(cleanDesc.isNotEmpty()) { "La descripción del gasto es obligatoria." }
    require(originalAmount > BigDecimal.ZERO) { "El monto del gasto debe ser mayor que cero." }
    require(exchangeRateToBase > BigDecimal.ZERO) { "La tasa de cambio debe ser positiva." }

    val convertedBase = MoneyMath.convertToBase(originalAmount, exchangeRateToBase)
    val now = System.currentTimeMillis()

    return db.withTransaction {
      val openSession = if (paidFromCashDrawer) {
        financeDao.getOpenCashSession(businessId)
          ?: error("Abre una caja diaria antes de pagar un gasto desde el efectivo en caja.")
      } else {
        financeDao.getOpenCashSession(businessId)
      }

      val expenseId = financeDao.insertExpense(
        ExpenseEntity(
          businessId = businessId,
          expenseCategoryId = expenseCategoryId,
          userId = userId,
          cashSessionId = openSession?.id,
          description = cleanDesc,
          currencyCode = currencyCode.trim().uppercase(),
          originalAmount = originalAmount.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP),
          exchangeRateToBase = exchangeRateToBase.setScale(MoneyMath.RATE_SCALE, RoundingMode.HALF_UP),
          convertedAmountBase = convertedBase,
          paymentMethod = paymentMethod,
          paidFromCashDrawer = paidFromCashDrawer,
          expenseDate = expenseDate,
          status = "CONFIRMED",
          createdAt = now,
        ),
      )

      if (paidFromCashDrawer && openSession != null) {
        financeDao.insertCashMovement(
          CashMovementEntity(
            businessId = businessId,
            cashSessionId = openSession.id,
            userId = userId,
            movementType = "EXPENSE_CASH",
            affectsPhysicalCash = true,
            currencyCode = currencyCode.trim().uppercase(),
            originalAmount = originalAmount.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP),
            exchangeRateToBase = exchangeRateToBase.setScale(MoneyMath.RATE_SCALE, RoundingMode.HALF_UP),
            signedAmountBase = convertedBase.negate(),
            description = "Gasto: $cleanDesc",
            referenceType = "EXPENSE",
            referenceId = expenseId,
            timestamp = now,
          ),
        )
        // (DINERO) Gasto en otra moneda: sale del cajón en esa
        // moneda (movimiento), no del esperado en moneda base.
        val primaryCurrency = businessConfigDao.getBusinessById(businessId)?.primaryCurrency ?: "CUP"
        if (currencyCode.trim().uppercase() == primaryCurrency) {
          val newExpenses = MoneyMath.add(openSession.totalCashExpensesBase, convertedBase)
          financeDao.updateCashSession(
            openSession.copy(
              totalCashExpensesBase = newExpenses,
              expectedCashBase = computeExpectedCash(openSession.copy(totalCashExpensesBase = newExpenses)),
            ),
          )
        }
      }

      securityDao.insertAuditLog(
        AuditLogEntity(
          businessId = businessId,
          userId = userId,
          action = "EXPENSE_RECORDED",
          entityType = "EXPENSE",
          entityId = expenseId,
          details = "Gasto '$cleanDesc': $convertedBase (${if (paidFromCashDrawer) "Caja" else paymentMethod})",
          timestamp = now,
        ),
      )

      expenseId
    }
  }

  suspend fun annulExpense(
    businessId: Long,
    expenseId: Long,
    reason: String = "Anulación de gasto",
    userId: Long? = null,
  ) {
    val now = System.currentTimeMillis()
    db.withTransaction {
      val expense = financeDao.getExpenseById(expenseId) ?: error("Gasto no encontrado.")
      require(expense.status != "ANNULLED") { "Este gasto ya fue anulado." }

      financeDao.updateExpense(expense.copy(status = "ANNULLED"))

      if (expense.paidFromCashDrawer && expense.cashSessionId != null) {
        val session = financeDao.getCashSessionById(expense.cashSessionId)
        if (session != null && session.status == "OPEN") {
          val primaryCurrency = businessConfigDao.getBusinessById(businessId)?.primaryCurrency ?: "CUP"
          if (expense.currencyCode == primaryCurrency) {
            val reducedExpenses = MoneyMath.subtract(session.totalCashExpensesBase, expense.convertedAmountBase)
              .max(MoneyMath.ZERO)
            val updatedSession = session.copy(totalCashExpensesBase = reducedExpenses)
            financeDao.updateCashSession(
              updatedSession.copy(expectedCashBase = computeExpectedCash(updatedSession)),
            )
          }
          financeDao.insertCashMovement(
            CashMovementEntity(
              businessId = businessId,
              cashSessionId = session.id,
              userId = userId,
              // (1.3.21, M5) Tipo propio de reversión: antes se usaba
              // EXTRA_INCOME y el reverso se sumaba como «ingreso
              // extra» fantasma en Finanzas y en Reportes.
              movementType = "EXPENSE_REVERSAL",
              affectsPhysicalCash = true,
              currencyCode = expense.currencyCode,
              originalAmount = expense.originalAmount,
              exchangeRateToBase = expense.exchangeRateToBase,
              signedAmountBase = expense.convertedAmountBase,
              description = "Reverso gasto anulado: ${expense.description}",
              referenceType = "EXPENSE_ANNUL",
              referenceId = expenseId,
              timestamp = now,
            ),
          )
        } else if (session != null && session.status != "OPEN") {
          // La caja de la que salió el gasto ya está cerrada: su
          // arqueo es historia cerrada y no se puede reabrir para
          // devolver el efectivo. El gasto queda anulado (ya no
          // cuenta como gasto operativo) pero el efectivo no se
          // reversa en ninguna caja; queda constancia aquí.
          securityDao.insertAuditLog(
            AuditLogEntity(
              businessId = businessId,
              userId = userId,
              action = "EXPENSE_ANNUL_CLOSED_SESSION",
              entityType = "EXPENSE",
              entityId = expenseId,
              details = "Gasto #${expense.id} anulado con su caja #${session.id} ya cerrada: " +
                "el efectivo (${expense.convertedAmountBase}) no se reversó en el arqueo.",
              timestamp = now,
            ),
          )
        }
      }

      securityDao.insertAuditLog(
        AuditLogEntity(
          businessId = businessId,
          userId = userId,
          action = "EXPENSE_ANNULLED",
          entityType = "EXPENSE",
          entityId = expenseId,
          details = "Gasto #${expense.id} (${expense.description}) anulado: $reason",
          timestamp = now,
        ),
      )
    }
  }

  // --- Cash Register & Capital / Withdrawals ---

  suspend fun openCashSession(
    businessId: Long,
    openingCashBase: BigDecimal,
    notes: String = "",
    userId: Long? = null,
  ): Long {
    require(openingCashBase >= BigDecimal.ZERO) { "El efectivo inicial no puede ser negativo." }
    val normalizedOpening = openingCashBase.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)
    val now = System.currentTimeMillis()

    return db.withTransaction {
      val existingOpen = financeDao.getOpenCashSession(businessId)
      require(existingOpen == null) { "Ya existe una caja abierta. Ciérrala antes de abrir una nueva." }

      val business = businessConfigDao.getBusinessById(businessId)
      val baseCurrency = business?.primaryCurrency ?: "CUP"

      val sessionId = financeDao.insertCashSession(
        CashSessionEntity(
          businessId = businessId,
          openedByUserId = userId,
          openedAt = now,
          openingCashBase = normalizedOpening,
          expectedCashBase = normalizedOpening,
          status = "OPEN",
          notes = notes.trim(),
        ),
      )

      financeDao.insertCashMovement(
        CashMovementEntity(
          businessId = businessId,
          cashSessionId = sessionId,
          userId = userId,
          movementType = "OPENING",
          affectsPhysicalCash = true,
          currencyCode = baseCurrency,
          originalAmount = normalizedOpening,
          exchangeRateToBase = BigDecimal("1.0000"),
          signedAmountBase = normalizedOpening,
          description = "Apertura de caja",
          referenceType = "CASH_SESSION",
          referenceId = sessionId,
          timestamp = now,
        ),
      )

      securityDao.insertAuditLog(
        AuditLogEntity(
          businessId = businessId,
          userId = userId,
          action = "CASH_SESSION_OPENED",
          entityType = "CASH_SESSION",
          entityId = sessionId,
          details = "Caja abierta con $normalizedOpening $baseCurrency",
          timestamp = now,
        ),
      )

      sessionId
    }
  }

  suspend fun recordCashAdjustment(
    businessId: Long,
    type: CashAdjustmentType,
    amountOriginal: BigDecimal,
    currencyCode: String,
    exchangeRateToBase: BigDecimal,
    affectsPhysicalCash: Boolean,
    description: String,
    userId: Long? = null,
  ): Long {
    require(amountOriginal > BigDecimal.ZERO) { "El monto debe ser mayor que cero." }
    require(exchangeRateToBase > BigDecimal.ZERO) { "La tasa de cambio debe ser positiva." }
    val cleanDesc = description.trim().ifEmpty { type.label }
    val convertedBase = MoneyMath.convertToBase(amountOriginal, exchangeRateToBase)
    val now = System.currentTimeMillis()

    return db.withTransaction {
      val openSession = financeDao.getOpenCashSession(businessId)
        ?: error("Debes abrir la caja diaria para registrar ${type.label.lowercase()}.")

      val signedBase = if (type.isInflow) convertedBase else convertedBase.negate()
      val movementId = financeDao.insertCashMovement(
        CashMovementEntity(
          businessId = businessId,
          cashSessionId = openSession.id,
          userId = userId,
          movementType = type.code,
          affectsPhysicalCash = affectsPhysicalCash,
          currencyCode = currencyCode.trim().uppercase(),
          originalAmount = amountOriginal.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP),
          exchangeRateToBase = exchangeRateToBase.setScale(MoneyMath.RATE_SCALE, RoundingMode.HALF_UP),
          signedAmountBase = signedBase,
          description = cleanDesc,
          referenceType = "CASH_ADJUSTMENT",
          referenceId = openSession.id,
          timestamp = now,
        ),
      )

      val primaryCurrency = businessConfigDao.getBusinessById(businessId)?.primaryCurrency ?: "CUP"
      if (affectsPhysicalCash && currencyCode.trim().uppercase() == primaryCurrency) {
        val updated = if (type.isInflow) {
          openSession.copy(
            totalCashInflowsBase = MoneyMath.add(openSession.totalCashInflowsBase, convertedBase),
          )
        } else {
          openSession.copy(
            totalOwnerWithdrawalsBase = MoneyMath.add(openSession.totalOwnerWithdrawalsBase, convertedBase),
          )
        }
        financeDao.updateCashSession(
          updated.copy(expectedCashBase = computeExpectedCash(updated)),
        )
      }

      securityDao.insertAuditLog(
        AuditLogEntity(
          businessId = businessId,
          userId = userId,
          action = "CASH_${type.code}",
          entityType = "CASH_MOVEMENT",
          entityId = movementId,
          details = "${type.label}: $convertedBase ($cleanDesc)",
          timestamp = now,
        ),
      )

      movementId
    }
  }

  suspend fun closeCashSession(
    businessId: Long,
    sessionId: Long,
    countedCashBase: BigDecimal,
    notes: String = "",
    userId: Long? = null,
  ): CashSessionEntity {
    require(countedCashBase >= BigDecimal.ZERO) { "El efectivo contado no puede ser negativo." }
    val normalizedCounted = countedCashBase.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)

    return db.withTransaction {
      closeSessionInternal(businessId, sessionId, normalizedCounted, notes, userId, countsByCurrency = null)
    }
  }

  /**
   * (1.3.17) Cierra la caja con el arqueo de billetes CUP: el total
   * contado se calcula desde el conteo por denominación y el registro
   * del arqueo se guarda en la misma transacción que el cierre.
   */
  suspend fun closeCashSessionWithCount(
    businessId: Long,
    sessionId: Long,
    counts: Map<Int, Int>,
    notes: String = "",
    userId: Long? = null,
  ): CashSessionEntity = closeCashSessionWithCounts(
    businessId = businessId,
    sessionId = sessionId,
    countsByCurrency = mapOf("CUP" to counts),
    notes = notes,
    userId = userId,
  )

  /**
   * (DINERO) Cierre con arqueo por moneda: conteo de billetes CUP y
   * USD (u otra moneda física). El esperado incluye el USD físico de
   * los movimientos de la sesión, que antes quedaba fuera del arqueo,
   * y el conteo por moneda se guarda en countsText sin migración.
   * countedCashBase/expectedCashBase de la sesión quedan como total
   * equivalente en moneda base; el detalle por moneda va en el
   * arqueo guardado y en la auditoría.
   */
  suspend fun closeCashSessionWithCounts(
    businessId: Long,
    sessionId: Long,
    countsByCurrency: Map<String, Map<Int, Int>>,
    notes: String = "",
    userId: Long? = null,
  ): CashSessionEntity {
    // Valida denominaciones/cantidades antes de tocar la BD.
    CashCount.totalByCurrency(countsByCurrency)
    return db.withTransaction {
      closeSessionInternal(
        businessId, sessionId, countedCashBase = null, notes, userId,
        countsByCurrency = countsByCurrency,
      )
    }
  }

  private suspend fun closeSessionInternal(
    businessId: Long,
    sessionId: Long,
    countedCashBase: BigDecimal?,
    notes: String,
    userId: Long?,
    countsByCurrency: Map<String, Map<Int, Int>>?,
  ): CashSessionEntity {
    val now = System.currentTimeMillis()

    val session = financeDao.getCashSessionById(sessionId) ?: error("Sesión de caja no encontrada.")
    require(session.status == "OPEN") { "Esta sesión de caja ya se encuentra cerrada." }

    val primaryCurrency = businessConfigDao.getBusinessById(businessId)?.primaryCurrency ?: "CUP"
    val movements = financeDao.getCashMovementsForSessionSync(sessionId)
    val expectedByCurrency = CashCount.expectedByCurrency(movements, primaryCurrency)
    val foreignExpected = expectedByCurrency.values.filter { it.currencyCode != primaryCurrency }
    val foreignExpectedBase = foreignExpected.fold(MoneyMath.ZERO) { acc, expected ->
      MoneyMath.add(acc, expected.expectedBase)
    }
    // Esperado total equivalente en base: moneda base (fórmula de la
    // sesión) + efectivo físico en otras monedas (movimientos).
    val recomputedExpected = MoneyMath.add(computeExpectedCash(session), foreignExpectedBase)

    val countedByCurrency = countsByCurrency?.let { CashCount.totalByCurrency(it) }.orEmpty()
    val normalizedCounted = if (countsByCurrency != null) {
      var totalBase = MoneyMath.ZERO
      for ((currency, countedOriginal) in countedByCurrency) {
        val rate = when {
          currency == primaryCurrency -> BigDecimal.ONE
          expectedByCurrency[currency] != null -> expectedByCurrency.getValue(currency).lastRateToBase
          else -> businessConfigDao.getExchangeRateByCode(businessId, currency)?.rateToBase
            ?: BigDecimal.ONE
        }
        totalBase = MoneyMath.add(totalBase, MoneyMath.convertToBase(countedOriginal, rate))
      }
      totalBase
    } else {
      (countedCashBase ?: MoneyMath.ZERO).setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)
    }
    val difference = MoneyMath.subtract(normalizedCounted, recomputedExpected)

    val closed = session.copy(
      closedByUserId = userId,
      closedAt = now,
      expectedCashBase = recomputedExpected,
      countedCashBase = normalizedCounted,
      differenceBase = difference,
      status = "CLOSED",
      notes = notes.trim().ifBlank { session.notes },
    )
    financeDao.updateCashSession(closed)

    if (countsByCurrency != null) {
      financeDao.insertCashCount(
        CashCountEntity(
          businessId = businessId,
          cashSessionId = sessionId,
          userId = userId,
          countsText = CashCount.serializeByCurrency(countsByCurrency),
          countedTotalBase = normalizedCounted,
          expectedTotalBase = recomputedExpected,
          differenceBase = difference,
          notes = notes.trim(),
          createdAt = now,
        ),
      )
    }

    val perCurrencyDetail = (expectedByCurrency.keys + countedByCurrency.keys)
      .filter { it != primaryCurrency }
      .sorted()
      .joinToString(" | ") { currency ->
        val expectedOriginal = expectedByCurrency[currency]?.expectedOriginal ?: MoneyMath.ZERO
        val countedOriginal = countedByCurrency[currency] ?: MoneyMath.ZERO
        "$currency esperado $expectedOriginal contado $countedOriginal " +
          "diferencia ${MoneyMath.subtract(countedOriginal, expectedOriginal)}"
      }
    securityDao.insertAuditLog(
      AuditLogEntity(
        businessId = businessId,
        userId = userId,
        action = "CASH_SESSION_CLOSED",
        entityType = "CASH_SESSION",
        entityId = sessionId,
        details = "Cierre de caja #$sessionId: Esperado $recomputedExpected | Contado $normalizedCounted | Diferencia $difference" +
          if (countsByCurrency != null) " | Arqueo por billetes guardado" else "" +
          if (perCurrencyDetail.isNotEmpty()) " | $perCurrencyDetail" else "",
        timestamp = now,
      ),
    )

    return closed
  }

  // --- Customers & Receivable Debt Collections ---

  suspend fun saveCustomer(
    businessId: Long,
    customerId: Long? = null,
    name: String,
    phone: String = "",
    address: String = "",
    notes: String = "",
  ): Long = saleDao.let {
    // Reuse SaleRepository's identical customer CRUD rules via FinanceDao
    val cleanName = name.trim()
    require(cleanName.isNotEmpty()) { "El nombre del cliente es obligatorio." }

    db.withTransaction {
      if (customerId == null || customerId <= 0L) {
        val newId = saleDao.insertCustomer(
          CustomerEntity(
            businessId = businessId,
            name = cleanName,
            phone = phone.trim(),
            address = address.trim(),
            notes = notes.trim(),
            isActive = true,
          ),
        )
        securityDao.insertAuditLog(
          AuditLogEntity(
            businessId = businessId,
            action = "CUSTOMER_CREATED",
            entityType = "CUSTOMER",
            entityId = newId,
            details = "Cliente creado: $cleanName",
          ),
        )
        newId
      } else {
        val current = financeDao.getCustomerById(customerId) ?: error("Cliente no encontrado.")
        saleDao.updateCustomer(
          current.copy(
            name = cleanName,
            phone = phone.trim(),
            address = address.trim(),
            notes = notes.trim(),
          ),
        )
        customerId
      }
    }
  }

  suspend fun archiveCustomer(businessId: Long, customerId: Long) {
    db.withTransaction {
      val customer = financeDao.getCustomerById(customerId) ?: return@withTransaction
      require(customer.debtBalanceBase <= BigDecimal.ZERO) {
        "No puedes desactivar un cliente con saldo pendiente por cobrar."
      }
      financeDao.deactivateCustomer(customerId)
      securityDao.insertAuditLog(
        AuditLogEntity(
          businessId = businessId,
          action = "CUSTOMER_ARCHIVED",
          entityType = "CUSTOMER",
          entityId = customerId,
          details = "Cliente desactivado: ${customer.name}",
        ),
      )
    }
  }

  suspend fun collectCustomerDebt(
    businessId: Long,
    debtId: Long,
    amountOriginal: BigDecimal,
    currencyCode: String,
    exchangeRateToBase: BigDecimal,
    paymentMethod: String,
    note: String = "",
    userId: Long? = null,
  ) {
    require(amountOriginal > BigDecimal.ZERO) { "El abono debe ser mayor que cero." }
    require(exchangeRateToBase > BigDecimal.ZERO) { "La tasa de cambio debe ser positiva." }

    val paymentBase = MoneyMath.convertToBase(amountOriginal, exchangeRateToBase)
    val isPhysicalCash = MoneyMath.isPhysicalCashMethod(paymentMethod)
    val normCurrency = currencyCode.trim().uppercase()
    val now = System.currentTimeMillis()

    db.withTransaction {
      val debt = financeDao.getDebtById(debtId) ?: error("Deuda no encontrada.")
      require(debt.status != "PAID" && debt.status != "ANNULLED") {
        "Esta deuda ya está cobrada o anulada."
      }
      require(paymentBase <= debt.remainingBase) {
        "El abono ($paymentBase) supera el saldo pendiente (${debt.remainingBase})."
      }

      val newPaid = MoneyMath.add(debt.paidBase, paymentBase)
      val newRemaining = MoneyMath.subtract(debt.remainingBase, paymentBase).max(MoneyMath.ZERO)
      val newStatus = if (newRemaining.compareTo(BigDecimal.ZERO) == 0) "PAID" else "PARTIAL"

      financeDao.updateDebt(
        debt.copy(
          paidBase = newPaid,
          remainingBase = newRemaining,
          status = newStatus,
        ),
      )

      val customer = financeDao.getCustomerById(debt.partyId)
      if (customer != null) {
        val updatedBalance = MoneyMath.subtract(customer.debtBalanceBase, paymentBase).max(MoneyMath.ZERO)
        financeDao.updateCustomerDebtBalance(customer.id, updatedBalance)
      }

      financeDao.insertPayment(
        PaymentEntity(
          businessId = businessId,
          userId = userId,
          referenceType = "DEBT_CUSTOMER",
          referenceId = debt.id,
          paymentMethod = paymentMethod,
          currencyCode = normCurrency,
          originalAmount = amountOriginal.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP),
          exchangeRateToBase = exchangeRateToBase.setScale(MoneyMath.RATE_SCALE, RoundingMode.HALF_UP),
          convertedAmountBase = paymentBase,
          isPhysicalCash = isPhysicalCash,
          paymentDate = now,
          note = note.ifBlank { "Cobro a deuda #${debt.id}" },
        ),
      )

      // (DINERO) El cobro actualiza el saldo de la venta original:
      // historial y comprobante reflejan lo pagado y lo pendiente.
      if (debt.referenceType == "SALE") {
        saleDao.getSaleById(debt.referenceId)?.let { sale ->
          if (sale.status != "ANNULLED") {
            val newPaidSale = MoneyMath.add(sale.paidBase, paymentBase).min(sale.totalBase)
            val newPendingSale = if (newRemaining.compareTo(BigDecimal.ZERO) == 0) {
              MoneyMath.ZERO
            } else {
              MoneyMath.subtract(sale.pendingDebtBase, paymentBase).max(MoneyMath.ZERO)
            }
            saleDao.updateSale(
              sale.copy(
                paidBase = newPaidSale,
                pendingDebtBase = newPendingSale,
                isCreditSale = newPendingSale > BigDecimal.ZERO,
              ),
            )
          }
        }
      }

      val openSession = financeDao.getOpenCashSession(businessId)
      // (1.3.21, M1) Un cobro en efectivo sin caja abierta dejaba el
      // dinero fuera de todo arqueo, en silencio. Se exige la caja
      // como en confirmSale/recordExpense; los cobros no en efectivo
      // no necesitan caja y siguen funcionando igual.
      if (isPhysicalCash) {
        val session = openSession
          ?: error("Abre la caja diaria antes de cobrar en efectivo. El cobro no se registró.")
        financeDao.insertCashMovement(
          CashMovementEntity(
            businessId = businessId,
            cashSessionId = session.id,
            userId = userId,
            movementType = "DEBT_COLLECTION_CASH",
            affectsPhysicalCash = true,
            currencyCode = normCurrency,
            originalAmount = amountOriginal.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP),
            exchangeRateToBase = exchangeRateToBase.setScale(MoneyMath.RATE_SCALE, RoundingMode.HALF_UP),
            signedAmountBase = paymentBase,
            description = "Cobro deuda cliente #${debt.partyId}",
            referenceType = "DEBT_CUSTOMER",
            referenceId = debt.id,
            timestamp = now,
          ),
        )
        // (DINERO) El esperado en moneda base solo se mueve si el
        // cobro fue en esa moneda; el USD físico va por moneda.
        val primaryCurrency = businessConfigDao.getBusinessById(businessId)?.primaryCurrency ?: "CUP"
        if (normCurrency == primaryCurrency) {
          val updatedSession = session.copy(
            totalCashInflowsBase = MoneyMath.add(session.totalCashInflowsBase, paymentBase),
          )
          financeDao.updateCashSession(
            updatedSession.copy(expectedCashBase = computeExpectedCash(updatedSession)),
          )
        }
      }

      securityDao.insertAuditLog(
        AuditLogEntity(
          businessId = businessId,
          userId = userId,
          action = "CUSTOMER_DEBT_COLLECTED",
          entityType = "DEBT",
          entityId = debt.id,
          details = "Cobro a cliente: $paymentBase ($paymentMethod) | Saldo restante: $newRemaining",
          timestamp = now,
        ),
      )
    }
  }

  suspend fun createCustomerDebt(
    businessId: Long,
    customerId: Long,
    amountOriginal: BigDecimal,
    currencyCode: String,
    exchangeRateToBase: BigDecimal,
    note: String = "",
    userId: Long? = null,
  ): Long {
    require(amountOriginal > BigDecimal.ZERO) { "El monto de la deuda debe ser mayor que cero." }
    require(exchangeRateToBase > BigDecimal.ZERO) { "La tasa de cambio debe ser positiva." }

    val amountBase = MoneyMath.convertToBase(amountOriginal, exchangeRateToBase)
    val normCurrency = currencyCode.trim().uppercase()
    val now = System.currentTimeMillis()

    return db.withTransaction {
      val customer = financeDao.getCustomerById(customerId) ?: error("Cliente no encontrado.")
      val debtId = financeDao.insertDebt(
        DebtEntity(
          businessId = businessId,
          partyType = "CUSTOMER_RECEIVABLE",
          partyId = customer.id,
          referenceType = "MANUAL",
          referenceId = 0L,
          currencyCode = normCurrency,
          originalAmount = amountOriginal.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP),
          exchangeRateToBase = exchangeRateToBase.setScale(MoneyMath.RATE_SCALE, RoundingMode.HALF_UP),
          totalBase = amountBase,
          paidBase = MoneyMath.ZERO,
          remainingBase = amountBase,
          status = "OPEN",
          createdAt = now,
        ),
      )
      recalculateCustomerDebtBalance(businessId, customer.id)

      val cleanNote = note.trim().ifBlank { "Deuda manual registrada" }
      securityDao.insertAuditLog(
        AuditLogEntity(
          businessId = businessId,
          userId = userId,
          action = "CUSTOMER_DEBT_CREATED",
          entityType = "DEBT",
          entityId = debtId,
          details = "Deuda creada para ${customer.name}: $amountBase ($cleanNote)",
          timestamp = now,
        ),
      )
      debtId
    }
  }

  suspend fun increaseCustomerDebt(
    businessId: Long,
    debtId: Long,
    addedAmountOriginal: BigDecimal,
    currencyCode: String,
    exchangeRateToBase: BigDecimal,
    note: String = "",
    userId: Long? = null,
  ) {
    require(addedAmountOriginal > BigDecimal.ZERO) { "El monto a agregar debe ser mayor que cero." }
    require(exchangeRateToBase > BigDecimal.ZERO) { "La tasa de cambio debe ser positiva." }

    val addedBase = MoneyMath.convertToBase(addedAmountOriginal, exchangeRateToBase)
    val now = System.currentTimeMillis()

    db.withTransaction {
      val debt = financeDao.getDebtById(debtId) ?: error("Deuda no encontrada.")
      require(debt.partyType == "CUSTOMER_RECEIVABLE") { "La deuda no pertenece a un cliente." }
      require(debt.status != "ANNULLED") { "No se puede agrandar una deuda anulada." }

      val newTotal = MoneyMath.add(debt.totalBase, addedBase)
      val newRemaining = MoneyMath.add(debt.remainingBase, addedBase)
      val newStatus = if (debt.paidBase > BigDecimal.ZERO) "PARTIAL" else "OPEN"

      financeDao.updateDebt(
        debt.copy(
          totalBase = newTotal,
          remainingBase = newRemaining,
          status = newStatus,
        ),
      )
      recalculateCustomerDebtBalance(businessId, debt.partyId)
      syncSalePendingForDebt(debt, addedBase)

      val cleanNote = note.trim().ifBlank { "Ampliación de deuda" }
      securityDao.insertAuditLog(
        AuditLogEntity(
          businessId = businessId,
          userId = userId,
          action = "CUSTOMER_DEBT_INCREASED",
          entityType = "DEBT",
          entityId = debt.id,
          details = "Deuda #${debt.id} aumentada en $addedBase (${currencyCode.trim().uppercase()}) | Nuevo saldo: $newRemaining ($cleanNote)",
          timestamp = now,
        ),
      )
    }
  }

  suspend fun reduceOrRemoveCustomerDebt(
    businessId: Long,
    debtId: Long,
    reduceAmountOriginal: BigDecimal? = null,
    currencyCode: String = "CUP",
    exchangeRateToBase: BigDecimal = BigDecimal.ONE,
    removeCompletely: Boolean = false,
    reason: String = "",
    userId: Long? = null,
  ) {
    val now = System.currentTimeMillis()

    db.withTransaction {
      val debt = financeDao.getDebtById(debtId) ?: error("Deuda no encontrada.")
      require(debt.partyType == "CUSTOMER_RECEIVABLE") { "La deuda no pertenece a un cliente." }
      require(debt.status != "ANNULLED") { "Esta deuda ya fue quitada o anulada." }
      require(debt.remainingBase > BigDecimal.ZERO) { "Esta deuda no tiene saldo pendiente." }

      if (removeCompletely) {
        val removedBase = debt.remainingBase
        financeDao.updateDebt(
          debt.copy(
            remainingBase = MoneyMath.ZERO,
            status = "ANNULLED",
          ),
        )
        recalculateCustomerDebtBalance(businessId, debt.partyId)
        syncSalePendingForDebt(debt, removedBase.negate())

        val cleanReason = reason.trim().ifBlank { "Deuda quitada manualmente" }
        securityDao.insertAuditLog(
          AuditLogEntity(
            businessId = businessId,
            userId = userId,
            action = "CUSTOMER_DEBT_REMOVED",
            entityType = "DEBT",
            entityId = debt.id,
            details = "Deuda #${debt.id} quitada ($removedBase condonados/anulados): $cleanReason",
            timestamp = now,
          ),
        )
      } else {
        require(reduceAmountOriginal != null && reduceAmountOriginal > BigDecimal.ZERO) {
          "El monto a reducir debe ser mayor que cero."
        }
        require(exchangeRateToBase > BigDecimal.ZERO) { "La tasa de cambio debe ser positiva." }
        val reduceBase = MoneyMath.convertToBase(reduceAmountOriginal, exchangeRateToBase)
        require(reduceBase <= debt.remainingBase) {
          "El monto a quitar ($reduceBase) supera el saldo pendiente (${debt.remainingBase})."
        }

        val newRemaining = MoneyMath.subtract(debt.remainingBase, reduceBase).max(MoneyMath.ZERO)
        val newTotal = MoneyMath.subtract(debt.totalBase, reduceBase).max(debt.paidBase)
        val newStatus = when {
          newRemaining.compareTo(BigDecimal.ZERO) == 0 && debt.paidBase > BigDecimal.ZERO -> "PAID"
          newRemaining.compareTo(BigDecimal.ZERO) == 0 -> "ANNULLED"
          debt.paidBase > BigDecimal.ZERO -> "PARTIAL"
          else -> "OPEN"
        }

        financeDao.updateDebt(
          debt.copy(
            totalBase = newTotal,
            remainingBase = newRemaining,
            status = newStatus,
          ),
        )
        recalculateCustomerDebtBalance(businessId, debt.partyId)
        syncSalePendingForDebt(debt, reduceBase.negate())

        val cleanReason = reason.trim().ifBlank { "Ajuste / reducción de deuda" }
        securityDao.insertAuditLog(
          AuditLogEntity(
            businessId = businessId,
            userId = userId,
            action = "CUSTOMER_DEBT_REDUCED",
            entityType = "DEBT",
            entityId = debt.id,
            details = "Deuda #${debt.id} reducida en $reduceBase | Nuevo saldo: $newRemaining ($cleanReason)",
            timestamp = now,
          ),
        )
      }
    }
  }

  /**
   * (DINERO) Mantiene el saldo pendiente de la venta original en
   * línea con su deuda cuando esta se amplía, reduce o quita a mano.
   */
  private suspend fun syncSalePendingForDebt(debt: DebtEntity, deltaPendingBase: BigDecimal) {
    if (debt.referenceType != "SALE") return
    val sale = saleDao.getSaleById(debt.referenceId) ?: return
    if (sale.status == "ANNULLED") return
    val newPending = MoneyMath.add(sale.pendingDebtBase, deltaPendingBase).max(MoneyMath.ZERO)
    saleDao.updateSale(
      sale.copy(
        pendingDebtBase = newPending,
        isCreditSale = newPending > BigDecimal.ZERO,
      ),
    )
  }

  private suspend fun recalculateCustomerDebtBalance(businessId: Long, customerId: Long) {
    val activeRemaining = financeDao.getDebtsForCustomerSync(businessId, customerId)
      .filter { it.status == "OPEN" || it.status == "PARTIAL" }
      .fold(MoneyMath.ZERO) { acc, d -> MoneyMath.add(acc, d.remainingBase) }
    financeDao.updateCustomerDebtBalance(customerId, activeRemaining)
  }

  companion object {
    /**
     * Exact formula: expectedCash = initial + cashSales + cashInflows
     *   - cashExpenses - ownerWithdrawals - cashPurchases - cashRefunds
     * (1.3.21) Los dos últimos términos son nuevos: las compras en
     * efectivo (H1) y los reembolsos por devolución/anulación (H2/H3)
     * antes no existían como acumulados y el cierre los perdía.
     */
    fun computeExpectedCash(session: CashSessionEntity): BigDecimal =
      session.openingCashBase
        .add(session.totalCashSalesBase)
        .add(session.totalCashInflowsBase)
        .subtract(session.totalCashExpensesBase)
        .subtract(session.totalOwnerWithdrawalsBase)
        .subtract(session.totalCashPurchasesBase)
        .subtract(session.totalCashRefundsBase)
        .setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)
  }
}
