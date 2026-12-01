package com.xcluice.dieforwin.ui

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import com.xcluice.dieforwin.R
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.MatchPhase
import kotlin.math.*

class HudView(
    context: Context,
    private val world: GameWorld,
    private val onPauseClick: () -> Unit,
    private val onMuteToggle: () -> Boolean
) : View(context) {

    private val dp = resources.displayMetrics.density
    private val codGold = Color.rgb(244, 200, 66)
    private val offWhite = Color.rgb(242, 245, 248)
    private val mutedSlate = Color.rgb(168, 176, 186)
    private val glassPanel = Color.argb(138, 10, 14, 19)
    private val btnGlass = Color.argb(92, 12, 16, 22)
    private val btnRim = Color.argb(155, 238, 242, 248)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = offWhite
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val iconFire: Drawable? = loadVector(R.drawable.ic_hud_fire)
    private val iconScope: Drawable? = loadVector(R.drawable.ic_hud_scope)
    private val iconJump: Drawable? = loadVector(R.drawable.ic_hud_jump)
    private val iconCrouch: Drawable? = loadVector(R.drawable.ic_hud_crouch)
    private val iconMelee: Drawable? = loadVector(R.drawable.ic_hud_melee)
    private val iconGrenade: Drawable? = loadVector(R.drawable.ic_hud_grenade)
    private val iconReload: Drawable? = loadVector(R.drawable.ic_hud_reload)
    private val iconSwap: Drawable? = loadVector(R.drawable.ic_hud_swap)
    private val iconPause: Drawable? = loadVector(R.drawable.ic_hud_pause)
    private val iconSfxOn: Drawable? = loadVector(R.drawable.ic_hud_sfx_on)
    private val iconSfxOff: Drawable? = loadVector(R.drawable.ic_hud_sfx_off)

    private fun loadVector(resId: Int): Drawable? =
        resources.getDrawable(resId, context.theme)?.mutate()

    private var movePointerId = -1
    private var moveOriginX = 0f
    private var moveOriginY = 0f
    private var moveThumbX = 0f
    private var moveThumbY = 0f

    private var lookPointerId = -1
    private var lastLookX = 0f
    private var lastLookY = 0f

    private var firePointerId = -1
    private var lastFireLookX = 0f
    private var lastFireLookY = 0f

    private var muted = false

    private data class ActionBtn(
        val id: String,
        var cx: Float = 0f,
        var cy: Float = 0f,
        var radius: Float = 0f,
        var pressed: Boolean = false
    )

    private val btnFire = ActionBtn("fire")
    private val btnScope = ActionBtn("scope")
    private val btnJump = ActionBtn("jump")
    private val btnCrouch = ActionBtn("crouch")
    private val btnMelee = ActionBtn("melee")
    private val btnGrenade = ActionBtn("grenade")
    private val btnReload = ActionBtn("reload")
    private val btnSwap = ActionBtn("swap")
    private val btnPause = ActionBtn("pause")
    private val btnMute = ActionBtn("mute")

    private val allButtons = listOf(
        btnFire, btnScope, btnJump, btnCrouch, btnMelee, btnGrenade, btnReload, btnSwap, btnPause, btnMute
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val rMain = 43f * dp
        val rMed = 27f * dp
        val rSmall = 22f * dp

        btnFire.apply { cx = w - 82f * dp; cy = h - 94f * dp; radius = rMain }
        btnScope.apply { cx = w - 160f * dp; cy = h - 152f * dp; radius = rMed }
        btnJump.apply { cx = w - 58f * dp; cy = h - 188f * dp; radius = rMed }
        btnCrouch.apply { cx = w - 156f * dp; cy = h - 72f * dp; radius = rSmall }
        btnMelee.apply { cx = w - 216f * dp; cy = h - 98f * dp; radius = rSmall }
        btnGrenade.apply { cx = w - 218f * dp; cy = h - 164f * dp; radius = rSmall }
        btnReload.apply { cx = w - 114f * dp; cy = h - 226f * dp; radius = rSmall }
        btnSwap.apply { cx = w - 180f * dp; cy = h - 226f * dp; radius = rSmall }

        btnPause.apply { cx = w - 32f * dp; cy = 30f * dp; radius = 19f * dp }
        btnMute.apply { cx = w - 80f * dp; cy = 30f * dp; radius = 19f * dp }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (world.phase != MatchPhase.PLAYING) return false

        val action = event.actionMasked
        val idx = event.actionIndex
        val pid = event.getPointerId(idx)
        val px = event.getX(idx)
        val py = event.getY(idx)

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val hitBtn = findButton(px, py)
                if (hitBtn != null) {
                    hitBtn.pressed = true
                    when (hitBtn.id) {
                        "fire" -> {
                            firePointerId = pid
                            lastFireLookX = px
                            lastFireLookY = py
                            world.input.firing = true
                        }
                        "scope" -> world.input.aiming = !world.input.aiming
                        "jump" -> world.input.jumpRequested = true
                        "crouch" -> world.input.crouching = !world.input.crouching
                        "melee" -> world.input.meleeRequested = true
                        "grenade" -> world.input.grenadeRequested = true
                        "reload" -> world.input.reloadRequested = true
                        "swap" -> world.input.swapRequested = true
                        "pause" -> onPauseClick()
                        "mute" -> muted = onMuteToggle()
                    }
                    invalidate()
                    return true
                }

                if (px < width * 0.42f && movePointerId == -1) {
                    movePointerId = pid
                    moveOriginX = px.coerceIn(72f * dp, width * 0.36f)
                    moveOriginY = py.coerceIn(height * 0.35f, height - 72f * dp)
                    moveThumbX = moveOriginX
                    moveThumbY = moveOriginY
                } else if (lookPointerId == -1) {
                    lookPointerId = pid
                    lastLookX = px
                    lastLookY = py
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val maxJoy = 56f * dp
                val sens = 0.0046f
                for (i in 0 until event.pointerCount) {
                    val id = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (id == movePointerId) {
                        val dx = x - moveOriginX
                        val dy = y - moveOriginY
                        val dist = sqrt(dx * dx + dy * dy)
                        val clamped = min(dist, maxJoy)
                        val nx = if (dist > 1f) dx / dist else 0f
                        val ny = if (dist > 1f) dy / dist else 0f
                        moveThumbX = moveOriginX + nx * clamped
                        moveThumbY = moveOriginY + ny * clamped
                        world.input.moveX = (nx * (clamped / maxJoy)).coerceIn(-1f, 1f)
                        world.input.moveY = (-ny * (clamped / maxJoy)).coerceIn(-1f, 1f)
                    } else if (id == lookPointerId) {
                        world.input.addLookDelta((x - lastLookX) * sens, (y - lastLookY) * sens)
                        lastLookX = x
                        lastLookY = y
                    } else if (id == firePointerId) {
                        world.input.addLookDelta((x - lastFireLookX) * sens, (y - lastFireLookY) * sens)
                        lastFireLookX = x
                        lastFireLookY = y
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                if (pid == movePointerId) {
                    movePointerId = -1
                    world.input.moveX = 0f
                    world.input.moveY = 0f
                }
                if (pid == lookPointerId) lookPointerId = -1
                if (pid == firePointerId) {
                    firePointerId = -1
                    world.input.firing = false
                    btnFire.pressed = false
                }
                for (b in allButtons) {
                    if (b.id != "fire") b.pressed = false
                }
            }
        }
        invalidate()
        return true
    }

    private fun findButton(x: Float, y: Float): ActionBtn? {
        for (b in allButtons) {
            val dx = x - b.cx; val dy = y - b.cy
            if (dx * dx + dy * dy <= (b.radius * 1.15f) * (b.radius * 1.15f)) return b
        }
        return null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (world.phase != MatchPhase.PLAYING) return

        val p = world.player
        val w = width.toFloat()
        val h = height.toFloat()

        if (p.alive && p.aiming && p.activeWeapon.type.isSniperScope) {
            drawSniperScope(canvas, w, h)
        } else if (p.alive) {
            drawCrosshair(canvas, w * 0.5f, h * 0.5f, p.aiming, p.crouching)
        }

        if (world.hitMarkerTimer > 0f) {
            drawHitMarker(canvas, w * 0.5f, h * 0.5f, world.hitMarkerKill)
        }

        if (world.damageVignette > 0.02f) {
            val a = (world.damageVignette * 145f).toInt().coerceIn(0, 160)
            strokePaint.color = Color.argb(a, 208, 48, 38)
            strokePaint.strokeWidth = 22f * dp
            canvas.drawRect(0f, 0f, w, h, strokePaint)
        }

        drawMinimap(canvas, 16f * dp, 14f * dp, 90f * dp)
        drawTopBar(canvas, w)
        drawKillFeed(canvas, w - 16f * dp, 62f * dp)
        drawBottomStatus(canvas, w, h)
        drawJoystick(canvas, h)
        drawActionButtons(canvas)

        if (!p.alive) {
            fillPaint.color = Color.argb(180, 10, 13, 17)
            canvas.drawRect(w * 0.5f - 140f * dp, h * 0.42f, w * 0.5f + 140f * dp, h * 0.58f, fillPaint)
            strokePaint.color = codGold
            strokePaint.strokeWidth = 1.5f * dp
            canvas.drawRect(w * 0.5f - 140f * dp, h * 0.42f, w * 0.5f + 140f * dp, h * 0.58f, strokePaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 18f * dp
            textPaint.color = offWhite
            canvas.drawText("ELIMINATED", w * 0.5f, h * 0.49f, textPaint)
            textPaint.textSize = 12.5f * dp
            textPaint.color = codGold
            val sub = if (world.isLanClientMode) "WAITING FOR RESPAWN..." else "RESPAWNING IN ${String.format("%.1f", p.respawnTimer)}s"
            canvas.drawText(sub, w * 0.5f, h * 0.54f, textPaint)
        }
    }

    private fun drawCrosshair(c: Canvas, cx: Float, cy: Float, aiming: Boolean, crouching: Boolean) {
        val gap = (if (aiming) 4.5f else if (crouching) 7.5f else 11.5f) * dp
        val len = 7.5f * dp
        strokePaint.color = Color.argb(235, 245, 248, 250)
        strokePaint.strokeWidth = 1.6f * dp
        c.drawLine(cx - gap - len, cy, cx - gap, cy, strokePaint)
        c.drawLine(cx + gap, cy, cx + gap + len, cy, strokePaint)
        c.drawLine(cx, cy - gap - len, cx, cy - gap, strokePaint)
        c.drawLine(cx, cy + gap, cx, cy + gap + len, strokePaint)
        fillPaint.color = codGold
        c.drawCircle(cx, cy, 1.8f * dp, fillPaint)
    }

    private fun drawSniperScope(c: Canvas, w: Float, h: Float) {
        val cx = w * 0.5f; val cy = h * 0.5f
        val r = min(w, h) * 0.41f
        val path = Path().apply {
            addRect(0f, 0f, w, h, Path.Direction.CW)
            addCircle(cx, cy, r, Path.Direction.CCW)
        }
        fillPaint.color = Color.argb(240, 8, 10, 12)
        c.drawPath(path, fillPaint)

        strokePaint.color = Color.argb(210, 232, 236, 242)
        strokePaint.strokeWidth = 1.1f * dp
        c.drawCircle(cx, cy, r, strokePaint)
        c.drawLine(cx - r, cy, cx + r, cy, strokePaint)
        c.drawLine(cx, cy - r, cx, cy + r, strokePaint)
        for (i in 1..3) {
            val d = i * r * 0.22f
            c.drawLine(cx - 6f * dp, cy + d, cx + 6f * dp, cy + d, strokePaint)
            c.drawLine(cx + d, cy - 5f * dp, cx + d, cy + 5f * dp, strokePaint)
            c.drawLine(cx - d, cy - 5f * dp, cx - d, cy + 5f * dp, strokePaint)
        }
        fillPaint.color = codGold
        c.drawCircle(cx, cy, 2.4f * dp, fillPaint)
    }

    private fun drawHitMarker(c: Canvas, cx: Float, cy: Float, isKill: Boolean) {
        val g = 5.5f * dp
        val s = 14f * dp
        strokePaint.color = if (isKill) Color.rgb(235, 68, 54) else offWhite
        strokePaint.strokeWidth = (if (isKill) 2.6f else 1.8f) * dp
        c.drawLine(cx - s, cy - s, cx - g, cy - g, strokePaint)
        c.drawLine(cx + g, cy - g, cx + s, cy - s, strokePaint)
        c.drawLine(cx - s, cy + s, cx - g, cy + g, strokePaint)
        c.drawLine(cx + g, cy + g, cx + s, cy + s, strokePaint)
    }

    private fun drawMinimap(c: Canvas, left: Float, top: Float, size: Float) {
        fillPaint.color = glassPanel
        c.drawRect(left, top, left + size, top + size, fillPaint)
        strokePaint.color = Color.argb(115, 240, 244, 248)
        strokePaint.strokeWidth = 1.0f * dp
        c.drawRect(left, top, left + size, top + size, strokePaint)

        val cx = left + size * 0.5f
        val cy = top + size * 0.5f
        val scale = (size * 0.45f) / world.map.halfSize

        for (i in 1 until world.soldiers.size) {
            val b = world.soldiers[i]
            if (!b.alive) continue
            val bx = (cx + b.pos.x * scale).coerceIn(left + 4f * dp, left + size - 4f * dp)
            val by = (cy + b.pos.z * scale).coerceIn(top + 4f * dp, top + size - 4f * dp)
            fillPaint.color = if (b.isRemoteHuman) codGold else Color.rgb(225, 76, 62)
            c.drawCircle(bx, by, if (b.isRemoteHuman) 3.4f * dp else 2.5f * dp, fillPaint)
        }

        val p = world.player
        val px = (cx + p.pos.x * scale).coerceIn(left + 4f * dp, left + size - 4f * dp)
        val py = (cy + p.pos.z * scale).coerceIn(top + 4f * dp, top + size - 4f * dp)
        fillPaint.color = offWhite
        c.drawCircle(px, py, 3.2f * dp, fillPaint)
        strokePaint.color = codGold
        strokePaint.strokeWidth = 1.6f * dp
        c.drawLine(px, py, px - sin(p.yaw) * 8f * dp, py - cos(p.yaw) * 8f * dp, strokePaint)
    }

    private fun drawTopBar(c: Canvas, w: Float) {
        val barW = 240f * dp
        val barH = 30f * dp
        val left = (w - barW) * 0.5f
        val top = 12f * dp
        fillPaint.color = glassPanel
        c.drawRect(left, top, left + barW, top + barH, fillPaint)
        fillPaint.color = codGold
        c.drawRect(left, top, left + barW, top + 2f * dp, fillPaint)

        val mins = (world.matchTimeRemaining / 60f).toInt()
        val secs = (world.matchTimeRemaining % 60f).toInt()
        val timeStr = String.format("%d:%02d", mins, secs)

        textPaint.textSize = 12.5f * dp
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = codGold
        c.drawText("KILLS ${world.player.kills}/${world.killTarget}", left + 12f * dp, top + 20f * dp, textPaint)

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = offWhite
        c.drawText("${world.map.arenaType.displayName}  $timeStr", left + barW - 12f * dp, top + 20f * dp, textPaint)

        val banner = world.lanBannerText
        if (banner.isNotEmpty()) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 10f * dp
            textPaint.color = mutedSlate
            c.drawText(banner, w * 0.5f, top + barH + 14f * dp, textPaint)
        }
    }

    private fun drawKillFeed(c: Canvas, right: Float, top: Float) {
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.textSize = 11f * dp
        var y = top
        for (entry in world.killFeed.take(4)) {
            textPaint.color = if (entry.highlight) codGold else mutedSlate
            c.drawText(entry.text, right, y, textPaint)
            y += 15f * dp
        }
    }

    private fun drawBottomStatus(c: Canvas, w: Float, h: Float) {
        val p = world.player
        val panelW = 236f * dp
        val panelH = 48f * dp
        val left = (w - panelW) * 0.5f
        val top = h - panelH - 12f * dp

        fillPaint.color = glassPanel
        c.drawRect(left, top, left + panelW, top + panelH, fillPaint)
        strokePaint.color = Color.argb(85, 240, 244, 248)
        strokePaint.strokeWidth = 0.9f * dp
        c.drawRect(left, top, left + panelW, top + panelH, strokePaint)

        val hpBarL = left + 10f * dp
        val hpBarT = top + 8f * dp
        val hpBarW = panelW - 20f * dp
        val hpBarH = 5.5f * dp
        fillPaint.color = Color.argb(110, 70, 76, 84)
        c.drawRect(hpBarL, hpBarT, hpBarL + hpBarW, hpBarT + hpBarH, fillPaint)
        val hpFrac = (p.hp / p.maxHp).coerceIn(0f, 1f)
        fillPaint.color = if (hpFrac > 0.35f) offWhite else Color.rgb(232, 68, 56)
        c.drawRect(hpBarL, hpBarT, hpBarL + hpBarW * hpFrac, hpBarT + hpBarH, fillPaint)

        val slot = p.activeWeapon
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = 11f * dp
        textPaint.color = if (p.reloadTimer > 0f) codGold else mutedSlate
        val statusLabel = if (p.reloadTimer > 0f) "RELOADING..." else slot.type.displayName
        c.drawText(statusLabel, hpBarL, top + 34f * dp, textPaint)

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.textSize = 15.5f * dp
        textPaint.color = offWhite
        c.drawText("${slot.ammoInMag} / ${slot.ammoReserve}", left + panelW - 10f * dp, top + 35f * dp, textPaint)
    }

    private fun drawJoystick(c: Canvas, h: Float) {
        val baseX = if (movePointerId != -1) moveOriginX else 92f * dp
        val baseY = if (movePointerId != -1) moveOriginY else h - 92f * dp
        val thumbX = if (movePointerId != -1) moveThumbX else baseX
        val thumbY = if (movePointerId != -1) moveThumbY else baseY

        fillPaint.color = Color.argb(52, 12, 16, 22)
        c.drawCircle(baseX, baseY, 52f * dp, fillPaint)
        strokePaint.color = Color.argb(110, 235, 240, 245)
        strokePaint.strokeWidth = 1.1f * dp
        c.drawCircle(baseX, baseY, 52f * dp, strokePaint)

        fillPaint.color = if (movePointerId != -1) Color.argb(200, 244, 200, 66) else Color.argb(135, 238, 242, 246)
        c.drawCircle(thumbX, thumbY, 18f * dp, fillPaint)
    }

    private fun iconForButton(id: String): Drawable? = when (id) {
        "fire" -> iconFire
        "scope" -> iconScope
        "jump" -> iconJump
        "crouch" -> iconCrouch
        "melee" -> iconMelee
        "grenade" -> iconGrenade
        "reload" -> iconReload
        "swap" -> iconSwap
        "pause" -> iconPause
        "mute" -> if (muted) iconSfxOff else iconSfxOn
        else -> null
    }

    private fun drawActionButtons(c: Canvas) {
        val p = world.player
        for (b in allButtons) {
            val active = b.pressed
                || (b.id == "scope" && p.aiming)
                || (b.id == "crouch" && p.crouching)
                || (b.id == "mute" && muted)
                || (b.id == "reload" && p.reloadTimer > 0f)

            fillPaint.color = when {
                b.id == "fire" && active -> Color.argb(195, 244, 200, 66)
                b.id == "fire" -> Color.argb(118, 244, 200, 66)
                active -> Color.argb(95, 244, 200, 66)
                else -> btnGlass
            }
            c.drawCircle(b.cx, b.cy, b.radius, fillPaint)

            strokePaint.color = when {
                b.id == "fire" -> codGold
                active -> codGold
                else -> btnRim
            }
            strokePaint.strokeWidth = (if (b.id == "fire") 2.0f else if (active) 1.8f else 1.1f) * dp
            c.drawCircle(b.cx, b.cy, b.radius, strokePaint)

            if (b.id == "fire") {
                strokePaint.color = Color.argb(120, 245, 248, 250)
                strokePaint.strokeWidth = 0.9f * dp
                c.drawCircle(b.cx, b.cy, b.radius + 3.5f * dp, strokePaint)
            }

            val icon = iconForButton(b.id)
            if (icon != null) {
                val pressScale = if (b.pressed) 0.88f else 1.0f
                val iconRatio = when (b.id) {
                    "fire" -> 0.70f
                    "pause", "mute" -> 0.62f
                    else -> 0.66f
                }
                val half = (b.radius * iconRatio * pressScale).toInt()
                val left = (b.cx - half).toInt()
                val top = (b.cy - half).toInt()
                val right = (b.cx + half).toInt()
                val bottom = (b.cy + half).toInt()

                c.save()
                if (b.id == "reload" && p.reloadTimer > 0f) {
                    val spinDeg = ((System.currentTimeMillis() % 900L) / 900f) * 360f
                    c.rotate(spinDeg, b.cx, b.cy)
                }
                icon.alpha = if (b.id == "grenade" && p.grenades <= 0) 105 else 245
                icon.setBounds(left, top, right, bottom)
                icon.draw(c)
                c.restore()
            }

            if (b.id == "grenade") {
                val badgeR = 8f * dp
                val bx = b.cx + b.radius * 0.68f
                val by = b.cy + b.radius * 0.68f
                fillPaint.color = if (p.grenades > 0) codGold else Color.rgb(65, 72, 80)
                c.drawCircle(bx, by, badgeR, fillPaint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.textSize = 9.5f * dp
                textPaint.color = Color.rgb(12, 15, 19)
                c.drawText("${p.grenades}", bx, by + textPaint.textSize * 0.35f, textPaint)
            }
        }
    }
}
