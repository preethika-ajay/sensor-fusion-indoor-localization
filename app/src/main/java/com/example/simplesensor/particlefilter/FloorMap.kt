package com.example.simplesensor.particlefilter

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View
import androidx.core.graphics.toColorInt
import androidx.core.graphics.withSave

class FloorMap(context: Context) : View(context) {

    var particles: List<Particle> = emptyList()
    var trail: List<Point> = emptyList()
    private val paintCell = Paint().apply {
        color = Color.rgb(237, 232, 208)
        style = Paint.Style.FILL_AND_STROKE
    }

    private val paintCellBorder = Paint().apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val paintParticle = Paint().apply {
        color = Color.RED
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val paintTrail = Paint().apply {
        color = "#00796B".toColorInt()
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        isAntiAlias = true
    }

    private val paintWall = Paint().apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.SQUARE
        isAntiAlias = true
    }

    private val colorTextCustom = Paint().apply {
        color = Color.BLACK
        textSize = 28f
        typeface = Typeface.DEFAULT_BOLD
        isAntiAlias = true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor("#87CEEB".toColorInt())
        super.onDraw(canvas)

        canvas.withSave {
            val offsetX = 40f
            val offsetY = 40f
            translate(offsetX, offsetY)
            drawCells(this)
            drawWalls(this)
            drawTrail(this)
            drawParticles(this)

        }
    }

    private fun drawCells(canvas: Canvas) {
        for (cell in DrawCell.cells) {
            val path = shapeToPath(cell.shape)
            val center = getshapeCenter(cell.shape)
            canvas.drawPath(path, paintCell)
            canvas.drawPath(path, paintCellBorder)
            canvas.drawText(cell.name, center.x - 35f, center.y, colorTextCustom)
        }
    }

    private fun drawWalls(canvas: Canvas) {
        for (wall in DrawCell.walls) {
            canvas.drawLine(wall.start.x, wall.start.y, wall.end.x, wall.end.y, paintWall)
        }
    }

    private fun drawParticles(canvas: Canvas) {
        for (p in particles) {
            canvas.drawCircle(p.x, p.y, 3f, paintParticle)
        }
    }

    private fun drawTrail(canvas: Canvas) {
        if (trail.size < 2) {
            return
        }

        val path = Path().apply {
            moveTo(trail.first().x, trail.first().y)
            for (i in 1 until trail.size) {
                lineTo(trail[i].x, trail[i].y)
            }
        }
        canvas.drawPath(path, paintTrail)
    }

    private fun shapeToPath(points: List<Point>): Path {
        val path = Path()
        if (points.isEmpty())
            return path
        path.moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
            path.lineTo(points[i].x, points[i].y)
        }
        path.close()

        return path
    }

    private fun getshapeCenter(points: List<Point>): Point {
        val avgX = points.map { it.x }.average().toFloat()
        val avgY = points.map { it.y }.average().toFloat()
        return Point(avgX, avgY)
    }
}
