package com.example.simplesensor.activity

data class TrainingSample(
    val features: FloatArray,
    val label: String,
    val isTrained: Boolean = false
)