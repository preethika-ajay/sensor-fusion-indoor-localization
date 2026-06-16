package com.example.simplesensor.particlefilter

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.graphics.toColorInt
import com.example.simplesensor.activity.features.SensorFeatureExtractor
import kotlin.math.sqrt

class PFArrows : ComponentActivity(), SensorEventListener {

    private lateinit var particleMapView: FloorMap
    private lateinit var cellLabel: TextView
    private lateinit var confidenceLabel: TextView
    private lateinit var convergedLabel: TextView
    private lateinit var particleCountLabel: TextView
    private lateinit var modeLabel: TextView
    private lateinit var manualControls: LinearLayout
    private lateinit var motionControls: LinearLayout
    private lateinit var motionTitleLabel: TextView
    private lateinit var startCellRow: LinearLayout
    private lateinit var wallsRow: LinearLayout
    private lateinit var manualModeButton: Button
    private lateinit var singleModeButton: Button
    private lateinit var localizationModeButton: Button
    private lateinit var startCellSpinner: Spinner
    private lateinit var setHeadingButton: Button
    private lateinit var startMotionButton: Button
    private lateinit var resetSingleButton: Button
    private lateinit var activityPredictionLabel: TextView
    private lateinit var modelStatusLabel: TextView
    private lateinit var walkingStateLabel: TextView
    private lateinit var accelDebugLabel: TextView
    private lateinit var stepsLabel: TextView
    private lateinit var distanceLabel: TextView
    private lateinit var headingLabel: TextView
    private lateinit var directionLabel: TextView
    private lateinit var barrierLabel: TextView
    private lateinit var moveStatusLabel: TextView
    private lateinit var strideLabel: TextView
    private lateinit var heightInput: EditText
    private lateinit var wallsToggleButton: Button

    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var gyroscope: Sensor? = null
    private var magnetometer: Sensor? = null
    private var rotationVector: Sensor? = null

    private val particleManager = particleMovements(particleCount = 2000)
    private val headingEstimator = HeadingEstimator()
    private val stepDistanceEstimator = StepDistanceEstimator()
    private val singleParticleTracker = SingleParticleMotionTracker()
    private val motionFilter = MotionParticleFilter(particleCount = 2000)

    private val magWindow = ArrayDeque<Float>()
    private val xWindow = ArrayDeque<Float>()
    private val yWindow = ArrayDeque<Float>()
    private val zWindow = ArrayDeque<Float>()
    private val gyroMagWindow = ArrayDeque<Float>()

    private var filteredX = 0f
    private var filteredY = 0f
    private var filteredZ = 0f
    private var latestGyroMagnitude = 0f
    private var latestAccelMagnitude = 0f
    private var peakAccelMagnitude = 0f
    private var latestActivityState = "idle"
    private var moveStatus = "Idle"
    private var committedMapHeading: Float? = null
    private var directionFromCompass = true
    private var freeMove = false
    private var headingReferenceDegrees: Float? = null
    private var isMotionRunning = false
    private var areHeadingSensorsRegistered = false
    private var currentMode = ScreenMode.MANUAL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        rotationVector = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

        particleManager.initializeParticles()
        singleParticleTracker.placeAtCell(DrawCell.cells.first().name)
        setContentView(
            ScrollView(this).apply {
                isFillViewport = true
                addView(makeScreen())
            }
        )
        switchMode(ScreenMode.MANUAL)
        redraw()
    }

    override fun onPause() {
        super.onPause()
        isMotionRunning = false
        unregisterMotionSensors()
    }

    private fun makeScreen(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor("#E6C876".toColorInt())

        addView(makeHeader())
        addView(hairline())
        addView(makeModeSelector())
        addView(hairline())
        addView(makeMap())
        addView(hairline())
        addView(makeStats())
        addView(hairline())
        addView(makeManualControls())
        addView(makeMotionControls())
    }

    @SuppressLint("SetTextI18n")
    private fun makeHeader(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(18), dp(20), dp(14))

        addView(TextView(context).apply {
            text = "Particle Filter"
            textSize = 22f
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setTextColor(Color.BLACK)
        })
        addView(TextView(context).apply {
            text = "Indoor Localisation at Building 36"
            textSize = 13f
            typeface = Typeface.create("monospace", Typeface.NORMAL)
            setTextColor("#5C3D00".toColorInt())
            setPadding(0, dp(2), 0, 0)
        })
    }

    private fun makeModeSelector(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(10), dp(16), dp(10))

        manualModeButton = actionButton("Manual").apply {
            setOnClickListener { switchMode(ScreenMode.MANUAL) }
        }
        singleModeButton = actionButton("Single Particle").apply {
            setOnClickListener { switchMode(ScreenMode.SINGLE_PARTICLE) }
        }
        localizationModeButton = actionButton("Localization").apply {
            setOnClickListener { switchMode(ScreenMode.LOCALIZATION) }
        }
        modeLabel = TextView(context).apply {
            textSize = 13f
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setTextColor("#5C3D00".toColorInt())
            setPadding(dp(12), 0, 0, 0)
        }

        addView(manualModeButton)
        addView(singleModeButton)
        addView(localizationModeButton)
        addView(modeLabel)
    }

    private fun makeMap(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor("#F7F7F7".toColorInt())

        particleMapView = FloorMap(context).apply {
            particles = particleManager.particles
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(260)
            )
        }
        addView(particleMapView)

        activityPredictionLabel = TextView(context).apply {
            text = "Activity: --"
            textSize = 18f
            typeface = Typeface.create("monospace", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.DKGRAY)
            setPadding(0, dp(8), 0, dp(8))
        }
        addView(activityPredictionLabel)
    }

    private fun makeStats(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        weightSum = 4f
        setPadding(0, dp(12), 0, dp(12))

        addView(statBox("Cell", "--").also { cellLabel = it.getChildAt(0) as TextView })
        addView(statBox("Confidence", "--").also { confidenceLabel = it.getChildAt(0) as TextView })
        addView(statBox("Converged", "No").also { convergedLabel = it.getChildAt(0) as TextView })
        addView(statBox("Particles", "0").also { particleCountLabel = it.getChildAt(0) as TextView })
    }

    private fun statBox(title: String, startValue: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

            addView(TextView(context).apply {
                text = startValue
                textSize = 18f
                typeface = Typeface.create("monospace", Typeface.BOLD)
                setTextColor(Color.BLACK)
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = title
                textSize = 11f
                typeface = Typeface.create("monospace", Typeface.NORMAL)
                setTextColor("#5C3D00".toColorInt())
                gravity = Gravity.CENTER
                setPadding(0, dp(2), 0, 0)
            })
        }

    private fun makeManualControls(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setBackgroundColor("#D4A843".toColorInt())
        setPadding(dp(16), dp(16), dp(16), dp(16))
        manualControls = this

        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER

            addView(buttonRow {
                addView(arrowButton("^") { particleManager.moveNorth() })
            })
            addView(buttonRow {
                addView(arrowButton("<") { particleManager.moveWest() })
                addView(resetButton())
                addView(arrowButton(">") { particleManager.moveEast() })
            })
            addView(buttonRow {
                addView(arrowButton("v") { particleManager.moveSouth() })
            })
        })
    }

    @SuppressLint("SetTextI18n")
    private fun makeMotionControls(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor("#D4A843".toColorInt())
        setPadding(dp(16), dp(12), dp(16), dp(16))
        motionControls = this

        motionTitleLabel = TextView(context).apply {
            text = "Single Particle Motion Test"
            textSize = 16f
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }
        addView(motionTitleLabel)

        startCellRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            addView(TextView(context).apply {
                text = "Start cell"
                textSize = 13f
                typeface = Typeface.create("monospace", Typeface.BOLD)
                setTextColor("#5C3D00".toColorInt())
                setPadding(0, 0, dp(8), 0)
            })
            startCellSpinner = Spinner(context).apply {
                adapter = ArrayAdapter(
                    context,
                    android.R.layout.simple_spinner_dropdown_item,
                    DrawCell.cells.map { it.name }
                )
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>?,
                        view: View?,
                        position: Int,
                        id: Long
                    ) {
                        if (!isMotionRunning) {
                            singleParticleTracker.placeAtCell(DrawCell.cells[position].name)
                            stepDistanceEstimator.reset()
                            redraw()
                        }
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                }
            }
            addView(startCellSpinner)
        }
        addView(startCellRow)

        addView(buttonRow {
            setHeadingButton = actionButton("Set Heading Reference")
            startMotionButton = actionButton("Start Motion Test")
            resetSingleButton = actionButton("Reset Particle")
            addView(setHeadingButton)
            addView(startMotionButton)
            addView(resetSingleButton)
        })

        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(2))
            addView(TextView(context).apply {
                text = "Height (cm):"
                textSize = 13f
                typeface = Typeface.create("monospace", Typeface.BOLD)
                setTextColor("#5C3D00".toColorInt())
                setPadding(0, 0, dp(8), 0)
            })
            heightInput = EditText(context).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                textSize = 14f
                typeface = Typeface.create("monospace", Typeface.NORMAL)
                setTextColor(Color.BLACK)
                hint = "175"
                layoutParams = LinearLayout.LayoutParams(dp(80), LinearLayout.LayoutParams.WRAP_CONTENT)
                setPadding(dp(8), dp(4), dp(8), dp(4))
            }
            addView(heightInput)
            addView(actionButton("Set").apply {
                setOnClickListener { applyHeightStride() }
            })
        })

        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            strideLabel = TextView(context).apply {
                textSize = 13f
                typeface = Typeface.create("monospace", Typeface.BOLD)
                setTextColor("#5C3D00".toColorInt())
                setPadding(0, 0, dp(8), 0)
            }
            addView(actionButton("- 5cm").apply { setOnClickListener { adjustStride(-5f) } })
            addView(actionButton("+ 5cm").apply { setOnClickListener { adjustStride(5f) } })
            addView(strideLabel)
        })

        wallsRow = buttonRow {
            wallsToggleButton = actionButton("Walls: On").apply {
                setOnClickListener { toggleFreeMove() }
            }
            addView(wallsToggleButton)
        }
        addView(wallsRow)

        modelStatusLabel = infoLabel()
        walkingStateLabel = infoLabel()
        accelDebugLabel = infoLabel()
        stepsLabel = infoLabel()
        distanceLabel = infoLabel()
        headingLabel = infoLabel()
        directionLabel = infoLabel()
        barrierLabel = infoLabel()
        moveStatusLabel = infoLabel()
        addView(modelStatusLabel)
        addView(walkingStateLabel)
        addView(accelDebugLabel)
        addView(stepsLabel)
        addView(distanceLabel)
        addView(headingLabel)
        addView(directionLabel)
        addView(barrierLabel)
        addView(moveStatusLabel)

        setHeadingButton.setOnClickListener { setHeadingReference() }
        startMotionButton.setOnClickListener {
            if (isMotionRunning) {
                stopMotionTest()
            } else {
                startMotionTest()
            }
        }
        resetSingleButton.setOnClickListener { resetSingleParticle() }
    }

    private fun infoLabel(): TextView = TextView(this).apply {
        textSize = 12f
        typeface = Typeface.create("monospace", Typeface.NORMAL)
        setTextColor("#2B2B2B".toColorInt())
        setPadding(0, dp(2), 0, 0)
    }

    private fun arrowButton(arrow: String, action: () -> Unit): TextView =
        TextView(this).apply {
            text = arrow
            textSize = 22f
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setTextColor("#5C3D00".toColorInt())
            gravity = Gravity.CENTER
            background = roundedRect("#FFF8E7")
            val size = dp(58)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                setMargins(dp(6), dp(6), dp(6), dp(6))
            }
            elevation = dp(2).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener {
                animatePress(this)
                action()
                redraw()
            }
        }

    private fun resetButton(): TextView =
        TextView(this).apply {
            text = "Reset"
            textSize = 13f
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setTextColor("#B8860B".toColorInt())
            gravity = Gravity.CENTER
            background = roundedRect("#E6C876")
            val size = dp(58)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                setMargins(dp(6), dp(6), dp(6), dp(6))
            }
            elevation = dp(2).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener {
                animatePress(this)
                particleManager.initializeParticles()
                redraw()
            }
        }

    private fun actionButton(textValue: String): Button =
        Button(this).apply {
            text = textValue
            textSize = 12f
            isAllCaps = false
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setTextColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
        }

    private fun switchMode(mode: ScreenMode) {
        if (isMotionRunning) {
            stopMotionTest()
        }
        if (::startMotionButton.isInitialized) {
            startMotionButton.text = "Start Motion Test"
        }
        currentMode = mode
        val showMotion = mode == ScreenMode.SINGLE_PARTICLE || mode == ScreenMode.LOCALIZATION
        val isLoc = mode == ScreenMode.LOCALIZATION
        manualControls.visibility = if (mode == ScreenMode.MANUAL) View.VISIBLE else View.GONE
        motionControls.visibility = if (showMotion) View.VISIBLE else View.GONE
        manualModeButton.isEnabled = mode != ScreenMode.MANUAL
        singleModeButton.isEnabled = mode != ScreenMode.SINGLE_PARTICLE
        localizationModeButton.isEnabled = mode != ScreenMode.LOCALIZATION
        modeLabel.text = when (mode) {
            ScreenMode.MANUAL -> "Mode: Manual"
            ScreenMode.SINGLE_PARTICLE -> "Mode: Single"
            ScreenMode.LOCALIZATION -> "Mode: Localize"
        }
        if (::motionTitleLabel.isInitialized) {
            motionTitleLabel.text = if (isLoc) "Localization (2000 particles)" else "Single Particle Motion Test"
        }
        if (::startCellRow.isInitialized) {
            startCellRow.visibility = if (isLoc) View.GONE else View.VISIBLE
        }
        if (::wallsRow.isInitialized) {
            wallsRow.visibility = if (isLoc) View.GONE else View.VISIBLE
        }
        if (::resetSingleButton.isInitialized) {
            resetSingleButton.text = if (isLoc) "Reset Cloud" else "Reset Particle"
        }
        if (mode == ScreenMode.MANUAL) {
            unregisterMotionSensors()
        }
        if (isLoc) {
            motionFilter.initialize(currentGlobalMapHeading())
        }
        if (showMotion && !isMotionRunning) {
            registerHeadingSensors()
        }
        redraw()
    }

    private fun setHeadingReference() {
        val heading = headingEstimator.headingDegrees
        if (heading == null) {
            headingLabel.text = "Heading: unavailable, move phone slightly or wait for sensors"
            return
        }
        headingReferenceDegrees = heading
        headingLabel.text = "Heading ref: ${formatDegrees(heading)} (${headingEstimator.headingSource})"
    }

    private fun startMotionTest() {
        clearWindows()
        latestActivityState = "idle"
        committedMapHeading = null
        isMotionRunning = true
        if (currentMode == ScreenMode.LOCALIZATION) {
            motionFilter.initialize(currentGlobalMapHeading())
        }
        startMotionButton.text = "Stop Motion Test"
        val axisBearing = headingReferenceDegrees ?: DrawCell.BUILDING_AXIS_BEARING
        modelStatusLabel.text = if (headingEstimator.headingDegrees != null) {
            "Model: running — compass on, C1->C6 axis = ${formatDegrees(axisBearing)}"
        } else {
            "Model: running — no compass, walking ${formatDegrees(DrawCell.REFERENCE_FORWARD_MAP_HEADING)} on map"
        }
        moveStatus = "Running — walk to move"
        registerMotionSensors()
        updateMotionLabels()
    }

    private fun stopMotionTest() {
        if (!isMotionRunning) {
            return
        }
        unregisterMotionSensors()
        isMotionRunning = false
        if (::startMotionButton.isInitialized) {
            startMotionButton.text = "Start Motion Test"
            modelStatusLabel.text = "Model: stopped"
        }
        if (currentMode == ScreenMode.SINGLE_PARTICLE || currentMode == ScreenMode.LOCALIZATION) {
            registerHeadingSensors()
        }
    }

    private fun toggleFreeMove() {
        freeMove = !freeMove
        wallsToggleButton.text = if (freeMove) "Walls: Off" else "Walls: On"
    }

    //TODO: when testing, found that as i reduced my actual height convergence was better, maybe subtract a bias from height?
    private fun applyHeightStride() {
        val heightCm = heightInput.text.toString().toFloatOrNull() ?: return
        val strideCm = (heightCm * 0.4f).coerceIn(20f, 150f)
        stepDistanceEstimator.strideCm = strideCm
        updateMotionLabels()
    }

    private fun adjustStride(deltaCm: Float) {
        val updated = (stepDistanceEstimator.strideCm + deltaCm).coerceIn(20f, 150f)
        stepDistanceEstimator.strideCm = updated
        updateMotionLabels()
    }

    private fun resetSingleParticle() {
        stopMotionTest()
        stepDistanceEstimator.reset()
        latestActivityState = "idle"
        peakAccelMagnitude = 0f
        if (currentMode == ScreenMode.LOCALIZATION) {
            motionFilter.initialize(currentGlobalMapHeading())
        } else {
            headingReferenceDegrees = null
            singleParticleTracker.placeAtCell(startCellSpinner.selectedItem.toString())
        }
        clearWindows()
        redraw()
    }

    private fun registerMotionSensors() {
        unregisterMotionSensors()
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        gyroscope?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        magnetometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        rotationVector?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        areHeadingSensorsRegistered = true
    }

    private fun registerHeadingSensors() {
        if (areHeadingSensorsRegistered) {
            return
        }
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        gyroscope?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        magnetometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        rotationVector?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        areHeadingSensorsRegistered = true
    }

    private fun unregisterMotionSensors() {
        sensorManager.unregisterListener(this)
        areHeadingSensorsRegistered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        headingEstimator.onSensorEvent(event)
        if (currentMode != ScreenMode.SINGLE_PARTICLE && currentMode != ScreenMode.LOCALIZATION) {
            return
        }

        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                latestGyroMagnitude = vectorMagnitude(event.values[0], event.values[1], event.values[2])
            }
            Sensor.TYPE_ACCELEROMETER -> handleAccelerometer(event)
            Sensor.TYPE_MAGNETIC_FIELD,
            Sensor.TYPE_ROTATION_VECTOR -> updateMotionLabels()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun handleAccelerometer(event: SensorEvent) {
        filteredX = SensorFeatureExtractor.lowPassFilter(event.values[0], filteredX)
        filteredY = SensorFeatureExtractor.lowPassFilter(event.values[1], filteredY)
        filteredZ = SensorFeatureExtractor.lowPassFilter(event.values[2], filteredZ)

        val filteredMagnitude = vectorMagnitude(filteredX, filteredY, filteredZ)
        addWindowValue(magWindow, filteredMagnitude)
        addWindowValue(xWindow, filteredX)
        addWindowValue(yWindow, filteredY)
        addWindowValue(zWindow, filteredZ)
        addWindowValue(gyroMagWindow, latestGyroMagnitude)

        if (magWindow.size >= FEATURE_WINDOW_SIZE) {
            val features = SensorFeatureExtractor.extractFeatures(
                magWindow,
                xWindow,
                yWindow,
                zWindow,
                gyroMagWindow
            )
            latestActivityState = when {
                SensorFeatureExtractor.isRotationWithoutTranslationLikely(features) -> "idle"
                SensorFeatureExtractor.isIdle(features) -> "idle"
                else -> "walking"
            }
            clearWindows()
        }

        val rawMagnitude = vectorMagnitude(event.values[0], event.values[1], event.values[2])
        latestAccelMagnitude = rawMagnitude
        if (rawMagnitude > peakAccelMagnitude) {
            peakAccelMagnitude = rawMagnitude
        }

        val acceptedStep = stepDistanceEstimator.onAccelerationMagnitude(
            magnitude = rawMagnitude,
            timestampMs = System.currentTimeMillis(),
            walkingActive = latestActivityState == "walking"
        )
        if (acceptedStep) {
            moveStatus = if (currentMode == ScreenMode.LOCALIZATION) {
                if (isMotionRunning) {
                    motionFilter.onStep(steppedMapHeading(), stepDistanceEstimator.stridePixels())
                    redraw()
                    "Localizing — survivors ${motionFilter.survivorsLastStep}/${motionFilter.particles.size}"
                } else {
                    "Step counted — press Start Motion Test to localize"
                }
            } else {
                when {
                    !isMotionRunning -> "Step counted — press Start Motion Test to move"
                    else -> moveParticleForCurrentHeading()
                }
            }
        }
        updateActivityPredictionLabel()
        updateMotionLabels()
    }

    private fun currentGlobalMapHeading(): Float {
        val heading = headingEstimator.headingDegrees
        return if (directionFromCompass && heading != null) {
            val axisBearing = headingReferenceDegrees ?: DrawCell.BUILDING_AXIS_BEARING
            HeadingEstimator.normalizeDegrees((heading - axisBearing) + DrawCell.REFERENCE_FORWARD_MAP_HEADING)
        } else {
            DrawCell.REFERENCE_FORWARD_MAP_HEADING
        }
    }

    private fun steppedMapHeading(): Float {
        val raw = currentGlobalMapHeading()
        val committed = committedMapHeading
        if (committed == null) {
            committedMapHeading = raw
            return raw
        }
        if (kotlin.math.abs(signedDelta(committed, raw)) <= DrawCell.HEADING_DEADBAND_DEGREES) {
            return committed
        }
        committedMapHeading = raw
        return raw
    }

    private fun signedDelta(previous: Float, current: Float): Float {
        var delta = (current - previous + 540f) % 360f - 180f
        if (delta == -180f) {
            delta = 180f
        }
        return delta
    }

    private fun moveParticleForCurrentHeading(): String {
        val usingCompass = directionFromCompass && headingEstimator.headingDegrees != null
        val mapHeading = steppedMapHeading()
        val moved = singleParticleTracker.moveOneStep(mapHeading, stepDistanceEstimator.stridePixels(), ignoreWalls = freeMove)
        redraw()
        val source = if (usingCompass) "compass" else "fixed dir"
        return if (moved) {
            "Moved ${formatDegrees(mapHeading)} ($source)"
        } else {
            "Blocked by wall heading ${formatDegrees(mapHeading)} ($source)"
        }
    }

    private fun addWindowValue(window: ArrayDeque<Float>, value: Float) {
        window.addLast(value)
        while (window.size > FEATURE_WINDOW_SIZE) {
            window.removeFirst()
        }
    }

    private fun clearWindows() {
        magWindow.clear()
        xWindow.clear()
        yWindow.clear()
        zWindow.clear()
        gyroMagWindow.clear()
    }

    private fun redraw() {
        when (currentMode) {
            ScreenMode.MANUAL -> {
                particleMapView.particles = particleManager.particles
                particleMapView.trail = emptyList()

                val pct = (particleManager.confidence * 100).toInt()
                val converged = particleManager.converged
                val temp = particleManager.estimatedCell ?: "--"
                cellLabel.text = temp.removePrefix("Cell ")
                confidenceLabel.text = "$pct%"
                convergedLabel.text = if (converged) "Yes" else "No"
                particleCountLabel.text = particleManager.particles.size.toString()
                convergedLabel.setTextColor(
                    if (converged) "#2E7D32".toColorInt() else Color.BLACK
                )
            }
            ScreenMode.LOCALIZATION -> {
                particleMapView.particles = motionFilter.particles
                particleMapView.trail = emptyList()

                val pct = (motionFilter.confidence * 100).toInt()
                val converged = motionFilter.converged
                cellLabel.text = motionFilter.estimatedCell.removePrefix("Cell ")
                confidenceLabel.text = "$pct%"
                convergedLabel.text = if (converged) "Yes" else "No"
                particleCountLabel.text = motionFilter.survivorsLastStep.toString()
                convergedLabel.setTextColor(
                    if (converged) "#2E7D32".toColorInt() else Color.BLACK
                )
                updateMotionLabels()
            }
            ScreenMode.SINGLE_PARTICLE -> {
                particleMapView.particles = singleParticleTracker.particles
                particleMapView.trail = singleParticleTracker.trail
                cellLabel.text = singleParticleTracker.currentCell
                confidenceLabel.text = "--"
                convergedLabel.text = "--"
                particleCountLabel.text = "1"
                convergedLabel.setTextColor(Color.BLACK)
                updateMotionLabels()
            }
        }
        updateActivityPredictionLabel()
        particleMapView.invalidate()
    }

    private fun updateActivityPredictionLabel() {
        if (!::activityPredictionLabel.isInitialized) {
            return
        }
        if (currentMode != ScreenMode.SINGLE_PARTICLE && currentMode != ScreenMode.LOCALIZATION) {
            activityPredictionLabel.text = "Activity: --"
            activityPredictionLabel.setTextColor(Color.DKGRAY)
            return
        }
        if (latestActivityState == "walking") {
            activityPredictionLabel.text = "Activity: WALKING"
            activityPredictionLabel.setTextColor("#2E7D32".toColorInt())
        } else {
            activityPredictionLabel.text = "Activity: IDLE"
            activityPredictionLabel.setTextColor("#5C3D00".toColorInt())
        }
    }

    private fun updateMotionLabels() {
        if (!::modelStatusLabel.isInitialized) {
            return
        }

        if (!isMotionRunning && modelStatusLabel.text.isBlank()) {
            modelStatusLabel.text = "Ready"
        }

        val heading = headingEstimator.headingDegrees
        walkingStateLabel.text = "Walking state: $latestActivityState"
        accelDebugLabel.text = "Accel mag: ${"%.1f".format(latestAccelMagnitude)}  peak: ${"%.1f".format(peakAccelMagnitude)}"
        stepsLabel.text = "Steps: ${stepDistanceEstimator.stepCount}"
        distanceLabel.text = "Distance: ${"%.2f".format(stepDistanceEstimator.distanceCm / 100f)} m"
        headingLabel.text = if (heading == null) {
            "Heading: unavailable"
        } else {
            val reference = headingReferenceDegrees
            val mapHeading = if (reference == null) {
                null
            } else {
                HeadingEstimator.normalizeDegrees(heading - reference)
            }
            val suffix = if (mapHeading == null) "" else ", map ${formatDegrees(mapHeading)}"
            "Heading: ${formatDegrees(heading)}$suffix (${headingEstimator.headingSource})"
        }
        directionLabel.text = "Direction: ${singleParticleTracker.directionStatus}"
        barrierLabel.text = "Barrier: ${singleParticleTracker.barrierStatus}"
        moveStatusLabel.text = "Move: $moveStatus"
        if (::strideLabel.isInitialized) {
            val heightCm = if (::heightInput.isInitialized) heightInput.text.toString().toFloatOrNull() else null
            val heightSuffix = if (heightCm != null) " (${heightCm.toInt()}cm x 0.4)" else ""
            strideLabel.text = "Stride: ${"%.0f".format(stepDistanceEstimator.strideCm)} cm$heightSuffix"
        }
    }

    private fun roundedRect(hex: String): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            setColor(hex.toColorInt())
            cornerRadius = dp(12).toFloat()
        }

    private fun hairline(): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1)
        )
        setBackgroundColor("#EFEFEF".toColorInt())
    }

    private fun buttonRow(block: LinearLayout.() -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            block()
        }

    private fun animatePress(view: View) {
        AnimatorSet().apply {
            playSequentially(
                AnimatorSet().apply {
                    playTogether(
                        ObjectAnimator.ofFloat(view, "scaleX", 1f, 0.90f),
                        ObjectAnimator.ofFloat(view, "scaleY", 1f, 0.90f)
                    )
                    duration = 70
                },
                AnimatorSet().apply {
                    playTogether(
                        ObjectAnimator.ofFloat(view, "scaleX", 0.90f, 1f),
                        ObjectAnimator.ofFloat(view, "scaleY", 0.90f, 1f)
                    )
                    duration = 120
                }
            )
            start()
        }
    }

    private fun formatDegrees(value: Float): String = "${"%.1f".format(value)} deg"

    private fun vectorMagnitude(x: Float, y: Float, z: Float): Float {
        return sqrt((x * x + y * y + z * z).toDouble()).toFloat()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private enum class ScreenMode {
        MANUAL,
        SINGLE_PARTICLE,
        LOCALIZATION
    }

    private companion object {
        const val FEATURE_WINDOW_SIZE = 25
    }
}
