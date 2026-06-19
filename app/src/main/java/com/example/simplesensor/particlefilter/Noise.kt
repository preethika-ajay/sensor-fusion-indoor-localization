package com.example.simplesensor.particlefilter

import kotlin.random.Random
import kotlin.math.sqrt
import kotlin.math.ln
import kotlin.math.cos
import kotlin.math.PI

object Noise {
    fun gaussian_noise(mean: Float, std: Float): Float {
        val a1 = Random.nextFloat().coerceAtLeast(0.0001f)
        val a2 = Random.nextFloat().coerceAtLeast(0.0001f)
        val z0 = sqrt(-2.0 * ln(a1.toDouble())) * cos(2.0 * PI * a2.toDouble())
        return (mean + std * z0).toFloat()
    }
}
