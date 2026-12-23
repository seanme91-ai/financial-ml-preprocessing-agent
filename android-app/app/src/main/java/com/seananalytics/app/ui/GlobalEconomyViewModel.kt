package com.seananalytics.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.ChartLineSeries
import com.seananalytics.app.data.CountryEconomyMetric
import com.seananalytics.app.data.EconChartMetric
import com.seananalytics.app.data.EconNewsItem
import com.seananalytics.app.data.EconRegionFilter
import com.seananalytics.app.data.EconSortMode
import com.seananalytics.app.data.EconTimeRange
import com.seananalytics.app.data.GlobalEconomyDataset
import com.seananalytics.app.data.GlobalEconomyHelper
import com.seananalytics.app.data.GlobalEconomyRepository
import com.seananalytics.app.data.MalaysiaSubTab
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GlobalEconomyUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val dataset: GlobalEconomyDataset? = null,
    val showAllTakeaways: Boolean = false,
    val selectedCountryCode: String = "MY",
    val cycleRegionFilter: EconRegionFilter = EconRegionFilter.ALL,
    val malaysiaSubTab: MalaysiaSubTab = MalaysiaSubTab.GDP_SECTORS,
    val chartMetric: EconChartMetric = EconChartMetric.CPI_YOY,
    val chartTimeRange: EconTimeRange = EconTimeRange.Y3,
    val selectedChartCountries: Set<String> = GlobalEconomyHelper.DEFAULT_CHART_COUNTRIES,
    val leaderboardRegionFilter: EconRegionFilter = EconRegionFilter.ALL,
    val leaderboardSortMode: EconSortMode = EconSortMode.HEALTH_DESC,
    val selectedNewsFocus: String = "All",
    val showAllNews: Boolean = false
) {
    val selectedCountry: CountryEconomyMetric?
        get() {
            val list = dataset?.countries ?: return null
            return list.firstOrNull { it.code == selectedCountryCode } ?: list.firstOrNull()
        }

    val malaysiaCountry: CountryEconomyMetric?
        get() = dataset?.countries?.firstOrNull { it.code == "MY" }

    val cycleCountries: List<CountryEconomyMetric>
        get() {
            val list = dataset?.countries ?: return emptyList()
            return GlobalEconomyHelper.filterCountries(list, cycleRegionFilter)
        }

    val comparisonChartData: Pair<List<String>, List<ChartLineSeries>>
        get() {
            val ts = dataset?.timeSeries ?: return emptyList<String>() to emptyList()
            return GlobalEconomyHelper.buildComparisonChart(
                ts = ts,
                metric = chartMetric,
                timeRange = chartTimeRange,
                selectedCountryCodes = selectedChartCountries
            )
        }

    val malaysiaGdpChartData: Pair<List<String>, List<ChartLineSeries>>
        get() {
            val sp = dataset?.malaysiaSpotlight ?: return emptyList<String>() to emptyList()
            return GlobalEconomyHelper.buildMalaysiaGdpChart(sp)
        }

    val malaysiaCpiChartData: Pair<List<String>, List<ChartLineSeries>>
        get() {
            val sp = dataset?.malaysiaSpotlight ?: return emptyList<String>() to emptyList()
            return GlobalEconomyHelper.buildMalaysiaCpiChart(sp)
        }

    val leaderboardCountries: List<CountryEconomyMetric>
        get() {
            val list = dataset?.countries ?: return emptyList()
            return GlobalEconomyHelper.filterAndSortCountries(
                list,
                leaderboardRegionFilter,
                leaderboardSortMode
            )
        }

    val filteredNews: List<EconNewsItem>
        get() {
            val list = dataset?.news?.items ?: return emptyList()
            return GlobalEconomyHelper.filterNews(list, selectedNewsFocus)
        }
}

class GlobalEconomyViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = GlobalEconomyRepository(application.applicationContext)
    private val _uiState = MutableStateFlow(GlobalEconomyUiState())
    val uiState: StateFlow<GlobalEconomyUiState> = _uiState.asStateFlow()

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
                            errorMessage = err.message ?: "Unable to load Agent 10 Global Economy data."
                        )
                    }
                }
        }
    }

    fun toggleAllTakeaways() {
        _uiState.update { it.copy(showAllTakeaways = !it.showAllTakeaways) }
    }

    fun selectCountry(code: String) {
        _uiState.update { it.copy(selectedCountryCode = code) }
    }

    fun selectCycleRegionFilter(filter: EconRegionFilter) {
        _uiState.update { it.copy(cycleRegionFilter = filter) }
    }

    fun selectMalaysiaSubTab(tab: MalaysiaSubTab) {
        _uiState.update { it.copy(malaysiaSubTab = tab) }
    }

    fun selectChartMetric(metric: EconChartMetric) {
        _uiState.update { state ->
            val nextRange = if (metric == EconChartMetric.GDP_GROWTH) EconTimeRange.ALL else state.chartTimeRange
            state.copy(chartMetric = metric, chartTimeRange = nextRange)
        }
    }

    fun selectChartTimeRange(range: EconTimeRange) {
        _uiState.update { it.copy(chartTimeRange = range) }
    }

    fun toggleChartCountry(code: String) {
        _uiState.update { state ->
            val next = if (code in state.selectedChartCountries) {
                state.selectedChartCountries - code
            } else {
                state.selectedChartCountries + code
            }
            state.copy(selectedChartCountries = next)
        }
    }

    fun selectLeaderboardRegionFilter(filter: EconRegionFilter) {
        _uiState.update { it.copy(leaderboardRegionFilter = filter) }
    }

    fun selectLeaderboardSortMode(mode: EconSortMode) {
        _uiState.update { it.copy(leaderboardSortMode = mode) }
    }

    fun selectNewsFocus(focus: String) {
        _uiState.update { it.copy(selectedNewsFocus = focus, showAllNews = false) }
    }

    fun toggleAllNews() {
        _uiState.update { it.copy(showAllNews = !it.showAllNews) }
    }
}
