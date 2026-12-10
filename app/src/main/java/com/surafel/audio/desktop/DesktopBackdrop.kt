package com.surafel.audio.desktop

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable

/** Scale the original landscape artwork to the window without allocating a TV-sized bitmap. */
internal class DesktopBackdrop : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ridge = Path()
    private val sky = LinearGradient(0f, 0f, 1f, 1f,
        intArrayOf(0xff111e39.toInt(), 0xff16435b.toInt(), 0xff3b706b.toInt()), null, Shader.TileMode.CLAMP)

    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.scale(b.width().toFloat(), b.height().toFloat())
        paint.shader = sky
        canvas.drawRect(0f, 0f, 1f, 1f, paint)
        paint.shader = null
        ridge.reset()
        ridge.moveTo(0f,.80f); ridge.cubicTo(.23f,.48f,.40f,.84f,.64f,.53f)
        ridge.cubicTo(.81f,.31f,.88f,.48f,1f,.30f); ridge.lineTo(1f,1f); ridge.lineTo(0f,1f); ridge.close()
        paint.color = 0xff2b5b65.toInt()
        canvas.drawPath(ridge,paint)
        ridge.reset()
        ridge.moveTo(0f,.93f); ridge.cubicTo(.20f,.64f,.35f,.87f,.54f,.74f)
        ridge.cubicTo(.76f,.58f,.83f,.77f,1f,.50f); ridge.lineTo(1f,1f); ridge.lineTo(0f,1f); ridge.close()
        paint.color = 0xff1a394c.toInt()
        canvas.drawPath(ridge,paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated by Android") override fun getOpacity() = PixelFormat.OPAQUE
}
