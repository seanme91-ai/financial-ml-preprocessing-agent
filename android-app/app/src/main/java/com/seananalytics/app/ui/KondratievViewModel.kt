package com.seananalytics.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.KondratievDataset
import com.seananalytics.app.data.KondratievRepository
import com.seananalytics.app.data.KondratievSlicer
import com.seananalytics.app.data.KondratievTimeRange
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class KondratievUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val dataset: KondratievDataset? = null,
    val timeRange: KondratievTimeRange = KondratievTimeRange.Y20,
    val selectedRotationView: String = "Current Cycle",
    val excludedCycleSeries: Set<String> = emptySet(),
    val excludedResonanceSeries: Set<String> = emptySet(),
    val excludedSuperSeries: Set<String> = setOf("US Real 10Y (%)"),
    val excludedLongSeries: Set<String> = setOf("US PPI YoY (%)"),
    val cyclesDates: List<String> = emptyList(),
    val cyclesLines: List<ChartLineSeries> = emptyList(),
    val resonanceDates: List<String> = emptyList(),
    val resonanceLines: List<ChartLineSeries> = emptyList(),
    val superDates: List<String> = emptyList(),
    val superLines: List<ChartLineSeries> = emptyList(),
    val longDates: List<String> = emptyList(),
    val longLines: List<ChartLineSeries> = emptyList()
)

class KondratievViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = KondratievRepository(application.applicationContext)
    private val _uiState = MutableStateFlow(KondratievUiState())
    val uiState: StateFlow<KondratievUiState> = _uiState.asStateFlow()

    init {
        refresh(forceRefresh = false)
    }

    fun refresh(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadLatestDataset(forceRefresh = forceRefresh)
                .onSuccess { ds ->
                    _uiState.update { state ->
                        val rotKey = if (state.selectedRotationView in ds.rotationViews) {
                            state.selectedRotationView
                        } else {
                            ds.rotationViews.keys.firstOrNull() ?: "Current Cycle"
                        }
                        recompute(
                            state.copy(
                                isLoading = false,
                                dataset = ds,
                                errorMessage = null,
                                selectedRotationView = rotKey
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to load Kondratiev Cycle data."
                        )
                    }
                }
        }
    }

    fun selectTimeRange(range: KondratievTimeRange) {
        _uiState.update { state -> recompute(state.copy(timeRange = range)) }
    }

    fun selectRotationView(viewKey: String) {
        _uiState.update { state -> state.copy(selectedRotationView = viewKey) }
    }

    fun toggleCycleSeries(id: String) {
        _uiState.update { state ->
            val updated = toggleInSet(state.excludedCycleSeries, id)
            recompute(state.copy(excludedCycleSeries = updated))
        }
    }

    fun toggleResonanceSeries(id: String) {
        _uiState.update { state ->
            val updated = toggleInSet(state.excludedResonanceSeries, id)
            recompute(state.copy(excludedResonanceSeries = updated))
        }
    }

    fun toggleSuperSeries(id: String) {
        _uiState.update { state ->
            val updated = toggleInSet(state.excludedSuperSeries, id)
            recompute(state.copy(excludedSuperSeries = updated))
        }
    }

    fun toggleLongSeries(id: String) {
        _uiState.update { state ->
            val updated = toggleInSet(state.excludedLongSeries, id)
            recompute(state.copy(excludedLongSeries = updated))
        }
    }

    private fun toggleInSet(set: Set<String>, item: String): Set<String> =
        if (item in set) set - item else set + item

    private fun recompute(state: KondratievUiState): KondratievUiState {
        val ds = state.dataset ?: return state

        val (cDates, cLines) = KondratievSlicer.sliceMonthlyWindow(
            dates = ds.cyclesDates,
            seriesMap = ds.cyclesSeries,
            orderedKeys = ds.cyclesSeries.keys.toList(),
            timeRange = state.timeRange,
            excludedIds = state.excludedCycleSeries,
            monthsPerPoint = 1
        )
        val (rDates, rLines) = KondratievSlicer.sliceMonthlyWindow(
            dates = ds.resonanceDates,
            seriesMap = ds.resonanceSeries,
            orderedKeys = ds.resonanceSeries.keys.toList(),
            timeRange = state.timeRange,
            excludedIds = state.excludedResonanceSeries,
            monthsPerPoint = 1
        )
        val (sDates, sLines) = KondratievSlicer.sliceMonthlyWindow(
            dates = ds.supercycleDates,
            seriesMap = ds.supercycleSeries,
            orderedKeys = ds.supercycleSeries.keys.toList(),
            timeRange = state.timeRange,
            excludedIds = state.excludedSuperSeries,
            monthsPerPoint = 1
        )
        // Always show full 100Y span when MAX or 40Y; respect shorter windows on quarterly points
        val longRange = if (state.timeRange == KondratievTimeRange.Y5 || state.timeRange == KondratievTimeRange.Y10) {
            KondratievTimeRange.MAX
        } else {
            state.timeRange
        }
        val (lDates, lLines) = KondratievSlicer.sliceMonthlyWindow(
            dates = ds.longwaveDates,
            seriesMap = ds.longwaveSeries,
            orderedKeys = ds.longwaveSeries.keys.toList(),
            timeRange = longRange,
            excludedIds = state.excludedLongSeries,
            monthsPerPoint = 3
        )

        return state.copy(
            cyclesDates = cDates,
            cyclesLines = cLines,
            resonanceDates = rDates,
            resonanceLines = rLines,
            superDates = sDates,
            superLines = sLines,
            longDates = lDates,
            longLines = lLines
        )
    }
}
