package com.xcluice.dieforwin.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.xcluice.dieforwin.game.InsigniaKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Procedural Mini Militia: Doodle Army 2 (DA2) military rank insignia badge.
 * Draws crisp vector chevrons, rockers, warrant bars, officer bars, oak leaves,
 * colonel eagle wings, general stars, and the Commander in Chief crown.
 */
class RankBadgeView(context: Context) : View(context) {
    var insignia: InsigniaKind = InsigniaKind.CHEVRON_1
        set(value) {
            field = value
            invalidate()
        }

    private val gold = Color.rgb(245, 200, 54)
    private val goldDark = Color.rgb(176, 134, 24)
    private val silver = Color.rgb(228, 234, 242)
    private val oliveDark = Color.rgb(34, 44, 34)
    private val inkDark = Color.rgb(16, 20, 24)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        render(c, width * 0.5f, height * 0.5f, min(width, height).toFloat())
    }

    /** Draws the badge anywhere on a canvas, for screens that compose it into their own artwork. */
    fun render(c: Canvas, cx: Float, cy: Float, s: Float, kind: InsigniaKind = insignia) {
        if (s <= 2f) return

        // Subtle DA2 olive/khaki military shield backing
        drawShieldBackdrop(c, cx, cy, s * 0.46f)

        when (kind) {
            InsigniaKind.CHEVRON_1 -> drawChevrons(c, cx, cy, s, 1, 0)
            InsigniaKind.CHEVRON_1_ROCKER_1 -> drawChevrons(c, cx, cy, s, 1, 1)
            InsigniaKind.CHEVRON_2 -> drawChevrons(c, cx, cy, s, 2, 0)
            InsigniaKind.CHEVRON_3 -> drawChevrons(c, cx, cy, s, 3, 0)
            InsigniaKind.CHEVRON_3_ROCKER_1 -> drawChevrons(c, cx, cy, s, 3, 1)
            InsigniaKind.CHEVRON_3_ROCKER_2 -> drawChevrons(c, cx, cy, s, 3, 2)
            InsigniaKind.CHEVRON_3_ROCKER_3 -> drawChevrons(c, cx, cy, s, 3, 3)
            InsigniaKind.FIRST_SERGEANT -> {
                drawChevrons(c, cx, cy, s, 3, 3)
                drawDiamond(c, cx, cy + s * 0.02f, s * 0.085f, gold)
            }
            InsigniaKind.SERGEANT_MAJOR -> {
                drawChevrons(c, cx, cy, s, 3, 3)
                drawStar(c, cx, cy + s * 0.02f, s * 0.095f, gold)
            }
            InsigniaKind.WARRANT_1 -> drawWarrantBar(c, cx, cy, s, 1)
            InsigniaKind.WARRANT_2 -> drawWarrantBar(c, cx, cy, s, 2)
            InsigniaKind.LT_2ND -> drawOfficerBars(c, cx, cy, s, 1, gold)
            InsigniaKind.LT_1ST -> drawOfficerBars(c, cx, cy, s, 1, silver)
            InsigniaKind.CAPTAIN -> drawOfficerBars(c, cx, cy, s, 2, silver)
            InsigniaKind.MAJOR_LEAF -> drawOakLeaf(c, cx, cy, s, gold)
            InsigniaKind.LTC_LEAF -> drawOakLeaf(c, cx, cy, s, silver)
            InsigniaKind.COLONEL_EAGLE -> drawColonelEagle(c, cx, cy, s)
            InsigniaKind.STAR_1 -> drawStar(c, cx, cy, s * 0.24f, silver)
            InsigniaKind.STAR_2 -> {
                drawStar(c, cx - s * 0.16f, cy, s * 0.16f, silver)
                drawStar(c, cx + s * 0.16f, cy, s * 0.16f, silver)
            }
            InsigniaKind.STAR_3 -> {
                drawStar(c, cx, cy - s * 0.13f, s * 0.135f, silver)
                drawStar(c, cx - s * 0.16f, cy + s * 0.11f, s * 0.135f, silver)
                drawStar(c, cx + s * 0.16f, cy + s * 0.11f, s * 0.135f, silver)
            }
            InsigniaKind.STAR_4 -> {
                val off = s * 0.145f
                drawStar(c, cx - off, cy - off * 0.78f, s * 0.115f, silver)
                drawStar(c, cx + off, cy - off * 0.78f, s * 0.115f, silver)
                drawStar(c, cx - off, cy + off * 0.78f, s * 0.115f, silver)
                drawStar(c, cx + off, cy + off * 0.78f, s * 0.115f, silver)
            }
            InsigniaKind.STAR_5_RING -> {
                val ringR = s * 0.20f
                for (i in 0 until 5) {
                    val ang = (-PI / 2.0 + i * 2.0 * PI / 5.0).toFloat()
                    drawStar(c, cx + cos(ang) * ringR, cy + sin(ang) * ringR, s * 0.105f, gold)
                }
            }
            InsigniaKind.COMMANDER_CROWN -> {
                drawCrown(c, cx, cy + s * 0.04f, s * 0.34f)
                drawStar(c, cx, cy - s * 0.20f, s * 0.095f, gold)
            }
        }
    }

    private fun drawShieldBackdrop(c: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset()
        path.moveTo(cx - r * 0.86f, cy - r * 0.82f)
        path.lineTo(cx + r * 0.86f, cy - r * 0.82f)
        path.lineTo(cx + r * 0.86f, cy + r * 0.15f)
        path.quadTo(cx + r * 0.65f, cy + r * 0.78f, cx, cy + r * 0.96f)
        path.quadTo(cx - r * 0.65f, cy + r * 0.78f, cx - r * 0.86f, cy + r * 0.15f)
        path.close()
        fill.color = oliveDark
        c.drawPath(path, fill)
        stroke.color = goldDark
        stroke.strokeWidth = r * 0.09f
        c.drawPath(path, stroke)
    }

    private fun drawChevrons(c: Canvas, cx: Float, cy: Float, s: Float, chevrons: Int, rockers: Int) {
        stroke.color = gold
        stroke.strokeWidth = s * 0.068f
        val hw = s * 0.25f
        val step = s * 0.105f
        val topY = cy - (chevrons + rockers - 1) * step * 0.45f - s * 0.06f

        for (i in 0 until chevrons) {
            val y = topY + i * step
            path.reset()
            path.moveTo(cx - hw, y + s * 0.11f)
            path.lineTo(cx, y)
            path.lineTo(cx + hw, y + s * 0.11f)
            c.drawPath(path, stroke)
        }
        val rockerBase = topY + chevrons * step + s * 0.08f
        for (i in 0 until rockers) {
            val y = rockerBase + i * step * 0.85f
            path.reset()
            path.moveTo(cx - hw * 0.92f, y)
            path.quadTo(cx, y + s * 0.11f, cx + hw * 0.92f, y)
            c.drawPath(path, stroke)
        }
    }

    private fun drawDiamond(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        path.reset()
        path.moveTo(cx, cy - r)
        path.lineTo(cx + r * 0.75f, cy)
        path.lineTo(cx, cy + r)
        path.lineTo(cx - r * 0.75f, cy)
        path.close()
        fill.color = color
        c.drawPath(path, fill)
    }

    private fun drawWarrantBar(c: Canvas, cx: Float, cy: Float, s: Float, pips: Int) {
        val bw = s * 0.18f
        val bh = s * 0.46f
        fill.color = silver
        c.drawRect(cx - bw * 0.5f, cy - bh * 0.5f, cx + bw * 0.5f, cy + bh * 0.5f, fill)
        fill.color = inkDark
        if (pips == 1) {
            val p = bw * 0.65f
            c.drawRect(cx - p * 0.5f, cy - p * 0.5f, cx + p * 0.5f, cy + p * 0.5f, fill)
        } else {
            val p = bw * 0.58f
            c.drawRect(cx - p * 0.5f, cy - bh * 0.28f, cx + p * 0.5f, cy - bh * 0.28f + p, fill)
            c.drawRect(cx - p * 0.5f, cy + bh * 0.28f - p, cx + p * 0.5f, cy + bh * 0.28f, fill)
        }
    }

    private fun drawOfficerBars(c: Canvas, cx: Float, cy: Float, s: Float, count: Int, color: Int) {
        val bw = s * 0.14f
        val bh = s * 0.46f
        fill.color = color
        if (count == 1) {
            c.drawRect(cx - bw * 0.5f, cy - bh * 0.5f, cx + bw * 0.5f, cy + bh * 0.5f, fill)
        } else {
            val gap = s * 0.11f
            c.drawRect(cx - gap - bw * 0.5f, cy - bh * 0.5f, cx - gap + bw * 0.5f, cy + bh * 0.5f, fill)
            c.drawRect(cx + gap - bw * 0.5f, cy - bh * 0.5f, cx + gap + bw * 0.5f, cy + bh * 0.5f, fill)
            // Connecting crossbars
            c.drawRect(cx - gap, cy - bh * 0.25f, cx + gap, cy - bh * 0.16f, fill)
            c.drawRect(cx - gap, cy + bh * 0.16f, cx + gap, cy + bh * 0.25f, fill)
        }
    }

    private fun drawOakLeaf(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        val r = s * 0.25f
        fill.color = color
        c.drawCircle(cx, cy - r * 0.45f, r * 0.45f, fill)
        c.drawCircle(cx - r * 0.48f, cy + r * 0.08f, r * 0.42f, fill)
        c.drawCircle(cx + r * 0.48f, cy + r * 0.08f, r * 0.42f, fill)
        c.drawRect(cx - r * 0.10f, cy + r * 0.25f, cx + r * 0.10f, cy + r * 0.90f, fill)
    }

    private fun drawColonelEagle(c: Canvas, cx: Float, cy: Float, s: Float) {
        val r = s * 0.28f
        path.reset()
        path.moveTo(cx, cy - r * 0.45f)
        path.lineTo(cx + r * 1.05f, cy - r * 0.15f)
        path.lineTo(cx + r * 0.72f, cy + r * 0.45f)
        path.lineTo(cx, cy + r * 0.15f)
        path.lineTo(cx - r * 0.72f, cy + r * 0.45f)
        path.lineTo(cx - r * 1.05f, cy - r * 0.15f)
        path.close()
        fill.color = silver
        c.drawPath(path, fill)
        fill.color = gold
        c.drawCircle(cx, cy - r * 0.12f, r * 0.22f, fill)
    }

    private fun drawCrown(c: Canvas, cx: Float, cy: Float, w: Float) {
        val hw = w * 0.85f
        val hh = w * 0.45f
        path.reset()
        path.moveTo(cx - hw, cy + hh)
        path.lineTo(cx - hw * 0.92f, cy - hh * 0.55f)
        path.lineTo(cx - hw * 0.35f, cy + hh * 0.08f)
        path.lineTo(cx, cy - hh)
        path.lineTo(cx + hw * 0.35f, cy + hh * 0.08f)
        path.lineTo(cx + hw * 0.92f, cy - hh * 0.55f)
        path.lineTo(cx + hw, cy + hh)
        path.close()
        fill.color = gold
        c.drawPath(path, fill)
    }

    private fun drawStar(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val inner = r * 0.42f
        path.reset()
        for (i in 0 until 10) {
            val rad = if (i % 2 == 0) r else inner
            val ang = (-PI / 2.0 + i * PI / 5.0).toFloat()
            val px = cx + cos(ang) * rad
            val py = cy + sin(ang) * rad
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        fill.color = color
        c.drawPath(path, fill)
    }
}
