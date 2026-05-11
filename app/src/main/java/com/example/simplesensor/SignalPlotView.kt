package com.example.simplesensor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

class SignalPlotView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    // Paints for each signal
    private val paintMag  = Paint().apply { color = Color.WHITE;  strokeWidth = 3f; isAntiAlias = true }
    private val paintX    = Paint().apply { color = Color.RED;    strokeWidth = 2f; isAntiAlias = true }
    private val paintY    = Paint().apply { color = Color.GREEN;  strokeWidth = 2f; isAntiAlias = true }
    private val paintZ    = Paint().apply { color = Color.YELLOW; strokeWidth = 2f; isAntiAlias = true }
    private val paintBg   = Paint().apply { color = Color.BLACK }
    private val paintGrid = Paint().apply { color = Color.DKGRAY; strokeWidth = 1f }
    private val paintText = Paint().apply { color = Color.WHITE;  textSize = 28f;   isAntiAlias = true }

    // Data buffers
    private val maxPoints = 100
    private val magData = ArrayDeque<Float>()
    private val xData   = ArrayDeque<Float>()
    private val yData   = ArrayDeque<Float>()
    private val zData   = ArrayDeque<Float>()

    // Call this from MainActivity to add a new data point
    fun addPoint(mag: Float, x: Float, y: Float, z: Float) {
        fun add(q: ArrayDeque<Float>, v: Float) {
            if (q.size >= maxPoints) q.removeFirst()
            q.addLast(v)
        }
        add(magData, mag)
        add(xData, x)
        add(yData, y)
        add(zData, z)
        invalidate()  // triggers redraw
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // Background
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paintBg)

        // Center line
        canvas.drawLine(0f, height / 2f, width.toFloat(), height / 2f, paintGrid)

        // Top and bottom grid lines
        canvas.drawLine(0f, height * 0.25f, width.toFloat(), height * 0.25f, paintGrid)
        canvas.drawLine(0f, height * 0.75f, width.toFloat(), height * 0.75f, paintGrid)

        // Draw each signal
        drawSignal(canvas, magData, paintMag, scale = 15f)  // magnitude
        drawSignal(canvas, xData,   paintX,   scale = 10f)  // x axis
        drawSignal(canvas, yData,   paintY,   scale = 10f)  // y axis
        drawSignal(canvas, zData,   paintZ,   scale = 10f)  // z axis

        // Legend
        canvas.drawText("mag", 10f, 30f, paintText.apply { color = Color.WHITE })
        canvas.drawText("x",   80f, 30f, paintText.apply { color = Color.RED })
        canvas.drawText("y",  110f, 30f, paintText.apply { color = Color.GREEN })
        canvas.drawText("z",  140f, 30f, paintText.apply { color = Color.YELLOW })
    }

    private fun drawSignal(
        canvas: Canvas,
        data: ArrayDeque<Float>,
        paint: Paint,
        scale: Float
    ) {
        if (data.size < 2) return

        val stepX = width.toFloat() / maxPoints
        val midY  = height / 2f

        for (i in 1 until data.size) {
            val x1 = (i - 1) * stepX
            val x2 = i * stepX
            val y1 = midY - (data[i - 1] * scale)
            val y2 = midY - (data[i] * scale)
            canvas.drawLine(x1, y1, x2, y2, paint)
        }
    }
}