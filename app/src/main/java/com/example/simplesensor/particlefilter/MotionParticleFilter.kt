package com.example.simplesensor.particlefilter

import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class MotionParticleFilter(
    private val particleCount: Int = 2000
) {
    val particles = mutableListOf<Particle>()

    var estimatedCell: String = "Not known"
        private set
    var confidence: Float = 0f
        private set
    var converged: Boolean = false
        private set
    var survivorsLastStep: Int = 0
        private set

    private var lastEstimatedCell: String = "Not known"
    private var numStable: Int = 0
    private var prevGlobalHeading: Float? = null
    private val jitter = DrawCell.cm(20f)

    private var switchCandidate: String = "Not known"
    private var switchCandidateHold: Int = 0
    private var consecutiveHighDeathSteps: Int = 0

    fun initialize(globalMapHeading: Float) {
        particles.clear()
        prevGlobalHeading = null

        val seedHeading = HeadingEstimator.normalizeDegrees(globalMapHeading)
        while (particles.size < particleCount) {
            val point = sampleValidPoint()
            val heading = HeadingEstimator.normalizeDegrees(
                seedHeading + Noise.gaussian_noise(0f, HEADING_INIT_SPREAD_DEG)
            )
            particles.add(
                Particle(
                    x = point.x,
                    y = point.y,
                    heading = heading,
                    strideScale = randomInRange(STRIDE_SCALE_MIN, STRIDE_SCALE_MAX),
                    turnGain = randomInRange(TURN_GAIN_MIN, TURN_GAIN_MAX)
                )
            )
        }

        estimatedCell = "Not known"
        confidence = 0f
        converged = false
        survivorsLastStep = particles.size
        numStable = 0
        switchCandidate = "Not known"
        switchCandidateHold = 0
        consecutiveHighDeathSteps = 0
    }

    fun onStep(globalMapHeading: Float, baseStridePixels: Float) {
        if (particles.isEmpty()) {
            return
        }

        val normalizedGlobal = HeadingEstimator.normalizeDegrees(globalMapHeading)
        val headingDelta = prevGlobalHeading?.let { signedDelta(it, normalizedGlobal) } ?: 0f
        prevGlobalHeading = normalizedGlobal

        val absDelta = kotlin.math.abs(headingDelta)
        val turnDampen = when {
            absDelta > 60f -> 0.25f
            absDelta > 30f -> 0.55f
            else -> 1f
        }

        var deadCount = 0
        for (p in particles) {
            p.heading = if (converged) {
                normalizedGlobal
            } else {
                HeadingEstimator.normalizeDegrees(p.heading + headingDelta * p.turnGain)
            }
            val rad = HeadingEstimator.degreesToRadians(p.heading)
            val stride = baseStridePixels * p.strideScale * turnDampen
            val newX = p.x + stride * sin(rad)
            val newY = p.y - stride * cos(rad)

            p.x_prev = p.x
            p.y_prev = p.y
            if (Restrictions.isValidMove(p.x, p.y, newX, newY)) {
                p.x = newX
                p.y = newY
                p.is_alive = true
            } else {
                p.is_alive = false
                deadCount++
            }
        }

        survivorsLastStep = particles.size - deadCount

//        val deadRatio = deadCount.toFloat() / particles.size.toFloat()
//        if (deadRatio > 0.75f) consecutiveHighDeathSteps++ else consecutiveHighDeathSteps = 0
//        if (consecutiveHighDeathSteps >= 3) {
//            globalReset(0.20f)
//            consecutiveHighDeathSteps = 0
//        }

        resample()
        updateEstimatedCell()
        checkConvergence()
    }

    private fun resample() {
        val survivors = particles.filter { it.is_alive }
        if (survivors.isEmpty()) {
            globalReset(0.50f)
            return
        }

        for (p in particles) {
            if (!p.is_alive) {
                val parent = survivors.random()
                val nx = parent.x + Noise.gaussian_noise(0f, jitter)
                val ny = parent.y + Noise.gaussian_noise(0f, jitter)
                if (Restrictions.isInsideAnyCell(nx, ny) && Restrictions.isValidMove(parent.x, parent.y, nx, ny)) {
                    p.x = nx
                    p.y = ny
                } else {
                    p.x = parent.x
                    p.y = parent.y
                }
                p.heading = parent.heading
                p.is_alive = true
            }
        }

        val survivorFraction = survivors.size.toFloat() / particles.size.toFloat()
        if (survivorFraction < DrawCell.COLLAPSE_SURVIVOR_FRAC) {
            injectNearSurvivors(survivors, DrawCell.INJECTION_FRACTION, DrawCell.INJECTION_SPREAD_CM)
            numStable = 0
        }
    }

    private fun injectNearSurvivors(survivors: List<Particle>, fraction: Float, spreadCm: Float) {
        val count = (particles.size * fraction).toInt()
        val spread = DrawCell.cm(spreadCm)
        repeat(count) {
            val index = Random.nextInt(particles.size)
            val parent = survivors.random()
            val nx = parent.x + Noise.gaussian_noise(0f, spread)
            val ny = parent.y + Noise.gaussian_noise(0f, spread)
            if (Restrictions.isInsideAnyCell(nx, ny) && Restrictions.isValidMove(parent.x, parent.y, nx, ny)) {
                particles[index].x = nx
                particles[index].y = ny
            } else {
                particles[index].x = parent.x
                particles[index].y = parent.y
            }
            particles[index].heading = parent.heading
            particles[index].is_alive = true
        }
    }

    private fun updateEstimatedCell() {
        val counts = mutableMapOf<String, Int>()
        for (cell in DrawCell.cells) {
            counts[cell.name] = 0
        }
        for (p in particles) {
            val cellName = Restrictions.getCellName(p.x, p.y)
            if (cellName != "Not known") {
                counts[cellName] = counts.getOrDefault(cellName, 0) + 1
            }
        }
        val best = counts.maxByOrNull { it.value }
        val rawBest = best?.key ?: "Not known"
        val rawConfidence = if (best != null) best.value.toFloat() / particles.size.toFloat() else 0f

        when {
            rawBest == estimatedCell || estimatedCell == "Not known" -> {
                estimatedCell = rawBest
                switchCandidate = rawBest
                switchCandidateHold = 0
            }
            else -> {
                if (rawBest == switchCandidate) {
                    switchCandidateHold++
                } else {
                    switchCandidate = rawBest
                    switchCandidateHold = 1
                }
                if (switchCandidateHold >= CELL_SWITCH_HOLD_STEPS) {
                    estimatedCell = rawBest
                    switchCandidate = rawBest
                    switchCandidateHold = 0
                }
            }
        }
        confidence = rawConfidence
    }

    private fun checkConvergence() {
        if (estimatedCell == lastEstimatedCell && confidence >= 0.70f) {
            numStable++
        } else {
            numStable = 0
        }
        lastEstimatedCell = estimatedCell
        converged = numStable >= 3
    }

    private fun globalReset(percent: Float) {
        val count = (particles.size * percent).toInt()
        val resetHeading = prevGlobalHeading
        repeat(count) {
            val index = Random.nextInt(particles.size)
            val point = sampleValidPoint()
            particles[index].x = point.x
            particles[index].y = point.y
            if (resetHeading != null) {
                particles[index].heading = resetHeading
            }
            particles[index].is_alive = true
        }
    }

    private fun sampleValidPoint(): Point {
        while (true) {
            val x = Random.nextFloat() * DrawCell.mapWidth
            val y = Random.nextFloat() * DrawCell.mapHeight
            if (Restrictions.isInsideAnyCell(x, y)) {
                return Point(x, y)
            }
        }
    }

    private fun randomInRange(min: Float, max: Float): Float {
        return min + Random.nextFloat() * (max - min)
    }

    private companion object {
        const val STRIDE_SCALE_MIN = 0.90f
        const val STRIDE_SCALE_MAX = 1.10f
        const val TURN_GAIN_MIN = 0.90f
        const val TURN_GAIN_MAX = 1.10f
        const val CELL_SWITCH_HOLD_STEPS = 3
        const val HEADING_INIT_SPREAD_DEG = 10f

        fun signedDelta(previous: Float, current: Float): Float {
            var delta = (current - previous + 540f) % 360f - 180f
            if (delta == -180f) {
                delta = 180f
            }
            return delta
        }
    }
}
