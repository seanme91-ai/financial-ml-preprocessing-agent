package com.seananalytics.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.EconMoENetEngine
import com.seananalytics.app.data.MacroPcaSlicer
import com.seananalytics.app.data.MacroPcaTimeRange
import com.seananalytics.app.data.MacroRegimeDataset
import com.seananalytics.app.data.MacroRegimeInferenceResult
import com.seananalytics.app.data.MacroRegimeInputs
import com.seananalytics.app.data.MacroRegimeRepository
import com.seananalytics.app.data.RegimeAssetFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MacroRegimeUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val dataset: MacroRegimeDataset? = null,
    val activePresetName: String = "Consensus (2027)",
    val inputs: MacroRegimeInputs = MacroRegimeInputs(),
    val inference: MacroRegimeInferenceResult = EconMoENetEngine.infer(MacroRegimeInputs()),
    val liveInference: MacroRegimeInferenceResult? = null,
    val dampenedInference: MacroRegimeInferenceResult? = null,
    val assetFilter: RegimeAssetFilter = RegimeAssetFilter.ALL,
    val timeRange: MacroPcaTimeRange = MacroPcaTimeRange.Y10,
    val excludedRegimes: Set<String> = setOf("Stagflation Shock", "QE Policy Rescue"),
    val showInputsExpanded: Boolean = true,
    val showChannelsExpanded: Boolean = false,
    val regimeDates: List<String> = emptyList(),
    val regimeLines: List<ChartLineSeries> = emptyList(),
    val perfDates: List<String> = emptyList(),
    val perfIcLines: List<ChartLineSeries> = emptyList()
)

class MacroRegimeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MacroRegimeRepository(application.applicationContext)
    private val _uiState = MutableStateFlow(MacroRegimeUiState())
    val uiState: StateFlow<MacroRegimeUiState> = _uiState.asStateFlow()

    init {
        refresh(forceRefresh = false)
    }

    fun refresh(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadLatestDataset(forceRefresh = forceRefresh)
                .onSuccess { ds ->
                    _uiState.update { state ->
                        val nextInputs = if (state.dataset == null || state.activePresetName == "Consensus (2027)") {
                            ds.consensusInputs
                        } else if (state.activePresetName == "Live Trailing") {
                            ds.liveInputs
                        } else if (state.activePresetName == "Dampened Live") {
                            ds.dampenedInputs
                        } else {
                            state.inputs
                        }
                        recomputeCharts(
                            state.copy(
                                isLoading = false,
                                errorMessage = null,
                                dataset = ds,
                                inputs = nextInputs,
                                inference = EconMoENetEngine.infer(nextInputs),
                                liveInference = EconMoENetEngine.infer(ds.liveInputs),
                                dampenedInference = EconMoENetEngine.infer(ds.dampenedInputs)
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to load Agent 7 Macro Regime data."
                        )
                    }
                }
        }
    }

    fun applyPreset(presetName: String) {
        _uiState.update { state ->
            val ds = state.dataset
            val chosen = when (presetName) {
                "Consensus (2027)" -> ds?.consensusInputs ?: EconMoENetEngine.PRESETS.getValue("Consensus (2027)")
                "Live Trailing" -> ds?.liveInputs ?: state.inputs
                "Dampened Live" -> ds?.dampenedInputs ?: state.inputs
                else -> EconMoENetEngine.PRESETS[presetName] ?: state.inputs
            }
            state.copy(
                activePresetName = presetName,
                inputs = chosen,
                inference = EconMoENetEngine.infer(chosen)
            )
        }
    }

    fun updateInputs(transform: (MacroRegimeInputs) -> MacroRegimeInputs) {
        _uiState.update { state ->
            val updated = transform(state.inputs)
            state.copy(
                activePresetName = "Custom",
                inputs = updated,
                inference = EconMoENetEngine.infer(updated)
            )
        }
    }

    fun selectAssetFilter(filter: RegimeAssetFilter) {
        _uiState.update { it.copy(assetFilter = filter) }
    }

    fun selectTimeRange(range: MacroPcaTimeRange) {
        _uiState.update { state -> recomputeCharts(state.copy(timeRange = range)) }
    }

    fun toggleRegimeSeries(label: String) {
        _uiState.update { state ->
            val updated = if (label in state.excludedRegimes) {
                state.excludedRegimes - label
            } else {
                state.excludedRegimes + label
            }
            recomputeCharts(state.copy(excludedRegimes = updated))
        }
    }

    fun toggleInputsExpanded() {
        _uiState.update { it.copy(showInputsExpanded = !it.showInputsExpanded) }
    }

    fun toggleChannelsExpanded() {
        _uiState.update { it.copy(showChannelsExpanded = !it.showChannelsExpanded) }
    }

    private fun recomputeCharts(state: MacroRegimeUiState): MacroRegimeUiState {
        val ds = state.dataset ?: return state
        val (rDates, rLines) = MacroPcaSlicer.sliceMonthlyWindow(
            dates = ds.rollingDates,
            seriesMap = ds.rollingRegimeSeries,
            orderedKeys = ds.rollingRegimeSeries.keys.toList(),
            timeRange = state.timeRange,
            excludedIds = state.excludedRegimes
        )
        val (pDates, pLines) = MacroPcaSlicer.sliceMonthlyWindow(
            dates = ds.rollingDates,
            seriesMap = ds.rollingPerfSeries,
            orderedKeys = listOf("Cross-Sec Rank IC"),
            timeRange = state.timeRange,
            excludedIds = emptySet()
        )
        return state.copy(
            regimeDates = rDates,
            regimeLines = rLines,
            perfDates = pDates,
            perfIcLines = pLines
        )
    }
}
