package com.example.ui.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.money.MoneyMath
import com.example.data.local.db.entity.BusinessEntity
import com.example.data.repository.BusinessReportSnapshot
import com.example.data.repository.BusinessRepository
import com.example.data.repository.ReportPeriodPreset
import com.example.data.repository.ReportsRepository
import com.example.ui.MODULE_UI_STATE_KEEP_ALIVE_MS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class ReportsUiState(
  val businessId: Long = 0L,
  val businessName: String = "Stock+",
  val business: BusinessEntity? = null,
  val selectedPreset: ReportPeriodPreset = ReportPeriodPreset.THIS_MONTH,
  val customRangeMillis: Pair<Long, Long>? = null,
  val report: BusinessReportSnapshot? = null,
)

class ReportsViewModel(
  private val businessIdFlow: StateFlow<Long>,
  private val reportsRepository: ReportsRepository,
  private val businessRepository: BusinessRepository,
) : ViewModel() {

  private val selectedPreset = MutableStateFlow(ReportPeriodPreset.THIS_MONTH)
  private val customRange = MutableStateFlow<Pair<Long, Long>?>(null)

  @OptIn(ExperimentalCoroutinesApi::class)
  private val domainFlow = combine(businessIdFlow, selectedPreset, customRange) { bizId, preset, custom ->
    Triple(bizId, preset, custom)
  }.flatMapLatest { (bizId, preset, custom) ->
    if (bizId <= 0L) {
      flowOf(null)
    } else {
      val (start, end) = custom ?: ReportsRepository.dateRangeForPreset(preset)
      combine(
        reportsRepository.observeReport(bizId, start, end),
        businessRepository.observeWorkspaceSnapshot(),
      ) { report, workspace ->
        ReportsUiState(
          businessId = bizId,
          businessName = workspace.business?.name ?: "Stock+",
          business = workspace.business,
          selectedPreset = preset,
          customRangeMillis = custom,
          report = report,
        )
      }
    }
  }

  // (1.3.21) El reporte agrega TODO el historial (13 flujos de Room,
  // filtros y sumas BigDecimal en Kotlin). Antes ese cálculo corría en
  // el hilo principal dentro de `stateIn(viewModelScope)` y la entrada
  // a Reportes se tragaba la animación de cambio de módulo. Con
  // `flowOn(Default)` la agregación corre en segundo plano y la
  // pantalla compone de inmediato su estado inicial (reporte null:
  // cabecera y filtros visibles, contenido al llegar los datos). El
  // flujo sigue vivo 5 min tras salir, así al volver no se reagrega.
  val uiState: StateFlow<ReportsUiState> = domainFlow
    .map { it ?: ReportsUiState() }
    .flowOn(Dispatchers.Default)
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(MODULE_UI_STATE_KEEP_ALIVE_MS),
      initialValue = ReportsUiState(),
    )

  fun selectPreset(preset: ReportPeriodPreset) {
    customRange.value = null
    selectedPreset.value = preset
  }

  fun setCustomRange(startMillis: Long, endMillis: Long) {
    val ordered = if (startMillis <= endMillis) startMillis to endMillis else endMillis to startMillis
    customRange.value = ordered
  }

  fun buildShareText(): String {
    val state = uiState.value
    val snapshot = state.report ?: return ""
    val label = if (state.customRangeMillis != null) "Rango personalizado" else state.selectedPreset.label
    return ReportsRepository.formatExportSummary(snapshot, state.businessName, label)
  }

  class Factory(
    private val businessIdFlow: StateFlow<Long>,
    private val reportsRepository: ReportsRepository,
    private val businessRepository: BusinessRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      ReportsViewModel(businessIdFlow, reportsRepository, businessRepository) as T
  }
}
