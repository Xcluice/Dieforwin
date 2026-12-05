package com.xcluice.dieforwin.ui

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.xcluice.dieforwin.R
import com.xcluice.dieforwin.game.GameMode
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.MatchPhase
import com.xcluice.dieforwin.game.TDM_SCORE_LIMIT
import java.util.Locale
import kotlin.math.*

class HudView(
    context: Context,
    private val world: GameWorld,
    private val onPauseClick: () -> Unit,
    private val onMuteToggle: () -> Unit,
    private val isMuted: () -> Boolean
) : View(context) {

    private val dp = resources.displayMetrics.density
    private val codGold = Color.rgb(245, 200, 54)
    private val offWhite = Color.rgb(244, 246, 248)
    private val mutedSlate = Color.rgb(190, 198, 208)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bloodVignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var bloodVignetteW = 0f
    private var bloodVignetteH = 0f
    private val bloodSplatPath = Path()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = offWhite
        typeface = GameFont.bold(context)
        setShadowLayer(4f * dp, 0f, 1.5f * dp, Color.argb(215, 0, 0, 0))
    }

    private val iconFire: Drawable? = loadVector(R.drawable.ic_hud_fire)
    private val iconScope: Drawable? = loadVector(R.drawable.ic_hud_scope)
    private val iconJump: Drawable? = loadVector(R.drawable.ic_hud_jump)
    private val iconCrouch: Drawable? = loadVector(R.drawable.ic_hud_crouch)
    private val iconMelee: Drawable? = loadVector(R.drawable.ic_hud_melee)
    private val iconGrenade: Drawable? = loadVector(R.drawable.ic_hud_grenade)
    private val iconReload: Drawable? = loadVector(R.drawable.ic_hud_reload)
    private val iconPickupGun: Drawable? = loadVector(R.drawable.ic_hud_pickup_gun)
    private val iconStreak: Drawable? = loadVector(R.drawable.ic_hud_streak)
    private val iconPause: Drawable? = loadVector(R.drawable.ic_hud_pause)
    private val iconSfxOn: Drawable? = loadVector(R.drawable.ic_hud_sfx_on)
    private val iconSfxOff: Drawable? = loadVector(R.drawable.ic_hud_sfx_off)

    private fun loadVector(resId: Int): Drawable? =
        resources.getDrawable(resId, context.theme)?.mutate()

    @Volatile var cameraSensitivity: Float = 1.0f
    var editMode: Boolean = false
        set(value) {
            field = value
            selectedEditId = null
            dragEditPointerId = -1
            invalidate()
        }

    private var joyCenterX = 0f
    private var joyCenterY = 0f
    private val joyRadius get() = 50f * dp

    private var movePointerId = -1
    private var moveThumbX = 0f
    private var moveThumbY = 0f

    private var lookPointerId = -1
    private var lastLookX = 0f
    private var lastLookY = 0f

    private var firePointerId = -1
    private var lastFireLookX = 0f
    private var lastFireLookY = 0f
    /** True when the user manually tapped Scope; holding Fire auto-ADSes in CODM style otherwise. */
    private var manualScopeLocked = false

    // Per-pointer tap-only guard: supports simultaneous multi-finger button taps while rejecting swipes
    private data class PendingTap(
        val btn: ActionBtn?,
        val gunSlot: Int,
        val downX: Float,
        val downY: Float
    )
    private val pendingTaps = HashMap<Int, PendingTap>()

    private var gunBarCx = 0f
    private var gunBarCy = 0f
    private val gunBarW get() = 176f * dp
    private val gunBarH get() = 38f * dp

    private var dragEditPointerId = -1
    private var selectedEditId: String? = null
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f

    private val customNormPositions = mutableMapOf<String, Pair<Float, Float>>()

    private data class ActionBtn(
        val id: String,
        val label: String,
        var cx: Float = 0f,
        var cy: Float = 0f,
        var radius: Float = 0f,
        var pressed: Boolean = false
    )

    private val btnFire = ActionBtn("fire", "FIRE")
    private val btnScope = ActionBtn("scope", "SCOPE")
    private val btnJump = ActionBtn("jump", "JUMP")
    private val btnCrouch = ActionBtn("crouch", "CROUCH")
    private val btnMelee = ActionBtn("melee", "MELEE")
    private val btnGrenade = ActionBtn("grenade", "GRENADE")
    private val btnReload = ActionBtn("reload", "RELOAD")
    private val btnPickup = ActionBtn("pickup", "PICKUP")
    private val btnStreak = ActionBtn("streak", "STREAK")
    private val btnPause = ActionBtn("pause", "PAUSE")
    private val btnMute = ActionBtn("mute", "AUDIO")

    private val allButtons = listOf(
        btnFire, btnScope, btnJump, btnCrouch, btnMelee, btnGrenade, btnReload, btnPickup, btnStreak, btnPause, btnMute
    )

    private val customizableButtons = listOf(
        btnFire, btnScope, btnJump, btnCrouch, btnMelee, btnGrenade, btnReload, btnPickup, btnStreak
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyLayoutPositions(w, h)
    }

    private fun applyLayoutPositions(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val rMain = 42f * dp
        val rMed = 26f * dp
        val rSmall = 22f * dp

        btnFire.apply { cx = w - 80f * dp; cy = h - 92f * dp; radius = rMain }
        btnScope.apply { cx = w - 158f * dp; cy = h - 150f * dp; radius = rMed }
        btnJump.apply { cx = w - 56f * dp; cy = h - 186f * dp; radius = rMed }
        btnCrouch.apply { cx = w - 154f * dp; cy = h - 70f * dp; radius = rSmall }
        btnMelee.apply { cx = w - 214f * dp; cy = h - 96f * dp; radius = rSmall }
        btnGrenade.apply { cx = w - 216f * dp; cy = h - 162f * dp; radius = rSmall }
        btnReload.apply { cx = w - 112f * dp; cy = h - 224f * dp; radius = rSmall }
        btnPickup.apply { cx = w * 0.5f; cy = h - 78f * dp; radius = 28f * dp }

        btnStreak.apply { cx = w - 44f * dp; cy = h * 0.46f; radius = 26f * dp }

        btnPause.apply { cx = w - 36f * dp; cy = 32f * dp; radius = 24f * dp }
        btnMute.apply { cx = w - 86f * dp; cy = 32f * dp; radius = 22f * dp }

        joyCenterX = 92f * dp
        joyCenterY = h - 92f * dp
        moveThumbX = joyCenterX
        moveThumbY = joyCenterY

        gunBarCx = w - 104f * dp
        gunBarCy = 70f * dp

        for ((id, norm) in customNormPositions) {
            val px = (norm.first * w).coerceIn(36f * dp, w - 36f * dp)
            val py = (norm.second * h).coerceIn(36f * dp, h - 36f * dp)
            when (id) {
                "joy" -> {
                    joyCenterX = px.coerceIn(60f * dp, w - 60f * dp)
                    joyCenterY = py.coerceIn(60f * dp, h - 60f * dp)
                    moveThumbX = joyCenterX
                    moveThumbY = joyCenterY
                }
                "gunbar" -> {
                    gunBarCx = px.coerceIn(gunBarW * 0.5f + 8f * dp, w - gunBarW * 0.5f - 8f * dp)
                    gunBarCy = py.coerceIn(gunBarH * 0.5f + 8f * dp, h - gunBarH * 0.5f - 8f * dp)
                }
                else -> customizableButtons.find { it.id == id }?.apply {
                    cx = px; cy = py
                }
            }
        }
    }

    fun resetLayoutToDefaults() {
        customNormPositions.clear()
        applyLayoutPositions(width, height)
        invalidate()
    }

    fun hasCustomLayout(): Boolean = customNormPositions.isNotEmpty()

    /** Joystick first, then each control, as (x, y, radius / width) fractions for the settings preview. */
    fun layoutPreview(): List<FloatArray> {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return emptyList()
        val out = ArrayList<FloatArray>()
        out.add(floatArrayOf(joyCenterX / w, joyCenterY / h, joyRadius / w))
        for (b in customizableButtons) out.add(floatArrayOf(b.cx / w, b.cy / h, b.radius / w))
        out.add(floatArrayOf(gunBarCx / w, gunBarCy / h, gunBarH * 0.5f / w))
        return out
    }

    fun exportLayoutString(): String {
        if (customNormPositions.isEmpty()) return ""
        return customNormPositions.entries.joinToString(";") { (k, v) ->
            // Locale.US: a comma decimal separator would break the "x,y" format on reload.
            "$k:${String.format(Locale.US, "%.4f", v.first)},${String.format(Locale.US, "%.4f", v.second)}"
        }
    }

    fun importLayoutString(raw: String) {
        customNormPositions.clear()
        if (raw.isNotBlank()) {
            for (part in raw.split(";")) {
                val kv = part.split(":")
                if (kv.size == 2) {
                    val xy = kv[1].split(",")
                    if (xy.size == 2) {
                        val nx = xy[0].toFloatOrNull()
                        val ny = xy[1].toFloatOrNull()
                        if (nx != null && ny != null) {
                            customNormPositions[kv[0]] = Pair(nx.coerceIn(0.05f, 0.95f), ny.coerceIn(0.05f, 0.95f))
                        }
                    }
                }
            }
        }
        applyLayoutPositions(width, height)
        invalidate()
    }

    fun clearAllInputs() {
        movePointerId = -1
        lookPointerId = -1
        firePointerId = -1
        manualScopeLocked = false
        pendingTaps.clear()
        moveThumbX = joyCenterX
        moveThumbY = joyCenterY
        sprintLockOffered = false
        sprintLockHover = false
        for (b in allButtons) b.pressed = false
        world.input.clearAll()
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (editMode) return handleEditTouch(event)
        if (world.phase != MatchPhase.PLAYING) {
            if (movePointerId != -1 || lookPointerId != -1 || firePointerId != -1 || pendingTaps.isNotEmpty()) {
                clearAllInputs()
            }
            return false
        }

        val action = event.actionMasked
        val idx = event.actionIndex
        val pid = event.getPointerId(idx)
        val px = event.getX(idx)
        val py = event.getY(idx)
        val tapSlop = 10f * dp

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val hitBtn = findButton(px, py)
                if (hitBtn != null) {
                    if (hitBtn.id == "fire") {
                        hitBtn.pressed = true
                        firePointerId = pid
                        lastFireLookX = px
                        lastFireLookY = py
                        world.input.firing = true
                        // Pure CODM 1-Tap ADS+Fire: automatically aim down sights while holding Fire
                        if (!manualScopeLocked) world.input.aiming = true
                    } else {
                        hitBtn.pressed = true
                        pendingTaps[pid] = PendingTap(hitBtn, -1, px, py)
                    }
                    invalidate()
                    return true
                }

                val hitSlot = findGunBarSlot(px, py)
                if (hitSlot != -1) {
                    pendingTaps[pid] = PendingTap(null, hitSlot, px, py)
                    invalidate()
                    return true
                }

                val jdx = px - joyCenterX
                val jdy = py - joyCenterY
                val joyHitR = joyRadius * 1.48f
                if (world.input.sprintLock && isOnSprintLock(px, py)) {
                    // Tapping the lit lock releases it.
                    world.input.sprintLock = false
                } else if (movePointerId == -1 && (jdx * jdx + jdy * jdy <= joyHitR * joyHitR)) {
                    world.input.sprintLock = false
                    movePointerId = pid
                    updateJoystickThumb(px, py)
                } else if (lookPointerId == -1) {
                    lookPointerId = pid
                    lastLookX = px
                    lastLookY = py
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val sens = 0.0046f * cameraSensitivity
                for (i in 0 until event.pointerCount) {
                    val id = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)

                    val tap = pendingTaps[id]
                    if (tap != null) {
                        val dx = x - tap.downX
                        val dy = y - tap.downY
                        val effectiveSlop = if (tap.btn?.id == "pause" || tap.btn?.id == "mute") 24f * dp else tapSlop
                        if (dx * dx + dy * dy > effectiveSlop * effectiveSlop) {
                            tap.btn?.pressed = false
                            pendingTaps.remove(id)
                            if (lookPointerId == -1) {
                                lookPointerId = id
                                lastLookX = x
                                lastLookY = y
                            }
                        }
                    } else if (id == movePointerId) {
                        updateJoystickThumb(x, y)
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

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val tap = pendingTaps.remove(pid)
                if (tap != null) {
                    val tappedBtn = tap.btn
                    val tappedSlot = tap.gunSlot
                    if (tappedBtn != null) {
                        tappedBtn.pressed = false
                        when (tappedBtn.id) {
                            "scope" -> {
                                manualScopeLocked = !manualScopeLocked
                                world.input.aiming = manualScopeLocked
                            }
                            "jump" -> world.input.jumpRequested = true
                            "crouch" -> world.input.crouching = !world.input.crouching
                            "melee" -> world.input.meleeRequested = true
                            "grenade" -> world.input.grenadeRequested = true
                            "reload" -> world.input.reloadRequested = true
                            "pickup" -> world.input.pickupRequested = true
                            "streak" -> world.input.streakRequested = true
                            "pause" -> onPauseClick()
                            "mute" -> onMuteToggle()
                        }
                    } else if (tappedSlot != -1 && tappedSlot != (world.playerOrNull?.activeSlot ?: -1)) {
                        world.input.swapRequested = true
                    }
                }
                if (pid == movePointerId) {
                    // Letting go on top of the lock keeps the soldier sprinting.
                    if (sprintLockHover) {
                        world.input.sprintLock = true
                        world.input.crouching = false
                        world.input.aiming = false
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    }
                    sprintLockHover = false
                    sprintLockOffered = false
                    movePointerId = -1
                    moveThumbX = joyCenterX
                    moveThumbY = joyCenterY
                    world.input.moveX = 0f
                    world.input.moveY = 0f
                }
                if (pid == lookPointerId) lookPointerId = -1
                if (pid == firePointerId) {
                    firePointerId = -1
                    world.input.firing = false
                    if (!manualScopeLocked) world.input.aiming = false
                    btnFire.pressed = false
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                clearAllInputs()
            }
        }
        invalidate()
        return true
    }

    private fun updateJoystickThumb(x: Float, y: Float) {
        val maxJoy = 56f * dp
        val dx = x - joyCenterX
        val dy = y - joyCenterY
        val dist = sqrt(dx * dx + dy * dy)
        val clamped = min(dist, maxJoy)
        val nx = if (dist > 1f) dx / dist else 0f
        val ny = if (dist > 1f) dy / dist else 0f
        moveThumbX = joyCenterX + nx * clamped
        moveThumbY = joyCenterY + ny * clamped
        world.input.moveX = (nx * (clamped / maxJoy)).coerceIn(-1f, 1f)
        world.input.moveY = (-ny * (clamped / maxJoy)).coerceIn(-1f, 1f)

        // Pushed (nearly) all the way forward: offer the sprint lock above the stick.
        val offered = world.input.moveY > SPRINT_OFFER || (sprintLockOffered && dy < -maxJoy)
        if (offered && !sprintLockOffered) sprintLockOfferedAt = System.currentTimeMillis()
        sprintLockOffered = offered
        sprintLockHover = offered && isOnSprintLock(x, y)
    }

    private val SPRINT_OFFER = 0.86f
    private var sprintLockOffered = false
    private var sprintLockHover = false
    private var sprintLockOfferedAt = 0L
    private val sprintLockRadius get() = 21f * dp
    private val sprintLockX get() = joyCenterX
    private val sprintLockY get() = max(sprintLockRadius + 4f * dp, joyCenterY - joyRadius - 46f * dp)

    /** Generous target: anywhere on the icon, or dragged past it, counts. */
    private fun isOnSprintLock(x: Float, y: Float): Boolean =
        abs(x - sprintLockX) <= sprintLockRadius * 2.2f &&
            y <= sprintLockY + sprintLockRadius * 1.35f && y >= sprintLockY - sprintLockRadius * 4f

    private fun drawSprintLock(c: Canvas) {
        val locked = world.input.sprintLock
        if (!locked && !sprintLockOffered) return
        val now = System.currentTimeMillis()
        val appear = if (locked) 1f else ((now - sprintLockOfferedAt) / 160f).coerceIn(0f, 1f)
        val ease = 1f - (1f - appear) * (1f - appear)
        val cx = sprintLockX
        val cy = sprintLockY + (1f - ease) * 18f * dp
        val r = sprintLockRadius * (if (sprintLockHover) 1.18f else 0.7f + 0.3f * ease)
        val lit = locked || sprintLockHover

        // Chevrons stream upwards from the stick towards the lock.
        val top = cy + r + 6f * dp
        val bottom = joyCenterY - joyRadius - 2f * dp
        if (bottom > top) {
            strokePaint.strokeWidth = 2.2f * dp
            for (i in 0 until 3) {
                val t = ((now % 750L) / 750f + i / 3f) % 1f
                val y = bottom - (bottom - top) * t
                strokePaint.color = Color.argb((sin(t * PI.toFloat()) * 210f * ease).toInt(), 245, 200, 54)
                c.drawLine(cx - 6f * dp, y + 4f * dp, cx, y, strokePaint)
                c.drawLine(cx, y, cx + 6f * dp, y + 4f * dp, strokePaint)
            }
        }

        fillPaint.color = if (lit) codGold else Color.argb((165 * ease).toInt(), 8, 11, 16)
        c.drawCircle(cx, cy, r, fillPaint)
        strokePaint.color = if (lit) offWhite else Color.argb((220 * ease).toInt(), 244, 246, 248)
        strokePaint.strokeWidth = 1.6f * dp
        c.drawCircle(cx, cy, r, strokePaint)
        if (locked) {
            val pulse = (now % 1200L) / 1200f
            strokePaint.color = Color.argb(((1f - pulse) * 190f).toInt(), 245, 200, 54)
            c.drawCircle(cx, cy, r * (1f + pulse * 0.6f), strokePaint)
        }

        // Padlock: the shackle drops shut once locked.
        val ink = if (lit) Color.rgb(12, 14, 18) else Color.argb((255 * ease).toInt(), 244, 246, 248)
        val lift = if (locked) 0f else r * 0.14f
        strokePaint.color = ink
        strokePaint.strokeWidth = r * 0.13f
        c.drawArc(cx - r * 0.25f, cy - r * 0.52f - lift, cx + r * 0.25f, cy - r * 0.02f - lift, 180f, 180f, false, strokePaint)
        c.drawLine(cx - r * 0.25f, cy - r * 0.27f - lift, cx - r * 0.25f, cy - r * 0.08f, strokePaint)
        c.drawLine(cx + r * 0.25f, cy - r * 0.27f - lift, cx + r * 0.25f, cy - r * 0.08f - lift, strokePaint)
        fillPaint.color = ink
        c.drawRect(cx - r * 0.40f, cy - r * 0.10f, cx + r * 0.40f, cy + r * 0.44f, fillPaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = 9f * dp
        textPaint.color = if (lit) codGold else Color.argb((220 * ease).toInt(), 244, 246, 248)
        val label = if (locked) "SPRINTING" else if (sprintLockHover) "RELEASE TO LOCK" else "SLIDE UP TO LOCK"
        c.drawText(label, cx + r + 7f * dp, cy + 3f * dp, textPaint)
    }

    private fun handleEditTouch(event: MotionEvent): Boolean {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val action = event.actionMasked
        val idx = event.actionIndex
        val pid = event.getPointerId(idx)
        val px = event.getX(idx)
        val py = event.getY(idx)

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                dragEditPointerId = pid
                selectedEditId = null
                if (abs(px - gunBarCx) <= gunBarW * 0.52f && abs(py - gunBarCy) <= gunBarH * 0.65f) {
                    selectedEditId = "gunbar"
                    dragOffsetX = gunBarCx - px
                    dragOffsetY = gunBarCy - py
                } else {
                    val jdx = px - joyCenterX; val jdy = py - joyCenterY
                    if (jdx * jdx + jdy * jdy <= (joyRadius * 1.15f) * (joyRadius * 1.15f)) {
                        selectedEditId = "joy"
                        dragOffsetX = joyCenterX - px
                        dragOffsetY = joyCenterY - py
                    } else {
                        for (b in customizableButtons) {
                            val dx = px - b.cx; val dy = py - b.cy
                            if (dx * dx + dy * dy <= (b.radius * 1.25f) * (b.radius * 1.25f)) {
                                selectedEditId = b.id
                                dragOffsetX = b.cx - px
                                dragOffsetY = b.cy - py
                                break
                            }
                        }
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val id = selectedEditId ?: return true
                if (pid == dragEditPointerId || event.pointerCount > 0) {
                    val tx = px + dragOffsetX
                    val ty = py + dragOffsetY
                    when (id) {
                        "joy" -> {
                            joyCenterX = tx.coerceIn(60f * dp, w - 60f * dp)
                            joyCenterY = ty.coerceIn(60f * dp, h - 60f * dp)
                            moveThumbX = joyCenterX; moveThumbY = joyCenterY
                            customNormPositions["joy"] = Pair(joyCenterX / w, joyCenterY / h)
                        }
                        "gunbar" -> {
                            gunBarCx = tx.coerceIn(gunBarW * 0.5f + 8f * dp, w - gunBarW * 0.5f - 8f * dp)
                            gunBarCy = ty.coerceIn(gunBarH * 0.5f + 8f * dp, h - gunBarH * 0.5f - 8f * dp)
                            customNormPositions["gunbar"] = Pair(gunBarCx / w, gunBarCy / h)
                        }
                        else -> {
                            val btn = customizableButtons.find { it.id == id }
                            if (btn != null) {
                                btn.cx = tx.coerceIn(btn.radius + 8f * dp, w - btn.radius - 8f * dp)
                                btn.cy = ty.coerceIn(btn.radius + 8f * dp, h - btn.radius - 8f * dp)
                                customNormPositions[id] = Pair(btn.cx / w, btn.cy / h)
                            }
                        }
                    }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragEditPointerId = -1
                invalidate()
                return true
            }
        }
        return true
    }

    private fun findButton(x: Float, y: Float): ActionBtn? {
        for (b in allButtons) {
            if (b.id == "pickup" && world.nearbyWeaponPickup == null) continue
            if (b.id == "streak" && !world.uavReady && !world.airstrikeReady && world.abilityCharge < 1f) continue
            val dx = x - b.cx; val dy = y - b.cy
            if (dx * dx + dy * dy <= (b.radius * 1.18f) * (b.radius * 1.18f)) return b
        }
        return null
    }

    private fun findGunBarSlot(x: Float, y: Float): Int {
        val left = gunBarCx - gunBarW * 0.5f
        val right = gunBarCx + gunBarW * 0.5f
        val top = gunBarCy - gunBarH * 0.5f - 4f * dp
        val bottom = gunBarCy + gunBarH * 0.5f + 4f * dp
        if (x < left || x > right || y < top || y > bottom) return -1
        return if (x < gunBarCx) 0 else 1
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!editMode && world.phase != MatchPhase.PLAYING) return

        val p = world.playerOrNull ?: return
        val w = width.toFloat()
        val h = height.toFloat()

        if (!editMode && world.matchIntroTimer > 0f) {
            drawMatchIntro(canvas, w, h)
            return
        }

        if (editMode) {
            canvas.drawColor(Color.argb(145, 7, 10, 15))
        } else {
            drawAllyTags(canvas, w, h)
            if (world.thermalPulseTimer > 0f && p.alive) drawThermalEnemyMarkers(canvas, w, h)
            if (world.overdriveTimer > 0f && p.alive) {
                strokePaint.color = Color.argb(95, 56, 189, 248)
                strokePaint.strokeWidth = 10f * dp
                canvas.drawRect(0f, 0f, w, h, strokePaint)
            }
            if (world.aegisShieldTimer > 0f && p.alive) {
                strokePaint.color = Color.argb(115, 245, 200, 54)
                strokePaint.strokeWidth = 12f * dp
                canvas.drawRect(0f, 0f, w, h, strokePaint)
            }
            if (p.alive && p.aiming && p.activeWeapon.type.isSniperScope) {
                drawSniperScope(canvas, w, h)
            } else if (p.alive) {
                drawCrosshair(canvas, w * 0.5f, h * 0.5f, p.aiming, p.crouching)
            }

            if (world.damageDirTimer > 0f && p.alive) drawDamageDirection(canvas, w * 0.5f, h * 0.5f)
            if (world.killMedalAge < 0.9f) drawKillMedal(canvas, w * 0.5f, h * 0.68f)
            val lowHpFrac = if (p.alive) ((p.maxHp * 0.50f - p.hp) / (p.maxHp * 0.50f)).coerceIn(0f, 1f) else 0f
            val bloodIntensity = max(world.damageVignette, lowHpFrac)
            if (bloodIntensity > 0.02f) drawCodBloodOverlay(canvas, w, h, bloodIntensity, lowHpFrac > 0.25f)
            if (p.alive && (p.sprinting || p.slideTimer > 0f)) drawSpeedLines(canvas, w, h, p.slideTimer > 0f)

            if (world.hitMarkerTimer > 0f) {
                drawHitMarker(canvas, w * 0.5f, h * 0.5f, world.hitMarkerKill, world.hitMarkerHeadshot)
            }
            if (world.hitPopupTimer > 0f && world.hitPopupText.isNotEmpty()) {
                drawHitPopup(canvas, w * 0.5f, h * 0.5f)
            }
        }

        drawMinimap(canvas, 16f * dp, 14f * dp, 84f * dp)
        drawTopStatusAndHp(canvas, w)
        if (!editMode && world.calloutTimer > 0f && world.calloutTitle.isNotEmpty()) {
            drawCalloutBanner(canvas, w)
        }
        drawFreeFireGunSwitcher(canvas)
        if (!editMode) {
            val feedTop = max(108f * dp, gunBarCy + gunBarH * 0.5f + 16f * dp)
            drawKillFeed(canvas, w - 16f * dp, feedTop)
            drawBottomReloadHint(canvas, w, h)
        }
        drawJoystick(canvas)
        if (!editMode && p.alive) drawSprintLock(canvas)
        drawFloatingControls(canvas)

        if (!editMode && !p.alive) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 24f * dp
            textPaint.color = offWhite
            canvas.drawText("ELIMINATED", w * 0.5f, h * 0.48f, textPaint)
            textPaint.textSize = 13f * dp
            textPaint.color = codGold
            val sub = if (world.isLanClientMode) "WAITING FOR RESPAWN..." else "RESPAWNING IN ${String.format("%.1f", p.respawnTimer)}s"
            canvas.drawText(sub, w * 0.5f, h * 0.535f, textPaint)
        }
    }

    /** Blue chevron and name over every living teammate, visible through walls as in COD. */
    private fun drawAllyTags(c: Canvas, w: Float, h: Float) {
        if (world.gameMode != GameMode.TDM || world.matchIntroTimer > 0f) return
        val m = world.hudViewProjection ?: return
        val me = world.playerOrNull ?: return
        for (s in world.soldiers) {
            if (s.isPlayer || !s.alive || s.team != me.team) continue
            val x = s.pos.x
            val y = s.pos.y + s.hitboxHeight + 0.30f
            val z = s.pos.z
            val clipW = m[3] * x + m[7] * y + m[11] * z + m[15]
            if (clipW <= 0.2f) continue // behind the camera
            val sx = ((m[0] * x + m[4] * y + m[8] * z + m[12]) / clipW + 1f) * 0.5f * w
            val sy = (1f - (m[1] * x + m[5] * y + m[9] * z + m[13]) / clipW) * 0.5f * h
            if (sx < 0f || sx > w || sy < 0f || sy > h) continue
            val dist = me.pos.dist(s.pos)
            val fade = (1.15f - dist / 60f).coerceIn(0.55f, 1f)
            val bob = sin((System.currentTimeMillis() % 1400L) / 1400f * 2f * PI.toFloat()) * 1.5f * dp
            val tip = sy + bob
            val size = (if (s.isRemoteHuman) 7f else 6f) * dp
            val marker = Path().apply {
                moveTo(sx - size, tip - size)
                lineTo(sx + size, tip - size)
                lineTo(sx, tip)
                close()
            }
            fillPaint.color = Color.argb((fade * 255).toInt(), 72, 140, 214)
            c.drawPath(marker, fillPaint)
            strokePaint.color = Color.argb((fade * 230).toInt(), 244, 246, 248)
            strokePaint.strokeWidth = 1.2f * dp
            c.drawPath(marker, strokePaint)

            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 10f * dp
            textPaint.color = Color.argb((fade * 220).toInt(), 6, 10, 16)
            c.drawText(s.name, sx + dp, tip - size - 4f * dp + dp, textPaint)
            textPaint.color = Color.argb((fade * 255).toInt(), 150, 196, 244)
            c.drawText(s.name, sx, tip - size - 4f * dp, textPaint)
        }
    }

    /** Crimson thermal diamonds over every living enemy through walls while Thermal Pulse is active. */
    private fun drawThermalEnemyMarkers(c: Canvas, w: Float, h: Float) {
        val m = world.hudViewProjection ?: return
        val me = world.playerOrNull ?: return
        val pulse = 0.85f + 0.15f * sin((System.currentTimeMillis() % 700L) / 700f * 2f * PI.toFloat())
        for (s in world.soldiers) {
            if (s.isPlayer || !s.alive || world.isTeammate(me, s)) continue
            val x = s.pos.x
            val y = s.pos.y + s.hitboxHeight * 0.62f
            val z = s.pos.z
            val clipW = m[3] * x + m[7] * y + m[11] * z + m[15]
            if (clipW <= 0.2f) continue
            val sx = ((m[0] * x + m[4] * y + m[8] * z + m[12]) / clipW + 1f) * 0.5f * w
            val sy = (1f - (m[1] * x + m[5] * y + m[9] * z + m[13]) / clipW) * 0.5f * h
            if (sx < 0f || sx > w || sy < 0f || sy > h) continue
            val dist = me.pos.dist(s.pos).toInt()
            val sz = 11f * dp * pulse
            strokePaint.color = Color.argb(235, 240, 74, 62)
            strokePaint.strokeWidth = 2.0f * dp
            val diamond = Path().apply {
                moveTo(sx, sy - sz)
                lineTo(sx + sz, sy)
                lineTo(sx, sy + sz)
                lineTo(sx - sz, sy)
                close()
            }
            c.drawPath(diamond, strokePaint)
            fillPaint.color = Color.argb(215, 245, 200, 54)
            c.drawCircle(sx, sy, 2.4f * dp, fillPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 9.5f * dp
            textPaint.color = Color.rgb(255, 130, 120)
            c.drawText("${s.name} · ${dist}M", sx, sy - sz - 4f * dp, textPaint)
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
        fillPaint.color = Color.argb(242, 7, 9, 12)
        c.drawPath(path, fillPaint)

        strokePaint.color = Color.argb(215, 232, 236, 242)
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

    private fun drawHitMarker(c: Canvas, cx: Float, cy: Float, isKill: Boolean, isHeadshot: Boolean) {
        // Pops outward on impact, then settles.
        val pop = 1f + (world.hitMarkerTimer / 0.30f).coerceIn(0f, 1f) * 0.45f
        val g = 5.5f * dp * pop
        val s = (if (isHeadshot) 16.5f * dp else 14f * dp) * pop
        strokePaint.color = when {
            isHeadshot -> codGold
            isKill -> Color.rgb(235, 68, 54)
            else -> offWhite
        }
        strokePaint.strokeWidth = (if (isHeadshot || isKill) 2.8f else 1.8f) * dp
        c.drawLine(cx - s, cy - s, cx - g, cy - g, strokePaint)
        c.drawLine(cx + g, cy - g, cx + s, cy - s, strokePaint)
        c.drawLine(cx - s, cy + s, cx - g, cy + g, strokePaint)
        c.drawLine(cx + g, cy + g, cx + s, cy + s, strokePaint)
    }

    private fun drawMinimap(c: Canvas, left: Float, top: Float, size: Float) {
        val cx = left + size * 0.5f
        val cy = top + size * 0.5f
        val rad = size * 0.5f
        fillPaint.color = Color.argb(72, 8, 11, 16)
        c.drawCircle(cx, cy, rad, fillPaint)
        strokePaint.color = Color.argb(105, 240, 244, 248)
        strokePaint.strokeWidth = 1.0f * dp
        c.drawCircle(cx, cy, rad, strokePaint)

        val scale = (rad * 0.86f) / world.map.halfSize
        // Iterate (not index): the game thread can swap the roster while we draw.
        if (world.uavTimer > 0f) {
            // Rotating radar sweep with a fading trail.
            val sweep = (System.currentTimeMillis() % 1600L) / 1600f * 360f
            for (i in 0 until 6) {
                fillPaint.color = Color.argb(70 - i * 11, 245, 200, 54)
                c.drawArc(left, top, left + size, top + size, sweep - i * 9f, 10f, true, fillPaint)
            }
        }
        val lp = world.playerOrNull
        for (b in world.soldiers) {
            if (b.isPlayer || !b.alive) continue
            val ally = lp != null && world.isTeammate(lp, b)
            // Like COD: teammates always show in blue; enemies show while firing or when UAV is active.
            if (!ally && world.uavTimer <= 0f && b.revealTimer <= 0f) continue
            val dx = (b.pos.x * scale).coerceIn(-rad + 5f * dp, rad - 5f * dp)
            val dy = (b.pos.z * scale).coerceIn(-rad + 5f * dp, rad - 5f * dp)
            fillPaint.color = if (ally) Color.rgb(56, 189, 248) else Color.rgb(224, 68, 56)
            c.drawCircle(cx + dx, cy + dy, if (b.isRemoteHuman || ally) 3.1f * dp else 2.5f * dp, fillPaint)
        }

        val p = world.playerOrNull ?: return
        val px = cx + (p.pos.x * scale).coerceIn(-rad + 5f * dp, rad - 5f * dp)
        val py = cy + (p.pos.z * scale).coerceIn(-rad + 5f * dp, rad - 5f * dp)
        fillPaint.color = offWhite
        c.drawCircle(px, py, 3.0f * dp, fillPaint)
        strokePaint.color = codGold
        strokePaint.strokeWidth = 1.6f * dp
        c.drawLine(px, py, px - sin(p.yaw) * 8f * dp, py - cos(p.yaw) * 8f * dp, strokePaint)
    }

    private fun drawTopStatusAndHp(c: Canvas, w: Float) {
        val p = world.playerOrNull ?: return
        val mins = (world.matchTimeRemaining / 60f).toInt()
        val secs = (world.matchTimeRemaining % 60f).toInt()
        val timeStr = String.format("%d:%02d", mins, secs)
        val finalStretch = world.matchTimeRemaining <= 30f && world.matchTimeRemaining > 0f
        val streakStr = if (world.currentStreak >= 2) " · ${world.currentStreak}x" else ""
        val cx = w * 0.5f

        val barTop: Float
        if (world.gameMode == GameMode.TDM) {
            // COD-like split Team Deathmatch score bar
            val aScore = world.teamAlphaScore
            val bScore = world.teamBravoScore
            val maxRef = TDM_SCORE_LIMIT.toFloat()
            val wingW = 104f * dp
            val wingH = 5f * dp
            val centerGap = 32f * dp
            val scoreY = 23f * dp
            val barY = 28f * dp
            val alphaBlue = Color.rgb(56, 189, 248)
            val bravoRed = Color.rgb(232, 68, 56)

            // Center clock
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = if (finalStretch) 14f * dp else 12.5f * dp
            textPaint.color = if (finalStretch) bravoRed else offWhite
            c.drawText(timeStr, cx, scoreY, textPaint)
            textPaint.textSize = 8f * dp
            textPaint.color = mutedSlate
            c.drawText("FIRST TO $TDM_SCORE_LIMIT", cx, barY + 5f * dp, textPaint)

            // Left wing: ALPHA (player team)
            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.textSize = 15.5f * dp
            textPaint.color = alphaBlue
            c.drawText("$aScore", cx - centerGap, scoreY, textPaint)
            textPaint.textSize = 9.5f * dp
            textPaint.color = offWhite
            c.drawText("ALPHA", cx - centerGap - 26f * dp, scoreY - 1f * dp, textPaint)

            val leftTrackR = cx - centerGap
            val leftTrackL = leftTrackR - wingW
            fillPaint.color = Color.argb(120, 6, 10, 16)
            c.drawRect(leftTrackL, barY, leftTrackR, barY + wingH, fillPaint)
            val aFrac = (aScore / maxRef).coerceIn(0.04f, 1f)
            fillPaint.color = alphaBlue
            c.drawRect(leftTrackR - wingW * aFrac, barY, leftTrackR, barY + wingH, fillPaint)

            // Right wing: BRAVO (enemy team)
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.textSize = 15.5f * dp
            textPaint.color = bravoRed
            c.drawText("$bScore", cx + centerGap, scoreY, textPaint)
            textPaint.textSize = 9.5f * dp
            textPaint.color = offWhite
            c.drawText("BRAVO", cx + centerGap + 26f * dp, scoreY - 1f * dp, textPaint)

            val rightTrackL = cx + centerGap
            val rightTrackR = rightTrackL + wingW
            fillPaint.color = Color.argb(120, 6, 10, 16)
            c.drawRect(rightTrackL, barY, rightTrackR, barY + wingH, fillPaint)
            val bFrac = (bScore / maxRef).coerceIn(0.04f, 1f)
            fillPaint.color = bravoRed
            c.drawRect(rightTrackL, barY, rightTrackL + wingW * bFrac, barY + wingH, fillPaint)

            barTop = 41f * dp
        } else {
            val (rank, gap) = world.playerRankAndGap()
            val gapStr = when {
                gap > 0 -> " (+$gap)"
                gap < 0 -> " ($gap)"
                else -> ""
            }
            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.textSize = 12.5f * dp
            textPaint.color = if (rank == 1) codGold else offWhite
            c.drawText("#$rank · ${p.kills} KILLS$gapStr$streakStr", cx - 10f * dp, 24f * dp, textPaint)

            textPaint.textAlign = Paint.Align.LEFT
            textPaint.textSize = if (finalStretch) 13.5f * dp else 12f * dp
            textPaint.color = if (finalStretch) Color.rgb(240, 82, 72) else offWhite
            c.drawText("${world.map.arenaType.displayName}  $timeStr", cx + 10f * dp, 24f * dp, textPaint)
            barTop = 34f * dp
        }

        val barW = 190f * dp
        val barH = 5f * dp
        val barLeft = (w - barW) * 0.5f
        val hpFrac = (p.hp / p.maxHp).coerceIn(0f, 1f)

        fillPaint.color = Color.argb(115, 0, 0, 0)
        c.drawRect(barLeft, barTop, barLeft + barW, barTop + barH, fillPaint)
        fillPaint.color = when {
            hpFrac <= 0.35f -> Color.rgb(232, 68, 56)
            else -> offWhite
        }
        c.drawRect(barLeft, barTop, barLeft + barW * hpFrac, barTop + barH, fillPaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = 9.5f * dp
        textPaint.color = when {
            hpFrac <= 0.35f -> Color.rgb(240, 100, 90)
            else -> mutedSlate
        }
        val uav = if (world.uavTimer > 0f) " · UAV ${world.uavTimer.toInt() + 1}s" else ""
        val activeAb = when {
            world.overdriveTimer > 0f -> " · STIM ${world.overdriveTimer.toInt() + 1}s"
            world.thermalPulseTimer > 0f -> " · PULSE ${world.thermalPulseTimer.toInt() + 1}s"
            world.aegisShieldTimer > 0f -> " · SHIELD ${world.aegisShieldTimer.toInt() + 1}s"
            else -> ""
        }
        val personal = if (world.gameMode == GameMode.TDM) " · ${p.kills}K$streakStr" else ""
        val hpLabel = "HP ${p.hp.toInt().coerceAtLeast(0)}$personal$uav$activeAb"
        c.drawText(hpLabel, barLeft + barW + 6f * dp, barTop + 5.5f * dp, textPaint)

        val banner = world.lanBannerText
        if (banner.isNotEmpty()) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 9.5f * dp
            textPaint.color = mutedSlate
            c.drawText(banner, cx, barTop + 20f * dp, textPaint)
        }
    }

    private fun drawMatchIntro(c: Canvas, w: Float, h: Float) {
        val rem = world.matchIntroTimer
        val prog = (1f - (rem / 2.6f).coerceIn(0f, 1f))
        val barH = 26f * dp * (1f - (prog * prog * prog))
        fillPaint.color = Color.argb(215, 5, 8, 12)
        c.drawRect(0f, 0f, w, barH, fillPaint)
        c.drawRect(0f, h - barH, w, h, fillPaint)

        val cx = w * 0.5f
        val cy = h * 0.44f
        val sweep = (prog / 0.28f).coerceIn(0f, 1f)
        val ease = 1f - (1f - sweep) * (1f - sweep)
        val lineHalf = 148f * dp * ease

        // Expanding tactical accent rule
        val accentCol = if (world.gameMode == GameMode.TDM) Color.rgb(56, 189, 248) else codGold
        fillPaint.color = accentCol
        c.drawRect(cx - lineHalf, cy - 22f * dp, cx + lineHalf, cy - 20f * dp, fillPaint)
        c.drawRect(cx - lineHalf * 0.65f, cy + 28f * dp, cx + lineHalf * 0.65f, cy + 29.5f * dp, fillPaint)

        // Mode + Arena slam-in title
        val titleScale = 1f + (1f - ease) * 0.35f
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 22f * dp * titleScale
        textPaint.color = offWhite
        c.drawText(world.gameMode.label, cx, cy - 30f * dp, textPaint)

        textPaint.textSize = 11f * dp
        textPaint.color = codGold
        val squadTag = if (world.gameMode == GameMode.TDM) "ALPHA SQUAD · FIRST TO $TDM_SCORE_LIMIT KILLS" else "MOST KILLS WINS"
        c.drawText("${world.map.arenaType.displayName}  ·  $squadTag", cx, cy + 16f * dp, textPaint)

        // Countdown pulse (3 · 2 · 1 · DEPLOY!)
        val sec = ceil(rem.toDouble()).toInt().coerceIn(0, 3)
        val frac = rem - floor(rem)
        val pulse = 1f + frac * 0.36f
        val countStr = if (rem <= 0.35f) "DEPLOY!" else "$sec"
        val ringR = (26f + (1f - frac) * 34f) * dp
        strokePaint.color = Color.argb((frac * 180f).toInt().coerceIn(0, 180), 245, 200, 54)
        strokePaint.strokeWidth = 2.0f * dp
        c.drawCircle(cx, cy + 68f * dp, ringR, strokePaint)

        textPaint.textSize = (if (rem <= 0.35f) 24f else 32f) * dp * pulse
        textPaint.color = if (rem <= 0.35f) codGold else offWhite
        c.drawText(countStr, cx, cy + 78f * dp, textPaint)
    }

    private fun drawCalloutBanner(c: Canvas, w: Float) {
        val alpha = ((world.calloutTimer / 0.35f).coerceIn(0f, 1f) * 255f).toInt()
        val isRed = world.calloutAccent == 1
        val accentR = if (isRed) 240 else 245
        val accentG = if (isRed) 82 else 200
        val accentB = if (isRed) 72 else 54
        val accent = Color.argb(alpha, accentR, accentG, accentB)

        val cx = w * 0.5f
        val y = 84f * dp
        val age = (System.currentTimeMillis() - calloutShownAt(world.calloutTitle)) / 240f
        val anim = age.coerceIn(0f, 1f)
        val ease = 1f - (1f - anim) * (1f - anim) * (1f - anim)
        val grow = 1f + (1f - ease) * 0.50f

        // Animated tactical backdrop ribbon + expanding wing bars
        val ribbonHalf = 132f * dp * ease
        fillPaint.color = Color.argb((alpha * 0.48f).toInt(), 7, 10, 16)
        c.drawRect(cx - ribbonHalf, y - 20f * dp, cx + ribbonHalf, y + 19f * dp, fillPaint)
        fillPaint.color = accent
        c.drawRect(cx - ribbonHalf, y - 20f * dp, cx - ribbonHalf + 4f * dp, y + 19f * dp, fillPaint)
        c.drawRect(cx + ribbonHalf - 4f * dp, y - 20f * dp, cx + ribbonHalf, y + 19f * dp, fillPaint)
        val decayFrac = (world.calloutTimer / 2.2f).coerceIn(0f, 1f)
        c.drawRect(cx - ribbonHalf * decayFrac, y + 17.5f * dp, cx + ribbonHalf * decayFrac, y + 19.5f * dp, fillPaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 17f * dp * grow
        textPaint.color = accent
        c.drawText(world.calloutTitle, cx, y, textPaint)

        if (world.calloutSub.isNotEmpty()) {
            textPaint.textSize = 10f * dp
            textPaint.color = Color.argb(alpha, 236, 240, 246)
            c.drawText(world.calloutSub, cx, y + 13.5f * dp, textPaint)
        }
    }

    private var calloutKey = ""
    private var calloutStart = 0L

    private fun calloutShownAt(title: String): Long {
        if (title != calloutKey) {
            calloutKey = title
            calloutStart = System.currentTimeMillis()
        }
        return calloutStart
    }

    /** Red arc around the crosshair pointing at whoever hit you. */
    private fun drawDamageDirection(c: Canvas, cx: Float, cy: Float) {
        val r = 78f * dp
        val alpha = ((world.damageDirTimer / 1.2f).coerceIn(0f, 1f) * 225f).toInt()
        val centre = Math.toDegrees(world.damageDirAngle.toDouble()).toFloat() - 90f
        strokePaint.color = Color.argb(alpha, 222, 58, 46)
        strokePaint.strokeWidth = 6f * dp
        c.drawArc(cx - r, cy - r, cx + r, cy + r, centre - 22f, 44f, false, strokePaint)
    }

    /** Kill medal: a diamond that snaps in, with a ring bursting outwards. */
    private fun drawKillMedal(c: Canvas, cx: Float, cy: Float) {
        val age = world.killMedalAge
        val fade = (1f - ((age - 0.55f) / 0.35f).coerceIn(0f, 1f))
        val snap = (age / 0.14f).coerceIn(0f, 1f)
        val size = 15f * dp * (1.9f - 0.9f * snap)

        strokePaint.color = Color.argb(((1f - (age / 0.5f).coerceIn(0f, 1f)) * 200f).toInt(), 244, 246, 248)
        strokePaint.strokeWidth = 2f * dp
        c.drawCircle(cx, cy, 14f * dp + age * 90f * dp, strokePaint)

        strokePaint.color = Color.argb((fade * 255f).toInt(), 245, 200, 54)
        strokePaint.strokeWidth = 2.4f * dp
        c.save()
        c.rotate(45f + (1f - snap) * 90f, cx, cy)
        c.drawRect(cx - size * 0.7f, cy - size * 0.7f, cx + size * 0.7f, cy + size * 0.7f, strokePaint)
        c.restore()
        fillPaint.color = Color.argb((fade * 255f).toInt(), 244, 246, 248)
        c.drawCircle(cx, cy, 3.5f * dp * snap, fillPaint)
    }

    /** Realistic Call of Duty radial blood vignette + irregular multi-lobe splatters & directional streaks. */
    private fun drawCodBloodOverlay(c: Canvas, w: Float, h: Float, intensity: Float, pulseHeart: Boolean) {
        val beat = if (pulseHeart) 0.74f + 0.26f * abs(sin((System.currentTimeMillis() % 820L) / 820f * PI.toFloat())) else 1f
        val k = (intensity * beat).coerceIn(0f, 1f)

        // Smooth radial peripheral blood vignette (clear center, deep arterial red at edges)
        if (w != bloodVignetteW || h != bloodVignetteH) {
            bloodVignetteW = w
            bloodVignetteH = h
            val rad = max(w, h) * 0.68f
            bloodVignettePaint.shader = RadialGradient(
                w * 0.5f, h * 0.5f, rad,
                intArrayOf(
                    Color.argb(0, 90, 4, 6),
                    Color.argb(0, 90, 4, 6),
                    Color.argb(115, 118, 6, 10),
                    Color.argb(230, 68, 2, 5)
                ),
                floatArrayOf(0f, 0.48f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        bloodVignettePaint.alpha = (k * 235f).toInt().coerceIn(0, 240)
        c.drawRect(0f, 0f, w, h, bloodVignettePaint)

        // Organic irregular multi-lobe blood splatters + directional streaks around the viewport edges
        val splats = arrayOf(
            floatArrayOf(0.04f, 0.14f, 24f, 0.3f), floatArrayOf(0.11f, 0.06f, 15f, 1.1f),
            floatArrayOf(0.95f, 0.15f, 26f, 2.4f), floatArrayOf(0.88f, 0.08f, 14f, 3.5f),
            floatArrayOf(0.05f, 0.84f, 28f, 4.2f), floatArrayOf(0.14f, 0.92f, 16f, 5.1f),
            floatArrayOf(0.94f, 0.83f, 27f, 0.9f), floatArrayOf(0.86f, 0.91f, 17f, 2.0f),
            floatArrayOf(0.26f, 0.03f, 18f, 1.6f), floatArrayOf(0.74f, 0.04f, 19f, 3.1f),
            floatArrayOf(0.30f, 0.97f, 17f, 4.7f), floatArrayOf(0.70f, 0.96f, 19f, 5.6f)
        )
        for (i in splats.indices) {
            val sp = splats[i]
            val sx = sp[0] * w
            val sy = sp[1] * h
            val baseR = sp[2] * dp * (0.78f + 0.34f * k)
            val seed = sp[3]
            val a = (k * (195f - (i % 3) * 26f)).toInt().coerceIn(0, 215)

            // Irregular jagged star-blob path
            bloodSplatPath.reset()
            val lobes = 11
            for (j in 0 until lobes) {
                val ang = seed + j * (2f * PI.toFloat() / lobes)
                val jitter = 0.58f + 0.55f * abs(sin(seed * 3.1f + j * 1.9f))
                val rr = baseR * jitter
                val px = sx + cos(ang) * rr
                val py = sy + sin(ang) * rr
                if (j == 0) bloodSplatPath.moveTo(px, py) else bloodSplatPath.lineTo(px, py)
            }
            bloodSplatPath.close()
            fillPaint.color = Color.argb(a, 112, 5, 9)
            c.drawPath(bloodSplatPath, fillPaint)

            // Darker coagulated core
            fillPaint.color = Color.argb((a * 0.85f).toInt(), 64, 2, 4)
            c.drawCircle(sx, sy, baseR * 0.42f, fillPaint)

            // Directional blood streaks & fine micro-droplets radiating outward
            for (d in 0 until 3) {
                val da = seed + d * 2.1f + 0.5f
                val dist = baseR * (1.05f + d * 0.35f)
                val dx = sx + cos(da) * dist
                val dy = sy + sin(da) * dist
                strokePaint.color = Color.argb((a * 0.78f).toInt(), 126, 7, 11)
                strokePaint.strokeWidth = (2.6f - d * 0.6f) * dp
                c.drawLine(sx + cos(da) * baseR * 0.55f, sy + sin(da) * baseR * 0.55f, dx, dy, strokePaint)
                fillPaint.color = Color.argb((a * 0.82f).toInt(), 98, 4, 7)
                c.drawCircle(dx + cos(da) * 4f * dp, dy + sin(da) * 4f * dp, (3.2f - d * 0.7f) * dp, fillPaint)
            }
        }
    }

    /** Streaks rushing past the screen edges while sprinting or sliding. */
    private fun drawSpeedLines(c: Canvas, w: Float, h: Float, sliding: Boolean) {
        val cx = w * 0.5f
        val cy = h * 0.5f
        val t = System.currentTimeMillis()
        strokePaint.strokeWidth = 1.2f * dp
        for (i in 0 until 14) {
            val angle = i * 2.39996f // golden angle spreads them evenly
            val travel = ((t + i * 137L) % 420L) / 420f
            val r0 = min(w, h) * (0.52f + travel * 0.45f)
            val r1 = r0 + (if (sliding) 42f else 24f) * dp
            strokePaint.color = Color.argb(((1f - travel) * (if (sliding) 110 else 60)).toInt(), 255, 255, 255)
            c.drawLine(cx + cos(angle) * r0 * 1.6f, cy + sin(angle) * r0, cx + cos(angle) * r1 * 1.6f, cy + sin(angle) * r1, strokePaint)
        }
    }

    private fun drawStreakPulse(c: Canvas, b: ActionBtn) {
        val ready = world.airstrikeReady || world.uavReady || world.abilityCharge >= 1f
        val r = b.radius * 0.94f
        fillPaint.color = Color.argb(if (ready) 130 else 85, 8, 12, 18)
        c.drawCircle(b.cx, b.cy, r, fillPaint)
        strokePaint.color = Color.argb(80, 255, 255, 255)
        strokePaint.strokeWidth = 2.2f * dp
        c.drawCircle(b.cx, b.cy, r, strokePaint)

        val accentCol = if (world.airstrikeReady || world.uavReady) codGold else world.equippedAbility.accentColor
        val sweep = if (world.airstrikeReady || world.uavReady) 360f else (world.abilityCharge.coerceIn(0f, 1f) * 360f)
        strokePaint.color = accentCol
        strokePaint.strokeWidth = 2.8f * dp
        c.drawArc(b.cx - r, b.cy - r, b.cx + r, b.cy + r, -90f, sweep, false, strokePaint)

        if (ready) {
            val t = (System.currentTimeMillis() % 1100L) / 1100f
            strokePaint.color = Color.argb(((1f - t) * 220f).toInt(), Color.red(accentCol), Color.green(accentCol), Color.blue(accentCol))
            strokePaint.strokeWidth = 2f * dp
            c.drawCircle(b.cx, b.cy, b.radius * (0.9f + t * 0.55f), strokePaint)
        }
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 9.5f * dp
        textPaint.color = if (ready) accentCol else mutedSlate
        val label = when {
            world.airstrikeReady -> "AIRSTRIKE"
            world.uavReady -> "UAV"
            ready -> world.equippedAbility.shortLabel
            else -> "${(world.abilityCharge * 100f).toInt()}%"
        }
        c.drawText(label, b.cx, b.cy + b.radius + 12f * dp, textPaint)
    }

    /** Crisp floating kill/headshot popup drifting gently above the crosshair */
    private fun drawHitPopup(c: Canvas, cx: Float, cy: Float) {
        val frac = (world.hitPopupTimer / 0.90f).coerceIn(0f, 1f)
        val alpha = (min(1f, frac * 2.2f) * 255f).toInt()
        val rise = (1f - frac) * 24f * dp
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = if (world.hitPopupIsHeadshot) 13f * dp else 11.5f * dp
        textPaint.color = if (world.hitPopupIsHeadshot) Color.argb(alpha, 245, 200, 54) else Color.argb(alpha, 242, 245, 250)
        c.drawText(world.hitPopupText, cx, cy - 26f * dp - rise, textPaint)
    }

    private fun drawFreeFireGunSwitcher(c: Canvas) {
        val p = world.playerOrNull ?: return
        val left = gunBarCx - gunBarW * 0.5f
        val top = gunBarCy - gunBarH * 0.5f
        val halfW = gunBarW * 0.5f

        if (editMode) {
            val isSel = selectedEditId == "gunbar"
            strokePaint.color = if (isSel) codGold else Color.argb(140, 255, 255, 255)
            strokePaint.strokeWidth = (if (isSel) 2f else 1f) * dp
            c.drawRect(left, top, left + gunBarW, top + gunBarH, strokePaint)
        }

        for (slotIdx in 0..1) {
            val sx = left + slotIdx * halfW
            val slot = p.slots[slotIdx]
            val active = p.activeSlot == slotIdx

            fillPaint.color = if (active) codGold else Color.argb(75, 255, 255, 255)
            c.drawRect(sx + 4f * dp, top, sx + halfW - 4f * dp, top + (if (active) 2.5f else 1f) * dp, fillPaint)

            textPaint.textAlign = Paint.Align.LEFT
            textPaint.textSize = if (active) 11f * dp else 10f * dp
            textPaint.color = if (active) codGold else Color.argb(175, 200, 208, 218)
            c.drawText("${slotIdx + 1} · ${slot.type.shortName}", sx + 6f * dp, top + 16f * dp, textPaint)

            textPaint.textSize = if (active) 12.5f * dp else 10.5f * dp
            textPaint.color = if (active) offWhite else Color.argb(150, 190, 198, 208)
            val ammoText = if (active && p.reloadTimer > 0f) "RELOAD" else "${slot.ammoInMag}/${slot.ammoReserve}"
            c.drawText(ammoText, sx + 6f * dp, top + 31f * dp, textPaint)
        }

        fillPaint.color = Color.argb(95, 255, 255, 255)
        c.drawRect(gunBarCx - 0.5f * dp, top + 4f * dp, gunBarCx + 0.5f * dp, top + gunBarH - 4f * dp, fillPaint)
    }

    private fun drawKillFeed(c: Canvas, right: Float, top: Float) {
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.textSize = 11f * dp
        var y = top
        for (entry in world.snapshotKillFeed().take(4)) {
            textPaint.color = if (entry.highlight) codGold else mutedSlate
            c.drawText(entry.text, right, y, textPaint)
            y += 15f * dp
        }
    }

    private fun drawBottomReloadHint(c: Canvas, w: Float, h: Float) {
        val p = world.playerOrNull ?: return
        if (p.reloadTimer > 0f) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 12f * dp
            textPaint.color = codGold
            c.drawText("RELOADING...", w * 0.5f, h - 20f * dp, textPaint)
        }
    }

    private fun drawJoystick(c: Canvas) {
        val active = movePointerId != -1 || (editMode && selectedEditId == "joy")
        strokePaint.color = if (active) codGold else Color.argb(85, 240, 244, 248)
        strokePaint.strokeWidth = (if (active) 1.8f else 1.2f) * dp
        c.drawCircle(joyCenterX, joyCenterY, joyRadius, strokePaint)

        fillPaint.color = if (movePointerId != -1) Color.argb(220, 245, 200, 54) else Color.argb(150, 240, 244, 248)
        val locked = !editMode && world.input.sprintLock && movePointerId == -1
        if (locked) fillPaint.color = Color.argb(220, 245, 200, 54)
        c.drawCircle(moveThumbX, if (locked) joyCenterY - joyRadius else moveThumbY, 15f * dp, fillPaint)

        if (editMode && selectedEditId == "joy") {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 10f * dp
            textPaint.color = codGold
            c.drawText("JOYSTICK", joyCenterX, joyCenterY - joyRadius - 6f * dp, textPaint)
        }
    }

    private fun iconForButton(id: String): Drawable? = when (id) {
        "fire" -> iconFire
        "scope" -> iconScope
        "jump" -> iconJump
        "crouch" -> iconCrouch
        "melee" -> iconMelee
        "grenade" -> iconGrenade
        "reload" -> iconReload
        "pickup" -> iconPickupGun
        "streak" -> iconStreak
        "pause" -> iconPause
        "mute" -> if (isMuted()) iconSfxOff else iconSfxOn
        else -> null
    }

    private fun drawFloatingControls(c: Canvas) {
        val p = world.playerOrNull ?: return
        val nearPk = world.nearbyWeaponPickup
        for (b in allButtons) {
            if (editMode && (b.id == "pause" || b.id == "mute")) continue
            if (!editMode && b.id == "pickup" && nearPk == null) continue
            if (!editMode && b.id == "streak") {
                drawStreakPulse(c, b)
            }

            val active = b.pressed
                || (editMode && selectedEditId == b.id)
                || (b.id == "scope" && p.aiming)
                || (b.id == "crouch" && p.crouching)
                || (b.id == "mute" && isMuted())
                || (b.id == "reload" && p.reloadTimer > 0f)

            if (b.id == "fire") {
                strokePaint.color = if (active) codGold else Color.argb(150, 245, 200, 54)
                strokePaint.strokeWidth = (if (active) 2.2f else 1.3f) * dp
                c.drawCircle(b.cx, b.cy, b.radius * 0.92f, strokePaint)
            } else if (active || editMode) {
                strokePaint.color = if (active) codGold else Color.argb(110, 255, 255, 255)
                strokePaint.strokeWidth = (if (active) 1.7f else 1.0f) * dp
                c.drawCircle(b.cx, b.cy, b.radius * 0.92f, strokePaint)
            }

            val icon = iconForButton(b.id)
            if (icon != null) {
                val pressScale = if (b.pressed) 0.86f else 1.0f
                val iconRatio = when (b.id) {
                    "pause", "mute" -> 0.72f
                    else -> 0.78f
                }
                val half = (b.radius * iconRatio * pressScale).toInt()
                val left = (b.cx - half).toInt()
                val top = (b.cy - half).toInt()
                val right = (b.cx + half).toInt()
                val bottom = (b.cy + half).toInt()

                c.save()
                if (!editMode && b.id == "reload" && p.reloadTimer > 0f) {
                    val spinDeg = ((System.currentTimeMillis() % 900L) / 900f) * 360f
                    c.rotate(spinDeg, b.cx, b.cy)
                }
                icon.alpha = when {
                    !editMode && b.id == "grenade" && p.grenades <= 0 -> 95
                    !editMode && b.id == "streak" && !world.uavReady && !world.airstrikeReady && world.abilityCharge < 1f -> 125
                    else -> 245
                }
                icon.setBounds(left, top, right, bottom)
                icon.draw(c)
                c.restore()
            }

            if (b.id == "grenade") {
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.textSize = 11f * dp
                textPaint.color = if (p.grenades > 0) codGold else mutedSlate
                c.drawText("${p.grenades}", b.cx + b.radius * 0.65f, b.cy + b.radius * 0.72f, textPaint)
            }
            if (b.id == "pickup") {
                strokePaint.color = codGold
                strokePaint.strokeWidth = 1.5f * dp
                c.drawCircle(b.cx, b.cy, b.radius * 0.94f, strokePaint)
                val gunName = nearPk?.weaponType?.shortName ?: "PICKUP"
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.textSize = 10.5f * dp
                textPaint.color = codGold
                c.drawText(gunName, b.cx, b.cy + b.radius + 12f * dp, textPaint)
            }

            if (editMode && selectedEditId == b.id) {
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.textSize = 9.5f * dp
                textPaint.color = codGold
                c.drawText(b.label, b.cx, b.cy - b.radius - 5f * dp, textPaint)
            }
        }
    }
}
