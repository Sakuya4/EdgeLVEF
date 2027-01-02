package com.example.test2

data class Prediction(
        val label: String,
        val confidence: Double,
        val secondLabel: String,
        val margin: Double,
        val latencyMs: Double,
        val backend: String,
        val historyLength: Int,
        val angleDeg: Double? = null,
        val offsetScore: Int? = null,
        val visProg: Double? = null,
        val plaxQuality: Double? = null
    )