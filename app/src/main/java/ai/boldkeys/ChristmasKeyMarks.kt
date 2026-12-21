package ai.boldkeys

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Vector legends sized for the same key faces used by the Ocean Drive artwork. */
internal class ChristmasKeyMarks {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.6f
    }

    private val antler = Path().apply {
        moveTo(-4.1f, -1.2f)
        quadTo(-9f, -4.8f, -8.9f, -10.8f)
        moveTo(-7.6f, -5f)
        quadTo(-10.3f, -5.5f, -11f, -8.3f)
        moveTo(-8.6f, -7.8f)
        quadTo(-6.3f, -8.8f, -6.3f, -11.1f)
    }
    private val ears = Path().apply {
        moveTo(-4.5f, -1.4f)
        quadTo(-8.2f, -3.9f, -10.7f, -2.2f)
        quadTo(-10f, 1f, -5.5f, 2.2f)
        close()
        moveTo(4.5f, -1.4f)
        quadTo(8.2f, -3.9f, 10.7f, -2.2f)
        quadTo(10f, 1f, 5.5f, 2.2f)
        close()
    }
    private val face = Path().apply {
        moveTo(0f, -4.8f)
        cubicTo(-7.6f, -4.8f, -7.7f, 0.1f, -4.7f, 5.3f)
        quadTo(-3.1f, 8.4f, 0f, 8.4f)
        quadTo(3.1f, 8.4f, 4.7f, 5.3f)
        cubicTo(7.7f, 0.1f, 7.6f, -4.8f, 0f, -4.8f)
        close()
    }
    private val branches = Path().apply {
        moveTo(5.5f, -12f)
        lineTo(9f, -7.8f)
        lineTo(7.8f, -7.8f)
        lineTo(10.2f, -4.2f)
        lineTo(8.9f, -4.2f)
        lineTo(11f, -1.8f)
        lineTo(0f, -1.8f)
        lineTo(2.1f, -4.2f)
        lineTo(0.8f, -4.2f)
        lineTo(3.2f, -7.8f)
        lineTo(2f, -7.8f)
        close()
    }

    fun drawReindeer(canvas: Canvas, cx: Float, cy: Float, scale: Float, theme: KeyTheme) {
        if (scale <= 0f) return
        val save = canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        paint.color = theme.legend
        paint.style = Paint.Style.STROKE
        canvas.drawPath(antler, paint)
        val reflection = canvas.save()
        canvas.scale(-1f, 1f)
        canvas.drawPath(antler, paint)
        canvas.restoreToCount(reflection)

        paint.style = Paint.Style.FILL
        paint.color = REINDEER_BROWN
        canvas.drawPath(ears, paint)
        canvas.drawPath(face, paint)
        paint.color = theme.padBottom
        canvas.drawCircle(-2.5f, 0.8f, 0.85f, paint)
        canvas.drawCircle(2.5f, 0.8f, 0.85f, paint)
        paint.color = theme.trimHighlight
        canvas.drawOval(-2.7f, 3.6f, 2.7f, 7f, paint)
        paint.color = theme.legend
        canvas.drawCircle(-0.75f, 4.45f, 0.55f, paint)
        canvas.restoreToCount(save)
    }

    fun drawTree(canvas: Canvas, x: Float, baseline: Float, scale: Float, theme: KeyTheme) {
        if (scale <= 0f) return
        val save = canvas.save()
        canvas.translate(x, baseline)
        canvas.scale(scale, scale)
        paint.style = Paint.Style.FILL
        paint.color = REINDEER_BROWN
        canvas.drawRect(4.35f, -2.55f, 6.65f, 0f, paint)
        paint.color = theme.ringTop
        canvas.drawPath(branches, paint)
        canvas.restoreToCount(save)
    }

    private companion object {
        val REINDEER_BROWN = 0xFFCA9469.toInt()
    }
}
