package com.example.simplesensor

data class TrainingSample(
    val features: FloatArray,
    val label: String,
    val isTrained: Boolean = false
)