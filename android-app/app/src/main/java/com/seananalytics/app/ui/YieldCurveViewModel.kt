package com.seananalytics.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.seananalytics.app.data.CountryYieldCurve
import com.seananalytics.app.data.CurveHorizon
import com.seananalytics.app.data.DatePreset
import com.seananalytics.app.data.MarketDataset
import com.seananalytics.app.data.MarketRepository
import com.seananalytics.app.data.YieldCurveCalculator
import com.seananalytics.app.data.YieldCurveLine
import com.seananalytics.app.data.YieldCurveMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class YieldCurveUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val dataset: MarketDataset? = null,
    val mode: YieldCurveMode = YieldCurveMode.COMPARE_COUNTRIES,
    val selectedDateIndex: Int = 0,
    val selectedCountries: Set<CountryYieldCurve> = CountryYieldCurve.entries.toSet(),
    val selectedHistoryCountry: CountryYieldCurve = CountryYieldCurve.US,
    val enabledHorizons: Set<CurveHorizon> = setOf(
        CurveHorizon.LATEST,
        CurveHorizon.M3,
        CurveHorizon.Y1,
        CurveHorizon.Y3
    ),
    val curves: List<YieldCurveLine> = emptyList()
)

class YieldCurveViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MarketRepository(application.applicationContext)
    private val _uiState = MutableStateFlow(YieldCurveUiState())
    val uiState: StateFlow<YieldCurveUiState> = _uiState.asStateFlow()

    init {
        refresh(forceRefresh = false)
    }

    fun refresh(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.loadLatestDataset(forceRefresh = forceRefresh)
                .onSuccess { dataset ->
                    _uiState.update { state ->
                        val wasAtEnd = state.dataset == null ||
                            state.selectedDateIndex >= (state.dataset.dates.lastIndex - 1)
                        val newIdx = if (wasAtEnd) {
                            dataset.dates.lastIndex.coerceAtLeast(0)
                        } else {
                            state.selectedDateIndex.coerceIn(0, dataset.dates.lastIndex.coerceAtLeast(0))
                        }
                        recompute(
                            state.copy(
                                isLoading = false,
                                dataset = dataset,
                                errorMessage = null,
                                selectedDateIndex = newIdx
                            )
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            errorMessage = err.message ?: "Unable to load yield curve data."
                        )
                    }
                }
        }
    }

    fun selectMode(mode: YieldCurveMode) {
        _uiState.update { state ->
            recompute(state.copy(mode = mode))
        }
    }

    fun selectDateIndex(index: Int) {
        _uiState.update { state ->
            val maxIdx = (state.dataset?.dates?.lastIndex ?: 0).coerceAtLeast(0)
            recompute(state.copy(selectedDateIndex = index.coerceIn(0, maxIdx)))
        }
    }

    fun applyPreset(preset: DatePreset) {
        _uiState.update { state ->
            val dates = state.dataset?.dates ?: return@update state
            val idx = YieldCurveCalculator.resolvePresetIndex(dates, preset)
            recompute(state.copy(selectedDateIndex = idx))
        }
    }

    fun toggleCountry(country: CountryYieldCurve) {
        _uiState.update { state ->
            val updated = if (country in state.selectedCountries) {
                state.selectedCountries - country
            } else {
                state.selectedCountries + country
            }
            recompute(state.copy(selectedCountries = updated))
        }
    }

    fun selectAllCountries() {
        _uiState.update { state ->
            recompute(state.copy(selectedCountries = CountryYieldCurve.entries.toSet()))
        }
    }

    fun selectHistoryCountry(country: CountryYieldCurve) {
        _uiState.update { state ->
            recompute(state.copy(selectedHistoryCountry = country))
        }
    }

    fun toggleHorizon(horizon: CurveHorizon) {
        _uiState.update { state ->
            val updated = if (horizon in state.enabledHorizons) {
                state.enabledHorizons - horizon
            } else {
                state.enabledHorizons + horizon
            }
            recompute(state.copy(enabledHorizons = updated))
        }
    }

    private fun recompute(state: YieldCurveUiState): YieldCurveUiState {
        val ds = state.dataset ?: return state
        val curves = when (state.mode) {
            YieldCurveMode.COMPARE_COUNTRIES -> YieldCurveCalculator.buildCountryComparison(
                dataset = ds,
                dateIndex = state.selectedDateIndex,
                selectedCountries = state.selectedCountries
            )

            YieldCurveMode.HISTORICAL_SHIFT -> YieldCurveCalculator.buildHistoricalShift(
                dataset = ds,
                country = state.selectedHistoryCountry,
                enabledHorizons = state.enabledHorizons
            )
        }
        return state.copy(curves = curves)
    }
}
