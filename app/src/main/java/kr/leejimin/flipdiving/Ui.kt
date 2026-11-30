package kr.leejimin.flipdiving

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface

object Palette {
    const val INK = 0xFF081A2B.toInt()
    const val PANEL = 0xF2162C44.toInt()
    const val PANEL_LIGHT = 0xFF1F3E5C.toInt()
    const val CORAL = 0xFFFF6B57.toInt()
    const val CORAL_DARK = 0xFFD14A3B.toInt()
    const val GOLD = 0xFFFFC94D.toInt()
    const val TEAL = 0xFF38C8D8.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val MUTED = 0xFFB7CBDB.toInt()
    const val GREEN = 0xFF62D68B.toInt()
    const val RED = 0xFFFF5D73.toInt()
}

/** Small drawing kit: one shared paint set, sizes expressed on a 1080-px wide design grid. */
class Ui(val width: Float, val height: Float, density: Float) {
    val u: Float = width / 1080f
    val pad: Float = 28f * u

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isSubpixelText = true }

    val titleFace: Typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
    val bodyFace: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val boldFace: Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    fun px(v: Float): Float = v * u

    fun text(
        canvas: Canvas,
        value: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.LEFT,
        face: Typeface = boldFace,
        shadow: Boolean = false,
        letterSpacing: Float = 0f,
    ) {
        textPaint.textSize = px(size)
        textPaint.color = color
        textPaint.textAlign = align
        textPaint.typeface = face
        textPaint.letterSpacing = letterSpacing
        textPaint.isFakeBoldText = false
        textPaint.setShadowLayer(if (shadow) px(5f) else 0f, 0f, px(3f), 0x66000000)
        canvas.drawText(value, x, y, textPaint)
        if (shadow) textPaint.clearShadowLayer()
    }

    fun textWidth(value: String, size: Float, face: Typeface = boldFace): Float {
        textPaint.textSize = px(size)
        textPaint.typeface = face
        return textPaint.measureText(value)
    }

    fun rect(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int) {
        fill.color = color
        canvas.drawRect(l, t, r, b, fill)
    }

    fun round(canvas: Canvas, r: RectF, radius: Float, color: Int) {
        fill.color = color
        canvas.drawRoundRect(r, radius, radius, fill)
    }

    fun roundStroke(canvas: Canvas, r: RectF, radius: Float, color: Int, stroke: Float) {
        line.color = color
        line.strokeWidth = px(stroke)
        canvas.drawRoundRect(r, radius, radius, line)
    }

    fun circle(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        fill.color = color
        canvas.drawCircle(x, y, radius, fill)
    }

    fun line(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        line.color = color
        line.strokeWidth = px(width)
        canvas.drawLine(x1, y1, x2, y2, line)
    }

    fun button(
        canvas: Canvas,
        r: RectF,
        label: String,
        color: Int = Palette.CORAL,
        textColor: Int = Palette.WHITE,
        size: Float = 38f,
        radius: Float = 26f,
        face: Typeface = boldFace,
    ) {
        round(canvas, RectF(r.left, r.top + px(6f), r.right, r.bottom + px(6f)), px(radius), 0x40000000)
        round(canvas, r, px(radius), color)
        roundStroke(canvas, r, px(radius), 0x35FFFFFF, 2f)
        val baseline = r.centerY() + px(size) * 0.36f
        text(canvas, label, r.centerX(), baseline, size, textColor, Paint.Align.CENTER, face)
    }

    fun chip(canvas: Canvas, x: Float, y: Float, label: String, icon: String? = null): Float {
        val size = 34f
        val tw = textWidth(label, size)
        val iconW = if (icon != null) px(40f) else 0f
        val w = tw + px(56f) + iconW
        val h = px(58f)
        val r = RectF(x - w, y - h / 2, x, y + h / 2)
        round(canvas, r, h / 2, 0xB2081A2B.toInt())
        roundStroke(canvas, r, h / 2, 0x30FFFFFF, 2f)
        var tx = r.left + px(28f)
        if (icon == "coin") {
            drawCoin(canvas, tx + px(15f), y, px(17f))
            tx += iconW
        } else if (icon == "star") {
            drawStar(canvas, tx + px(15f), y, px(17f), Palette.GOLD)
            tx += iconW
        }
        text(canvas, label, tx, y + px(12f), size, Palette.WHITE, Paint.Align.LEFT, boldFace)
        return w
    }

    fun drawCoin(canvas: Canvas, x: Float, y: Float, radius: Float) {
        circle(canvas, x, y, radius, 0xFFB07A12.toInt())
        circle(canvas, x, y, radius * 0.9f, Palette.GOLD)
        circle(canvas, x - radius * 0.25f, y - radius * 0.28f, radius * 0.3f, 0x88FFFFFF.toInt())
        textPaint.textSize = radius
        textPaint.color = 0xFF8A5A00.toInt()
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = titleFace
        canvas.drawText("C", x, y + radius * 0.36f, textPaint)
    }

    fun drawStar(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        val path = Path()
        for (i in 0 until 10) {
            val angle = (-90f + i * 36f) * Math.PI.toFloat() / 180f
            val r = if (i % 2 == 0) radius else radius * 0.45f
            val px1 = x + r * kotlin.math.cos(angle)
            val py1 = y + r * kotlin.math.sin(angle)
            if (i == 0) path.moveTo(px1, py1) else path.lineTo(px1, py1)
        }
        path.close()
        fill.color = color
        canvas.drawPath(path, fill)
    }

    fun statBar(canvas: Canvas, r: RectF, fraction: Float, color: Int) {
        round(canvas, r, r.height() / 2, 0x33FFFFFF)
        val filled = RectF(r.left, r.top, r.left + r.width() * fraction.coerceIn(0f, 1f), r.bottom)
        if (filled.width() > 1f) round(canvas, filled, r.height() / 2, color)
    }

    fun panel(canvas: Canvas, r: RectF, radius: Float = 34f, color: Int = Palette.PANEL) {
        round(canvas, RectF(r.left + px(3f), r.top + px(6f), r.right + px(3f), r.bottom + px(8f)), px(radius), 0x55000000)
        round(canvas, r, px(radius), color)
        roundStroke(canvas, r, px(radius), 0x33FFFFFF, 2f)
    }

    fun badge(canvas: Canvas, x: Float, y: Float, label: String, color: Int, textColor: Int = Palette.INK) {
        val tw = textWidth(label, 30f)
        val r = RectF(x - tw / 2 - px(20f), y - px(24f), x + tw / 2 + px(20f), y + px(24f))
        round(canvas, r, px(24f), color)
        text(canvas, label, x, y + px(10f), 30f, textColor, Paint.Align.CENTER, titleFace)
    }

    fun arrowBack(canvas: Canvas, x: Float, y: Float, size: Float) {
        line.color = Palette.WHITE
        line.strokeWidth = px(7f)
        line.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(x + size * 0.35f, y - size * 0.4f, x - size * 0.25f, y, line)
        canvas.drawLine(x - size * 0.25f, y, x + size * 0.35f, y + size * 0.4f, line)
    }

    fun gear(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        line.color = color
        line.strokeWidth = radius * 0.34f
        for (i in 0 until 8) {
            val a = i * Math.PI.toFloat() / 4f
            canvas.drawLine(
                x + kotlin.math.cos(a) * radius * 0.55f, y + kotlin.math.sin(a) * radius * 0.55f,
                x + kotlin.math.cos(a) * radius, y + kotlin.math.sin(a) * radius, line,
            )
        }
        circle(canvas, x, y, radius * 0.62f, color)
        circle(canvas, x, y, radius * 0.28f, Palette.INK)
    }
}
