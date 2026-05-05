package com.example.simplesensor

import android.annotation.SuppressLint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity
import kotlin.math.sqrt
import java.io.File
data class TrainingSample(val features: FloatArray, val label: String, val isTrained: Boolean = false)

class MainActivity : ComponentActivity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var isReading = false

    private lateinit var sensorValueText: TextView
    private lateinit var resultText: TextView
    private lateinit var collectWalkingButton: Button
    private lateinit var collectIdleButton: Button
    private lateinit var trainButton: Button
    private lateinit var testButton: Button

    private lateinit var accelValuesText: TextView
    private lateinit var stopCollectButton: Button
    private lateinit var sampleCountText: TextView

    // State machine
    enum class State { IDLE, COLLECTING, TRAINED, TESTING }
    private var state = State.IDLE
    private var collectingLabel = ""

    // KNN settings
    private val K = 3
    private val windowSize = 25
    private val magnitudeWindow = ArrayDeque<Float>()
    private val collectedSamples = mutableListOf<TrainingSample>()
    private val trainingData = mutableListOf<TrainingSample>()
    private var isTrained = false

    @SuppressLint("SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        sensorValueText = findViewById(R.id.sensor_value)
        resultText           = findViewById(R.id.result_text)
        collectWalkingButton = findViewById(R.id.collect_walking)
        collectIdleButton    = findViewById(R.id.collect_idle)
        trainButton          = findViewById(R.id.train_button)
        testButton           = findViewById(R.id.test_button)
        accelValuesText   = findViewById(R.id.accel_values)
        stopCollectButton = findViewById(R.id.stop_collect_button)
        sampleCountText = findViewById(R.id.sample_count_text)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        if (accelerometer == null) {
            sensorValueText.text = "accelerometer not found"
        }

        //Sample collection
        collectWalkingButton.setOnClickListener {
            state = State.COLLECTING
            collectingLabel = "walking"
            magnitudeWindow.clear()
            sensorValueText.text = "Collecting walking samples"
        }

        collectIdleButton.setOnClickListener {
            state = State.COLLECTING
            collectingLabel = "idle"
            magnitudeWindow.clear()
            sensorValueText.text = "Collecting idle samples"
        }

        //Knn training
        trainButton.setOnClickListener {
            if (collectedSamples.isEmpty()) {
                sensorValueText.text = "No samples collected"
                return@setOnClickListener
            }
            trainingData.clear()
            trainingData.addAll(collectedSamples.map { it.copy(isTrained = true) })
            isTrained = true
            state = State.TRAINED

            saveTrainingData()

            val walkCount = trainingData.count { it.label == "walking" }
            val idleCount = trainingData.count { it.label == "idle" }
            sensorValueText.text = "KNN trained with\nWalking: $walkCount\nIdle: $idleCount"
        }

        testButton.setOnClickListener {
            if (!isTrained) {
                sensorValueText.text = "Train Knn to test"
                return@setOnClickListener
            }
            state = State.TESTING
            magnitudeWindow.clear()
            sensorValueText.text = "Recording test sample"
            resultText.text = "—"
        }

        stopCollectButton.setOnClickListener {
            if (state == State.COLLECTING) {
                state = State.IDLE
                val walkCount = collectedSamples.count { it.label == "walking" }
                val idleCount = collectedSamples.count { it.label == "idle" }
                sensorValueText.text = "Data collection paused. Walking: $walkCount  Idle: $idleCount"
            }
        }

        loadTrainingData()
    }

    override fun onResume() {
        super.onResume()
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
    }

    @SuppressLint("SetTextI18n")
    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER)
            return

        if (state == State.IDLE || state == State.TRAINED)
            return

        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val magnitude = sqrt(x * x + y * y + z * z)

        accelValuesText.text = "x: %.2f  y: %.2f  z: %.2f".format(x, y, z)

        if (magnitudeWindow.size >= windowSize)
            magnitudeWindow.removeFirst()
        magnitudeWindow.addLast(magnitude)

        if (state == State.COLLECTING) {
            val walkCount = collectedSamples.count { it.label == "walking" }
            val idleCount = collectedSamples.count { it.label == "idle" }
            sampleCountText.text = "Walking: $walkCount  Idle: $idleCount"
            sensorValueText.text = "Collecting $collectingLabel.\nWindow: ${magnitudeWindow.size}/$windowSize"
        }

        if (magnitudeWindow.size < windowSize) {
            sensorValueText.text = "Filling window ${magnitudeWindow.size}/$windowSize"
            return
        }

        val features = extractFeatures(magnitudeWindow)

        when (state) {
            State.COLLECTING -> {
                collectedSamples.add(TrainingSample(features, collectingLabel, isTrained = false))
                sensorValueText.text = "Collected $collectingLabel sample " + "#${collectedSamples.count { it.label == collectingLabel }}"
                updateSampleCount()
                magnitudeWindow.clear()
            }
            State.TESTING -> {
                val prediction = knnClassify(features)
                resultText.text = if (prediction == "walking") "WALKING" else "IDLE"
                sensorValueText.text = "mean=%.2f  range=%.2f  var=%.2f".format(features[0], features[1], features[2])
                state = State.TRAINED
            }

            else -> {}
        }
    }

    private fun extractFeatures(window: ArrayDeque<Float>): FloatArray {
        val mean = window.average().toFloat()
        val variance = window.map { (it - mean) * (it - mean)}.average().toFloat()
        val range = window.max() - window.min()
        return floatArrayOf(mean, range, variance)
    }

    private fun knnClassify(query: FloatArray): String {
        val distances = trainingData
            .filter { it.isTrained }
            .map { Pair(euclideanDistance(query, it.features), it.label) }
        val kNearest = distances.sortedBy { it.first }.take(K)
        val votes = kNearest.groupingBy { it.second }.eachCount()
        return votes.maxByOrNull { it.value }?.key ?: "idle"
    }

    private fun euclideanDistance(a: FloatArray, b: FloatArray): Float {
        return sqrt(a.indices.sumOf { i ->
            ((a[i] - b[i]) * (a[i] - b[i])).toDouble()
        }.toFloat())
    }

    private fun saveTrainingData() {
        val file = File(filesDir, "training_data.csv")
        file.bufferedWriter().use { writer ->
            collectedSamples.forEach { sample ->
                writer.write("${sample.features[0]},${sample.features[1]},${sample.features[2]},${sample.label}\n")
            }
        }
        sensorValueText.text = "Saved ${collectedSamples.size} samples"
    }

    private fun loadTrainingData() {
        val file = File(filesDir, "training_data.csv")
        if (!file.exists()) return
        file.forEachLine { line ->
            val parts = line.split(",")
            if (parts.size == 4) {
                val features = floatArrayOf(
                    parts[0].toFloat(),
                    parts[1].toFloat(),
                    parts[2].toFloat()
                )
                trainingData.add(TrainingSample(features, parts[3], true))
            }
        }
        if (trainingData.isNotEmpty()) {
            isTrained = true
            val walkCount = trainingData.count { it.label == "walking" }
            val idleCount = trainingData.count { it.label == "idle" }
            sensorValueText.text = "Loaded saved data,\nWalking: $walkCount  Idle: $idleCount"
        }
    }

    private fun updateSampleCount() {
        val walkCount = collectedSamples.count { it.label == "walking" }
        val idleCount = collectedSamples.count { it.label == "idle" }
        sampleCountText.text = "Walking: $walkCount  Idle: $idleCount"
    }
}