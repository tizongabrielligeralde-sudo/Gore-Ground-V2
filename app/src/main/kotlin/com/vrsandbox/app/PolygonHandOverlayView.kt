package com.vrsandbox.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

class PolygonHandOverlayView(context: Context) : View(context) {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(135, 80, 225, 145)
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.rgb(150, 255, 190)
    }

    private val palmPath = Path()
    private val fingerPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Polygon palm
        palmPath.reset()
        palmPath.moveTo(w * 0.30f, h * 0.85f)
        palmPath.lineTo(w * 0.70f, h * 0.85f)
        palmPath.lineTo(w * 0.78f, h * 0.50f)
        palmPath.lineTo(w * 0.22f, h * 0.50f)
        palmPath.close()
        canvas.drawPath(palmPath, fillPaint)
        canvas.drawPath(palmPath, strokePaint)

        // Polygon thumb + 4 fingers
        drawPolygonDigit(canvas, w * 0.18f, h * 0.62f, w * 0.06f, h * 0.38f, -0.45f)
        drawPolygonDigit(canvas, w * 0.28f, h * 0.50f, w * 0.24f, h * 0.16f, -0.10f)
        drawPolygonDigit(canvas, w * 0.44f, h * 0.50f, w * 0.44f, h * 0.10f, 0.00f)
        drawPolygonDigit(canvas, w * 0.60f, h * 0.50f, w * 0.64f, h * 0.16f, 0.10f)
        drawPolygonDigit(canvas, w * 0.73f, h * 0.50f, w * 0.80f, h * 0.25f, 0.22f)
    }

    private fun drawPolygonDigit(
        canvas: Canvas,
        bx: Float,
        by: Float,
        tx: Float,
        ty: Float,
        angleOffset: Float
    ) {
        val perpX = cos(angleOffset.toDouble()).toFloat() * 7f
        val perpY = sin(angleOffset.toDouble()).toFloat() * 7f

        fingerPath.reset()
        fingerPath.moveTo(bx - perpX, by - perpY)
        fingerPath.lineTo(bx + perpX, by + perpY)
        fingerPath.lineTo(tx + perpX * 0.7f, ty + perpY * 0.7f)
        fingerPath.lineTo(tx - perpX * 0.7f, ty - perpY * 0.7f)
        fingerPath.close()
        canvas.drawPath(fingerPath, fillPaint)
        canvas.drawPath(fingerPath, strokePaint)
    }
}
