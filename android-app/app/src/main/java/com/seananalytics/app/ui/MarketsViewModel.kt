package com.seananalytics.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.AssetClass
import com.seananalytics.app.data.ComputedAssetSeries
import com.seananalytics.app.data.MarketDataset
import com.seananalytics.app.data.MarketRepository
import com.seananalytics.app.data.MarketSeriesCalculator
import com.seananalytics.app.data.PriceMode
import com.seananalytics.app.data.TimeRange
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MarketsUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val dataset: MarketDataset? = null,
    val selectedClass: AssetClass = AssetClass.EQUITY,
    val priceMode: PriceMode = PriceMode.STANDARDIZED,
    val timeRange: TimeRange = TimeRange.Y1,
    val excludedAssetIds: Set<String> = emptySet(),
    val datesWindow: List<String> = emptyList(),
    val computedSeries: List<ComputedAssetSeries> = emptyList()
)

class MarketsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MarketRepository(application.applicationContext)
    private val _uiState = MutableStateFlow(MarketsUiState())
    val uiState: StateFlow<MarketsUiState> = _uiState.asStateFlow()

    init {
        refresh(forceRefresh = false)
    }

    fun refresh(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadLatestDataset(forceRefresh = forceRefresh)
                .onSuccess { dataset ->
                    _uiState.update { state ->
                        recompute(state.copy(isLoading = false, dataset = dataset, errorMessage = null))
                    }
                }
                .onFailure { err ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to load market data."
                        )
                    }
                }
        }
    }

    /**
     * When switching Asset Class, show ALL assets of that class initially (clear exclusions).
     */
    fun selectAssetClass(assetClass: AssetClass) {
        _uiState.update { state ->
            recompute(
                state.copy(
                    selectedClass = assetClass,
                    excludedAssetIds = emptySet()
                )
            )
        }
    }

    fun selectPriceMode(mode: PriceMode) {
        _uiState.update { state ->
            recompute(state.copy(priceMode = mode))
        }
    }

    fun selectTimeRange(range: TimeRange) {
        _uiState.update { state ->
            recompute(state.copy(timeRange = range))
        }
    }

    fun toggleAssetVisibility(assetId: String) {
        _uiState.update { state ->
            val updated = if (assetId in state.excludedAssetIds) {
                state.excludedAssetIds - assetId
            } else {
                state.excludedAssetIds + assetId
            }
            recompute(state.copy(excludedAssetIds = updated))
        }
    }

    fun includeAllAssets() {
        _uiState.update { state ->
            recompute(state.copy(excludedAssetIds = emptySet()))
        }
    }

    private fun recompute(state: MarketsUiState): MarketsUiState {
        val ds = state.dataset ?: return state
        val (datesWindow, series) = MarketSeriesCalculator.buildWindowedSeries(
            dataset = ds,
            assetClass = state.selectedClass,
            priceMode = state.priceMode,
            timeRange = state.timeRange,
            excludedIds = state.excludedAssetIds
        )
        return state.copy(datesWindow = datesWindow, computedSeries = series)
    }
}
