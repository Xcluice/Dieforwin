package com.xcluice.dieforwin.ui

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*
import kotlin.random.Random

/**
 * Live procedural motion-graphic backdrop for the main menu:
 * drifting golden battle embers, subtle tactical radar rings, scanning laser line,
 * and floating HUD telemetry ticks — turning the static menu picture into a living lobby.
 */
class MenuMotionView(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val rng = Random(4207)

    private data class Ember(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var size: Float,
        var alpha: Float,
        var phase: Float,
        var isGold: Boolean
    )

    private val embers = Array(28) {
        Ember(
            x = rng.nextFloat(),
            y = rng.nextFloat(),
            vx = (rng.nextFloat() - 0.35f) * 0.035f,
            vy = -(0.025f + rng.nextFloat() * 0.055f),
            size = (1.4f + rng.nextFloat() * 2.4f) * dp,
            alpha = 0.28f + rng.nextFloat() * 0.55f,
            phase = rng.nextFloat() * 6.28f,
            isGold = rng.nextFloat() < 0.72f
        )
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var lastFrameMs = System.currentTimeMillis()
    private var elapsed = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (visibility != VISIBLE) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = System.currentTimeMillis()
        val dt = ((now - lastFrameMs) / 1000f).coerceIn(0.004f, 0.05f)
        lastFrameMs = now
        elapsed += dt

        val cx = w * 0.5f
        val cy = h * 0.48f

        // 1. Subtle rotating tactical radar rings around the center focal point
        val maxR = min(w, h) * 0.42f
        strokePaint.strokeWidth = 1.0f * dp
        strokePaint.color = Color.argb(26, 245, 200, 54)
        canvas.drawCircle(cx, cy, maxR, strokePaint)
        strokePaint.color = Color.argb(18, 244, 246, 248)
        canvas.drawCircle(cx, cy, maxR * 0.68f, strokePaint)

        // Rotating segmented arc
        val rot1 = (elapsed * 18f) % 360f
        strokePaint.strokeWidth = 2.0f * dp
        strokePaint.color = Color.argb(56, 245, 200, 54)
        canvas.drawArc(cx - maxR, cy - maxR, cx + maxR, cy + maxR, rot1, 34f, false, strokePaint)
        canvas.drawArc(cx - maxR, cy - maxR, cx + maxR, cy + maxR, rot1 + 180f, 34f, false, strokePaint)

        val rot2 = (-elapsed * 11f) % 360f
        strokePaint.strokeWidth = 1.3f * dp
        strokePaint.color = Color.argb(42, 56, 189, 248)
        val r2 = maxR * 0.68f
        canvas.drawArc(cx - r2, cy - r2, cx + r2, cy + r2, rot2, 52f, false, strokePaint)

        // 2. Slow horizontal tactical scanline sweeping down the screen
        val scanY = ((elapsed * 0.14f) % 1.25f) * h - h * 0.12f
        fillPaint.color = Color.argb(14, 245, 200, 54)
        canvas.drawRect(0f, scanY, w, scanY + 2f * dp, fillPaint)
        fillPaint.color = Color.argb(6, 245, 200, 54)
        canvas.drawRect(0f, scanY - 14f * dp, w, scanY, fillPaint)

        // 3. Drifting battle embers / ash sparks
        for (e in embers) {
            e.x += (e.vx + sin(elapsed * 1.4f + e.phase) * 0.012f) * dt
            e.y += e.vy * dt
            if (e.y < -0.05f) {
                e.y = 1.05f
                e.x = rng.nextFloat()
            }
            if (e.x < -0.05f) e.x = 1.05f
            if (e.x > 1.05f) e.x = -0.05f

            val flicker = 0.65f + 0.35f * sin(elapsed * 4.5f + e.phase)
            val a = (e.alpha * flicker * 255f).toInt().coerceIn(0, 220)
            fillPaint.color = if (e.isGold) Color.argb(a, 250, 185, 58) else Color.argb(a, 240, 102, 52)
            canvas.drawCircle(e.x * w, e.y * h, e.size, fillPaint)
        }

        postInvalidateOnAnimation()
    }
}

/**
 * Crisp 1.8-second skippable motion-graphic tactical intro overlay shown on cold app launch.
 */
class IntroMotionView(
    context: Context,
    private val versionLabel: String,
    private val onFinished: () -> Unit
) : View(context) {
    private val dp = resources.displayMetrics.density
    private val startMs = System.currentTimeMillis()
    private val totalSec = 1.85f
    private var finished = false

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = GameFont.bold(context)
        textAlign = Paint.Align.CENTER
    }

    init {
        isClickable = true
        setOnClickListener { finishNow() }
    }

    private fun finishNow() {
        if (finished) return
        finished = true
        onFinished()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (finished) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val t = ((System.currentTimeMillis() - startMs) / 1000f)
        if (t >= totalSec) {
            finishNow()
            return
        }

        // Overall fade-out during the final 0.35s
        val outAlpha = if (t > totalSec - 0.35f) ((totalSec - t) / 0.35f).coerceIn(0f, 1f) else 1f
        val bgAlpha = (outAlpha * 250f).toInt().coerceIn(0, 255)
        canvas.drawColor(Color.argb(bgAlpha, 6, 9, 14))

        val cx = w * 0.5f
        val cy = h * 0.5f

        // Expanding radar shockwave ring
        val ringT = (t / 0.75f).coerceIn(0f, 1f)
        val ringEase = 1f - (1f - ringT) * (1f - ringT) * (1f - ringT)
        val ringR = (28f + ringEase * 150f) * dp
        strokePaint.strokeWidth = 2.2f * dp * (1f - ringT * 0.6f)
        strokePaint.color = Color.argb(((1f - ringT) * 190f * outAlpha).toInt().coerceIn(0, 255), 245, 200, 54)
        canvas.drawCircle(cx, cy, ringR, strokePaint)

        // Tactical corner brackets snapping into place around the title
        val slamT = (t / 0.34f).coerceIn(0f, 1f)
        val slamEase = 1f - (1f - slamT) * (1f - slamT) * (1f - slamT)
        val bx = (138f + (1f - slamEase) * 60f) * dp
        val by = (36f + (1f - slamEase) * 20f) * dp
        val corner = 14f * dp
        strokePaint.strokeWidth = 2.2f * dp
        strokePaint.color = Color.argb((slamEase * 235f * outAlpha).toInt().coerceIn(0, 255), 245, 200, 54)
        // Top-left & bottom-left
        canvas.drawLine(cx - bx, cy - by, cx - bx + corner, cy - by, strokePaint)
        canvas.drawLine(cx - bx, cy - by, cx - bx, cy - by + corner, strokePaint)
        canvas.drawLine(cx - bx, cy + by, cx - bx + corner, cy + by, strokePaint)
        canvas.drawLine(cx - bx, cy + by, cx - bx, cy + by - corner, strokePaint)
        // Top-right & bottom-right
        canvas.drawLine(cx + bx, cy - by, cx + bx - corner, cy - by, strokePaint)
        canvas.drawLine(cx + bx, cy - by, cx + bx, cy - by + corner, strokePaint)
        canvas.drawLine(cx + bx, cy + by, cx + bx - corner, cy + by, strokePaint)
        canvas.drawLine(cx + bx, cy + by, cx + bx, cy + by - corner, strokePaint)

        // Title slam-in with slight overshoot
        val titleScale = 1.45f - 0.45f * slamEase
        textPaint.textSize = 32f * dp * titleScale
        textPaint.letterSpacing = 0.18f
        textPaint.color = Color.argb((slamEase * 255f * outAlpha).toInt().coerceIn(0, 255), 245, 247, 250)
        canvas.drawText("DIEFORWIN", cx, cy + 9f * dp, textPaint)

        // Horizontal gold wipe bar
        val barT = ((t - 0.22f) / 0.36f).coerceIn(0f, 1f)
        val barHalf = 112f * dp * (1f - (1f - barT) * (1f - barT))
        fillPaint.color = Color.argb((220f * outAlpha).toInt().coerceIn(0, 255), 245, 200, 54)
        canvas.drawRect(cx - barHalf, cy + 20f * dp, cx + barHalf, cy + 22f * dp, fillPaint)

        // Subtitle fade-in
        val subT = ((t - 0.40f) / 0.30f).coerceIn(0f, 1f)
        textPaint.textSize = 10f * dp
        textPaint.letterSpacing = 0.22f
        textPaint.color = Color.argb((subT * 215f * outAlpha).toInt().coerceIn(0, 255), 245, 200, 54)
        canvas.drawText("TACTICAL COMBAT  ·  v$versionLabel", cx, cy + 38f * dp, textPaint)

        postInvalidateOnAnimation()
    }
}
