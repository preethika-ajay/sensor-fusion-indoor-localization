package com.example.simplesensor.particlefilter

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class SingleParticleMotionTracker {

    val particle = Particle(0f, 0f)
    val particles: List<Particle> = listOf(particle)
    val trail = mutableListOf<Point>()

    var currentCell: String = "Not known"
        private set
    var barrierStatus: String = "Ready"
        private set
    var directionStatus: String = "--"
        private set
    var mapHeadingDegrees: Float = 0f
        private set

    private var previousHeadingDegrees: Float? = null

    fun placeAtCell(cellName: String) {
        val cell = DrawCell.cells.firstOrNull { it.name == cellName } ?: DrawCell.cells.first()
        val center = cell.center()
        particle.x = center.x
        particle.y = center.y
        particle.x_prev = center.x
        particle.y_prev = center.y
        particle.is_alive = true
        trail.clear()
        trail.add(center)
        currentCell = Restrictions.getCellName(center.x, center.y)
        barrierStatus = "Ready"
        directionStatus = "--"
        previousHeadingDegrees = null
    }

    fun moveOneStep(mapHeadingDegrees: Float, stridePixels: Float, ignoreWalls: Boolean = false): Boolean {
        this.mapHeadingDegrees = HeadingEstimator.normalizeDegrees(mapHeadingDegrees)
        directionStatus = directionLabel(this.mapHeadingDegrees)
        previousHeadingDegrees = this.mapHeadingDegrees

        val mapAngleRadians = HeadingEstimator.degreesToRadians(this.mapHeadingDegrees)
        val dx = stridePixels * sin(mapAngleRadians)
        val dy = -stridePixels * cos(mapAngleRadians)
        val newX = particle.x + dx
        val newY = particle.y + dy

        particle.x_prev = particle.x
        particle.y_prev = particle.y
        if (!ignoreWalls && !Restrictions.isValidMove(particle.x, particle.y, newX, newY)) {
            barrierStatus = "Barrier hit"
            return false
        }

        particle.x = newX
        particle.y = newY
        particle.is_alive = true
        trail.add(Point(newX, newY))
        trimTrail()
        currentCell = Restrictions.getCellName(newX, newY)
        barrierStatus = "Clear"
        return true
    }

    private fun directionLabel(currentHeading: Float): String {
        val previous = previousHeadingDegrees ?: return "Straight"
        val delta = signedDeltaDegrees(previous, currentHeading)
        val absDelta = abs(delta)
        return when {
            absDelta >= REVERSE_TURN_DEGREES -> "Reverse"
            absDelta >= RIGHT_ANGLE_DEGREES && delta > 0f -> "Right turn"
            absDelta >= RIGHT_ANGLE_DEGREES -> "Left turn"
            absDelta >= DIAGONAL_DEGREES -> "Diagonal"
            else -> "Straight"
        }
    }

    private fun trimTrail() {
        while (trail.size > MAX_TRAIL_POINTS) {
            trail.removeAt(0)
        }
    }

    private fun Cell.center(): Point {
        return Point(
            x = shape.map { it.x }.average().toFloat(),
            y = shape.map { it.y }.average().toFloat()
        )
    }

    private companion object {
        const val MAX_TRAIL_POINTS = 300
        const val DIAGONAL_DEGREES = 20f
        const val RIGHT_ANGLE_DEGREES = 60f
        const val REVERSE_TURN_DEGREES = 135f

        fun signedDeltaDegrees(previous: Float, current: Float): Float {
            var delta = (current - previous + 540f) % 360f - 180f
            if (delta == -180f) {
                delta = 180f
            }
            return delta
        }
    }
}
