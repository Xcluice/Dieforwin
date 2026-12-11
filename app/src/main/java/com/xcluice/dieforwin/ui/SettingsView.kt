package com.xcluice.dieforwin.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.xcluice.dieforwin.game.BotSkill
import com.xcluice.dieforwin.game.Difficulty
import com.xcluice.dieforwin.game.InsigniaKind
import com.xcluice.dieforwin.game.MilitaryRank
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Settings drawn as four visual cards: aim, bot skill, view and sound, and the control layout. */
class SettingsView(context: Context, private val host: Host) : ArtScreen(context) {

    interface Host {
        var sensitivity: Float
        var botSkill: Difficulty
        val rank: MilitaryRank
        var firstPerson: Boolean
        var muted: Boolean
        var sprintLockEnabled: Boolean
        val gfx: com.xcluice.dieforwin.engine.GraphicsConfig
        val autoGfxLabel: String
        fun setGfxPreset(p: com.xcluice.dieforwin.engine.GfxPreset)
        fun gfxChanged()
        val customHud: Boolean
        /** Control positions as (x, y, radius) fractions of the screen; radius is relative to width. */
        fun hudLayout(): List<FloatArray>
        fun editHud()
        fun resetHud()
        fun done()
        fun saveSensitivity()
    }

    private val minSens = 0.30f
    private val maxSens = 2.50f
    private var sliding = false
    private var perfOpen = false
    private val slider = RectF()

    private fun sensAt(x: Float): Float {
        val t = ((x - slider.left) / (slider.right - slider.left)).coerceIn(0f, 1f)
        return Math.round((minSens + (maxSens - minSens) * t) * 20f) / 20f
    }

    override fun onDown(x: Float, y: Float) {
        if (x >= slider.left - 12f && x <= slider.right + 12f && y >= slider.top - 12f && y <= slider.bottom + 12f) {
            sliding = true
            host.sensitivity = sensAt(x)
        }
    }

    override fun onMove(x: Float, y: Float) {
        if (sliding) host.sensitivity = sensAt(x)
    }

    override fun onUp() {
        if (sliding) host.saveSensitivity()
        sliding = false
    }

    private fun nudge(delta: Float) {
        host.sensitivity = (host.sensitivity + delta).coerceIn(minSens, maxSens)
        host.saveSensitivity()
    }

    override fun drawScreen(c: Canvas, w: Float, h: Float) {
        c.drawRect(0f, 0f, w, h, gradient(0f, 0f, 0f, h, Color.rgb(18, 23, 32), INK))
        // Slow diagonal tactical stripes behind everything.
        val drift = (age * 12f) % 46f
        var x = -h + drift
        while (x < w) {
            c.drawLine(x, h, x + h, 0f, line(alpha(Color.WHITE, 0.028f), 14f))
            x += 46f
        }

        drawHeader(c, w)
        if (perfOpen) { drawPerformance(c, w, h); return }

        val top = 62f
        val bottom = h - 14f
        val gap = 10f
        val left = 18f
        val cw = (w - left * 2 - gap * 3) / 4f
        for (i in 0 until 4) {
            val t = easeOut(progress(0.05f + i * 0.07f, 0.35f))
            c.save()
            c.translate(0f, (1f - t) * 40f)
            val l = left + i * (cw + gap)
            when (i) {
                0 -> drawAimCard(c, l, top, l + cw, bottom, t)
                1 -> drawBotCard(c, l, top, l + cw, bottom, t)
                2 -> drawViewSoundCard(c, l, top, l + cw, bottom, t)
                else -> drawControlsCard(c, l, top, l + cw, bottom, t)
            }
            c.restore()
        }
    }

    private fun drawHeader(c: Canvas, w: Float) {
        // Turning gear icon.
        val gx = 34f
        val gy = 31f
        c.save()
        c.rotate((age * 28f) % 360f, gx, gy)
        for (i in 0 until 8) {
            c.save()
            c.rotate(i * 45f, gx, gy)
            c.drawRect(gx - 3.2f, gy - 15f, gx + 3.2f, gy - 8f, fill(GOLD))
            c.restore()
        }
        c.drawCircle(gx, gy, 11f, fill(GOLD))
        c.restore()
        c.drawCircle(gx, gy, 4.5f, fill(INK))

        text(c, "SETTINGS", 60f, 39f, 24f, TEXT)
        c.drawRect(60f, 46f, 60f + 124f * easeOut(progress(0f, 0.5f)), 49f, fill(GOLD))
        button(c, w - 118f, 14f, w - 18f, 48f, "DONE", true, "done") { host.done() }
        button(c, w - 268f, 14f, w - 128f, 48f, if (perfOpen) "BACK" else "PERFORMANCE", perfOpen, "perf") { perfOpen = !perfOpen }
    }

    private fun drawPerformance(c: Canvas, w: Float, h: Float) {
        val g = host.gfx
        val left = 18f
        val right = w - 18f
        val top = 62f
        val bottom = h - 14f
        val colGap = 10f
        val half = (right - left - colGap) / 2f

        // Left: presets.
        val t0 = easeOut(progress(0.02f, 0.35f))
        c.save(); c.translate(0f, (1f - t0) * 30f)
        card(c, left, top, left + half, bottom, GOLD, t0)
        text(c, "GRAPHICS PRESET", left + 12f, top + 22f, 13f, TEXT)
        text(c, "Detected: " + host.autoGfxLabel, left + half - 12f, top + 22f, 9.5f, MUTED, RIGHT, half * 0.5f)
        val presets = com.xcluice.dieforwin.engine.GfxPreset.values()
        val pw = (half - 24f - 8f) / 2f
        val ph = minOf((bottom - top - 62f) / 2f - 4f, 92f)
        val blurb = mapOf(
            com.xcluice.dieforwin.engine.GfxPreset.AUTO to "Picks the best for your phone",
            com.xcluice.dieforwin.engine.GfxPreset.LOW to "Oreo / max speed, no anims",
            com.xcluice.dieforwin.engine.GfxPreset.BALANCED to "Smooth 60 FPS, light effects",
            com.xcluice.dieforwin.engine.GfxPreset.HIGH to "Shadows, glow, full sharpness"
        )
        presets.forEachIndexed { i, p ->
            val x = left + 12f + (i % 2) * (pw + 8f)
            val y = top + 36f + (i / 2) * (ph + 8f)
            val on = g.preset == p
            val id = "gp${p.name}"
            val grow = if (isPressed(id)) -2f else 0f
            val shape = plate(x - grow, y - grow, x + pw + grow, y + ph + grow, 8f)
            c.drawPath(shape, fill(alpha(if (on) GOLD else INK, if (on) 0.20f else 0.75f)))
            c.drawPath(shape, line(if (on) GOLD else alpha(Color.WHITE, 0.16f), if (on) 2f else 1.2f))
            // Little bars: more lit = heavier on the GPU.
            val lit = when (p) { com.xcluice.dieforwin.engine.GfxPreset.LOW -> 1; com.xcluice.dieforwin.engine.GfxPreset.BALANCED -> 2; com.xcluice.dieforwin.engine.GfxPreset.HIGH -> 3; else -> 0 }
            for (k in 0 until 3) {
                val bx = x + 12f + k * 13f
                val pulse = if (on && k < lit) 0.7f + 0.3f * sin(age * 4f + k) else 1f
                c.drawRect(bx, y + 14f + (2 - k) * 4f, bx + 9f, y + 26f, fill(if (p == com.xcluice.dieforwin.engine.GfxPreset.AUTO) alpha(MUTED, 0.5f) else if (k < lit) alpha(GOLD, pulse) else alpha(Color.WHITE, 0.14f)))
            }
            if (p == com.xcluice.dieforwin.engine.GfxPreset.AUTO) text(c, "A", x + 12f + 39f + 14f, y + 27f, 15f, GOLD)
            text(c, p.label, x + 12f, y + ph * 0.60f, 13f, if (on) TEXT else SILVER, LEFT, pw - 16f)
            text(c, blurb[p] ?: "", x + 12f, y + ph * 0.60f + 16f, 8.5f, MUTED, LEFT, pw - 16f)
            tappable(x, y, x + pw, y + ph, id) { host.setGfxPreset(p) }
        }
        c.restore()

        // Right: fine tuning.
        val t1 = easeOut(progress(0.09f, 0.35f))
        val rl = left + half + colGap
        c.save(); c.translate(0f, (1f - t1) * 30f)
        card(c, rl, top, right, bottom, ALLY, t1)
        text(c, "FINE TUNING", rl + 12f, top + 22f, 13f, TEXT)
        val rows = 5
        val rh = ((bottom - top - 44f) / rows).coerceAtMost(46f)
        fun row(i: Int, label: String, value: String, on: Boolean, id: String, tap: () -> Unit) {
            val y = top + 34f + i * rh
            val l = rl + 12f; val r = right - 12f
            val shape = plate(l, y, r, y + rh - 6f, 8f)
            c.drawPath(shape, fill(alpha(INK, 0.75f)))
            c.drawPath(shape, line(if (on) ALLY else alpha(Color.WHITE, 0.16f), 1.3f))
            text(c, label, l + 12f, y + (rh - 6f) * 0.62f, 12f, TEXT, LEFT, (r - l) * 0.55f)
            text(c, value, r - 12f, y + (rh - 6f) * 0.62f, 12f, if (on) GOLD else MUTED, RIGHT, (r - l) * 0.4f)
            tappable(l, y, r, y + rh - 6f, id) { tap() }
        }
        row(0, "SHADOWS", if (g.shadows) "ON" else "OFF", g.shadows, "gs") { g.shadows = !g.shadows; host.gfxChanged() }
        row(1, "GLOW (BLOOM)", if (g.bloom) "ON" else "OFF", g.bloom, "gb") { g.bloom = !g.bloom; host.gfxChanged() }
        row(2, "3D RESOLUTION", "${Math.round(g.resolution * 100)}%", g.resolution >= 0.99f, "gr") {
            g.resolution = com.xcluice.dieforwin.engine.GraphicsConfig.nextResolution(g.resolution); host.gfxChanged()
        }
        row(3, "FPS LIMIT", if (g.fpsCap == 0) "MAX" else "${g.fpsCap}", g.fpsCap == 0 || g.fpsCap >= 60, "gf") {
            g.fpsCap = com.xcluice.dieforwin.engine.GraphicsConfig.nextFpsCap(g.fpsCap); host.gfxChanged()
        }
        row(4, "ANIMATIONS", if (g.animations) "ON" else "OFF", g.animations, "ga") {
            g.animations = !g.animations; host.gfxChanged()
        }
        c.restore()
    }

    private fun drawAimCard(c: Canvas, l: Float, t: Float, r: Float, b: Float, a: Float) {
        card(c, l, t, r, b, GOLD, a)
        text(c, "AIM SPEED", l + 12f, t + 22f, 13f, TEXT)

        val cx = (l + r) * 0.5f
        val cy = t + 100f
        val rad = minOf((r - l) * 0.34f, 56f)
        val sens = host.sensitivity
        val frac = ((sens - minSens) / (maxSens - minSens)).coerceIn(0f, 1f)
        val arc = RectF(cx - rad, cy - rad, cx + rad, cy + rad)
        c.drawArc(arc, 135f, 270f, false, line(alpha(Color.WHITE, 0.13f), 8f))
        c.drawArc(arc, 135f, 270f * frac * easeOut(progress(0.2f, 0.6f)), false, line(GOLD, 8f))
        for (i in 0..10) {
            val ang = ((135f + 27f * i) * PI / 180f).toFloat()
            c.drawLine(
                cx + cos(ang) * (rad + 7f), cy + sin(ang) * (rad + 7f),
                cx + cos(ang) * (rad + 11f), cy + sin(ang) * (rad + 11f),
                line(alpha(Color.WHITE, 0.28f), 1.4f)
            )
        }
        // A reticle chasing a target: it swings faster as the sensitivity goes up.
        val sweep = sin(age * (1.2f + sens * 2.2f))
        val tx = cx + sweep * rad * 0.48f
        val ty = cy - rad * 0.22f
        c.drawCircle(tx, ty, 8f, line(CRIMSON, 2f))
        c.drawLine(tx - 13f, ty, tx - 4f, ty, line(TEXT, 1.6f))
        c.drawLine(tx + 4f, ty, tx + 13f, ty, line(TEXT, 1.6f))
        c.drawLine(tx, ty - 13f, tx, ty - 4f, line(TEXT, 1.6f))
        c.drawLine(tx, ty + 4f, tx, ty + 13f, line(TEXT, 1.6f))
        text(c, "${Math.round(sens * 100f)}%", cx, cy + rad * 0.52f, 24f, GOLD, CENTER)

        val sy = b - 62f
        slider.set(l + 18f, sy - 10f, r - 18f, sy + 10f)
        c.drawLine(slider.left, sy, slider.right, sy, line(alpha(Color.WHITE, 0.18f), 6f))
        val knob = slider.left + (slider.right - slider.left) * frac
        c.drawLine(slider.left, sy, knob, sy, line(GOLD, 6f))
        c.drawCircle(knob, sy, if (sliding) 12f else 10f, fill(TEXT))
        c.drawCircle(knob, sy, 4f, fill(GOLD_DEEP))

        val third = (r - l - 24f - 12f) / 3f
        val by = b - 38f
        button(c, l + 12f, by, l + 12f + third, by + 28f, "-", false, "sens-") { nudge(-0.10f) }
        button(c, l + 18f + third, by, l + 18f + third * 2, by + 28f, "RESET", false, "sens0") {
            host.sensitivity = 1f
            host.saveSensitivity()
        }
        button(c, r - 12f - third, by, r - 12f, by + 28f, "+", false, "sens+") { nudge(0.10f) }
    }

    private fun drawBotCard(c: Canvas, l: Float, t: Float, r: Float, b: Float, a: Float) {
        card(c, l, t, r, b, CRIMSON, a)
        text(c, "BOT SKILL", l + 12f, t + 22f, 13f, TEXT)

        val options = listOf(Difficulty.AUTO, Difficulty.RECRUIT, Difficulty.VETERAN, Difficulty.COMMANDO)
        val tw = (r - l - 30f) / 2f
        val th = minOf((b - t - 118f) / 2f, 76f)
        val rank = host.rank
        options.forEachIndexed { i, d ->
            val x = l + 12f + (i % 2) * (tw + 6f)
            val y = t + 32f + (i / 2) * (th + 6f)
            val on = host.botSkill == d
            val id = "bot${d.name}"
            val grow = if (isPressed(id)) -2f else 0f
            val shape = plate(x - grow, y - grow, x + tw + grow, y + th + grow, 8f)
            c.drawPath(shape, fill(if (on) alpha(CRIMSON, 0.38f) else alpha(INK, 0.75f)))
            c.drawPath(
                plate(x - grow, y - grow, x + tw + grow, y + th + grow, 8f),
                line(if (on) alpha(GOLD, 0.65f + 0.35f * sin(age * 5f)) else alpha(Color.WHITE, 0.16f), if (on) 2.2f else 1f)
            )
            val ix = x + tw * 0.5f
            val iy = y + th * 0.40f
            val ink = if (on) TEXT else MUTED
            when (d) {
                Difficulty.AUTO -> badge.render(c, ix, iy, th * 0.62f, rank.insignia)
                Difficulty.RECRUIT -> chevrons(c, ix, iy, 1, ink)
                Difficulty.VETERAN -> chevrons(c, ix, iy, 3, ink)
                Difficulty.COMMANDO -> skull(c, ix, iy, th * 0.25f, ink, INK)
            }
            val name = if (d == Difficulty.AUTO) "MY RANK" else d.label
            text(c, name, ix, y + th - 7f, 9.5f, if (on) GOLD else MUTED, CENTER, tw - 8f)
            tappable(x, y, x + tw, y + th, id) { host.botSkill = d }
        }

        // Threat meter: ten segments that light up to the resolved bot skill.
        val threat = BotSkill.of(host.botSkill, rank.level).threat
        val my = b - 42f
        text(c, "THREAT", l + 12f, my - 7f, 9f, MUTED)
        text(c, "${Math.round(threat * 100f)}%", r - 12f, my - 7f, 11f, GOLD, RIGHT)
        val seg = (r - l - 24f) / 10f
        val lit = Math.round(threat * 10f * easeOut(progress(0.3f, 0.7f))).coerceAtLeast(1)
        for (i in 0 until 10) {
            val color = if (i < lit) {
                if (i < 4) ALLY else if (i < 7) GOLD else CRIMSON
            } else alpha(Color.WHITE, 0.10f)
            c.drawRect(l + 12f + i * seg, my, l + 12f + (i + 1) * seg - 3f, my + 12f, fill(color))
        }
        val note = if (host.botSkill == Difficulty.AUTO) "LVL ${rank.level} ${rank.title}" else "LOCKED TO ${host.botSkill.label}"
        text(c, note, (l + r) * 0.5f, b - 11f, 9.5f, TEXT, CENTER, r - l - 20f)
    }

    private fun chevrons(c: Canvas, cx: Float, cy: Float, n: Int, color: Int) {
        for (i in 0 until n) {
            val y = cy - (n - 1) * 4.5f + i * 9f
            c.drawLine(cx - 13f, y + 4f, cx, y - 4f, line(color, 3.6f))
            c.drawLine(cx, y - 4f, cx + 13f, y + 4f, line(color, 3.6f))
        }
    }

    private fun drawViewSoundCard(c: Canvas, l: Float, t: Float, r: Float, b: Float, a: Float) {
        card(c, l, t, r, b, ALLY, a)
        text(c, "VIEW & SOUND", l + 12f, t + 22f, 13f, TEXT, LEFT, r - l - 24f)
        val mid = t + 30f + (b - t - 40f) * 0.5f
        drawCameraTile(c, l + 10f, t + 32f, r - 10f, mid - 3f)
        drawSoundTile(c, l + 10f, mid + 3f, r - 10f, b - 10f)
    }

    private fun tile(c: Canvas, l: Float, t: Float, r: Float, b: Float, on: Boolean, id: String) {
        val inset = if (isPressed(id)) 2f else 0f
        c.drawPath(plate(l + inset, t + inset, r - inset, b - inset, 8f), fill(alpha(INK, 0.75f)))
        c.drawPath(plate(l + inset, t + inset, r - inset, b - inset, 8f), line(if (on) ALLY else alpha(Color.WHITE, 0.16f), 1.4f))
    }

    private fun drawCameraTile(c: Canvas, l: Float, t: Float, r: Float, b: Float) {
        tile(c, l, t, r, b, true, "cam")
        val cx = (l + r) * 0.5f
        val artBottom = b - 24f
        c.save()
        c.clipRect(l + 4f, t + 4f, r - 4f, artBottom)
        // Little scene: horizon, then either the gun in hand or the soldier from behind.
        val horizon = t + (artBottom - t) * 0.55f
        c.drawRect(l + 4f, t + 4f, r - 4f, horizon, gradient(l, t, l, horizon, Color.rgb(44, 66, 92), Color.rgb(138, 128, 112)))
        c.drawRect(l + 4f, horizon, r - 4f, artBottom, fill(Color.rgb(72, 62, 50)))
        val bob = sin(age * 5f) * 1.6f
        if (host.firstPerson) {
            c.save()
            c.rotate(-24f, cx + 16f, artBottom - 6f)
            weaponSilhouette(c, cx + 16f, artBottom - 8f + bob, 74f, 0, INK)
            c.restore()
            c.drawCircle(cx, horizon - 6f, 5f, line(TEXT, 1.4f))
        } else {
            val sx = cx - 8f
            val foot = artBottom - 2f
            c.drawCircle(sx, foot - 40f + bob, 7f, fill(INK))
            c.drawRect(sx - 9f, foot - 33f + bob, sx + 9f, foot - 14f + bob, fill(INK))
            c.drawLine(sx - 4f, foot - 15f, sx - 6f - bob * 2, foot, line(INK, 6f))
            c.drawLine(sx + 4f, foot - 15f, sx + 6f + bob * 2, foot, line(INK, 6f))
            weaponSilhouette(c, sx + 16f, foot - 24f + bob, 30f, 0, INK)
        }
        c.restore()
        text(c, if (host.firstPerson) "1ST PERSON" else "3RD PERSON", cx, b - 8f, 11f, TEXT, CENTER, r - l - 10f)
        tappable(l, t, r, b, "cam") { host.firstPerson = !host.firstPerson }
    }

    private fun drawSoundTile(c: Canvas, l: Float, t: Float, r: Float, b: Float) {
        val on = !host.muted
        tile(c, l, t, r, b, on, "sfx")
        val cx = (l + r) * 0.5f
        val cy = t + (b - t - 22f) * 0.5f + 2f
        val color = if (on) TEXT else MUTED
        val sx = cx - 14f
        c.drawRect(sx - 12f, cy - 7f, sx - 3f, cy + 7f, fill(color))
        path.reset()
        path.moveTo(sx - 4f, cy - 7f); path.lineTo(sx + 9f, cy - 18f); path.lineTo(sx + 9f, cy + 18f); path.lineTo(sx - 4f, cy + 7f); path.close()
        c.drawPath(path, fill(color))
        if (on) {
            for (i in 0 until 3) {
                val pulse = (age * 1.6f + (2 - i) * 0.33f) % 1f
                val rr = 8f + i * 9f
                c.drawArc(sx + 10f - rr, cy - rr, sx + 10f + rr, cy + rr, -45f, 90f, false, line(alpha(ALLY, 0.35f + 0.65f * pulse), 3f))
            }
        } else {
            c.drawLine(sx + 17f, cy - 9f, sx + 35f, cy + 9f, line(CRIMSON, 4f))
            c.drawLine(sx + 35f, cy - 9f, sx + 17f, cy + 9f, line(CRIMSON, 4f))
        }
        text(c, if (on) "SOUND ON" else "SOUND OFF", cx, b - 8f, 11f, color, CENTER)
        tappable(l, t, r, b, "sfx") { host.muted = !host.muted }
    }

    private fun drawControlsCard(c: Canvas, l: Float, t: Float, r: Float, b: Float, a: Float) {
        card(c, l, t, r, b, SILVER, a)
        text(c, "CONTROLS", l + 12f, t + 22f, 13f, TEXT)
        text(c, if (host.customHud) "CUSTOM" else "DEFAULT", r - 12f, t + 22f, 9.5f, GOLD, RIGHT)

        // Miniature phone showing where every control sits right now.
        val pw = r - l - 20f
        val ph = minOf(pw * 0.44f, (b - t - 166f).coerceAtLeast(48f))
        val px = l + 10f
        val py = t + 32f
        c.drawRoundRect(px, py, px + pw, py + ph, 10f, 10f, fill(INK))
        c.drawRoundRect(px, py, px + pw, py + ph, 10f, 10f, line(alpha(Color.WHITE, 0.45f), 1.6f))
        host.hudLayout().forEachIndexed { i, p ->
            val bx = px + p[0] * pw
            val by = py + p[1] * ph
            val rad = (p[2] * pw).coerceAtLeast(3f)
            val blink = ((age * 2.2f).toInt() % 10) == i % 10
            c.drawCircle(bx, by, rad, fill(alpha(if (blink) GOLD else SILVER, if (blink) 0.85f else 0.22f)))
            c.drawCircle(bx, by, rad, line(if (blink) GOLD else alpha(SILVER, 0.8f), 1f))
            if (i == 0) { // joystick: a thumb that circles
                c.drawCircle(bx + cos(age * 2.4f) * rad * 0.45f, by + sin(age * 2.4f) * rad * 0.45f, rad * 0.38f, fill(TEXT))
            }
        }
        paint.style = Paint.Style.FILL
        val lockNote = if (host.sprintLockEnabled) "Slide stick up to lock sprint" else "Sprint lock disabled"
        text(c, lockNote, (l + r) * 0.5f, py + ph + 16f, 9f, MUTED, CENTER, pw)

        val lockLabel = if (host.sprintLockEnabled) "LOCK SPRINT: ON" else "LOCK SPRINT: OFF"
        button(c, l + 12f, b - 114f, r - 12f, b - 82f, lockLabel, host.sprintLockEnabled, "sprintlock") {
            host.sprintLockEnabled = !host.sprintLockEnabled
        }
        button(c, l + 12f, b - 76f, r - 12f, b - 44f, "EDIT LAYOUT", true, "edit") { host.editHud() }
        button(c, l + 12f, b - 38f, r - 12f, b - 10f, "RESET LAYOUT", false, "resethud") { host.resetHud() }
    }
}
