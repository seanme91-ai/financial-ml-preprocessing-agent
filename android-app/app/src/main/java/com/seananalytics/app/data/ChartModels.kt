package com.seananalytics.app.data

data class ChartLineSeries(
    val id: String,
    val label: String,
    val colorIndex: Int,
    val values: List<Double?>,
    val latestValue: Double?,
    val isVisible: Boolean
)
