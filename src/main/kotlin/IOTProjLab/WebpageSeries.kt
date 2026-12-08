package com.botofan.IOTProjLab

import kotlinx.serialization.Serializable

@Serializable
data class WebpageSeries(
   val sensor: Int,
   val isBad: Boolean = false,
   val measured: List<DataPoint> = emptyList(),
   val extrapolated: List<DataPoint> = emptyList()
)