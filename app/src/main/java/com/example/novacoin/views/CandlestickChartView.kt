package com.example.novacoin.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

class CandlestickChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class Candle(val open: Float, val close: Float, val high: Float, val low: Float)

    private val candles = mutableListOf<Candle>()
    private val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0ECB81"); strokeWidth = 3f }
    private val redPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F6465D"); strokeWidth = 3f }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2B3139"); strokeWidth = 2f }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#848E9C"); textSize = 24f }

    fun setBasePrice(basePrice: Double) {
        candles.clear()
        var current = basePrice.toFloat().coerceAtLeast(0.01f)
        for (i in 0 until 20) {
            val delta = current * (Random.nextFloat() * 0.06f - 0.028f)
            val open = current
            val close = (current + delta).coerceAtLeast(0.01f)
            val high = max(open, close) + current * Random.nextFloat() * 0.02f
            val low = (min(open, close) - current * Random.nextFloat() * 0.02f).coerceAtLeast(0.01f)
            candles.add(Candle(open, close, high, low))
            current = close
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.parseColor("#12161C"))
        if (candles.isEmpty() || width <= 0 || height <= 0) return

        val padTop = 20f
        val padBottom = 20f
        val drawHeight = height - padTop - padBottom

        // গ্রিড লাইন
        for (i in 1..3) {
            val y = padTop + drawHeight * (i / 4f)
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
        }

        val maxH = candles.maxOf { it.high }
        val minL = candles.minOf { it.low }
        val range = (maxH - minL).coerceAtLeast(0.0001f)

        val stepX = (width - 90f) / candles.size
        val bodyW = (stepX * 0.6f).coerceAtLeast(6f)

        candles.forEachIndexed { idx, c ->
            val cx = 20f + idx * stepX + stepX / 2f
            val yHigh = padTop + drawHeight * (1f - (c.high - minL) / range)
            val yLow = padTop + drawHeight * (1f - (c.low - minL) / range)
            val yOpen = padTop + drawHeight * (1f - (c.open - minL) / range)
            val yClose = padTop + drawHeight * (1f - (c.close - minL) / range)

            val paint = if (c.close >= c.open) greenPaint else redPaint
            canvas.drawLine(cx, yHigh, cx, yLow, paint)
            val top = min(yOpen, yClose)
            val bottom = max(yOpen, yClose).coerceAtLeast(top + 3f)
            canvas.drawRect(cx - bodyW / 2f, top, cx + bodyW / 2f, bottom, paint)
        }

        canvas.drawText(String.format("%.2f", maxH), width - 85f, padTop + 18f, textPaint)
        canvas.drawText(String.format("%.2f", minL), width - 85f, height - 10f, textPaint)
    }
}
