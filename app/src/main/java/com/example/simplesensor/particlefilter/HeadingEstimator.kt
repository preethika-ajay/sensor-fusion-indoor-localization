package com.example.simplesensor.particlefilter

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import kotlin.math.PI

class HeadingEstimator {

    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private val accelerometerValues = FloatArray(3)
    private val magneticValues = FloatArray(3)
    private var hasAccelerometer = false
    private var hasMagnetometer = false
    private var lastGeomagneticMs: Long = 0L
    private var lastRotationVectorMs: Long = 0L

    var headingDegrees: Float? = null
        private set
    var headingSource: String = "Unavailable"
        private set

    fun onSensorEvent(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> updateFromGeomagneticRotationVector(event.values)
            Sensor.TYPE_ROTATION_VECTOR -> {
                if (System.currentTimeMillis() - lastGeomagneticMs > GEOMAGNETIC_TIMEOUT_MS) {
                    updateFromRotationVector(event.values)
                }
            }
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelerometerValues, 0, 3)
                hasAccelerometer = true
                updateFromAccelerometerAndMagnetometer()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magneticValues, 0, 3)
                hasMagnetometer = true
                updateFromAccelerometerAndMagnetometer()
            }
        }
    }

    fun hasHeading(): Boolean = headingDegrees != null

    private fun updateFromGeomagneticRotationVector(values: FloatArray) {
        SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
        SensorManager.getOrientation(rotationMatrix, orientation)
        headingDegrees = normalizeDegrees(Math.toDegrees(orientation[0].toDouble()).toFloat())
        headingSource = "Geomagnetic rotation vector"
        lastGeomagneticMs = System.currentTimeMillis()
        lastRotationVectorMs = lastGeomagneticMs
    }

    private fun updateFromRotationVector(values: FloatArray) {
        SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
        SensorManager.getOrientation(rotationMatrix, orientation)
        headingDegrees = normalizeDegrees(Math.toDegrees(orientation[0].toDouble()).toFloat())
        headingSource = "Rotation vector"
        lastRotationVectorMs = System.currentTimeMillis()
    }

    private fun updateFromAccelerometerAndMagnetometer() {
        if (!hasAccelerometer || !hasMagnetometer) {
            return
        }
        if (System.currentTimeMillis() - lastRotationVectorMs <= ROTATION_VECTOR_TIMEOUT_MS) {
            return
        }

        if (SensorManager.getRotationMatrix(rotationMatrix, null, accelerometerValues, magneticValues)) {
            SensorManager.getOrientation(rotationMatrix, orientation)
            headingDegrees = normalizeDegrees(Math.toDegrees(orientation[0].toDouble()).toFloat())
            headingSource = "Accel + magnetometer"
        }
    }

    companion object {
        fun normalizeDegrees(degrees: Float): Float {
            var normalized = degrees % FULL_CIRCLE_DEGREES
            if (normalized < 0f) {
                normalized += FULL_CIRCLE_DEGREES
            }
            return normalized
        }

        fun degreesToRadians(degrees: Float): Float {
            return (degrees * PI / 180.0).toFloat()
        }

        private const val FULL_CIRCLE_DEGREES = 360f
        private const val ROTATION_VECTOR_TIMEOUT_MS = 500L
        private const val GEOMAGNETIC_TIMEOUT_MS = 500L
    }
}
