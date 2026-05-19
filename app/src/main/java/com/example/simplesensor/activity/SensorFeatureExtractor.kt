package com.example.simplesensor.activity

import kotlin.math.sqrt

object SensorFeatureExtractor {

    fun extractFeatures(
        mag: ArrayDeque<Float>,
        x: ArrayDeque<Float>,
        y: ArrayDeque<Float>,
        z: ArrayDeque<Float>
    ): FloatArray {
        val mean     = mag.average().toFloat()
        val variance = mag.map { (it - mean) * (it - mean) }.average().toFloat()
        val range    = mag.max() - mag.min()
        val zcr      = zeroCrossingRate(mag, mean)
        val covXY    = covariance(x, y)
        val covXZ    = covariance(x, z)
        val covYZ    = covariance(y, z)

        return floatArrayOf(mean, range, variance, zcr, covXY, covXZ, covYZ)
    }

    private fun zeroCrossingRate(window: ArrayDeque<Float>, mean: Float): Float {
        var crossings = 0
        for (i in 1 until window.size) {
            if ((window[i-1] - mean) * (window[i] - mean) < 0) crossings++
        }
        return crossings.toFloat() / window.size
    }

    private fun covariance(a: ArrayDeque<Float>, b: ArrayDeque<Float>): Float {
        val meanA = a.average().toFloat()
        val meanB = b.average().toFloat()
        return a.indices.sumOf { i ->
            ((a[i] - meanA) * (b[i] - meanB)).toDouble()
        }.toFloat() / a.size
    }

    fun lowPassFilter(input: Float, prev: Float, alpha: Float = 0.8f): Float {
        return alpha * prev + (1 - alpha) * input
    }
}