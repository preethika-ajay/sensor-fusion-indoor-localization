package com.example.simplesensor.particlefilter

import kotlin.random.Random

class particleMovements(
    private val particleCount: Int = 2000
) {
    val particles = mutableListOf<Particle>()
    var estimatedCell: String = "Not known"
        private set
    var confidence: Float = 0f
        private set
    var converged: Boolean = false
        private set
    private var lastEstimatedCell: String = "Not known"
    private var numStable: Int = 0
    private var hitWall: Int = 0
    private val stepSize = DrawCell.cm(50f)
    private val movementNoise = DrawCell.cm(8f)
    private val jitter = DrawCell.cm(5f)

    fun initializeParticles() {
        particles.clear()

        while (particles.size < particleCount) {
            val point = sampleValidPoint()
            particles.add(Particle(point.x, point.y))
        }

        estimatedCell = "Not known"
        confidence = 0f
        converged = false
        numStable = 0
        hitWall = 0
    }

    fun moveNorth() = moveAllParticles(0f, -stepSize)
    fun moveSouth() = moveAllParticles(0f, stepSize)
    fun moveEast() = moveAllParticles(stepSize, 0f)
    fun moveWest() = moveAllParticles(-stepSize, 0f)

    private fun moveAllParticles(dx: Float, dy: Float) {
        if (particles.isEmpty())
            return

        var deadCount = 0
        for (p in particles) {
            p.x_prev = p.x
            p.y_prev = p.y
            val noisyDx = dx + Noise.gaussian_noise(0f, movementNoise)
            val noisyDy = dy + Noise.gaussian_noise(0f, movementNoise)
            val newX = p.x + noisyDx
            val newY = p.y + noisyDy

            if (Restrictions.isValidMove(p.x, p.y, newX, newY)) {
                p.x = newX
                p.y = newY
                p.is_alive = true
            } else {
                p.is_alive = false
                deadCount++
            }
        }

        val deadRatio = deadCount.toFloat() / particles.size.toFloat()
        resample()
        injectRandomParticles(0.02f)
        updateEstimatedCell()
        checkConvergence()
        checkTrapRecovery(deadRatio)
    }

    private fun resample() {
        val survivors = particles.filter { it.is_alive }
        if (survivors.size < particles.size * 0.05f) {
            partialReset(0.50f)
            return
        }

        for (p in particles) {
            if (!p.is_alive) {
                val parent = survivors.random()
                p.x = parent.x + Noise.gaussian_noise(0f, jitter)
                p.y = parent.y + Noise.gaussian_noise(0f, jitter)
                if (!Restrictions.isInsideAnyCell(p.x, p.y)) {
                    val point = sampleValidPoint()
                    p.x = point.x
                    p.y = point.y
                }
                p.is_alive = true
            }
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
        estimatedCell = best?.key ?: "Not known"
        confidence = if (best != null) {
            best.value.toFloat() / particles.size.toFloat()
        } else {
            0f
        }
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

    private fun checkTrapRecovery(deadRatio: Float) {
        if (deadRatio > 0.75f) {
            hitWall++
        } else {
            hitWall = 0
        }

        if (hitWall >= 3) {
            partialReset(0.20f)
            hitWall = 0
        }
    }

    private fun injectRandomParticles(percent: Float) {
        val count = (particles.size * percent).toInt()

        repeat(count) {
            val index = Random.nextInt(particles.size)
            val point = sampleValidPoint()
            particles[index].x = point.x
            particles[index].y = point.y
            particles[index].is_alive = true
        }
    }

    private fun partialReset(percent: Float) {
        val count = (particles.size * percent).toInt()
        repeat(count) {
            val index = Random.nextInt(particles.size)
            val point = sampleValidPoint()
            particles[index].x = point.x
            particles[index].y = point.y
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
}
