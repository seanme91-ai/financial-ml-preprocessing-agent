package com.seananalytics.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.EconMoENetEngine
import com.seananalytics.app.data.EnvStateInputs
import com.seananalytics.app.data.MacroRegimeDataset
import com.seananalytics.app.data.MacroRegimeInferenceResult
import com.seananalytics.app.data.MacroRegimeInputs
import com.seananalytics.app.data.MacroRegimeRepository
import com.seananalytics.app.data.MonthlySeriesSlicer
import com.seananalytics.app.data.MonthlyTimeRange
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
    val envState: EnvStateInputs = EnvStateInputs.NEUTRAL,
    val useEnvState: Boolean = true,
    val inference: MacroRegimeInferenceResult = EconMoENetEngine.infer(MacroRegimeInputs(), EnvStateInputs.NEUTRAL, true),
    val liveInference: MacroRegimeInferenceResult? = null,
    val taylorInference: MacroRegimeInferenceResult? = null,
    val assetFilter: RegimeAssetFilter = RegimeAssetFilter.ALL,
    val timeRange: MonthlyTimeRange = MonthlyTimeRange.Y10,
    val excludedRegimes: Set<String> = setOf("Stagflation Shock", "QE Policy Rescue"),
    val showInputsExpanded: Boolean = true,
    val showEnvExpanded: Boolean = false,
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
                        val nextEnv = ds.envStateLatest
                        val nextInputs = when {
                            state.dataset == null || state.activePresetName == "Consensus (2027)" -> ds.consensusInputs
                            state.activePresetName == "FinAccel Auto" || state.activePresetName == "Taylor-Curve Auto" -> ds.taylorAutoInputs
                            state.activePresetName == "Live Trailing" -> ds.liveInputs
                            state.activePresetName == "Dampened Live" -> ds.dampenedInputs
                            else -> state.inputs
                        }
                        recomputeCharts(
                            state.copy(
                                isLoading = false,
                                errorMessage = null,
                                dataset = ds,
                                envState = nextEnv,
                                inputs = nextInputs,
                                inference = EconMoENetEngine.infer(nextInputs, nextEnv, state.useEnvState),
                                liveInference = EconMoENetEngine.infer(ds.liveInputs, nextEnv, true),
                                taylorInference = EconMoENetEngine.infer(ds.taylorAutoInputs, nextEnv, true)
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
                "FinAccel Auto", "Taylor-Curve Auto" -> ds?.taylorAutoInputs
                    ?: EconMoENetEngine.forecastTaylorCurveMacro(state.envState, ds?.liveInputs ?: state.inputs)
                "Live Trailing" -> ds?.liveInputs ?: state.inputs
                "Dampened Live" -> ds?.dampenedInputs ?: state.inputs
                else -> EconMoENetEngine.PRESETS[presetName] ?: state.inputs
            }
            state.copy(
                activePresetName = presetName,
                inputs = chosen,
                inference = EconMoENetEngine.infer(chosen, state.envState, state.useEnvState)
            )
        }
    }

    fun updateInputs(transform: (MacroRegimeInputs) -> MacroRegimeInputs) {
        _uiState.update { state ->
            val updated = transform(state.inputs)
            state.copy(
                activePresetName = "Custom",
                inputs = updated,
                inference = EconMoENetEngine.infer(updated, state.envState, state.useEnvState)
            )
        }
    }

    fun updateEnvState(transform: (EnvStateInputs) -> EnvStateInputs) {
        _uiState.update { state ->
            val updatedEnv = transform(state.envState)
            state.copy(
                envState = updatedEnv,
                useEnvState = true,
                inference = EconMoENetEngine.infer(state.inputs, updatedEnv, true)
            )
        }
    }

    fun resetEnvToLive() {
        _uiState.update { state ->
            val liveEnv = state.dataset?.envStateLatest ?: EnvStateInputs.NEUTRAL
            state.copy(
                envState = liveEnv,
                useEnvState = true,
                inference = EconMoENetEngine.infer(state.inputs, liveEnv, true)
            )
        }
    }

    fun toggleUseEnvState() {
        _uiState.update { state ->
            val next = !state.useEnvState
            state.copy(
                useEnvState = next,
                inference = EconMoENetEngine.infer(state.inputs, state.envState, next)
            )
        }
    }

    fun selectAssetFilter(filter: RegimeAssetFilter) {
        _uiState.update { it.copy(assetFilter = filter) }
    }

    fun selectTimeRange(range: MonthlyTimeRange) {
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

    fun toggleEnvExpanded() {
        _uiState.update { it.copy(showEnvExpanded = !it.showEnvExpanded) }
    }

    fun toggleChannelsExpanded() {
        _uiState.update { it.copy(showChannelsExpanded = !it.showChannelsExpanded) }
    }

    private fun recomputeCharts(state: MacroRegimeUiState): MacroRegimeUiState {
        val ds = state.dataset ?: return state
        val (rDates, rLines) = MonthlySeriesSlicer.sliceMonthlyWindow(
            dates = ds.rollingDates,
            seriesMap = ds.rollingRegimeSeries,
            orderedKeys = ds.rollingRegimeSeries.keys.toList(),
            timeRange = state.timeRange,
            excludedIds = state.excludedRegimes
        )
        val (pDates, pLines) = MonthlySeriesSlicer.sliceMonthlyWindow(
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
