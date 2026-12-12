package com.seananalytics.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.MacroAssetFilter
import com.seananalytics.app.data.MacroPcaDataset
import com.seananalytics.app.data.MacroPcaRepository
import com.seananalytics.app.data.MacroPcaSlicer
import com.seananalytics.app.data.MacroPcaTimeRange
import com.seananalytics.app.data.MacroRegressionMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MacroPcaUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val dataset: MacroPcaDataset? = null,
    val timeRange: MacroPcaTimeRange = MacroPcaTimeRange.Y10,
    val regressionMode: MacroRegressionMode = MacroRegressionMode.STRUCTURAL,
    val selectedScenario: String = "Base Forecast",
    val assetFilter: MacroAssetFilter = MacroAssetFilter.ALL,
    val pc1CumulativeMode: Boolean = true,
    val pc2CumulativeMode: Boolean = true,
    val excludedMacroSeries: Set<String> = setOf("CapEx (% GDP)", "Trade Bal (% GDP)"),
    val excludedOosSeries: Set<String> = emptySet(),
    val pc1Dates: List<String> = emptyList(),
    val pc1Lines: List<ChartLineSeries> = emptyList(),
    val pc2Dates: List<String> = emptyList(),
    val pc2Lines: List<ChartLineSeries> = emptyList(),
    val macroDates: List<String> = emptyList(),
    val macroLines: List<ChartLineSeries> = emptyList(),
    val oosDates: List<String> = emptyList(),
    val oosLines: List<ChartLineSeries> = emptyList()
)

class MacroPcaViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MacroPcaRepository(application.applicationContext)
    private val _uiState = MutableStateFlow(MacroPcaUiState())
    val uiState: StateFlow<MacroPcaUiState> = _uiState.asStateFlow()

    init {
        refresh(forceRefresh = false)
    }

    fun refresh(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadLatestDataset(forceRefresh = forceRefresh)
                .onSuccess { ds ->
                    _uiState.update { state ->
                        val scenKey = if (state.selectedScenario in ds.scenarioViews) {
                            state.selectedScenario
                        } else {
                            ds.scenarioViews.keys.firstOrNull() ?: "Base Forecast"
                        }
                        recompute(
                            state.copy(
                                isLoading = false,
                                dataset = ds,
                                errorMessage = null,
                                selectedScenario = scenKey
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to load Agent 6 Macro PCA data."
                        )
                    }
                }
        }
    }

    fun selectTimeRange(range: MacroPcaTimeRange) {
        _uiState.update { state -> recompute(state.copy(timeRange = range)) }
    }

    fun selectRegressionMode(mode: MacroRegressionMode) {
        _uiState.update { state -> state.copy(regressionMode = mode) }
    }

    fun selectScenario(scenario: String) {
        _uiState.update { state -> state.copy(selectedScenario = scenario) }
    }

    fun selectAssetFilter(filter: MacroAssetFilter) {
        _uiState.update { state -> state.copy(assetFilter = filter) }
    }

    fun setPc1CumulativeMode(cumulative: Boolean) {
        _uiState.update { state -> recompute(state.copy(pc1CumulativeMode = cumulative)) }
    }

    fun setPc2CumulativeMode(cumulative: Boolean) {
        _uiState.update { state -> recompute(state.copy(pc2CumulativeMode = cumulative)) }
    }

    fun toggleMacroSeries(id: String) {
        _uiState.update { state ->
            val updated = if (id in state.excludedMacroSeries) {
                state.excludedMacroSeries - id
            } else {
                state.excludedMacroSeries + id
            }
            recompute(state.copy(excludedMacroSeries = updated))
        }
    }

    fun toggleOosSeries(id: String) {
        _uiState.update { state ->
            val updated = if (id in state.excludedOosSeries) {
                state.excludedOosSeries - id
            } else {
                state.excludedOosSeries + id
            }
            recompute(state.copy(excludedOosSeries = updated))
        }
    }

    private fun recompute(state: MacroPcaUiState): MacroPcaUiState {
        val ds = state.dataset ?: return state

        val pc1Keys = if (state.pc1CumulativeMode) {
            listOf("Cum Actual PC1", "Cum Macro-Fitted PC1")
        } else {
            listOf("Monthly dPC1 Actual", "Monthly dPC1 Fitted")
        }
        val (p1Dates, p1Lines) = MacroPcaSlicer.sliceMonthlyWindow(
            dates = ds.dates,
            seriesMap = ds.pc1Series,
            orderedKeys = pc1Keys,
            timeRange = state.timeRange,
            excludedIds = emptySet()
        )

        val pc2Keys = if (state.pc2CumulativeMode) {
            listOf("Cum Actual PC2", "Cum Macro-Fitted PC2")
        } else {
            listOf("Monthly dPC2 Actual", "Monthly dPC2 Fitted")
        }
        val (p2Dates, p2Lines) = MacroPcaSlicer.sliceMonthlyWindow(
            dates = ds.dates,
            seriesMap = ds.pc2Series,
            orderedKeys = pc2Keys,
            timeRange = state.timeRange,
            excludedIds = emptySet()
        )

        val (mDates, mLines) = MacroPcaSlicer.sliceMonthlyWindow(
            dates = ds.dates,
            seriesMap = ds.macroSeries,
            orderedKeys = ds.macroSeries.keys.toList(),
            timeRange = state.timeRange,
            excludedIds = state.excludedMacroSeries
        )

        val (oDates, oLines) = MacroPcaSlicer.sliceMonthlyWindow(
            dates = ds.oosDates,
            seriesMap = ds.oosSeries,
            orderedKeys = ds.oosSeries.keys.toList(),
            timeRange = state.timeRange,
            excludedIds = state.excludedOosSeries
        )

        return state.copy(
            pc1Dates = p1Dates,
            pc1Lines = p1Lines,
            pc2Dates = p2Dates,
            pc2Lines = p2Lines,
            macroDates = mDates,
            macroLines = mLines,
            oosDates = oDates,
            oosLines = oLines
        )
    }
}
