package com.example.simplesensor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.example.simplesensor.activity.classifier.KnnClassifier
import com.example.simplesensor.activity.features.SensorFeatureExtractor
import com.example.simplesensor.activity.ui.SignalPlotView
import com.example.simplesensor.particlefilter.PFArrows
import com.example.simplesensor.wifi.data.WifiSampleLogger
import com.example.simplesensor.wifi.filter.WifiAccessPointFilter
import com.example.simplesensor.wifi.localization.WifiLocalizationModel
import com.example.simplesensor.wifi.localization.WifiLocalizationModelBuilder
import com.example.simplesensor.wifi.localization.WifiScanSample
import com.example.simplesensor.wifi.model.RssReading
import com.example.simplesensor.wifi.scan.WifiRssScanner
import java.io.File
import kotlin.math.sqrt

@SuppressLint("SetTextI18n")
class MainActivity : ComponentActivity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var gyroscope: Sensor? = null

    private lateinit var activityTabButton: Button
    private lateinit var wifiTabButton: Button
    private lateinit var activitySection: LinearLayout
    private lateinit var wifiSection: LinearLayout

    private lateinit var sensorValueText: TextView
    private lateinit var resultText: TextView
    private lateinit var accelValuesText: TextView
    private lateinit var gyroValuesText: TextView
    private lateinit var sampleCountText: TextView
    private lateinit var collectWalkingButton: Button
    private lateinit var collectIdleButton: Button
    private lateinit var stopCollectButton: Button
    private lateinit var trainButton: Button
    private lateinit var testButton: Button
    private lateinit var evaluateButton: Button
    private lateinit var clearActivityButton: Button
    private lateinit var signalPlot: SignalPlotView

    private lateinit var cellSelector: Spinner
    private lateinit var buildModelButton: Button
    private lateinit var predictButton: Button
    private lateinit var predictionResultText: TextView
    private lateinit var wifiScanButton: Button

    private val activityKnn = KnnClassifier(k = 3)
    private val windowSize = 25
    private val magWindow = ArrayDeque<Float>()
    private val xWindow = ArrayDeque<Float>()
    private val yWindow = ArrayDeque<Float>()
    private val zWindow = ArrayDeque<Float>()
    private val gyroMagWindow = ArrayDeque<Float>()
    private var activityState = ActivityState.IDLE
    private var collectingLabel = ""
    private var filteredX = 0f
    private var filteredY = 0f
    private var filteredZ = 0f
    private var gyroX = 0f
    private var gyroY = 0f
    private var gyroZ = 0f
    private var gyroMagnitude = 0f

    private lateinit var wifiRssScanner: WifiRssScanner
    private lateinit var wifiSampleLogger: WifiSampleLogger
    private val wifiAccessPointFilter = WifiAccessPointFilter()
    private val predictionScans = mutableListOf<WifiScanSample>()
    private val wifiStreamHandler = Handler(Looper.getMainLooper())
    private var wifiLocalizationModel: WifiLocalizationModel? = null
    private var isWifiStreaming = false
    private var isPredictionRunning = false
    private var predictionWindowStartElapsedUs = 0L
    private var pendingPermissionAction: PendingPermissionAction? = null

    private lateinit var wifiSampleCountText: TextView
    private var sessionScanCount = 0

    private lateinit var particleFilterButton: Button
    private val csvFile: File get() = File(wifiSampleLogger.filePath)
    private val wifiStreamRunnable = object : Runnable {
        override fun run() {
            if (!isWifiStreaming && !isPredictionRunning) {
                return
            }

            wifiRssScanner.requestScan()
            wifiStreamHandler.postDelayed(this, WIFI_STREAM_INTERVAL_MS)
        }
    }
    private val predictionStopRunnable = Runnable {
        finishPredictionWindow()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()

        particleFilterButton.setOnClickListener {
            val intent = Intent(this, PFArrows::class.java)
            startActivity(intent)
        }

        setupActivityRecognition()
        setupWifiLocalization()
        showSection(AppSection.ACTIVITY)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (accelerometer == null) {
            sensorValueText.text = "Accelerometer not found"
        }
        if (gyroscope == null) {
            gyroValuesText.text = "gyro: not available"
        }
    }

    override fun onResume() {
        super.onResume()
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        gyroscope?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
        stopWifiStream()
        stopPredictionWindow()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) {
            return
        }

        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            updateGyroscopeReading(event)
            return
        }
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) {
            return
        }

        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]

        filteredX = SensorFeatureExtractor.lowPassFilter(x, filteredX)
        filteredY = SensorFeatureExtractor.lowPassFilter(y, filteredY)
        filteredZ = SensorFeatureExtractor.lowPassFilter(z, filteredZ)

        val magnitude = sqrt(filteredX * filteredX + filteredY * filteredY + filteredZ * filteredZ)

        accelValuesText.text = "x: %.2f  y: %.2f  z: %.2f".format(x, y, z)
        signalPlot.addPoint(magnitude, filteredX, filteredY, filteredZ)

        if (activityState == ActivityState.IDLE || activityState == ActivityState.TRAINED) {
            return
        }

        addToWindow(magWindow, magnitude)
        addToWindow(xWindow, filteredX)
        addToWindow(yWindow, filteredY)
        addToWindow(zWindow, filteredZ)
        addToWindow(gyroMagWindow, gyroMagnitude)

        if (activityState == ActivityState.COLLECTING) {
            sampleCountText.text = "Walking: ${activityKnn.getWalkingCount()}  Idle: ${activityKnn.getIdleCount()}"
            sensorValueText.text = "Collecting $collectingLabel\nWindow: ${magWindow.size}/$windowSize"
        }

        if (magWindow.size < windowSize) {
            return
        }

        val features = SensorFeatureExtractor.extractFeatures(magWindow, xWindow, yWindow, zWindow, gyroMagWindow)
        when (activityState) {
            ActivityState.COLLECTING -> {
                val sampleLabel = collectionLabelFor(features)
                if (sampleLabel == null) {
                    clearActivityWindows()
                    return
                }

                activityKnn.addSample(features, sampleLabel)
                sampleCountText.text = "Walking: ${activityKnn.getWalkingCount()}  Idle: ${activityKnn.getIdleCount()}"
                clearActivityWindows()
            }
            ActivityState.TESTING -> {
                val prediction = if (SensorFeatureExtractor.isRotationWithoutTranslationLikely(features)) {
                    "idle"
                } else {
                    activityKnn.classify(features)
                }
                resultText.text = if (prediction == "walking") "WALKING" else "IDLE"
                sensorValueText.text = "Live prediction\nmean=%.2f range=%.2f var=%.2f".format(
                    features[0],
                    features[1],
                    features[2]
                )
                clearActivityWindows()
            }
            ActivityState.IDLE,
            ActivityState.TRAINED -> Unit
        }
    }

    private fun bindViews() {
        activityTabButton = findViewById(R.id.activity_tab)
        wifiTabButton = findViewById(R.id.wifi_tab)
        activitySection = findViewById(R.id.activity_section)
        wifiSection = findViewById(R.id.wifi_section)

        sensorValueText = findViewById(R.id.sensor_value)
        resultText = findViewById(R.id.result_text)
        accelValuesText = findViewById(R.id.accel_values)
        gyroValuesText = findViewById(R.id.gyro_values)

        sampleCountText = findViewById(R.id.sample_count_text)
        collectWalkingButton = findViewById(R.id.collect_walking)
        collectIdleButton = findViewById(R.id.collect_idle)
        stopCollectButton = findViewById(R.id.stop_collect_button)
        trainButton = findViewById(R.id.train_button)
        testButton = findViewById(R.id.test_button)
        evaluateButton = findViewById(R.id.evaluate_button)
        clearActivityButton = findViewById(R.id.clear_activity_samples)
        signalPlot = findViewById(R.id.signal_plot)

        cellSelector = findViewById(R.id.cell_selector)
        buildModelButton = findViewById(R.id.build_model)
        predictButton = findViewById(R.id.predict_location)
        predictionResultText = findViewById(R.id.prediction_result)
        wifiScanButton = findViewById(R.id.wifi_scan)
        wifiSampleCountText = findViewById(R.id.wifi_sample_count)

        particleFilterButton = findViewById(R.id.particle_filter_button)
    }

    private fun setupActivityRecognition() {
        activityTabButton.setOnClickListener { showSection(AppSection.ACTIVITY) }
        wifiTabButton.setOnClickListener { showSection(AppSection.WIFI) }

        collectWalkingButton.setOnClickListener {
            activityState = ActivityState.COLLECTING
            collectingLabel = "walking"
            resetActivityPredictionButton()
            clearActivityWindows()
            sensorValueText.text = "Collecting walking samples"
        }

        collectIdleButton.setOnClickListener {
            activityState = ActivityState.COLLECTING
            collectingLabel = "idle"
            resetActivityPredictionButton()
            clearActivityWindows()
            sensorValueText.text = "Collecting idle samples"
        }

        stopCollectButton.setOnClickListener {
            if (activityState == ActivityState.COLLECTING) {
                activityState = ActivityState.IDLE
                sensorValueText.text =
                    "Stopped.\nWalking: ${activityKnn.getWalkingCount()}  Idle: ${activityKnn.getIdleCount()}"
            }
        }

        trainButton.setOnClickListener {
            if (activityKnn.isEmpty()) {
                sensorValueText.text = "No samples collected"
                return@setOnClickListener
            }
            activityKnn.train()
            activityKnn.saveToFile(filesDir)
            activityState = ActivityState.TRAINED
            resetActivityPredictionButton()
            sensorValueText.text =
                "KNN trained!\nWalking: ${activityKnn.getTrainedWalkingCount()}  " +
                        "Idle: ${activityKnn.getTrainedIdleCount()}"
        }

        testButton.setOnClickListener {
            if (activityState == ActivityState.TESTING) {
                stopActivityPrediction()
                return@setOnClickListener
            }
            if (!activityKnn.isTrained) {
                sensorValueText.text = "Train KNN first"
                return@setOnClickListener
            }
            startActivityPrediction()
        }

        evaluateButton.setOnClickListener {
            if (activityKnn.isEmpty()) {
                sensorValueText.text = "Collect samples first"
                return@setOnClickListener
            }

            val (accuracy, confusion) = activityKnn.trainTestSplit(testRatio = 0.2f)
            sensorValueText.text = buildString {
                appendLine("Accuracy: ${"%.1f".format(accuracy * 100)}%")
                appendLine()
                appendLine("Confusion Matrix:")
                appendLine("Actual \\ Predicted  walking  idle")
                confusion.forEach { (actual, predictions) ->
                    val walkPred = predictions["walking"] ?: 0
                    val idlePred = predictions["idle"] ?: 0
                    appendLine("$actual:   walking=$walkPred  idle=$idlePred")
                }
            }
        }

        clearActivityButton.setOnClickListener {
            activityKnn.clear(filesDir)
            activityState = ActivityState.IDLE
            collectingLabel = ""
            clearActivityWindows()
            resetActivityPredictionButton()
            resultText.text = getString(R.string.activity_result_initial)
            sampleCountText.text = getString(R.string.walking_0_idle_0)
            sensorValueText.text = "Activity samples cleared"
        }

        activityKnn.loadModel(this)
        if (activityKnn.isTrained) {
            activityState = ActivityState.TRAINED
            sensorValueText.text =
                "Loaded saved model!\nWalking: ${activityKnn.getTrainedWalkingCount()}  " +
                        "Idle: ${activityKnn.getTrainedIdleCount()}"
        }
    }

    private fun setupWifiLocalization() {
        wifiRssScanner = WifiRssScanner(
            context = this,
            onResults = ::showWifiReadings,
            onStatus = ::showWifiStatus
        )

        wifiSampleLogger = WifiSampleLogger(this)
        wifiSampleLogger.seedFromAssetIfMissing(this)
        setupCellSelector()

        wifiScanButton.setOnClickListener { toggleWifiStream() }
        buildModelButton.setOnClickListener { buildWifiModel() }
        predictButton.setOnClickListener { startPredictionWindow() }

        buildWifiModel(trained_wifi = true)
        updateWifiSampleCount()
    }

    private fun showSection(section: AppSection) {
        val showActivity = section == AppSection.ACTIVITY
        activitySection.visibility = if (showActivity) View.VISIBLE else View.GONE
        wifiSection.visibility = if (showActivity) View.GONE else View.VISIBLE
        activityTabButton.isEnabled = !showActivity
        wifiTabButton.isEnabled = showActivity
    }

    private fun addToWindow(window: ArrayDeque<Float>, value: Float) {
        if (window.size >= windowSize) {
            window.removeFirst()
        }
        window.addLast(value)
    }

    private fun clearActivityWindows() {
        magWindow.clear()
        xWindow.clear()
        yWindow.clear()
        zWindow.clear()
        gyroMagWindow.clear()
    }

    private fun collectionLabelFor(features: FloatArray): String? {
        val rotationWithoutTranslation = SensorFeatureExtractor.isRotationWithoutTranslationLikely(features)
        return when {
            collectingLabel == "walking" && rotationWithoutTranslation -> {
                sensorValueText.text = "Rotation without clear acceleration movement skipped"
                null
            }
            collectingLabel == "idle" -> "idle"
            else -> collectingLabel
        }
    }

    private fun startActivityPrediction() {
        activityState = ActivityState.TESTING
        clearActivityWindows()
        sensorValueText.text = "Live activity prediction running"
        resultText.text = "--"
        testButton.text = "Stop Prediction"
    }

    private fun stopActivityPrediction() {
        activityState = ActivityState.TRAINED
        clearActivityWindows()
        sensorValueText.text = "Live activity prediction stopped"
        resetActivityPredictionButton()
    }

    private fun resetActivityPredictionButton() {
        testButton.text = getString(R.string.start_activity_prediction)
    }

    private fun updateGyroscopeReading(event: SensorEvent) {
        gyroX = event.values[0]
        gyroY = event.values[1]
        gyroZ = event.values[2]
        gyroMagnitude = sqrt(gyroX * gyroX + gyroY * gyroY + gyroZ * gyroZ)
        gyroValuesText.text = "gyro x: %.2f  y: %.2f  z: %.2f  |g|: %.2f".format(
            gyroX,
            gyroY,
            gyroZ,
            gyroMagnitude
        )
    }

    private fun toggleWifiStream() {
        if (isWifiStreaming) {
            stopWifiStream()
        } else {
            startWifiStream()
        }
    }

    private fun startWifiStream() {
        if (isWifiStreaming) {
            return
        }
        if (isPredictionRunning) {
            predictionResultText.text = "Stop prediction before collecting training data"
            return
        }

        if (!hasFineLocationPermission()) {
            pendingPermissionAction = PendingPermissionAction.START_COLLECTION
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), LOCATION_PERMISSION_REQUEST_CODE)
            return
        }

        isWifiStreaming = true
        wifiRssScanner.start()
        wifiScanButton.text = "Stop Training (${getSelectedCellLabel()})"
        wifiRssScanner.requestScan()
        wifiStreamHandler.postDelayed(wifiStreamRunnable, WIFI_STREAM_INTERVAL_MS)
    }

    private fun stopWifiStream() {
        if (!isWifiStreaming) {
            return
        }

        isWifiStreaming = false
        wifiStreamHandler.removeCallbacks(wifiStreamRunnable)
        wifiRssScanner.stop()
        wifiScanButton.text = getString(R.string.start_wifi_stream)
    }

    private fun showWifiReadings(readings: List<RssReading>, resultsUpdated: Boolean) {
        if (readings.isEmpty()) {
            return
        }

        val sortedReadings = readings.sortedByDescending { it.rssiDbm }
        if (!resultsUpdated) {
            return
        }

        val filteredReadings = wifiAccessPointFilter.filter(sortedReadings)
        if (filteredReadings.isEmpty()) {
            return
        }

        if (isPredictionRunning) {
            val predictionReadings = filteredReadings.filter(::isFromCurrentPredictionWindow)
            if (predictionReadings.isEmpty()) {
                return
            }

            predictionScans.add(
                WifiScanSample(
                    cell = "PRED",
                    timestampMs = predictionReadings.first().timestampMs,
                    readings = predictionReadings
                )
            )
            return
        }

        val selectedCell = getSelectedCellLabel()
        wifiSampleLogger.appendScan(selectedCell, filteredReadings, RESULT_TYPE_FRESH)
        updateWifiSampleCount()
    }

    private fun updateWifiSampleCount() {
        val perCell = try {
            val lines = csvFile.readLines().filter { it.isNotBlank() }
            if (lines.size <= 1) {
                emptyMap()
            } else {
                val header = lines.first().split(",")
                val cellIndex = header.indexOf("cell")
                val rankIndex = header.indexOf("rank")
                if (cellIndex < 0 || rankIndex < 0) {
                    emptyMap()
                } else {
                    val counts = mutableMapOf<String, Int>()
                    lines.drop(1).forEach { row ->
                        val cols = row.split(",")
                        val cell = cols.getOrNull(cellIndex)?.trim() ?: return@forEach
                        val rank = cols.getOrNull(rankIndex)?.trim()?.toIntOrNull() ?: return@forEach
                        if (rank == 1) {
                            counts[cell] = (counts[cell] ?: 0) + 1
                        }
                    }
                    counts
                }
            }
        } catch (e: Exception) {
            emptyMap()
        }

        wifiSampleCountText.text = if (perCell.isEmpty()) {
            "No saved scans yet"
        } else {
            buildString {
                append("Scans per cell:")
                perCell.entries
                    .sortedBy { entry -> entry.key }
                    .forEach { (cell, scans) -> append("\n  $cell: $scans") }
            }
        }
    }

    private fun buildWifiModel(trained_wifi: Boolean = false) {
        try {
            val buildResult = WifiLocalizationModelBuilder().build(csvFile, this)
            wifiLocalizationModel = buildResult.model
            if (!trained_wifi) {
                predictionResultText.text = "Model ready. Move to a spot and press Predict."
            }
        } catch (exception: IllegalStateException) {
            wifiLocalizationModel = null
            if (!trained_wifi) {
                predictionResultText.text = "Model build failed:\n${exception.message}"
            }
        }
    }

    private fun startPredictionWindow() {
        if (isPredictionRunning) {
            return
        }
        if (isWifiStreaming) {
            predictionResultText.text = "Stop training before trying to predict"
            return
        }
        if (wifiLocalizationModel == null) {
            predictionResultText.text = "Build the model first"
            return
        }
        if (!hasFineLocationPermission()) {
            pendingPermissionAction = PendingPermissionAction.START_PREDICTION
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), LOCATION_PERMISSION_REQUEST_CODE)
            return
        }

        predictionScans.clear()
        predictionWindowStartElapsedUs = SystemClock.elapsedRealtimeNanos() / 1_000L
        isPredictionRunning = true
        wifiRssScanner.start()
        predictButton.text = "Predicting.."
        predictionResultText.text = "Collecting scans.."
        wifiRssScanner.requestScan()
        wifiStreamHandler.postDelayed(wifiStreamRunnable, WIFI_STREAM_INTERVAL_MS)
        wifiStreamHandler.postDelayed(predictionStopRunnable, PREDICTION_WINDOW_MS)
    }

    private fun finishPredictionWindow() {
        if (!isPredictionRunning) {
            return
        }

        stopPredictionWindow()
        val model = wifiLocalizationModel
        if (model == null) {
            predictionResultText.text = "Prediction failed- model is not built"
            return
        }
        if (predictionScans.isEmpty()) {
            predictionResultText.text = "Prediction failed- no scans collected"
            return
        }

        val prediction = model.predict(predictionScans, useParallel = false)
        predictionResultText.text = buildString {
            appendLine("Bayes: ${prediction.bayesCell}")
            appendLine("Confidence:")
            prediction.bayesProbabilities
                .entries
                .sortedByDescending { entry -> entry.value }
                .take(3)
                .forEach { (cell, probability) ->
                    appendLine("  $cell  ${"%.0f".format(probability * 100)}%")
                }
            appendLine()
            appendLine("KNN: ${prediction.knnCell}")
            appendLine("Neighbors:")
            prediction.knnNeighborSummary.lines().forEach { line ->
                if (line.isNotBlank()) appendLine("  $line")
            }
        }
    }

    private fun stopPredictionWindow() {
        if (!isPredictionRunning) {
            return
        }

        isPredictionRunning = false
        wifiStreamHandler.removeCallbacks(predictionStopRunnable)
        wifiStreamHandler.removeCallbacks(wifiStreamRunnable)
        wifiRssScanner.stop()
        predictButton.text = getString(R.string.predict_location)
    }

    private fun isFromCurrentPredictionWindow(reading: RssReading): Boolean {
        return reading.scanTimestampUs >= predictionWindowStartElapsedUs
    }

    private fun showWifiStatus(status: String) = Unit

    private fun setupCellSelector() {
        val cells = (1..10).map { cellNumber -> "C$cellNumber" }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, cells)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        cellSelector.adapter = adapter
        cellSelector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = Unit
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun getSelectedCellLabel(): String {
        return cellSelector.selectedItem?.toString() ?: "C1"
    }

    private fun hasFineLocationPermission(): Boolean {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != LOCATION_PERMISSION_REQUEST_CODE) {
            return
        }

        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            when (pendingPermissionAction) {
                PendingPermissionAction.START_COLLECTION -> startWifiStream()
                PendingPermissionAction.START_PREDICTION -> startPredictionWindow()
                null -> Unit
            }
        } else {
            predictionResultText.text = "Location permission denied; Wi-Fi scans cannot run"
        }
        pendingPermissionAction = null
    }

    private enum class AppSection {
        ACTIVITY,
        WIFI
    }

    private enum class ActivityState {
        IDLE,
        COLLECTING,
        TRAINED,
        TESTING
    }

    private enum class PendingPermissionAction {
        START_COLLECTION,
        START_PREDICTION
    }

    private companion object {
        const val WIFI_STREAM_INTERVAL_MS = 5_000L
        const val PREDICTION_WINDOW_MS = 20_000L
        const val LOCATION_PERMISSION_REQUEST_CODE = 1001
        const val RESULT_TYPE_FRESH = "fresh"
    }
}