package com.example.simplesensor.activity.features

object SensorFeatureExtractor {

    fun extractFeatures(
        mag: ArrayDeque<Float>,
        x: ArrayDeque<Float>,
        y: ArrayDeque<Float>,
        z: ArrayDeque<Float>,
        gyroMag: ArrayDeque<Float>
    ): FloatArray {
        val accelMean = mag.average().toFloat()
        val accelVariance = variance(mag, accelMean)
        val accelRange = mag.max() - mag.min()
        val accelZcr = zeroCrossingRate(mag, accelMean)
        val covXY = covariance(x, y)
        val covXZ = covariance(x, z)
        val covYZ = covariance(y, z)
        val gyroMean = gyroMag.average().toFloat()
        val gyroVariance = variance(gyroMag, gyroMean)
        val gyroRange = gyroMag.max() - gyroMag.min()
        val gyroMax = gyroMag.max()

        return floatArrayOf(
            accelMean,
            accelRange,
            accelVariance,
            accelZcr,
            covXY,
            covXZ,
            covYZ,
            gyroMean,
            gyroRange,
            gyroVariance,
            gyroMax
        )
    }

    fun isIdle(features: FloatArray): Boolean {
        if (features.size <= ACCEL_VARIANCE_INDEX) return false
        return features[ACCEL_VARIANCE_INDEX] < IDLE_VARIANCE_THRESHOLD
    }

    fun isRotationWithoutTranslationLikely(features: FloatArray): Boolean {
        if (features.size <= GYRO_MAX_INDEX) {
            return false
        }

        val accelRange = features[ACCEL_RANGE_INDEX]
        val accelVariance = features[ACCEL_VARIANCE_INDEX]
        val accelLooksLikeMovement = accelRange >= ACCEL_MOVEMENT_RANGE_THRESHOLD ||
            accelVariance >= ACCEL_MOVEMENT_VARIANCE_THRESHOLD
        val gyroMean = features[GYRO_MEAN_INDEX]
        val gyroRange = features[GYRO_RANGE_INDEX]
        val gyroMax = features[GYRO_MAX_INDEX]
        val rotationLikely = gyroMean >= ROTATION_MEAN_THRESHOLD ||
            gyroRange >= ROTATION_RANGE_THRESHOLD ||
            gyroMax >= ROTATION_MAX_THRESHOLD

        return rotationLikely && !accelLooksLikeMovement
    }

    private fun zeroCrossingRate(window: ArrayDeque<Float>, mean: Float): Float {
        var crossings = 0
        for (i in 1 until window.size) {
            if ((window[i - 1] - mean) * (window[i] - mean) < 0) crossings++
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

    private fun variance(values: ArrayDeque<Float>, mean: Float): Float {
        return values.map { value -> (value - mean) * (value - mean) }.average().toFloat()
    }

    fun lowPassFilter(input: Float, prev: Float, alpha: Float = 0.8f): Float {
        return alpha * prev + (1 - alpha) * input
    }

    private const val IDLE_VARIANCE_THRESHOLD = 0.01f
    private const val ACCEL_RANGE_INDEX = 1
    private const val ACCEL_VARIANCE_INDEX = 2
    private const val GYRO_MEAN_INDEX = 7
    private const val GYRO_RANGE_INDEX = 8
    private const val GYRO_MAX_INDEX = 10
    private const val ACCEL_MOVEMENT_RANGE_THRESHOLD = 1.0f
    private const val ACCEL_MOVEMENT_VARIANCE_THRESHOLD = 0.18f
    private const val ROTATION_MEAN_THRESHOLD = 0.6f
    private const val ROTATION_RANGE_THRESHOLD = 1.4f
    private const val ROTATION_MAX_THRESHOLD = 1.2f
}
