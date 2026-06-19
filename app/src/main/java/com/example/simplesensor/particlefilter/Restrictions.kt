package com.example.simplesensor.particlefilter

import kotlin.math.ceil
import kotlin.math.sqrt

object Restrictions {

    fun getCellName(x: Float, y: Float): String {
        val point = Point(x, y)
        for (cell in DrawCell.cells) {
            if (isPointInshape(point, cell.shape)) {
                return cell.name
            }
        }
        return "Not known"
    }

    fun isInsideAnyCell(x: Float, y: Float): Boolean {
        return getCellName(x, y) != "Not known"
    }

    fun isValidMove(oldX: Float, oldY: Float, newX: Float, newY: Float): Boolean {
        if (!isInsideAnyCell(newX, newY)) return false
        if (!pathStaysInsideValidArea(oldX, oldY, newX, newY)) return false
        if (crossesWall(oldX, oldY, newX, newY)) return false
        return true
    }

    private fun crossesWall(oldX: Float, oldY: Float, newX: Float, newY: Float): Boolean {
        return DrawCell.walls.any { wall ->
            segmentsIntersect(oldX, oldY, newX, newY, wall.start.x, wall.start.y, wall.end.x, wall.end.y)
        }
    }

    private fun segmentsIntersect(
        p1x: Float, p1y: Float, p2x: Float, p2y: Float,
        p3x: Float, p3y: Float, p4x: Float, p4y: Float
    ): Boolean {
        val d1x = p2x - p1x; val d1y = p2y - p1y
        val d2x = p4x - p3x; val d2y = p4y - p3y
        val cross = d1x * d2y - d1y * d2x
        if (cross == 0f) return false
        val t = ((p3x - p1x) * d2y - (p3y - p1y) * d2x) / cross
        val u = ((p3x - p1x) * d1y - (p3y - p1y) * d1x) / cross
        return t > 0f && t < 1f && u >= 0f && u <= 1f
    }

    private fun pathStaysInsideValidArea(
        oldX: Float,
        oldY: Float,
        newX: Float,
        newY: Float
    ): Boolean {
        val dx = newX - oldX
        val dy = newY - oldY
        val distance = sqrt(dx * dx + dy * dy)
        val sampleSpacing = DrawCell.cm(10f)
        val steps = maxOf(1, ceil(distance / sampleSpacing).toInt())

        for (i in 1..steps) {
            val t = i.toFloat() / steps.toFloat()
            val x = oldX + t * dx
            val y = oldY + t * dy
            if (!isInsideAnyCell(x, y)) {
                return false
            }
        }
        return true
    }

    fun isPointInshape(point: Point, shape: List<Point>): Boolean {
        var inside = false
        var j = shape.size - 1
        for (i in shape.indices) {
            val xi = shape[i].x
            val yi = shape[i].y
            val xj = shape[j].x
            val yj = shape[j].y
            val intersect = ((yi > point.y) != (yj > point.y)) &&
                    (point.x < (xj - xi) * (point.y - yi) / ((yj - yi) + 0.00001f) + xi)

            if (intersect) {
                inside = !inside
            }
            j = i
        }
        return inside
    }
}
