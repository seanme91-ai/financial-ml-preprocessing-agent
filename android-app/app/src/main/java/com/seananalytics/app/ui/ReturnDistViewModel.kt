package com.seananalytics.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.AssetDistributionItem
import com.seananalytics.app.data.HistoricalFanSeries
import com.seananalytics.app.data.MonthlyTimeRange
import com.seananalytics.app.data.RegimeAssetFilter
import com.seananalytics.app.data.ReturnDistDataset
import com.seananalytics.app.data.ReturnDistFilterHelper
import com.seananalytics.app.data.ReturnDistRepository
import com.seananalytics.app.data.ReturnDistScenario
import com.seananalytics.app.data.ReturnDistSortMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReturnDistUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val dataset: ReturnDistDataset? = null,
    val selectedScenarioKey: String = "consensus_2027",
    val selectedAssetKey: String = "S&P 500",
    val assetFilter: RegimeAssetFilter = RegimeAssetFilter.ALL,
    val sortMode: ReturnDistSortMode = ReturnDistSortMode.BY_CLASS,
    val selectedFanKey: String = "SP500",
    val fanTimeRange: MonthlyTimeRange = MonthlyTimeRange.Y10,
    val showPerAssetCalExpanded: Boolean = false
) {
    val activeScenario: ReturnDistScenario?
        get() = dataset?.scenarios?.get(selectedScenarioKey)
            ?: dataset?.scenarios?.values?.firstOrNull()

    val featuredAsset: AssetDistributionItem?
        get() {
            val assets = activeScenario?.assets ?: return null
            return assets.firstOrNull { it.asset == selectedAssetKey }
                ?: assets.firstOrNull()
        }

    val filteredAssets: List<AssetDistributionItem>
        get() {
            val assets = activeScenario?.assets ?: return emptyList()
            return ReturnDistFilterHelper.filterAndSort(assets, assetFilter, sortMode)
        }

    val activeFan: HistoricalFanSeries?
        get() = dataset?.historicalFans?.get(selectedFanKey)
            ?: dataset?.historicalFans?.values?.firstOrNull()
}

class ReturnDistViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ReturnDistRepository(application.applicationContext)
    private val _uiState = MutableStateFlow(ReturnDistUiState())
    val uiState: StateFlow<ReturnDistUiState> = _uiState.asStateFlow()

    init {
        refresh(forceRefresh = false)
    }

    fun refresh(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadLatestDataset(forceRefresh = forceRefresh)
                .onSuccess { ds ->
                    _uiState.update { state ->
                        val nextScenario = if (ds.scenarios.containsKey(state.selectedScenarioKey)) {
                            state.selectedScenarioKey
                        } else {
                            ds.scenarioOrder.firstOrNull() ?: ds.scenarios.keys.firstOrNull() ?: "consensus_2027"
                        }
                        val nextFan = if (ds.historicalFans.containsKey(state.selectedFanKey)) {
                            state.selectedFanKey
                        } else {
                            ds.historicalFans.keys.firstOrNull() ?: "SP500"
                        }
                        state.copy(
                            isLoading = false,
                            errorMessage = null,
                            dataset = ds,
                            selectedScenarioKey = nextScenario,
                            selectedFanKey = nextFan
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to load Agent 8 Return Distribution data."
                        )
                    }
                }
        }
    }

    fun selectScenario(key: String) {
        _uiState.update { it.copy(selectedScenarioKey = key) }
    }

    fun selectAsset(assetName: String) {
        _uiState.update { it.copy(selectedAssetKey = assetName) }
    }

    fun selectAssetFilter(filter: RegimeAssetFilter) {
        _uiState.update { it.copy(assetFilter = filter) }
    }

    fun selectSortMode(mode: ReturnDistSortMode) {
        _uiState.update { it.copy(sortMode = mode) }
    }

    fun selectFanKey(key: String) {
        _uiState.update { it.copy(selectedFanKey = key) }
    }

    fun selectFanTimeRange(range: MonthlyTimeRange) {
        _uiState.update { it.copy(fanTimeRange = range) }
    }

    fun togglePerAssetCalibration() {
        _uiState.update { it.copy(showPerAssetCalExpanded = !it.showPerAssetCalExpanded) }
    }
}
