package com.example.simplesensor.activity.model

data class TrainingSample(
    val features: FloatArray,
    val label: String,
    val isTrained: Boolean = false
)
