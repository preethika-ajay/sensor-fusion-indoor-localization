//package com.example.simplesensor.activity
//
//import android.annotation.SuppressLint
//import android.hardware.Sensor
//import android.hardware.SensorEvent
//import android.hardware.SensorEventListener
//import android.hardware.SensorManager
//import android.os.Bundle
//import android.widget.Button
//import android.widget.TextView
//import androidx.activity.ComponentActivity
//import kotlin.math.sqrt
//
//class MainActivity : ComponentActivity(), SensorEventListener {
//
//    private lateinit var sensorManager: SensorManager
//    private var accelerometer: Sensor? = null
//
//    private lateinit var sensorValueText: TextView
//    private lateinit var resultText: TextView
//    private lateinit var accelValuesText: TextView
//    private lateinit var sampleCountText: TextView
//    private lateinit var collectWalkingButton: Button
//    private lateinit var collectIdleButton: Button
//    private lateinit var stopCollectButton: Button
//    private lateinit var trainButton: Button
//    private lateinit var testButton: Button
//    private lateinit var signalPlot: SignalPlotView
//
//    // State machine
//    enum class State { IDLE, COLLECTING, TRAINED, TESTING }
//    private var state = State.IDLE
//    private var collectingLabel = ""
//
//    // Classifier and feature extractor
//    private val knn = KnnClassifier(k = 3)
//    private val windowSize = 25
//    private val magWindow = ArrayDeque<Float>()
//    private val xWindow   = ArrayDeque<Float>()
//    private val yWindow   = ArrayDeque<Float>()
//    private val zWindow   = ArrayDeque<Float>()
//
//    // Low pass filter state
//    private var filteredX = 0f
//    private var filteredY = 0f
//    private var filteredZ = 0f
//
//    private lateinit var evaluateButton: Button
//
//    @SuppressLint("SetTextI18n")
//    override fun onCreate(savedInstanceState: Bundle?) {
//        super.onCreate(savedInstanceState)
//        setContentView(R.layout.activity_main)
//
//        sensorValueText      = findViewById(R.id.sensor_value)
//        resultText           = findViewById(R.id.result_text)
//        accelValuesText      = findViewById(R.id.accel_values)
//        sampleCountText      = findViewById(R.id.sample_count_text)
//        collectWalkingButton = findViewById(R.id.collect_walking)
//        collectIdleButton    = findViewById(R.id.collect_idle)
//        stopCollectButton    = findViewById(R.id.stop_collect_button)
//        trainButton          = findViewById(R.id.train_button)
//        testButton           = findViewById(R.id.test_button)
//        signalPlot           = findViewById(R.id.signal_plot)
//        evaluateButton = findViewById(R.id.evaluate_button)
//
//        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
//        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
//
//        if (accelerometer == null) sensorValueText.text = "Accelerometer not found"
//
//        // STEP 1: Collect
//        collectWalkingButton.setOnClickListener {
//            state = State.COLLECTING
//            collectingLabel = "walking"
//            magWindow.clear()
//            sensorValueText.text = "Collecting walking samples"
//        }
//
//        collectIdleButton.setOnClickListener {
//            state = State.COLLECTING
//            collectingLabel = "idle"
//            magWindow.clear()
//            sensorValueText.text = "Collecting idle samples"
//        }
//
//        stopCollectButton.setOnClickListener {
//            if (state == State.COLLECTING) {
//                state = State.IDLE
//                sensorValueText.text = "Stopped.\nWalking: ${knn.getWalkingCount()}  Idle: ${knn.getIdleCount()}"
//            }
//        }
//
//        // STEP 2: Train
//        trainButton.setOnClickListener {
//            if (knn.isEmpty()) {
//                sensorValueText.text = "No samples collected"
//                return@setOnClickListener
//            }
//            knn.train()
//            knn.saveToFile(filesDir)
//            state = State.TRAINED
//            sensorValueText.text = "KNN trained!\nWalking: ${knn.getTrainedWalkingCount()}  Idle: ${knn.getTrainedIdleCount()}"
//        }
//
//        // STEP 3+4: Test
//        testButton.setOnClickListener {
//            if (!knn.isTrained) {
//                sensorValueText.text = "Train KNN first"
//                return@setOnClickListener
//            }
//            state = State.TESTING
//            magWindow.clear()
//            sensorValueText.text = "Recording test sample"
//            resultText.text = "—"
//        }
//
//        knn.loadFromFile(filesDir)
//        if (knn.isTrained) {
//            state = State.TRAINED
//            sensorValueText.text = "Loaded saved model!\nWalking: ${knn.getTrainedWalkingCount()}  Idle: ${knn.getTrainedIdleCount()}"
//        }
//
//        evaluateButton.setOnClickListener {
//            if (knn.isEmpty()) {
//                sensorValueText.text = "Collect samples first!"
//                return@setOnClickListener
//            }
//
//            val (accuracy, confusion) = knn.trainTestSplit(testRatio = 0.2f)
//
//            // Format confusion matrix for display
//            val result = buildString {
//                appendLine("Accuracy: ${"%.1f".format(accuracy * 100)}%")
//                appendLine()
//                appendLine("Confusion Matrix:")
//                appendLine("Actual \\ Predicted  walking  idle")
//
//                confusion.forEach { (actual, predictions) ->
//                    val walkPred = predictions["walking"] ?: 0
//                    val idlePred = predictions["idle"] ?: 0
//                    appendLine("$actual:   walking=$walkPred  idle=$idlePred")
//                }
//            }
//            sensorValueText.text = result
//        }
//    }
//
//    override fun onResume() {
//        super.onResume()
//        accelerometer?.let {
//            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
//        }
//    }
//
//    override fun onPause() {
//        super.onPause()
//        sensorManager.unregisterListener(this)
//    }
//
//    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
//
//    @SuppressLint("SetTextI18n")
//    override fun onSensorChanged(event: SensorEvent?) {
//        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
//
//        val x = event.values[0]
//        val y = event.values[1]
//        val z = event.values[2]
//
//        // Low pass filter
//        filteredX = SensorFeatureExtractor.lowPassFilter(x, filteredX)
//        filteredY = SensorFeatureExtractor.lowPassFilter(y, filteredY)
//        filteredZ = SensorFeatureExtractor.lowPassFilter(z, filteredZ)
//
//        val magnitude = sqrt(filteredX * filteredX + filteredY * filteredY + filteredZ * filteredZ)
//
//        // Always update display
//        accelValuesText.text = "x: %.2f  y: %.2f  z: %.2f".format(x, y, z)
//        signalPlot.addPoint(magnitude, filteredX, filteredY, filteredZ)
//
//        if (state == State.IDLE || state == State.TRAINED) return
//
//        // Add to windows
//        fun addToWindow(window: ArrayDeque<Float>, value: Float) {
//            if (window.size >= windowSize) window.removeFirst()
//            window.addLast(value)
//        }
//        addToWindow(magWindow, magnitude)
//        addToWindow(xWindow, filteredX)
//        addToWindow(yWindow, filteredY)
//        addToWindow(zWindow, filteredZ)
//
//        if (state == State.COLLECTING) {
//            sampleCountText.text = "Walking: ${knn.getWalkingCount()}  Idle: ${knn.getIdleCount()}"
//            sensorValueText.text = "Collecting $collectingLabel\nWindow: ${magWindow.size}/$windowSize"
//        }
//
//        if (magWindow.size < windowSize) return
//
//        val features = SensorFeatureExtractor.extractFeatures(magWindow, xWindow, yWindow, zWindow)
//
//        when (state) {
//            State.COLLECTING -> {
//                knn.addSample(features, collectingLabel)
//                sampleCountText.text = "Walking: ${knn.getWalkingCount()}  Idle: ${knn.getIdleCount()}"
//                magWindow.clear()
//            }
//            State.TESTING -> {
//                val prediction = knn.classify(features)
//                resultText.text = if (prediction == "walking") "WALKING" else "IDLE"
//                sensorValueText.text = "mean=%.2f range=%.2f var=%.2f".format(
//                    features[0], features[1], features[2]
//                )
//                state = State.TRAINED
//            }
//            else -> {}
//        }
//    }
//}