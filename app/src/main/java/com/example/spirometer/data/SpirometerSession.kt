package com.example.spirometer.data

data class SpirometerSession(
    val id: String,
    val startedAt: Long,
    val endedAt: Long,
    val sampleCount: Int,
    val deviceStartMs: Long? = null,
    val deviceDurationMs: Long? = null,
    val ir1Detected: Int? = null,
    val ir2Detected: Int? = null,
    val ir3Detected: Int? = null,
    val notes: String? = null,
)
