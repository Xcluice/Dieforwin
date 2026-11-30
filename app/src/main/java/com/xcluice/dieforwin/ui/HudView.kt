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
    private val accentAmber = Color.rgb(200, 122, 59)
    private val offWhite = Color.rgb(234, 236, 239)
    private val mutedSlate = Color.rgb(142, 150, 162)
    private val darkPanel = Color.argb(198, 18, 21, 25)
    private val borderGray = Color.argb(145, 130, 138, 150)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = offWhite
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    // Pre-loaded realistic multi-layered Android VectorDrawable (SVG) icons for all HUD controls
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
        val rMain = 42f * dp
        val rMed = 28f * dp
        val rSmall = 23f * dp

        btnFire.apply { cx = w - 82f * dp; cy = h - 92f * dp; radius = rMain }
        btnScope.apply { cx = w - 158f * dp; cy = h - 154f * dp; radius = rMed }
        btnJump.apply { cx = w - 64f * dp; cy = h - 186f * dp; radius = rMed }
        btnCrouch.apply { cx = w - 160f * dp; cy = h - 76f * dp; radius = rSmall }
        btnMelee.apply { cx = w - 220f * dp; cy = h - 102f * dp; radius = rSmall }
        btnGrenade.apply { cx = w - 218f * dp; cy = h - 168f * dp; radius = rSmall }
        btnReload.apply { cx = w - 118f * dp; cy = h - 228f * dp; radius = rSmall }
        btnSwap.apply { cx = w - 186f * dp; cy = h - 228f * dp; radius = rSmall }

        btnPause.apply { cx = w - 34f * dp; cy = 32f * dp; radius = 20f * dp }
        btnMute.apply { cx = w - 84f * dp; cy = 32f * dp; radius = 20f * dp }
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
            strokePaint.color = Color.argb(a, 195, 58, 42)
            strokePaint.strokeWidth = 22f * dp
            canvas.drawRect(0f, 0f, w, h, strokePaint)
        }

        drawMinimap(canvas, 16f * dp, 16f * dp, 92f * dp)
        drawTopBar(canvas, w)
        drawKillFeed(canvas, w - 16f * dp, 64f * dp)
        drawBottomStatus(canvas, w, h)
        drawJoystick(canvas, h)
        drawActionButtons(canvas)

        if (!p.alive) {
            fillPaint.color = Color.argb(170, 14, 16, 19)
            canvas.drawRoundRect(w * 0.5f - 140f * dp, h * 0.42f, w * 0.5f + 140f * dp, h * 0.58f, 12f * dp, 12f * dp, fillPaint)
            strokePaint.color = accentAmber
            strokePaint.strokeWidth = 1.5f * dp
            canvas.drawRoundRect(w * 0.5f - 140f * dp, h * 0.42f, w * 0.5f + 140f * dp, h * 0.58f, 12f * dp, 12f * dp, strokePaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 18f * dp
            textPaint.color = offWhite
            canvas.drawText("ELIMINATED", w * 0.5f, h * 0.49f, textPaint)
            textPaint.textSize = 13f * dp
            textPaint.color = accentAmber
            val sub = if (world.isLanClientMode) "WAITING FOR RESPAWN..." else "RESPAWNING IN ${String.format("%.1f", p.respawnTimer)}s"
            canvas.drawText(sub, w * 0.5f, h * 0.54f, textPaint)
        }
    }

    private fun drawCrosshair(c: Canvas, cx: Float, cy: Float, aiming: Boolean, crouching: Boolean) {
        val gap = (if (aiming) 5f else if (crouching) 8f else 12f) * dp
        val len = 8f * dp
        strokePaint.color = Color.argb(220, 234, 236, 239)
        strokePaint.strokeWidth = 1.8f * dp
        c.drawLine(cx - gap - len, cy, cx - gap, cy, strokePaint)
        c.drawLine(cx + gap, cy, cx + gap + len, cy, strokePaint)
        c.drawLine(cx, cy - gap - len, cx, cy - gap, strokePaint)
        c.drawLine(cx, cy + gap, cx, cy + gap + len, strokePaint)
        fillPaint.color = accentAmber
        c.drawCircle(cx, cy, 2.0f * dp, fillPaint)
    }

    private fun drawSniperScope(c: Canvas, w: Float, h: Float) {
        val cx = w * 0.5f; val cy = h * 0.5f
        val r = min(w, h) * 0.41f
        val path = Path().apply {
            addRect(0f, 0f, w, h, Path.Direction.CW)
            addCircle(cx, cy, r, Path.Direction.CCW)
        }
        fillPaint.color = Color.argb(238, 10, 12, 14)
        c.drawPath(path, fillPaint)

        strokePaint.color = Color.argb(200, 220, 225, 232)
        strokePaint.strokeWidth = 1.2f * dp
        c.drawCircle(cx, cy, r, strokePaint)
        c.drawLine(cx - r, cy, cx + r, cy, strokePaint)
        c.drawLine(cx, cy - r, cx, cy + r, strokePaint)
        for (i in 1..3) {
            val d = i * r * 0.22f
            c.drawLine(cx - 6f * dp, cy + d, cx + 6f * dp, cy + d, strokePaint)
            c.drawLine(cx + d, cy - 5f * dp, cx + d, cy + 5f * dp, strokePaint)
            c.drawLine(cx - d, cy - 5f * dp, cx - d, cy + 5f * dp, strokePaint)
        }
        fillPaint.color = accentAmber
        c.drawCircle(cx, cy, 2.6f * dp, fillPaint)
    }

    private fun drawHitMarker(c: Canvas, cx: Float, cy: Float, isKill: Boolean) {
        val g = 6f * dp
        val s = 14f * dp
        strokePaint.color = if (isKill) accentAmber else offWhite
        strokePaint.strokeWidth = (if (isKill) 2.6f else 1.8f) * dp
        c.drawLine(cx - s, cy - s, cx - g, cy - g, strokePaint)
        c.drawLine(cx + g, cy - g, cx + s, cy - s, strokePaint)
        c.drawLine(cx - s, cy + s, cx - g, cy + g, strokePaint)
        c.drawLine(cx + g, cy + g, cx + s, cy + s, strokePaint)
    }

    private fun drawMinimap(c: Canvas, left: Float, top: Float, size: Float) {
        fillPaint.color = darkPanel
        c.drawRoundRect(left, top, left + size, top + size, 8f * dp, 8f * dp, fillPaint)
        strokePaint.color = borderGray
        strokePaint.strokeWidth = 1.2f * dp
        c.drawRoundRect(left, top, left + size, top + size, 8f * dp, 8f * dp, strokePaint)

        val cx = left + size * 0.5f
        val cy = top + size * 0.5f
        val scale = (size * 0.45f) / world.map.halfSize

        fillPaint.color = Color.argb(120, 120, 130, 142)
        c.drawRect(cx - 7f * scale, cy - 6f * scale, cx + 7f * scale, cy + 6f * scale, fillPaint)
        c.drawRect(cx - 23f * scale, cy - 23f * scale, cx - 15f * scale, cy - 15f * scale, fillPaint)
        fillPaint.color = Color.argb(90, 90, 98, 108)
        c.drawRect(cx - 15f * scale, cy + 10f * scale, cx + 15f * scale, cy + 15f * scale, fillPaint)

        for (i in 1 until world.soldiers.size) {
            val b = world.soldiers[i]
            if (!b.alive) continue
            val bx = cx + b.pos.x * scale
            val by = cy + b.pos.z * scale
            fillPaint.color = accentAmber
            c.drawCircle(bx, by, if (b.isRemoteHuman) 3.4f * dp else 2.6f * dp, fillPaint)
        }

        val p = world.player
        val px = cx + p.pos.x * scale
        val py = cy + p.pos.z * scale
        fillPaint.color = offWhite
        c.drawCircle(px, py, 3.4f * dp, fillPaint)
        strokePaint.color = offWhite
        strokePaint.strokeWidth = 1.6f * dp
        c.drawLine(px, py, px - sin(p.yaw) * 8f * dp, py - cos(p.yaw) * 8f * dp, strokePaint)
    }

    private fun drawTopBar(c: Canvas, w: Float) {
        val barW = 232f * dp
        val barH = 34f * dp
        val left = (w - barW) * 0.5f
        val top = 12f * dp
        fillPaint.color = darkPanel
        c.drawRoundRect(left, top, left + barW, top + barH, 8f * dp, 8f * dp, fillPaint)
        strokePaint.color = borderGray
        strokePaint.strokeWidth = 1f * dp
        c.drawRoundRect(left, top, left + barW, top + barH, 8f * dp, 8f * dp, strokePaint)

        val mins = (world.matchTimeRemaining / 60f).toInt()
        val secs = (world.matchTimeRemaining % 60f).toInt()
        val timeStr = String.format("%d:%02d", mins, secs)

        textPaint.textSize = 13f * dp
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = accentAmber
        c.drawText("KILLS ${world.player.kills}/${world.killTarget}", left + 12f * dp, top + 22f * dp, textPaint)

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = offWhite
        c.drawText("OUTPOST  $timeStr", left + barW - 12f * dp, top + 22f * dp, textPaint)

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
            textPaint.color = if (entry.highlight) accentAmber else mutedSlate
            c.drawText(entry.text, right, y, textPaint)
            y += 16f * dp
        }
    }

    private fun drawBottomStatus(c: Canvas, w: Float, h: Float) {
        val p = world.player
        val panelW = 248f * dp
        val panelH = 54f * dp
        val left = (w - panelW) * 0.5f
        val top = h - panelH - 12f * dp

        fillPaint.color = darkPanel
        c.drawRoundRect(left, top, left + panelW, top + panelH, 10f * dp, 10f * dp, fillPaint)
        strokePaint.color = borderGray
        strokePaint.strokeWidth = 1f * dp
        c.drawRoundRect(left, top, left + panelW, top + panelH, 10f * dp, 10f * dp, strokePaint)

        val hpBarL = left + 12f * dp
        val hpBarT = top + 10f * dp
        val hpBarW = panelW - 24f * dp
        val hpBarH = 7f * dp
        fillPaint.color = Color.argb(120, 60, 66, 74)
        c.drawRoundRect(hpBarL, hpBarT, hpBarL + hpBarW, hpBarT + hpBarH, 3f * dp, 3f * dp, fillPaint)
        val hpFrac = (p.hp / p.maxHp).coerceIn(0f, 1f)
        fillPaint.color = if (hpFrac > 0.35f) offWhite else accentAmber
        c.drawRoundRect(hpBarL, hpBarT, hpBarL + hpBarW * hpFrac, hpBarT + hpBarH, 3f * dp, 3f * dp, fillPaint)

        val slot = p.activeWeapon
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = 11.5f * dp
        textPaint.color = mutedSlate
        val statusLabel = if (p.reloadTimer > 0f) "RELOADING..." else slot.type.displayName
        c.drawText(statusLabel, hpBarL, top + 39f * dp, textPaint)

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.textSize = 15f * dp
        textPaint.color = offWhite
        c.drawText("${slot.ammoInMag}/${slot.ammoReserve}   G:${p.grenades}", left + panelW - 12f * dp, top + 40f * dp, textPaint)
    }

    private fun drawJoystick(c: Canvas, h: Float) {
        val baseX = if (movePointerId != -1) moveOriginX else 94f * dp
        val baseY = if (movePointerId != -1) moveOriginY else h - 94f * dp
        val thumbX = if (movePointerId != -1) moveThumbX else baseX
        val thumbY = if (movePointerId != -1) moveThumbY else baseY

        fillPaint.color = Color.argb(95, 22, 26, 31)
        c.drawCircle(baseX, baseY, 54f * dp, fillPaint)
        strokePaint.color = Color.argb(145, 160, 168, 178)
        strokePaint.strokeWidth = 1.6f * dp
        c.drawCircle(baseX, baseY, 54f * dp, strokePaint)

        fillPaint.color = if (movePointerId != -1) Color.argb(215, 234, 236, 239) else Color.argb(140, 200, 206, 214)
        c.drawCircle(thumbX, thumbY, 21f * dp, fillPaint)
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

            // Outer dark halo shadow for clean contrast against 3D Outpost terrain
            fillPaint.color = Color.argb(105, 8, 10, 12)
            c.drawCircle(b.cx, b.cy + 1.5f * dp, b.radius + 1.5f * dp, fillPaint)

            // Button housing fill — dark tactical gunmetal (or rust-amber for Fire) so realistic metallic SVGs pop
            fillPaint.color = when {
                b.id == "fire" && active -> Color.argb(242, 208, 126, 60)
                b.id == "fire" -> Color.argb(218, 166, 92, 42)
                active -> Color.argb(232, 46, 33, 22)
                else -> darkPanel
            }
            c.drawCircle(b.cx, b.cy, b.radius, fillPaint)

            // Subtle machined inner bevel ring
            strokePaint.color = if (b.id == "fire") Color.argb(72, 255, 240, 220) else Color.argb(38, 255, 255, 255)
            strokePaint.strokeWidth = 1.0f * dp
            c.drawCircle(b.cx, b.cy, b.radius - 2.2f * dp, strokePaint)

            // Outer rim stroke
            strokePaint.color = when {
                b.id == "fire" -> offWhite
                active -> accentAmber
                else -> borderGray
            }
            strokePaint.strokeWidth = (if (b.id == "fire") 2.1f else if (active) 2.0f else 1.3f) * dp
            c.drawCircle(b.cx, b.cy, b.radius, strokePaint)

            // Draw realistic multi-layered VectorDrawable (SVG) icon
            val icon = iconForButton(b.id)
            if (icon != null) {
                val pressScale = if (b.pressed) 0.90f else 1.0f
                val iconRatio = when (b.id) {
                    "fire" -> 0.72f
                    "pause", "mute" -> 0.64f
                    else -> 0.68f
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
                icon.alpha = if (b.id == "grenade" && p.grenades <= 0) 110 else 255
                icon.setBounds(left, top, right, bottom)
                icon.draw(c)
                c.restore()
            }

            // Compact numeric badge for grenade count in bottom-right corner
            if (b.id == "grenade") {
                val badgeR = 8.2f * dp
                val bx = b.cx + b.radius * 0.66f
                val by = b.cy + b.radius * 0.66f
                fillPaint.color = if (p.grenades > 0) accentAmber else Color.rgb(62, 68, 76)
                c.drawCircle(bx, by, badgeR, fillPaint)
                strokePaint.color = Color.rgb(16, 19, 23)
                strokePaint.strokeWidth = 1.2f * dp
                c.drawCircle(bx, by, badgeR, strokePaint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.textSize = 9.5f * dp
                textPaint.color = offWhite
                c.drawText("${p.grenades}", bx, by + textPaint.textSize * 0.35f, textPaint)
            }
        }
    }
}
