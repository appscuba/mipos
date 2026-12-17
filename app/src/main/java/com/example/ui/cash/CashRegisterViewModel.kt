package com.example.ui.cash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.entity.CashCountEntity
import com.example.data.local.db.entity.CashMovementEntity
import com.example.data.local.db.entity.CashSessionEntity
import com.example.data.local.db.entity.ExchangeRateEntity
import com.example.data.repository.BusinessRepository
import com.example.data.repository.CashAdjustmentType
import com.example.data.repository.FinanceRepository
import com.example.ui.MODULE_UI_STATE_KEEP_ALIVE_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import java.math.BigDecimal

data class CashRegisterUiState(
  val businessId: Long = 0L,
  val primaryCurrency: String = "CUP",
  val openSession: CashSessionEntity? = null,
  val sessionsHistory: List<CashSessionEntity> = emptyList(),
  val openSessionMovements: List<CashMovementEntity> = emptyList(),
  val exchangeRates: List<ExchangeRateEntity> = emptyList(),
  /** (1.3.17) Arqueos guardados, por id de sesión (el más reciente de cada una). */
  val cashCountsBySession: Map<Long, CashCountEntity> = emptyMap(),
  val isSaving: Boolean = false,
  val feedbackMessage: String? = null,
)

class CashRegisterViewModel(
  private val businessIdFlow: StateFlow<Long>,
  private val financeRepository: FinanceRepository,
  private val businessRepository: BusinessRepository,
  private val currentUserIdProvider: () -> Long? = { null },
) : ViewModel() {

  private val isSaving = MutableStateFlow(false)
  private val feedbackMessage = MutableStateFlow<String?>(null)

  @OptIn(ExperimentalCoroutinesApi::class)
  private val baseFlow = businessIdFlow.flatMapLatest { bizId ->
    if (bizId <= 0L) {
      flowOf(null)
    } else {
      combine(
        financeRepository.observeOpenCashSession(bizId),
        financeRepository.observeCashSessions(bizId),
        financeRepository.observeExchangeRates(bizId),
        businessRepository.observeWorkspaceSnapshot(),
      ) { openSession, allSessions, rates, workspace ->
        CashDomainBundle(
          businessId = bizId,
          primaryCurrency = workspace.business?.primaryCurrency ?: "CUP",
          openSession = openSession,
          sessions = allSessions,
          rates = rates,
        )
      }
    }
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  private val movementsFlow = baseFlow.flatMapLatest { bundle ->
    val sessionId = bundle?.openSession?.id
    if (sessionId == null) {
      flowOf(emptyList())
    } else {
      financeRepository.observeCashMovementsForSession(sessionId)
    }
  }

  /** (1.3.17) Arqueos recientes del negocio, para mostrarlos en el historial. */
  @OptIn(ExperimentalCoroutinesApi::class)
  private val cashCountsFlow = baseFlow.flatMapLatest { bundle ->
    val bizId = bundle?.businessId
    if (bizId == null || bizId <= 0L) {
      flowOf(emptyList())
    } else {
      financeRepository.observeRecentCashCounts(bizId)
    }
  }

  val uiState: StateFlow<CashRegisterUiState> = combine(
    baseFlow,
    movementsFlow,
    cashCountsFlow,
    isSaving,
    feedbackMessage,
  ) { bundle, movements, counts, saving, msg ->
    if (bundle == null) {
      CashRegisterUiState(isSaving = saving, feedbackMessage = msg)
    } else {
      CashRegisterUiState(
        businessId = bundle.businessId,
        primaryCurrency = bundle.primaryCurrency,
        openSession = bundle.openSession,
        sessionsHistory = bundle.sessions.filter { it.status == "CLOSED" },
        openSessionMovements = movements,
        exchangeRates = bundle.rates,
        cashCountsBySession = counts
          .groupBy { it.cashSessionId }
          .mapValues { (_, list) -> list.maxByOrNull { it.createdAt }!! },
        isSaving = saving,
        feedbackMessage = msg,
      )
    }
  }.flowOn(Dispatchers.Default).stateIn(
    scope = viewModelScope,
    // (1.3.21) El cálculo pesado (filtros, totales, agregados de
    // Room) corre en Default, no en el hilo principal, y el flujo
    // sigue vivo 5 min tras salir del módulo: volver a él no
    // re-suscribe ni recalcula nada durante la transición.
    started = SharingStarted.WhileSubscribed(MODULE_UI_STATE_KEEP_ALIVE_MS),
    initialValue = CashRegisterUiState(),
  )

  fun clearFeedback() {
    feedbackMessage.value = null
  }

  fun openSession(openingCashBase: BigDecimal, notes: String, onSuccess: () -> Unit = {}) {
    val bizId = uiState.value.businessId
    if (bizId <= 0L) return
    viewModelScope.launch {
      isSaving.value = true
      try {
        financeRepository.openCashSession(
          businessId = bizId,
          openingCashBase = openingCashBase,
          notes = notes,
          userId = currentUserIdProvider(),
        )
        feedbackMessage.value = "Caja diaria abierta correctamente"
        onSuccess()
      } catch (e: Exception) {
        feedbackMessage.value = e.message ?: "No se pudo abrir la caja."
      } finally {
        isSaving.value = false
      }
    }
  }

  fun recordCashAdjustment(
    type: CashAdjustmentType,
    amountOriginal: BigDecimal,
    currencyCode: String,
    exchangeRateToBase: BigDecimal,
    description: String,
    onSuccess: () -> Unit,
  ) {
    val bizId = uiState.value.businessId
    if (bizId <= 0L) return
    viewModelScope.launch {
      isSaving.value = true
      try {
        financeRepository.recordCashAdjustment(
          businessId = bizId,
          type = type,
          amountOriginal = amountOriginal,
          currencyCode = currencyCode,
          exchangeRateToBase = exchangeRateToBase,
          affectsPhysicalCash = true,
          description = description,
          userId = currentUserIdProvider(),
        )
        feedbackMessage.value = "${type.label} registrado en caja"
        onSuccess()
      } catch (e: Exception) {
        feedbackMessage.value = e.message ?: "No se pudo registrar el movimiento."
      } finally {
        isSaving.value = false
      }
    }
  }

  fun closeSession(
    sessionId: Long,
    countedCashBase: BigDecimal,
    notes: String,
    onSuccess: () -> Unit,
  ) {
    val bizId = uiState.value.businessId
    if (bizId <= 0L) return
    viewModelScope.launch {
      isSaving.value = true
      try {
        val closed = financeRepository.closeCashSession(
          businessId = bizId,
          sessionId = sessionId,
          countedCashBase = countedCashBase,
          notes = notes,
          userId = currentUserIdProvider(),
        )
        val diff = closed.differenceBase ?: BigDecimal.ZERO
        feedbackMessage.value = "Caja cerrada • Diferencia: $diff ${uiState.value.primaryCurrency}"
        onSuccess()
      } catch (e: Exception) {
        feedbackMessage.value = e.message ?: "No se pudo cerrar la caja."
      } finally {
        isSaving.value = false
      }
    }
  }

  /**
   * (1.3.17) Cierra la caja con el arqueo de billetes: el total contado
   * se calcula desde el conteo por denominación y el registro del
   * arqueo queda guardado junto al cierre.
   */
  fun closeSessionWithCashCount(
    sessionId: Long,
    counts: Map<Int, Int>,
    notes: String,
    onSuccess: () -> Unit,
  ) = closeSessionWithCashCounts(
    sessionId = sessionId,
    countsByCurrency = mapOf(uiState.value.primaryCurrency to counts),
    notes = notes,
    onSuccess = onSuccess,
  )

  /** (DINERO) Cierre con arqueo por moneda (CUP + USD físico). */
  fun closeSessionWithCashCounts(
    sessionId: Long,
    countsByCurrency: Map<String, Map<Int, Int>>,
    notes: String,
    onSuccess: () -> Unit,
  ) {
    val bizId = uiState.value.businessId
    if (bizId <= 0L) return
    viewModelScope.launch {
      isSaving.value = true
      try {
        val closed = financeRepository.closeCashSessionWithCounts(
          businessId = bizId,
          sessionId = sessionId,
          countsByCurrency = countsByCurrency,
          notes = notes,
          userId = currentUserIdProvider(),
        )
        val diff = closed.differenceBase ?: BigDecimal.ZERO
        val diffText = when {
          diff > BigDecimal.ZERO -> "Sobrante: $diff ${uiState.value.primaryCurrency}"
          diff < BigDecimal.ZERO -> "Faltante: ${diff.abs()} ${uiState.value.primaryCurrency}"
          else -> "Sin diferencia"
        }
        feedbackMessage.value = "Caja cerrada con arqueo • $diffText"
        onSuccess()
      } catch (e: Exception) {
        feedbackMessage.value = e.message ?: "No se pudo cerrar la caja."
      } finally {
        isSaving.value = false
      }
    }
  }

  private data class CashDomainBundle(
    val businessId: Long,
    val primaryCurrency: String,
    val openSession: CashSessionEntity?,
    val sessions: List<CashSessionEntity>,
    val rates: List<ExchangeRateEntity>,
  )

  class Factory(
    private val businessIdFlow: StateFlow<Long>,
    private val financeRepository: FinanceRepository,
    private val businessRepository: BusinessRepository,
    private val currentUserIdProvider: () -> Long? = { null },
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      CashRegisterViewModel(businessIdFlow, financeRepository, businessRepository, currentUserIdProvider) as T
  }
}
