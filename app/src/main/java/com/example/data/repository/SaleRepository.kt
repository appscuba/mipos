package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.cost.CostEngine
import com.example.core.money.MoneyMath
import com.example.core.money.RefundAllocator
import com.example.core.money.RefundSlice
import com.example.core.money.RefundSource
import com.example.core.units.UnitConverter
import com.example.data.local.db.AppDatabase
import com.example.data.local.db.entity.AuditLogEntity
import com.example.data.local.db.entity.CashMovementEntity
import com.example.data.local.db.entity.CustomerEntity
import com.example.data.local.db.entity.DebtEntity
import com.example.data.local.db.entity.InventoryMovementEntity
import com.example.data.local.db.entity.PaymentEntity
import com.example.data.local.db.entity.SaleDetailEntity
import com.example.data.local.db.entity.SaleEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

data class SaleLineInput(
  val productId: Long,
  val productName: String,
  val unitLabel: String,
  val enteredQuantity: BigDecimal,
  val conversionFactorToBase: BigDecimal,
  /** Optional explicit unit price in base currency (e.g. presentation sale price). If null, derived from product.salePrice & saleUnits. */
  val overrideUnitSalePriceBase: BigDecimal? = null,
  /** true si la línea se cobra con precio mayorista (v1.3.15). */
  val isWholesale: Boolean = false,
  /** Precio mayorista por unidad de venta, solo cuando isWholesale es true. */
  val wholesalePricePerSaleUnit: BigDecimal? = null,
  /**
   * Precio minorista efectivo en moneda base ya resuelto en el POS
   * (p. ej. USD × tasa vigente cuando el producto tiene activada la
   * actualización con elTOQUE). Si es null, se usa product.salePrice.
   */
  val effectiveSalePrice: BigDecimal? = null,
)

data class SalePaymentInput(
  val paymentMethod: String, // CASH, TRANSFER, USD, OTHER
  val currencyCode: String,
  val originalAmount: BigDecimal,
  val exchangeRateToBase: BigDecimal,
  val isPhysicalCash: Boolean = MoneyMath.isPhysicalCashMethod(paymentMethod),
  val note: String = "",
)

data class ConfirmSaleRequest(
  val businessId: Long,
  val customerId: Long? = null,
  val userId: Long? = null,
  val clientRequestId: String = UUID.randomUUID().toString(),
  val saleDate: Long = System.currentTimeMillis(),
  val discountBase: BigDecimal = MoneyMath.ZERO,
  val payments: List<SalePaymentInput> = emptyList(),
  val notes: String = "",
  val lines: List<SaleLineInput>,
)

data class SaleWithDetails(
  val sale: SaleEntity,
  val customerName: String?,
  val details: List<SaleDetailEntity>,
  val payments: List<PaymentEntity>,
  /** (DINERO) «Nombre (Rol)» del usuario guardado en la venta. */
  val attendedByLabel: String? = null,
)

class SaleRepository(private val db: AppDatabase) {
  private val saleDao = db.saleDao()
  private val inventoryDao = db.inventoryDao()
  private val businessConfigDao = db.businessConfigDao()
  private val securityDao = db.securityDao()

  fun observeCustomers(businessId: Long): Flow<List<CustomerEntity>> =
    saleDao.observeActiveCustomers(businessId)

  fun observeExchangeRates(businessId: Long) =
    businessConfigDao.observeExchangeRates(businessId)

  fun observeSales(businessId: Long): Flow<List<SaleWithDetails>> = combine(
    saleDao.observeSales(businessId),
    saleDao.observeAllCustomers(businessId),
    saleDao.observeAllSaleDetailsForBusiness(businessId),
    saleDao.observeAllSalePaymentsForBusiness(businessId),
    saleDao.observeAllSaleDebtPaymentsForBusiness(businessId),
    securityDao.observeAllUsers(businessId),
    securityDao.observeRoles(),
  ) { values ->
    @Suppress("UNCHECKED_CAST")
    val sales = values[0] as List<SaleEntity>
    @Suppress("UNCHECKED_CAST")
    val customers = values[1] as List<CustomerEntity>
    @Suppress("UNCHECKED_CAST")
    val details = values[2] as List<SaleDetailEntity>
    @Suppress("UNCHECKED_CAST")
    val payments = values[3] as List<PaymentEntity>
    @Suppress("UNCHECKED_CAST")
    val debtPayments = values[4] as List<com.example.data.local.db.dao.SaleDebtPayment>
    @Suppress("UNCHECKED_CAST")
    val users = values[5] as List<com.example.data.local.db.entity.UserEntity>
    @Suppress("UNCHECKED_CAST")
    val roles = values[6] as List<com.example.data.local.db.entity.RoleEntity>
    val customerMap = customers.associateBy { it.id }
    val detailsBySale = details.groupBy { it.saleId }
    val paymentsBySale = payments.groupBy { it.referenceId }
    val debtPaymentsBySale = debtPayments.groupBy({ it.saleId }, { it.payment })
    val userMap = users.associateBy { it.id }
    val roleMap = roles.associateBy { it.id }
    sales.map { sale ->
      SaleWithDetails(
        sale = sale,
        customerName = sale.customerId?.let { customerMap[it]?.name },
        details = detailsBySale[sale.id].orEmpty(),
        // (DINERO) El comprobante refleja también los abonos a la
        // deuda de la venta, no solo el pago inicial.
        payments = (paymentsBySale[sale.id].orEmpty() + debtPaymentsBySale[sale.id].orEmpty())
          .sortedWith(compareBy({ it.paymentDate }, { it.id })),
        attendedByLabel = attendedByLabel(sale.userId?.let { userMap[it] }, roleMap),
      )
    }
  }

  private fun attendedByLabel(
    user: com.example.data.local.db.entity.UserEntity?,
    roleMap: Map<Long, com.example.data.local.db.entity.RoleEntity>,
  ): String? {
    if (user == null) return null
    val roleName = roleMap[user.roleId]?.name?.takeIf { it.isNotBlank() }
    return if (roleName != null) "${user.fullName} ($roleName)" else user.fullName
  }

  /**
   * Una sola venta con sus líneas, pagos y cliente, para el
   * comprobante del POS. El POS ya no trae todo el historial de
   * ventas cada vez que se abre (1.3.16): solo se carga la venta
   * que se acaba de confirmar.
   */
  suspend fun getSaleWithDetails(saleId: Long): SaleWithDetails? {
    val sale = saleDao.getSaleById(saleId) ?: return null
    val debt = saleDao.getDebtByReference("SALE", saleId)
    val debtPayments = debt?.let { saleDao.getPaymentsForReference("DEBT_CUSTOMER", it.id) }.orEmpty()
    val user = sale.userId?.let { securityDao.getUserById(it) }
    val role = user?.let { securityDao.getRoleById(it.roleId) }
    return SaleWithDetails(
      sale = sale,
      customerName = sale.customerId?.let { saleDao.getCustomerById(it)?.name },
      details = saleDao.getSaleDetails(saleId),
      payments = (saleDao.getPaymentsForReference("SALE", saleId) + debtPayments)
        .sortedWith(compareBy({ it.paymentDate }, { it.id })),
      attendedByLabel = attendedByLabel(user, role?.let { mapOf(it.id to it) }.orEmpty()),
    )
  }

  suspend fun saveCustomer(
    businessId: Long,
    customerId: Long? = null,
    name: String,
    phone: String = "",
    address: String = "",
    notes: String = "",
  ): Long {
    val cleanName = name.trim()
    require(cleanName.isNotEmpty()) { "El nombre del cliente es obligatorio." }

    return db.withTransaction {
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
        val current = saleDao.getCustomerById(customerId)
          ?: error("Cliente no encontrado.")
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

  suspend fun confirmSale(request: ConfirmSaleRequest): Long {
    require(request.lines.isNotEmpty()) { "Agrega al menos un producto al carrito." }
    require(request.discountBase >= BigDecimal.ZERO) { "El descuento no puede ser negativo." }
    request.lines.forEach { line ->
      require(line.enteredQuantity > BigDecimal.ZERO) {
        "La cantidad de ${line.productName} debe ser mayor que cero."
      }
      require(line.conversionFactorToBase > BigDecimal.ZERO) {
        "La equivalencia de ${line.productName} debe ser positiva."
      }
    }
    request.payments.forEach { payment ->
      require(payment.originalAmount >= BigDecimal.ZERO) { "El monto de pago no puede ser negativo." }
      require(payment.exchangeRateToBase > BigDecimal.ZERO) { "La tasa de cambio del pago debe ser positiva." }
    }

    return db.withTransaction {
      // Idempotency check against rapid double-tap
      val existingByRequest = saleDao.getSaleByClientRequestId(request.clientRequestId)
      if (existingByRequest != null) {
        return@withTransaction existingByRequest.id
      }

      // Every new sale must belong to an open cash session. Enforce this
      // inside the transaction so no sale or stock movement can be recorded
      // when the cashier has not opened the drawer.
      val openCashSession = saleDao.getOpenCashSession(request.businessId)
        ?: error("Debes iniciar la caja antes de realizar una venta. Ve a la sección Caja y pulsa «Abrir caja».")

      val business = businessConfigDao.getBusinessById(request.businessId)
        ?: error("Negocio no encontrado.")
      val settings = businessConfigDao.getSettings(request.businessId)
      // (1.3.12) La equivalencia de la libra es fija e internacional.
      val gramsPerPound = UnitConverter.GRAMS_PER_POUND
      val allowNegative = settings?.allowNegativeStock ?: false
      val now = System.currentTimeMillis()

      // First pass: validate total stock per product across all cart lines
      val requestedBaseByProduct = mutableMapOf<Long, BigDecimal>()
      val loadedProducts = mutableMapOf<Long, com.example.data.local.db.entity.ProductEntity>()

      for (line in request.lines) {
        val product = loadedProducts.getOrPut(line.productId) {
          inventoryDao.getProductById(line.productId)
            ?: error("Producto no encontrado: ${line.productName}")
        }
        val baseDeducted = UnitConverter.toBaseUnits(line.enteredQuantity, line.conversionFactorToBase)
        val prev = requestedBaseByProduct[line.productId] ?: BigDecimal.ZERO
        requestedBaseByProduct[line.productId] = prev.add(baseDeducted)
      }

      if (!allowNegative) {
        for ((productId, totalReqBase) in requestedBaseByProduct) {
          val product = loadedProducts.getValue(productId)
          if (product.trackInventory && product.stockBaseQty < totalReqBase) {
            error(
              "Stock insuficiente para '${product.name}'. Disponible: ${MoneyMath.formatQuantity(product.stockBaseQty)} ${product.baseUnit}, solicitado: ${MoneyMath.formatQuantity(totalReqBase)} ${product.baseUnit}.",
            )
          }
        }
      }

      // Compute line subtotals, historical costs, and totals
      var subtotalBase = MoneyMath.ZERO
      var totalCostBase = MoneyMath.ZERO

      data class ComputedLine(
        val input: SaleLineInput,
        val product: com.example.data.local.db.entity.ProductEntity,
        val baseDeducted: BigDecimal,
        val unitSalePriceBase: BigDecimal,
        val lineTotalBase: BigDecimal,
        val lineCostBase: BigDecimal,
        val lineGrossProfitBase: BigDecimal,
      )

      val computedLines = request.lines.map { line ->
        val product = loadedProducts.getValue(line.productId)
        val modality = ProductModality.fromCode(product.modality)
        val baseDeducted = UnitConverter.toBaseUnits(line.enteredQuantity, line.conversionFactorToBase)
        val saleUnits = CostEngine.toSaleUnits(
          baseQuantity = baseDeducted,
          modality = modality,
          defaultSaleUnit = product.defaultSaleUnit,
          gramsPerPound = gramsPerPound,
        )

        // Precio de la línea (1.3.15): presentación con precio fijo >
        // mayorista (precio por unidad de venta × unidades de venta) >
        // minorista efectivo (USD × tasa si el producto lo tiene activado,
        // si no el precio guardado) × unidades de venta.
        val lineTotalBase = when {
          line.overrideUnitSalePriceBase != null -> {
            MoneyMath.multiply(line.overrideUnitSalePriceBase, line.enteredQuantity)
          }
          line.isWholesale && line.wholesalePricePerSaleUnit != null -> {
            MoneyMath.multiply(line.wholesalePricePerSaleUnit, saleUnits)
          }
          else -> {
            MoneyMath.multiply(line.effectiveSalePrice ?: product.salePrice, saleUnits)
          }
        }

        // Precio unitario realmente cobrado, expresado por unidad tecleada
        // (lo que muestra el recibo: «12 lb x 470.00 CUP»).
        val unitSalePriceBase = if (line.overrideUnitSalePriceBase != null) {
          line.overrideUnitSalePriceBase.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)
        } else if (line.enteredQuantity > BigDecimal.ZERO) {
          lineTotalBase.divide(line.enteredQuantity, MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)
        } else {
          MoneyMath.ZERO
        }

        val lineCostBase = MoneyMath.multiply(product.avgCostPerSaleUnit, saleUnits)
        val lineGrossProfitBase = CostEngine.computeGrossProfit(lineTotalBase, lineCostBase)

        subtotalBase = MoneyMath.add(subtotalBase, lineTotalBase)
        totalCostBase = MoneyMath.add(totalCostBase, lineCostBase)

        ComputedLine(
          input = line,
          product = product,
          baseDeducted = baseDeducted,
          unitSalePriceBase = unitSalePriceBase,
          lineTotalBase = lineTotalBase,
          lineCostBase = lineCostBase,
          lineGrossProfitBase = lineGrossProfitBase,
        )
      }

      val normalizedDiscount = request.discountBase.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)
      require(normalizedDiscount <= subtotalBase) {
        "El descuento no puede superar el subtotal de la venta."
      }

      val totalBase = MoneyMath.subtract(subtotalBase, normalizedDiscount).max(MoneyMath.ZERO)
      val grossProfitBase = CostEngine.computeGrossProfit(totalBase, totalCostBase)

      // Compute payments
      val validPayments = request.payments.filter { it.originalAmount > BigDecimal.ZERO }
      val convertedPayments = validPayments.map { p ->
        p to MoneyMath.convertToBase(p.originalAmount, p.exchangeRateToBase)
      }
      val paidBase = convertedPayments.fold(MoneyMath.ZERO) { acc, (_, baseAmt) ->
        MoneyMath.add(acc, baseAmt)
      }
      // (DINERO) Tolerancia de un centavo: el cobro exacto en USD
      // reconvertido puede quedar un centavo por debajo (o por
      // encima) del total y no debe crear deuda ni bloquear la venta.
      require(paidBase <= MoneyMath.add(totalBase, MoneyMath.CENT_TOLERANCE)) {
        "El total pagado ($paidBase) no puede superar el total de la venta ($totalBase)."
      }

      val pendingDebtBase = MoneyMath.pendingAfterPayment(totalBase, paidBase)
      val paidBaseStored = if (pendingDebtBase.compareTo(BigDecimal.ZERO) == 0) {
        totalBase
      } else {
        paidBase
      }
      if (pendingDebtBase > BigDecimal.ZERO && request.customerId == null) {
        error("Selecciona un cliente para registrar la venta a crédito o pago parcial.")
      }

      // (DINERO) Máximo sufijo + 1, no count+1: un hueco en la
      // numeración hacía chocar el recibo con el índice único.
      val receiptNumber = nextReceiptNumber(saleDao.maxReceiptSuffixForBusiness(request.businessId))

      val saleId = saleDao.insertSale(
        SaleEntity(
          businessId = request.businessId,
          customerId = request.customerId,
          userId = request.userId,
          cashSessionId = openCashSession?.id,
          receiptNumber = receiptNumber,
          clientRequestId = request.clientRequestId,
          saleDate = request.saleDate,
          currencyCode = business.primaryCurrency,
          exchangeRateToBase = BigDecimal("1.0000"),
          subtotalBase = subtotalBase,
          discountBase = normalizedDiscount,
          totalBase = totalBase,
          totalOriginal = totalBase,
          paidBase = paidBaseStored,
          pendingDebtBase = pendingDebtBase,
          totalCostOfGoodsBase = totalCostBase,
          grossProfitBase = grossProfitBase,
          isCreditSale = pendingDebtBase > BigDecimal.ZERO,
          status = "CONFIRMED",
          notes = request.notes.trim(),
          createdAt = now,
        ),
      )

      // Deduct inventory & write SaleDetailEntity + InventoryMovementEntity
      val currentStocks = loadedProducts.mapValues { it.value.stockBaseQty }.toMutableMap()
      val detailEntities = mutableListOf<SaleDetailEntity>()

      for (cl in computedLines) {
        val currentStock = currentStocks.getValue(cl.product.id)
        val newStock = if (cl.product.trackInventory) {
          currentStock.subtract(cl.baseDeducted).setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP)
        } else {
          currentStock
        }
        currentStocks[cl.product.id] = newStock

        if (cl.product.trackInventory) {
          inventoryDao.updateProductStock(cl.product.id, newStock, now)
        }

        detailEntities.add(
          SaleDetailEntity(
            saleId = saleId,
            productId = cl.product.id,
            productNameSnapshot = cl.product.name,
            unitLabel = cl.input.unitLabel,
            enteredQuantity = cl.input.enteredQuantity.setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP),
            appliedEquivalence = cl.input.conversionFactorToBase.setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP),
            baseQuantityDeducted = cl.baseDeducted,
            returnedBaseQuantity = BigDecimal.ZERO.setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP),
            unitSalePriceBase = cl.unitSalePriceBase,
            historicalUnitCostBase = cl.product.avgCostPerSaleUnit,
            lineTotalBase = cl.lineTotalBase,
            lineCostBase = cl.lineCostBase,
            lineGrossProfitBase = cl.lineGrossProfitBase,
            isWholesale = cl.input.isWholesale,
          ),
        )

        inventoryDao.insertMovement(
          InventoryMovementEntity(
            businessId = request.businessId,
            productId = cl.product.id,
            userId = request.userId,
            movementType = "SALE_OUT",
            quantityBaseDelta = cl.baseDeducted.negate(),
            stockAfterBase = newStock,
            enteredQuantity = cl.input.enteredQuantity.setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP),
            enteredUnitLabel = cl.input.unitLabel,
            appliedEquivalence = cl.input.conversionFactorToBase.setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP),
            unitCostSnapshot = cl.product.avgCostPerSaleUnit,
            referenceType = "SALE",
            referenceId = saleId,
            note = "Venta $receiptNumber",
            timestamp = now,
          ),
        )
      }

      saleDao.insertSaleDetails(detailEntities)

      // Record payments & open cash session movements if applicable
      var sessionCashAdded = MoneyMath.ZERO
      var sessionTransferAdded = MoneyMath.ZERO

      for ((paymentInput, baseAmount) in convertedPayments) {
        val normCurrency = paymentInput.currencyCode.trim().uppercase()
        saleDao.insertPayment(
          PaymentEntity(
            businessId = request.businessId,
            userId = request.userId,
            referenceType = "SALE",
            referenceId = saleId,
            paymentMethod = paymentInput.paymentMethod,
            currencyCode = normCurrency,
            originalAmount = paymentInput.originalAmount.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP),
            exchangeRateToBase = paymentInput.exchangeRateToBase.setScale(MoneyMath.RATE_SCALE, RoundingMode.HALF_UP),
            convertedAmountBase = baseAmount,
            isPhysicalCash = paymentInput.isPhysicalCash,
            paymentDate = now,
            note = paymentInput.note.ifBlank { "Cobro venta $receiptNumber" },
          ),
        )

        if (openCashSession != null && baseAmount > BigDecimal.ZERO) {
          val isCash = paymentInput.isPhysicalCash
          // (DINERO) El esperado del cajón es de la moneda base: el
          // USD físico se arquea por moneda desde los movimientos y
          // no infla el esperado en CUP.
          if (isCash && normCurrency == business.primaryCurrency) {
            sessionCashAdded = MoneyMath.add(sessionCashAdded, baseAmount)
          } else if (!isCash) {
            sessionTransferAdded = MoneyMath.add(sessionTransferAdded, baseAmount)
          }
          saleDao.insertCashMovement(
            CashMovementEntity(
              businessId = request.businessId,
              cashSessionId = openCashSession.id,
              userId = request.userId,
              movementType = if (isCash) "SALE_CASH" else "SALE_TRANSFER",
              affectsPhysicalCash = isCash,
              currencyCode = normCurrency,
              originalAmount = paymentInput.originalAmount.setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP),
              exchangeRateToBase = paymentInput.exchangeRateToBase.setScale(MoneyMath.RATE_SCALE, RoundingMode.HALF_UP),
              signedAmountBase = baseAmount,
              description = "Venta $receiptNumber (${paymentInput.paymentMethod})",
              referenceType = "SALE",
              referenceId = saleId,
              timestamp = now,
            ),
          )
        }
      }

      if (openCashSession != null && (sessionCashAdded > BigDecimal.ZERO || sessionTransferAdded > BigDecimal.ZERO)) {
        saleDao.updateCashSession(
          openCashSession.copy(
            totalCashSalesBase = MoneyMath.add(openCashSession.totalCashSalesBase, sessionCashAdded),
            totalTransferSalesBase = MoneyMath.add(openCashSession.totalTransferSalesBase, sessionTransferAdded),
            expectedCashBase = MoneyMath.add(openCashSession.expectedCashBase, sessionCashAdded),
          ),
        )
      }

      // Customer receivable debt if credit / partial payment
      if (pendingDebtBase > BigDecimal.ZERO && request.customerId != null) {
        val customer = saleDao.getCustomerById(request.customerId)
          ?: error("Cliente no encontrado.")
        saleDao.insertDebt(
          DebtEntity(
            businessId = request.businessId,
            partyType = "CUSTOMER_RECEIVABLE",
            partyId = customer.id,
            referenceType = "SALE",
            referenceId = saleId,
            currencyCode = business.primaryCurrency,
            originalAmount = pendingDebtBase,
            exchangeRateToBase = BigDecimal("1.0000"),
            totalBase = pendingDebtBase,
            paidBase = MoneyMath.ZERO,
            remainingBase = pendingDebtBase,
            status = "OPEN",
            createdAt = now,
          ),
        )
        saleDao.updateCustomerDebtBalance(
          customerId = customer.id,
          newBalance = MoneyMath.add(customer.debtBalanceBase, pendingDebtBase),
        )
      }

      securityDao.insertAuditLog(
        AuditLogEntity(
          businessId = request.businessId,
          userId = request.userId,
          action = "SALE_CONFIRMED",
          entityType = "SALE",
          entityId = saleId,
          details = "Venta $receiptNumber confirmada: Total ${MoneyMath.format(totalBase, business.primaryCurrency)} | Costo ${MoneyMath.format(totalCostBase, business.primaryCurrency)} | Ganancia ${MoneyMath.format(grossProfitBase, business.primaryCurrency)}",
          timestamp = now,
        ),
      )

      saleId
    }
  }

  /**
   * Non-destructive partial return of a single sale detail line.
   * Restores inventory using the original historical unit cost & equivalence snapshot.
   */
  suspend fun returnSaleItem(
    businessId: Long,
    saleId: Long,
    saleDetailId: Long,
    returnEnteredQty: BigDecimal,
    reason: String = "Devolución parcial",
    userId: Long? = null,
  ) {
    require(returnEnteredQty > BigDecimal.ZERO) { "La cantidad a devolver debe ser mayor que cero." }
    val now = System.currentTimeMillis()

    db.withTransaction {
      val sale = saleDao.getSaleById(saleId) ?: error("Venta no encontrada.")
      require(sale.status != "ANNULLED") { "No se puede devolver una venta ya anulada." }

      val detail = saleDao.getSaleDetailById(saleDetailId) ?: error("Detalle de venta no encontrado.")
      require(detail.saleId == saleId) { "El detalle no pertenece a esta venta." }

      val remainingBaseToReturn = detail.baseQuantityDeducted.subtract(detail.returnedBaseQuantity)
      val returnBaseQty = UnitConverter.toBaseUnits(returnEnteredQty, detail.appliedEquivalence)
      require(returnBaseQty > BigDecimal.ZERO && returnBaseQty <= remainingBaseToReturn) {
        "La cantidad a devolver supera lo pendiente por devolver en esta línea."
      }

      val product = inventoryDao.getProductById(detail.productId) ?: error("Producto no encontrado.")
      val newStock = if (product.trackInventory) {
        product.stockBaseQty.add(returnBaseQty).setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP)
      } else {
        product.stockBaseQty
      }
      if (product.trackInventory) {
        inventoryDao.updateProductStock(product.id, newStock, now)
      }

      inventoryDao.insertMovement(
        InventoryMovementEntity(
          businessId = businessId,
          productId = product.id,
          userId = userId,
          movementType = "SALE_RETURN_IN",
          quantityBaseDelta = returnBaseQty,
          stockAfterBase = newStock,
          enteredQuantity = returnEnteredQty.setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP),
          enteredUnitLabel = detail.unitLabel,
          appliedEquivalence = detail.appliedEquivalence,
          unitCostSnapshot = detail.historicalUnitCostBase,
          referenceType = "SALE_RETURN",
          referenceId = saleId,
          note = "$reason (${sale.receiptNumber})",
          timestamp = now,
        ),
      )

      val ratio = returnBaseQty.divide(detail.baseQuantityDeducted, 8, RoundingMode.HALF_UP)
      val returnedTotalBase = detail.lineTotalBase.multiply(ratio).setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)
      val returnedCostBase = detail.lineCostBase.multiply(ratio).setScale(MoneyMath.MONEY_SCALE, RoundingMode.HALF_UP)
      val updatedReturnedBaseQty = detail.returnedBaseQuantity.add(returnBaseQty).setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP)

      val newLineTotal = MoneyMath.subtract(detail.lineTotalBase, returnedTotalBase).max(MoneyMath.ZERO)
      val newLineCost = MoneyMath.subtract(detail.lineCostBase, returnedCostBase).max(MoneyMath.ZERO)
      val newLineProfit = CostEngine.computeGrossProfit(newLineTotal, newLineCost)

      saleDao.updateSaleDetail(
        detail.copy(
          returnedBaseQuantity = updatedReturnedBaseQty,
          lineTotalBase = newLineTotal,
          lineCostBase = newLineCost,
          lineGrossProfitBase = newLineProfit,
        ),
      )

      // Recompute sale totals
      val allDetails = saleDao.getSaleDetails(saleId)
      val allReturned = allDetails.all { it.returnedBaseQuantity.compareTo(it.baseQuantityDeducted) >= 0 }

      val newSubtotal = MoneyMath.subtract(sale.subtotalBase, returnedTotalBase).max(MoneyMath.ZERO)
      val newTotal = MoneyMath.subtract(newSubtotal, sale.discountBase).max(MoneyMath.ZERO)
      val newCost = MoneyMath.subtract(sale.totalCostOfGoodsBase, returnedCostBase).max(MoneyMath.ZERO)
      val newProfit = CostEngine.computeGrossProfit(newTotal, newCost)

      // Adjust pending debt first before cash refund
      var newPendingDebt = sale.pendingDebtBase
      var newPaid = sale.paidBase
      var refundBase = MoneyMath.ZERO
      val totalReduction = MoneyMath.subtract(sale.totalBase, newTotal).max(MoneyMath.ZERO)

      if (totalReduction > BigDecimal.ZERO) {
        if (newPendingDebt >= totalReduction) {
          newPendingDebt = MoneyMath.subtract(newPendingDebt, totalReduction)
          reduceCustomerDebtForReturn(sale, totalReduction)
        } else {
          val debtPart = newPendingDebt
          if (debtPart > BigDecimal.ZERO) {
            reduceCustomerDebtForReturn(sale, debtPart)
          }
          refundBase = MoneyMath.subtract(totalReduction, debtPart)
          newPendingDebt = MoneyMath.ZERO
          newPaid = MoneyMath.subtract(newPaid, refundBase).max(MoneyMath.ZERO)
        }
      }

      if (refundBase > BigDecimal.ZERO) {
        // (DINERO) El reembolso sigue el método original de cobro:
        // efectivo en moneda base sale del cajón (totalCashRefundsBase),
        // USD físico sale en USD (movimiento por moneda, sin tocar el
        // esperado en CUP) y la transferencia se reversa sin cajón.
        // Antes todo se suponía efectivo CUP.
        val slices = refundSlicesForSale(sale, refundBase)
        val physicalBase = slices
          .filter { it.isPhysicalCash && it.currencyCode == sale.currencyCode }
          .fold(MoneyMath.ZERO) { acc, slice -> MoneyMath.add(acc, slice.baseAmount) }
        val hasPhysical = slices.any { it.isPhysicalCash }
        val openSession = saleDao.getOpenCashSession(businessId)
        if (hasPhysical && openSession == null) {
          error("Abre la caja diaria antes de devolver efectivo de esta venta.")
        }
        if (openSession != null) {
          for (slice in slices) {
            saleDao.insertCashMovement(
              CashMovementEntity(
                businessId = businessId,
                cashSessionId = openSession.id,
                userId = userId,
                movementType = if (slice.isPhysicalCash) "REFUND_CASH" else "REFUND_TRANSFER",
                affectsPhysicalCash = slice.isPhysicalCash,
                currencyCode = slice.currencyCode,
                originalAmount = slice.originalAmount,
                exchangeRateToBase = sliceRate(slice),
                signedAmountBase = slice.baseAmount.negate(),
                description = "Devolución en ${sale.receiptNumber}: $reason [método: ${slice.paymentMethod}]",
                referenceType = "SALE_RETURN",
                referenceId = saleId,
                timestamp = now,
              ),
            )
          }
          if (physicalBase > BigDecimal.ZERO) {
            val updatedSession = openSession.copy(
              totalCashRefundsBase = MoneyMath.add(openSession.totalCashRefundsBase, physicalBase),
            )
            saleDao.updateCashSession(
              updatedSession.copy(expectedCashBase = FinanceRepository.computeExpectedCash(updatedSession)),
            )
          }
        }
      }

      saleDao.updateSale(
        sale.copy(
          subtotalBase = newSubtotal,
          totalBase = newTotal,
          totalOriginal = newTotal,
          paidBase = newPaid,
          pendingDebtBase = newPendingDebt,
          totalCostOfGoodsBase = newCost,
          grossProfitBase = newProfit,
          status = if (allReturned) "ANNULLED" else "PARTIALLY_RETURNED",
        ),
      )

      securityDao.insertAuditLog(
        AuditLogEntity(
          businessId = businessId,
          userId = userId,
          action = "SALE_RETURN",
          entityType = "SALE",
          entityId = saleId,
          details = "Devolución en ${sale.receiptNumber}: ${MoneyMath.formatQuantity(returnEnteredQty)} ${detail.unitLabel} de ${detail.productNameSnapshot} ($reason)",
          timestamp = now,
        ),
      )
    }
  }

  private suspend fun reduceCustomerDebtForReturn(sale: SaleEntity, amount: BigDecimal) {
    val debt = saleDao.getDebtByReference("SALE", sale.id) ?: return
    val newRemaining = MoneyMath.subtract(debt.remainingBase, amount).max(MoneyMath.ZERO)
    val newStatus = if (newRemaining.compareTo(BigDecimal.ZERO) == 0) "PAID" else debt.status
    saleDao.updateDebt(debt.copy(remainingBase = newRemaining, status = newStatus))
    sale.customerId?.let { custId ->
      saleDao.getCustomerById(custId)?.let { customer ->
        saleDao.updateCustomerDebtBalance(
          custId,
          MoneyMath.subtract(customer.debtBalanceBase, amount).max(MoneyMath.ZERO),
        )
      }
    }
  }

  /**
   * Non-destructive annulment of an entire sale: preserves the historical record,
   * restores remaining unreturned inventory, and cancels open customer debt.
   */
  suspend fun annulSale(
    businessId: Long,
    saleId: Long,
    reason: String = "Anulación de venta",
    userId: Long? = null,
  ) {
    val now = System.currentTimeMillis()
    db.withTransaction {
      val sale = saleDao.getSaleById(saleId) ?: error("Venta no encontrada.")
      require(sale.status != "ANNULLED") { "Esta venta ya fue anulada." }

      val details = saleDao.getSaleDetails(saleId)
      for (detail in details) {
        val qtyToRestore = detail.baseQuantityDeducted.subtract(detail.returnedBaseQuantity)
        if (qtyToRestore > BigDecimal.ZERO) {
          // (1.3.21, B5) Antes un producto inexistente se saltaba con
          // `?: continue` y esa línea quedaba sin restaurar stock, en
          // silencio. Ahora la anulación completa falla de forma
          // explícita y la transacción no deja nada a medias.
          val product = inventoryDao.getProductById(detail.productId)
            ?: error(
              "No se puede anular la venta: el producto «${detail.productNameSnapshot}» " +
                "(#${detail.productId}) ya no existe. Revisa el inventario antes de reintentarlo.",
            )
          val newStock = if (product.trackInventory) {
            product.stockBaseQty.add(qtyToRestore).setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP)
          } else {
            product.stockBaseQty
          }
          if (product.trackInventory) {
            inventoryDao.updateProductStock(product.id, newStock, now)
          }
          inventoryDao.insertMovement(
            InventoryMovementEntity(
              businessId = businessId,
              productId = product.id,
              userId = userId,
              movementType = "SALE_ANNUL_IN",
              quantityBaseDelta = qtyToRestore,
              stockAfterBase = newStock,
              enteredQuantity = detail.enteredQuantity,
              enteredUnitLabel = detail.unitLabel,
              appliedEquivalence = detail.appliedEquivalence,
              unitCostSnapshot = detail.historicalUnitCostBase,
              referenceType = "SALE_ANNUL",
              referenceId = saleId,
              note = "$reason (${sale.receiptNumber})",
              timestamp = now,
            ),
          )
        }
      }

      // (1.3.21, H3 + DINERO) Anular revierte lo cobrado por el
      // método original: efectivo en moneda base sale del cajón
      // (totalCashRefundsBase), USD físico sale en USD, y la
      // transferencia (incluidos abonos a la deuda por transferencia,
      // que antes no se reversaban) se reversa sin tocar el cajón.
      // Lo ya devuelto por devoluciones parciales se descuenta por
      // método, no todo del efectivo como antes.
      val debt = saleDao.getDebtByReference("SALE", saleId)
      val slices = refundSlicesForSale(sale, BigDecimal("999999999.99"))
      val cashToReverse = slices
        .filter { it.isPhysicalCash && it.currencyCode == sale.currencyCode }
        .fold(MoneyMath.ZERO) { acc, slice -> MoneyMath.add(acc, slice.baseAmount) }
      val physicalForeignToReverse = slices
        .filter { it.isPhysicalCash && it.currencyCode != sale.currencyCode }
        .fold(MoneyMath.ZERO) { acc, slice -> MoneyMath.add(acc, slice.baseAmount) }
      val transferToReverse = slices
        .filter { !it.isPhysicalCash }
        .fold(MoneyMath.ZERO) { acc, slice -> MoneyMath.add(acc, slice.baseAmount) }
      val hasPhysical = slices.any { it.isPhysicalCash }

      var openSession = if (slices.isNotEmpty()) {
        saleDao.getOpenCashSession(businessId)
      } else {
        null
      }
      if (hasPhysical && openSession == null) {
        error(
          "Abre la caja diaria antes de anular esta venta: hay que devolver " +
            "${MoneyMath.add(cashToReverse, physicalForeignToReverse)} en efectivo.",
        )
      }
      if (openSession != null) {
        var session = checkNotNull(openSession)
        for (slice in slices) {
          saleDao.insertCashMovement(
            CashMovementEntity(
              businessId = businessId,
              cashSessionId = session.id,
              userId = userId,
              movementType = if (slice.isPhysicalCash) "REFUND_CASH" else "SALE_ANNUL_TRANSFER",
              affectsPhysicalCash = slice.isPhysicalCash,
              currencyCode = slice.currencyCode,
              originalAmount = slice.originalAmount,
              exchangeRateToBase = sliceRate(slice),
              signedAmountBase = slice.baseAmount.negate(),
              description = "Anulación ${sale.receiptNumber}: reversión [método: ${slice.paymentMethod}]",
              referenceType = "SALE_ANNUL",
              referenceId = saleId,
              timestamp = now,
            ),
          )
        }
        if (cashToReverse > BigDecimal.ZERO) {
          session = session.copy(
            totalCashRefundsBase = MoneyMath.add(session.totalCashRefundsBase, cashToReverse),
          )
        }
        // El total de transferencias solo se ajusta si la anulación
        // ocurre en la misma caja de la venta; en otra caja no se
        // toca su total para no contaminarlo.
        if (transferToReverse > BigDecimal.ZERO && sale.cashSessionId == session.id) {
          session = session.copy(
            totalTransferSalesBase = MoneyMath.subtract(session.totalTransferSalesBase, transferToReverse)
              .max(MoneyMath.ZERO),
          )
        }
        val savedSession = session.copy(
          expectedCashBase = FinanceRepository.computeExpectedCash(session),
        )
        saleDao.updateCashSession(savedSession)
        openSession = savedSession
      }

      if (debt != null && debt.status != "ANNULLED") {
        val customer = saleDao.getCustomerById(debt.partyId)
        if (customer != null) {
          val reduced = MoneyMath.subtract(customer.debtBalanceBase, debt.remainingBase).max(MoneyMath.ZERO)
          saleDao.updateCustomerDebtBalance(customer.id, reduced)
        }
        saleDao.updateDebt(debt.copy(remainingBase = MoneyMath.ZERO, status = "ANNULLED"))
      }

      saleDao.updateSale(
        sale.copy(
          // El dinero cobrado se devolvió (efectivo) o se reversó
          // (transferencia): ya no hay nada pagado ni pendiente.
          // subtotalBase/totalBase se conservan como registro
          // histórico; los reportes excluyen las ventas anuladas.
          paidBase = MoneyMath.ZERO,
          pendingDebtBase = MoneyMath.ZERO,
          status = "ANNULLED",
        ),
      )

      securityDao.insertAuditLog(
        AuditLogEntity(
          businessId = businessId,
          userId = userId,
          action = "SALE_ANNULLED",
          entityType = "SALE",
          entityId = saleId,
          details = "Venta ${sale.receiptNumber} anulada: $reason | " +
            "Reembolso efectivo: $cashToReverse | Efectivo otra moneda (base): $physicalForeignToReverse | " +
            "Reversión transferencia: $transferToReverse",
          timestamp = now,
        ),
      )
    }
  }

  /**
   * (DINERO) Partes a devolver de una venta por método original:
   * pagos de la venta + abonos a su deuda, menos lo ya devuelto en
   * devoluciones parciales (movimientos SALE_RETURN). Sin pagos
   * registrados (datos viejos) se supone efectivo en moneda base.
   */
  private suspend fun refundSlicesForSale(sale: SaleEntity, refundBase: BigDecimal): List<RefundSlice> {
    val salePayments = saleDao.getPaymentsForReference("SALE", sale.id)
    val debt = saleDao.getDebtByReference("SALE", sale.id)
    val debtPayments = debt?.let { saleDao.getPaymentsForReference("DEBT_CUSTOMER", it.id) }.orEmpty()
    val sources = (salePayments + debtPayments).map { payment ->
      RefundSource(
        paymentMethod = payment.paymentMethod,
        currencyCode = payment.currencyCode,
        // Pagos viejos en USD quedaron marcados como no físicos.
        isPhysicalCash = payment.isPhysicalCash || payment.paymentMethod == "USD",
        originalAmount = payment.originalAmount,
        baseAmount = payment.convertedAmountBase,
      )
    }
    if (sources.isEmpty()) {
      val amount = refundBase.min(sale.paidBase)
      return if (amount > BigDecimal.ZERO) {
        listOf(RefundSlice("CASH", sale.currencyCode, true, amount, amount))
      } else {
        emptyList()
      }
    }
    val alreadyRefunded = saleDao.getCashMovementsForReference("SALE_RETURN", sale.id)
      .filter { it.signedAmountBase < BigDecimal.ZERO }
      .map { movement ->
        val method = Regex("\\[método: ([A-Z_]+)]").find(movement.description)?.groupValues?.get(1)
          ?: when {
            movement.affectsPhysicalCash && movement.currencyCode != sale.currencyCode -> "USD"
            movement.affectsPhysicalCash -> "CASH"
            else -> "TRANSFER"
          }
        RefundSlice(
          paymentMethod = method,
          currencyCode = movement.currencyCode,
          isPhysicalCash = movement.affectsPhysicalCash,
          originalAmount = movement.originalAmount,
          baseAmount = movement.signedAmountBase.abs(),
        )
      }
    return RefundAllocator.allocate(sources, alreadyRefunded, refundBase)
  }

  private fun sliceRate(slice: RefundSlice): BigDecimal =
    if (slice.originalAmount > BigDecimal.ZERO) {
      slice.baseAmount.divide(slice.originalAmount, MoneyMath.RATE_SCALE, RoundingMode.HALF_UP)
    } else {
      BigDecimal("1.0000")
    }

  companion object {
    /** (DINERO) Siguiente recibo tras el máximo sufijo existente. */
    fun nextReceiptNumber(maxSuffix: Long): String =
      "V-" + (maxSuffix + 1).toString().padStart(5, '0')
  }
}
