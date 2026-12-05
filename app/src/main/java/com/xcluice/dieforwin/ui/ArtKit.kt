package com.xcluice.dieforwin.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Base for full-screen, canvas-drawn menus. Draws in "design units" (roughly dp, scaled so the
 * screen is at least 760 x 360), animates continuously while visible and handles its own taps.
 */
abstract class ArtScreen(context: Context) : View(context) {
    companion object {
        val GOLD = Color.rgb(240, 192, 52)
        val GOLD_DEEP = Color.rgb(168, 124, 20)
        val CRIMSON = Color.rgb(214, 70, 60)
        val ALLY = Color.rgb(72, 140, 214)
        val INK = Color.rgb(9, 12, 17)
        val PANEL = Color.rgb(20, 25, 33)
        val TEXT = Color.rgb(243, 245, 248)
        val MUTED = Color.rgb(150, 161, 176)
        val SILVER = Color.rgb(200, 208, 218)
        val BRONZE = Color.rgb(190, 126, 72)
        const val CENTER = 0
        const val LEFT = -1
        const val RIGHT = 1
    }

    private class Hit(val area: RectF, val id: String, val action: () -> Unit)

    private val hits = ArrayList<Hit>()
    private var pressedId = ""
    private var startMs = System.currentTimeMillis()
    protected var scale = 1f
        private set
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val path = Path()
    protected val badge by lazy { RankBadgeView(context) }
    private val font by lazy { GameFont.bold(context) }

    /** Milliseconds since the screen was opened; tests and previews may override the clock. */
    var clockOverrideMs: Long = -1L
    protected val age: Float
        get() = if (clockOverrideMs >= 0) clockOverrideMs / 1000f else (System.currentTimeMillis() - startMs) / 1000f

    fun restart() {
        startMs = System.currentTimeMillis()
        pressedId = ""
        invalidate()
    }

    protected abstract fun drawScreen(c: Canvas, w: Float, h: Float)

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (width <= 0 || height <= 0) return
        scale = min(width / 760f, height / 360f)
        hits.clear()
        c.save()
        c.scale(scale, scale)
        drawScreen(c, width / scale, height / scale)
        c.restore()
        if (isShown) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x / scale
        val y = event.y / scale
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedId = hitAt(x, y)?.id ?: ""
                onDown(x, y)
            }
            MotionEvent.ACTION_MOVE -> onMove(x, y)
            MotionEvent.ACTION_UP -> {
                val hit = hitAt(x, y)
                if (hit != null && hit.id == pressedId) {
                    performClick()
                    hit.action()
                }
                pressedId = ""
                onUp()
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedId = ""
                onUp()
            }
        }
        invalidate()
        return true
    }

    protected open fun onDown(x: Float, y: Float) {}
    protected open fun onMove(x: Float, y: Float) {}
    protected open fun onUp() {}

    private fun hitAt(x: Float, y: Float): Hit? = hits.lastOrNull { x >= it.area.left && x <= it.area.right && y >= it.area.top && y <= it.area.bottom }

    protected fun tappable(l: Float, t: Float, r: Float, b: Float, id: String, action: () -> Unit) {
        hits.add(Hit(RectF(l, t, r, b), id, action))
    }

    protected fun isPressed(id: String) = pressedId == id

    // ---- animation helpers ----

    /** 0..1 progress of an animation that starts at [delay] seconds and lasts [length]. */
    protected fun progress(delay: Float, length: Float): Float = ((age - delay) / length).coerceIn(0f, 1f)

    protected fun easeOut(t: Float): Float = 1f - (1f - t) * (1f - t) * (1f - t)

    /** Overshoots slightly past 1 before settling. */
    protected fun easeBack(t: Float): Float {
        val u = t - 1f
        return 1f + 2.7f * u * u * u + 1.7f * u * u
    }

    protected fun alpha(color: Int, a: Float): Int =
        Color.argb((a.coerceIn(0f, 1f) * 255f).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    // ---- drawing helpers ----

    protected fun fill(color: Int): Paint {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
        return paint
    }

    protected fun line(color: Int, width: Float): Paint {
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = color
        return paint
    }

    protected fun gradient(x0: Float, y0: Float, x1: Float, y1: Float, c0: Int, c1: Int): Paint {
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.shader = LinearGradient(x0, y0, x1, y1, c0, c1, Shader.TileMode.CLAMP)
        return paint
    }

    protected fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Int = LEFT, maxWidth: Float = 0f) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.typeface = font
        paint.textSize = size
        paint.color = color
        paint.textAlign = Paint.Align.LEFT
        var width = paint.measureText(s)
        if (maxWidth > 0f && width > maxWidth) {
            paint.textSize = size * maxWidth / width
            width = maxWidth
        }
        val left = when (align) {
            CENTER -> x - width * 0.5f
            RIGHT -> x - width
            else -> x
        }
        c.drawText(s, left, y, paint)
    }

    /** A panel with cut top-left and bottom-right corners. */
    protected fun plate(l: Float, t: Float, r: Float, b: Float, cut: Float): Path {
        path.reset()
        path.moveTo(l + cut, t)
        path.lineTo(r, t)
        path.lineTo(r, b - cut)
        path.lineTo(r - cut, b)
        path.lineTo(l, b)
        path.lineTo(l, t + cut)
        path.close()
        return path
    }

    protected fun card(c: Canvas, l: Float, t: Float, r: Float, b: Float, accent: Int, a: Float = 1f) {
        c.drawPath(plate(l, t, r, b, 12f), gradient(l, t, l, b, alpha(Color.rgb(31, 38, 49), 0.94f * a), alpha(PANEL, 0.90f * a)))
        c.drawPath(plate(l, t, r, b, 12f), line(alpha(Color.WHITE, 0.14f * a), 1f))
        c.drawRect(l + 12f, t, r, t + 3f, fill(alpha(accent, a)))
    }

    protected fun button(c: Canvas, l: Float, t: Float, r: Float, b: Float, label: String, solid: Boolean, id: String, enabled: Boolean = true, action: () -> Unit) {
        val down = isPressed(id)
        val inset = if (down) 2f else 0f
        val shape = plate(l + inset, t + inset, r - inset, b - inset, 9f)
        if (solid && enabled) {
            c.drawPath(shape, gradient(l, t, l, b, Color.rgb(252, 214, 92), GOLD_DEEP))
            // A shine that sweeps across the main action now and then.
            val sweep = (age % 2.4f) / 0.7f
            if (sweep < 1f) {
                c.save()
                c.clipPath(plate(l + inset, t + inset, r - inset, b - inset, 9f))
                val x = l - 30f + (r - l + 60f) * sweep
                path.reset()
                path.moveTo(x, t); path.lineTo(x + 14f, t); path.lineTo(x - 4f, b); path.lineTo(x - 18f, b); path.close()
                c.drawPath(path, fill(alpha(Color.WHITE, 0.45f)))
                c.restore()
            }
        } else {
            c.drawPath(shape, fill(alpha(if (down) Color.rgb(52, 62, 78) else PANEL, 0.95f)))
            c.drawPath(plate(l + inset, t + inset, r - inset, b - inset, 9f), line(alpha(Color.WHITE, if (enabled) 0.5f else 0.2f), 1.4f))
        }
        val color = if (!enabled) MUTED else if (solid) INK else TEXT
        text(c, label, (l + r) * 0.5f, (t + b) * 0.5f + 5f, 14f, color, CENTER, r - l - 16f)
        if (enabled) tappable(l, t, r, b, id, action)
    }

    protected fun star(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        path.reset()
        for (i in 0 until 10) {
            val rad = if (i % 2 == 0) r else r * 0.43f
            val a = (-PI / 2 + i * PI / 5).toFloat()
            val x = cx + cos(a) * rad
            val y = cy + sin(a) * rad
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        c.drawPath(path, fill(color))
    }

    protected fun skull(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, eyes: Int) {
        c.drawCircle(cx, cy - r * 0.18f, r * 0.78f, fill(color))
        c.drawRect(cx - r * 0.44f, cy + r * 0.25f, cx + r * 0.44f, cy + r * 0.78f, fill(color))
        c.drawCircle(cx - r * 0.30f, cy - r * 0.12f, r * 0.22f, fill(eyes))
        c.drawCircle(cx + r * 0.30f, cy - r * 0.12f, r * 0.22f, fill(eyes))
        path.reset()
        path.moveTo(cx, cy + r * 0.12f); path.lineTo(cx + r * 0.11f, cy + r * 0.34f); path.lineTo(cx - r * 0.11f, cy + r * 0.34f); path.close()
        c.drawPath(path, fill(eyes))
        for (i in -1..1) c.drawRect(cx + i * r * 0.22f - r * 0.025f, cy + r * 0.50f, cx + i * r * 0.22f + r * 0.025f, cy + r * 0.78f, fill(eyes))
    }

    /** Side silhouette of a weapon, centred on (cx, cy), [len] units long. */
    protected fun weaponSilhouette(c: Canvas, cx: Float, cy: Float, len: Float, weaponId: Int, color: Int) {
        val u = len / 100f
        fun box(x0: Float, y0: Float, x1: Float, y1: Float) =
            c.drawRect(cx + x0 * u, cy + y0 * u, cx + x1 * u, cy + y1 * u, fill(color))
        fun poly(vararg v: Float) {
            path.reset()
            path.moveTo(cx + v[0] * u, cy + v[1] * u)
            var i = 2
            while (i < v.size) { path.lineTo(cx + v[i] * u, cy + v[i + 1] * u); i += 2 }
            path.close()
            c.drawPath(path, fill(color))
        }
        when (weaponId) {
            1 -> { // pump shotgun
                poly(-50f, -2f, -28f, -6f, -26f, 4f, -50f, 14f)
                box(-28f, -7f, 4f, 5f); box(4f, -7f, 50f, -2f); box(4f, 0f, 42f, 4f); box(10f, -1f, 28f, 8f)
                poly(-22f, 4f, -14f, 4f, -20f, 16f, -28f, 15f)
            }
            2 -> { // bolt-action sniper
                poly(-50f, -4f, -22f, -6f, -20f, 6f, -50f, 13f)
                box(-22f, -6f, 14f, 4f); box(14f, -4f, 50f, -0.5f); box(46f, -6f, 52f, 1f)
                box(-16f, -17f, 14f, -11f); box(-19f, -19f, -13f, -9f); box(12f, -19f, 18f, -9f); box(-8f, -11f, -5f, -6f); box(3f, -11f, 6f, -6f)
                poly(-12f, 4f, -3f, 4f, -9f, 16f, -17f, 15f)
                box(0f, 4f, 9f, 11f)
            }
            3 -> { // pistol
                box(-24f, -14f, 28f, -2f); box(-18f, -2f, 18f, 3f)
                poly(-20f, 2f, -3f, 2f, -10f, 24f, -27f, 22f)
                box(-3f, 3f, 6f, 9f)
            }
            else -> { // AK
                poly(-50f, -3f, -26f, -6f, -24f, 3f, -48f, 13f)
                box(-26f, -7f, 16f, 3f); box(16f, -6f, 32f, 1f); box(32f, -4f, 50f, -1.5f); box(42f, -10f, 45f, -3f)
                poly(-20f, 3f, -12f, 3f, -17f, 17f, -25f, 16f)
                poly(-4f, 3f, 8f, 3f, 17f, 20f, 8f, 24f, 1f, 14f)
            }
        }
    }
}
