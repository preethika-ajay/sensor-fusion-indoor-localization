package com.example.simplesensor.particlefilter

class StepDistanceEstimator(
    strideCm: Float = DEFAULT_STRIDE_CM
) {

    var strideCm: Float = strideCm

    var stepCount: Int = 0
        private set

    val distanceCm: Float
        get() = stepCount * strideCm

    private var lastStepTimestampMs: Long? = null
    private var armed = true

    fun reset() {
        stepCount = 0
        lastStepTimestampMs = null
        armed = true
    }

    fun onAccelerationMagnitude(
        magnitude: Float,
        timestampMs: Long,
        walkingActive: Boolean
    ): Boolean {
        if (!walkingActive) {
            armed = true
            return false
        }

        if (!armed && magnitude < STEP_LOW_THRESHOLD) {
            armed = true
        }

        val cooldownElapsed = lastStepTimestampMs?.let { timestampMs - it >= MIN_STEP_INTERVAL_MS } ?: true

        if (armed && magnitude >= STEP_HIGH_THRESHOLD && cooldownElapsed) {
            stepCount += 1
            lastStepTimestampMs = timestampMs
            armed = false
            return true
        }

        return false
    }

    fun stridePixels(): Float = DrawCell.cm(strideCm)

    private companion object {
        const val DEFAULT_STRIDE_CM = 60f
        const val STEP_HIGH_THRESHOLD = 11.0f
        const val STEP_LOW_THRESHOLD = 9.5f
        const val MIN_STEP_INTERVAL_MS = 380L
    }
}
