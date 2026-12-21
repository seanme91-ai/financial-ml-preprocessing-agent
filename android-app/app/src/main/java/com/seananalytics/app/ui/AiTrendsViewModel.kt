package com.seananalytics.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.AiChartMode
import com.seananalytics.app.data.AiLayerFilter
import com.seananalytics.app.data.AiLayerSummary
import com.seananalytics.app.data.AiNewsItem
import com.seananalytics.app.data.AiResearchSubTab
import com.seananalytics.app.data.AiTickerMetric
import com.seananalytics.app.data.AiTickerSortMode
import com.seananalytics.app.data.AiTimeRange
import com.seananalytics.app.data.AiTrendsDataset
import com.seananalytics.app.data.AiTrendsHelper
import com.seananalytics.app.data.AiTrendsRepository
import com.seananalytics.app.data.ChartLineSeries
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AiTrendsUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val dataset: AiTrendsDataset? = null,
    val showAllTakeaways: Boolean = false,
    val showBubbleDetails: Boolean = false,
    val chartMode: AiChartMode = AiChartMode.LAYERS,
    val timeRange: AiTimeRange = AiTimeRange.Y1,
    val excludedLayerSeries: Set<String> = emptySet(),
    val excludedRatioSeries: Set<String> = emptySet(),
    val selectedLayerFilter: AiLayerFilter = AiLayerFilter.ALL,
    val tickerSortMode: AiTickerSortMode = AiTickerSortMode.RET_1Y_DESC,
    val showAllTickers: Boolean = false,
    val researchSubTab: AiResearchSubTab = AiResearchSubTab.ARXIV,
    val selectedNewsTheme: String = "All",
    val showAllNews: Boolean = false
) {
    val activeExcludedSeries: Set<String>
        get() = if (chartMode == AiChartMode.LAYERS) excludedLayerSeries else excludedRatioSeries

    val chartData: Pair<List<String>, List<ChartLineSeries>>
        get() {
            val ts = dataset?.timeSeries ?: return emptyList<String>() to emptyList()
            return AiTrendsHelper.buildChartSeries(
                ts = ts,
                mode = chartMode,
                timeRange = timeRange,
                excludedIds = activeExcludedSeries,
                rebaseTo100 = true
            )
        }

    val activeLayerSummary: AiLayerSummary?
        get() {
            if (selectedLayerFilter == AiLayerFilter.ALL) return null
            return dataset?.layers?.firstOrNull { it.key == selectedLayerFilter.key }
        }

    val filteredTickers: List<AiTickerMetric>
        get() {
            val list = dataset?.tickers ?: return emptyList()
            return AiTrendsHelper.filterAndSortTickers(list, selectedLayerFilter, tickerSortMode)
        }

    val filteredNews: List<AiNewsItem>
        get() {
            val list = dataset?.news?.items ?: return emptyList()
            return AiTrendsHelper.filterNews(list, selectedNewsTheme)
        }
}

class AiTrendsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AiTrendsRepository(application.applicationContext)
    private val _uiState = MutableStateFlow(AiTrendsUiState())
    val uiState: StateFlow<AiTrendsUiState> = _uiState.asStateFlow()

    init {
        refresh(forceRefresh = false)
    }

    fun refresh(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadLatestDataset(forceRefresh = forceRefresh)
                .onSuccess { ds ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = null, dataset = ds) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to load Agent 9 World AI Trends data."
                        )
                    }
                }
        }
    }

    fun toggleAllTakeaways() {
        _uiState.update { it.copy(showAllTakeaways = !it.showAllTakeaways) }
    }

    fun toggleBubbleDetails() {
        _uiState.update { it.copy(showBubbleDetails = !it.showBubbleDetails) }
    }

    fun selectChartMode(mode: AiChartMode) {
        _uiState.update { it.copy(chartMode = mode) }
    }

    fun selectTimeRange(range: AiTimeRange) {
        _uiState.update { it.copy(timeRange = range) }
    }

    fun toggleChartSeries(seriesId: String) {
        _uiState.update { state ->
            if (state.chartMode == AiChartMode.LAYERS) {
                val next = if (seriesId in state.excludedLayerSeries) {
                    state.excludedLayerSeries - seriesId
                } else {
                    state.excludedLayerSeries + seriesId
                }
                state.copy(excludedLayerSeries = next)
            } else {
                val next = if (seriesId in state.excludedRatioSeries) {
                    state.excludedRatioSeries - seriesId
                } else {
                    state.excludedRatioSeries + seriesId
                }
                state.copy(excludedRatioSeries = next)
            }
        }
    }

    fun selectLayerFilter(filter: AiLayerFilter) {
        _uiState.update { it.copy(selectedLayerFilter = filter, showAllTickers = false) }
    }

    fun selectTickerSortMode(mode: AiTickerSortMode) {
        _uiState.update { it.copy(tickerSortMode = mode) }
    }

    fun toggleAllTickers() {
        _uiState.update { it.copy(showAllTickers = !it.showAllTickers) }
    }

    fun selectResearchSubTab(tab: AiResearchSubTab) {
        _uiState.update { it.copy(researchSubTab = tab) }
    }

    fun selectNewsTheme(theme: String) {
        _uiState.update { it.copy(selectedNewsTheme = theme, showAllNews = false) }
    }

    fun toggleAllNews() {
        _uiState.update { it.copy(showAllNews = !it.showAllNews) }
    }
}
