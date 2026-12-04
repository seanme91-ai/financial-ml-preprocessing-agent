package com.seananalytics.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.CommodityPcaDataset
import com.seananalytics.app.data.CommodityPcaMode
import com.seananalytics.app.data.CommodityPcaPanel
import com.seananalytics.app.data.CommodityPcaRepository
import com.seananalytics.app.data.CommodityPcaSlicer
import com.seananalytics.app.data.PcaTimeRange
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CommodityPcaUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val dataset: CommodityPcaDataset? = null,
    val selectedMode: CommodityPcaMode = CommodityPcaMode.RETURN,
    val timeRange: PcaTimeRange = PcaTimeRange.Y5,
    val excludedLoadingAssets: Set<String> = emptySet(),
    val excludedScorePcs: Set<String> = emptySet(),
    val excludedAr3Panels: Set<String> = emptySet(),
    val activePanel: CommodityPcaPanel? = null,
    val loadingDates: List<String> = emptyList(),
    val pc1LoadingSeries: List<ChartLineSeries> = emptyList(),
    val pc2LoadingSeries: List<ChartLineSeries> = emptyList(),
    val scoreDates: List<String> = emptyList(),
    val scoreSeries: List<ChartLineSeries> = emptyList(),
    val ar3Dates: List<String> = emptyList(),
    val ar3Series: List<ChartLineSeries> = emptyList()
)

class CommodityPcaViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = CommodityPcaRepository(application.applicationContext)
    private val _uiState = MutableStateFlow(CommodityPcaUiState())
    val uiState: StateFlow<CommodityPcaUiState> = _uiState.asStateFlow()

    init {
        refresh(forceRefresh = false)
    }

    fun refresh(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadLatestDataset(forceRefresh = forceRefresh)
                .onSuccess { ds ->
                    _uiState.update { state ->
                        val defaultExcluded = defaultExclusionsFor(ds, state.selectedMode)
                        recompute(
                            state.copy(
                                isLoading = false,
                                dataset = ds,
                                errorMessage = null,
                                excludedLoadingAssets = defaultExcluded
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to load Commodity PCA data."
                        )
                    }
                }
        }
    }

    fun selectMode(mode: CommodityPcaMode) {
        _uiState.update { state ->
            val ds = state.dataset
            val defaultExcluded = if (ds != null) defaultExclusionsFor(ds, mode) else emptySet()
            recompute(
                state.copy(
                    selectedMode = mode,
                    excludedLoadingAssets = defaultExcluded,
                    excludedScorePcs = emptySet()
                )
            )
        }
    }

    fun selectTimeRange(range: PcaTimeRange) {
        _uiState.update { state ->
            recompute(state.copy(timeRange = range))
        }
    }

    fun toggleLoadingAsset(assetKey: String) {
        _uiState.update { state ->
            val updated = if (assetKey in state.excludedLoadingAssets) {
                state.excludedLoadingAssets - assetKey
            } else {
                state.excludedLoadingAssets + assetKey
            }
            recompute(state.copy(excludedLoadingAssets = updated))
        }
    }

    fun resetLoadingAssets() {
        _uiState.update { state ->
            val ds = state.dataset
            val defaultExcluded = if (ds != null) defaultExclusionsFor(ds, state.selectedMode) else emptySet()
            recompute(state.copy(excludedLoadingAssets = defaultExcluded))
        }
    }

    fun toggleScorePc(pcKey: String) {
        _uiState.update { state ->
            val updated = if (pcKey in state.excludedScorePcs) {
                state.excludedScorePcs - pcKey
            } else {
                state.excludedScorePcs + pcKey
            }
            recompute(state.copy(excludedScorePcs = updated))
        }
    }

    fun toggleAr3Panel(panelKey: String) {
        _uiState.update { state ->
            val updated = if (panelKey in state.excludedAr3Panels) {
                state.excludedAr3Panels - panelKey
            } else {
                state.excludedAr3Panels + panelKey
            }
            recompute(state.copy(excludedAr3Panels = updated))
        }
    }

    private fun defaultExclusionsFor(ds: CommodityPcaDataset, mode: CommodityPcaMode): Set<String> {
        val panel = ds.panels[mode.key] ?: return emptySet()
        val defaultVisible = panel.defaultVisibleAssets.toSet()
        return panel.loadingAssets.filter { it !in defaultVisible }.toSet()
    }

    private fun recompute(state: CommodityPcaUiState): CommodityPcaUiState {
        val ds = state.dataset ?: return state
        val panel = ds.panels[state.selectedMode.key] ?: return state

        val (loadDates, pc1Series) = CommodityPcaSlicer.sliceWindow(
            dates = panel.rollDates,
            seriesMap = panel.pc1Loadings,
            orderedKeys = panel.loadingAssets,
            timeRange = state.timeRange,
            excludedIds = state.excludedLoadingAssets
        )
        val (_, pc2Series) = CommodityPcaSlicer.sliceWindow(
            dates = panel.rollDates,
            seriesMap = panel.pc2Loadings,
            orderedKeys = panel.loadingAssets,
            timeRange = state.timeRange,
            excludedIds = state.excludedLoadingAssets
        )

        val scoreKeys = listOf("PC1", "PC2", "PC3").filter { it in panel.scores }
        val scoreLabels = scoreKeys.mapIndexed { idx, k ->
            val pct = panel.pcVarExpPct.getOrNull(idx)
            k to if (pct != null) "$k (${String.format("%.1f%%", pct)})" else k
        }.toMap()
        val (scoreDates, scoreSeries) = CommodityPcaSlicer.sliceWindow(
            dates = panel.scoreDates,
            seriesMap = panel.scores,
            orderedKeys = scoreKeys,
            labelMap = scoreLabels,
            timeRange = state.timeRange,
            excludedIds = state.excludedScorePcs
        )

        val ar3Keys = CommodityPcaMode.entries.map { it.key }
        val ar3Labels = CommodityPcaMode.entries.associate { it.key to it.shortName }
        val (ar3Dates, ar3Series) = CommodityPcaSlicer.sliceWindow(
            dates = ds.ar3Dates,
            seriesMap = ds.ar3Series,
            orderedKeys = ar3Keys,
            labelMap = ar3Labels,
            timeRange = state.timeRange,
            excludedIds = state.excludedAr3Panels
        )

        return state.copy(
            activePanel = panel,
            loadingDates = loadDates,
            pc1LoadingSeries = pc1Series,
            pc2LoadingSeries = pc2Series,
            scoreDates = scoreDates,
            scoreSeries = scoreSeries,
            ar3Dates = ar3Dates,
            ar3Series = ar3Series
        )
    }
}
