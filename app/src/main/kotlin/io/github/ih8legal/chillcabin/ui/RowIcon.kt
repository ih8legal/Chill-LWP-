package io.github.ih8legal.chillcabin.ui

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/**
 * A small code-drawn icon for an Effects row, in opaque white on a 24-unit grid so the ImageView's
 * `imageTintList` (the same one the Contrails icon uses) recolours it. [size] is the intrinsic size
 * in px, taken from the neighbouring icon.
 */
abstract class RowIcon(private val size: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.FILL }
    private val path = Path()
    private var tint: ColorStateList? = null
    private var alpha255 = 255

    /** Draws the shape on a 24 x 24 grid. [path] is a scratch path. */
    protected abstract fun drawShape(canvas: Canvas, paint: Paint, path: Path)

    private fun refresh(): Boolean {
        val base = tint?.getColorForState(state, tint!!.defaultColor) ?: 0xFFFFFFFF.toInt()
        val a = (base ushr 24) * alpha255 / 255
        val c = (base and 0x00FFFFFF) or (a shl 24)
        val changed = paint.color != c
        paint.color = c
        return changed
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        refresh()
        invalidateSelf()
    }

    override fun isStateful() = tint?.isStateful == true

    override fun onStateChange(stateSet: IntArray): Boolean = refresh()

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val save = canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.scale(b.width() / 24f, b.height() / 24f)
        drawShape(canvas, paint, path)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) {
        alpha255 = alpha
        refresh()
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Required by Drawable")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Cabin roof and body, a chimney, three rising dots. */
class ChimneyIcon(size: Int) : RowIcon(size) {
    override fun drawShape(canvas: Canvas, paint: Paint, path: Path) {
        canvas.drawRect(5f, 14f, 19f, 21f, paint)
        // Roof (a triangle wider than the body).
        path.reset()
        path.moveTo(2.5f, 14.5f)
        path.lineTo(12f, 8f)
        path.lineTo(21.5f, 14.5f)
        path.close()
        canvas.drawPath(path, paint)
        // Chimney on the right slope.
        canvas.drawRect(15.5f, 8.5f, 18f, 13f, paint)
        // Three dots rising from the chimney.
        canvas.drawCircle(16.5f, 6.4f, 1.1f, paint)
        canvas.drawCircle(18.2f, 4.0f, 1.4f, paint)
        canvas.drawCircle(16.8f, 1.8f, 1.6f, paint)
    }
}

/** The Christmas star: four points, the lower one longer. */
class StarIcon(size: Int) : RowIcon(size) {
    override fun drawShape(canvas: Canvas, paint: Paint, path: Path) {
        path.reset()
        path.moveTo(12f, 1f)
        path.quadTo(12.9f, 8.1f, 20f, 9f)
        path.quadTo(12.9f, 9.9f, 12f, 23f)
        path.quadTo(11.1f, 9.9f, 4f, 9f)
        path.quadTo(11.1f, 8.1f, 12f, 1f)
        path.close()
        canvas.drawPath(path, paint)
    }
}
