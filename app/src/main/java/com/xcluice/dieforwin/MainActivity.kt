package com.xcluice.dieforwin

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.xcluice.dieforwin.engine.GameRenderer
import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.game.ArenaType
import com.xcluice.dieforwin.game.Difficulty
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.MatchPhase
import com.xcluice.dieforwin.game.MatchExpResult
import com.xcluice.dieforwin.game.OutpostMap
import com.xcluice.dieforwin.game.RankSystem
import com.xcluice.dieforwin.game.WeaponType
import com.xcluice.dieforwin.net.LanMultiplayer
import com.xcluice.dieforwin.net.NetRole
import com.xcluice.dieforwin.ui.GameFont
import com.xcluice.dieforwin.ui.HudView
import com.xcluice.dieforwin.ui.RankBadgeView
import com.xcluice.dieforwin.ui.ReleaseUpdateInfo
import com.xcluice.dieforwin.ui.UpdateChecker

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var glView: GLSurfaceView
    private lateinit var renderer: GameRenderer
    private lateinit var camTogglePill: TextView
    private lateinit var hudView: HudView
    private lateinit var sound: SoundEngine
    private lateinit var world: GameWorld
    private lateinit var lan: LanMultiplayer
    private lateinit var rootLayout: FrameLayout

    private lateinit var menuOverlay: FrameLayout
    private lateinit var loadoutOverlay: FrameLayout
    private lateinit var settingsOverlay: FrameLayout
    private lateinit var customizeOverlay: FrameLayout
    private lateinit var lanOverlay: FrameLayout
    private lateinit var ranksOverlay: FrameLayout
    private lateinit var pauseOverlay: FrameLayout
    private lateinit var matchOverOverlay: FrameLayout

    // Dynamic borderless lobby & screen labels
    private lateinit var menuAudioBtn: TextView
    private lateinit var menuViewBtn: TextView
    private lateinit var menuMapValue: TextView
    private lateinit var menuLoadoutValue: TextView
    private lateinit var menuRulesValue: TextView
    private lateinit var menuDeployMeta: TextView
    private lateinit var menuLeftCol: LinearLayout
    private lateinit var menuRightCol: LinearLayout
    private lateinit var menuBottomRow: LinearLayout

    // Settings screen controls
    private lateinit var sensValueLabel: TextView
    private lateinit var sensSeekBar: SeekBar
    private lateinit var settingsCamBtn: TextView
    private lateinit var settingsAudioBtn: TextView
    private lateinit var settingsLayoutStatus: TextView

    private lateinit var pauseTelemetry: TextView
    private lateinit var pauseViewBtn: TextView
    private lateinit var pauseAudioBtn: TextView

    private lateinit var matchOverBanner: TextView
    private lateinit var matchOverSub: TextView
    private lateinit var matchOverRule: View
    private lateinit var matchOverTable: LinearLayout
    private lateinit var matchOverRankBadge: RankBadgeView
    private lateinit var matchOverExpText: TextView
    private lateinit var matchOverExpFill: View
    private lateinit var matchOverPromoBanner: TextView
    private lateinit var playAgainBtn: TextView

    // DA2 Rank UI views
    private lateinit var menuRankBadge: RankBadgeView
    private lateinit var menuExpFill: View
    private lateinit var ranksSummaryBadge: RankBadgeView
    private lateinit var ranksSummaryTitle: TextView
    private lateinit var ranksSummaryStats: TextView
    private lateinit var ranksSummaryExpFill: View
    private lateinit var ranksListContainer: LinearLayout

    private lateinit var lanRoomsContainer: LinearLayout
    private lateinit var lanIpLabel: TextView
    private lateinit var lanArenaBtn: TextView
    private lateinit var callsignInput: EditText
    private lateinit var manualIpInput: EditText

    private var selectedArena = ArenaType.OUTPOST
    private var selectedDifficulty = Difficulty.VETERAN
    private var selectedDurationSec = 180
    private var selectedPrimary = WeaponType.RIFLE
    @Volatile private var pendingTargetPhase: MatchPhase? = null
    private var matchStatsRecorded = false
    private var lastMatchExpResult: MatchExpResult? = null
    private lateinit var menuCareerLabel: TextView
    private var ranksMenuOpen = false
    private var lanBotCount = 2
    private var lastObservedPhase = MatchPhase.MENU
    private var lanMenuOpen = false
    private var loadoutMenuOpen = false
    private var settingsMenuOpen = false
    private var customizeHudOpen = false
    private var savedLayoutBackup = ""
    private var forceUpdateShown = false
    private lateinit var pauseRestartBtn: TextView

    private val uiHandler = Handler(Looper.getMainLooper())
    private val lanRefreshRunnable = object : Runnable {
        override fun run() {
            if (lanMenuOpen) {
                refreshDynamicLabels()
                refreshLanRoomsUi()
                uiHandler.postDelayed(this, 1000)
            }
        }
    }

    // Pure borderless AAA typographic palette — zero boxy button fills!
    private val colFullScrim = Color.parseColor("#E4070A0F")
    private val colHairline = Color.parseColor("#38FFFFFF")
    private val colText = Color.parseColor("#F5F7FA")
    private val colMuted = Color.parseColor("#9DA8B8")
    private val colGold = Color.parseColor("#F5C836")
    private val colCrimson = Color.parseColor("#E04B42")
    private val colDarkInk = Color.parseColor("#080B10")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUi()

        prefs = getSharedPreferences("dieforwin_prefs", Context.MODE_PRIVATE)
        sound = SoundEngine(this)
        val map = OutpostMap()
        world = GameWorld(map, sound)
        lan = LanMultiplayer(world, this).apply {
            onHostDisconnected = {
                runOnUiThread {
                    val reason = statusText
                    stop()
                    hudView.clearAllInputs()
                    world.lanBannerText = ""
                    Toast.makeText(this@MainActivity, reason, Toast.LENGTH_LONG).show()
                    pendingTargetPhase = MatchPhase.MENU
                    glView.queueEvent {
                        world.phase = MatchPhase.MENU
                        world.isLanClientMode = false
                        pendingTargetPhase = null
                    }
                    lastObservedPhase = MatchPhase.MENU
                    syncOverlays()
                }
            }
        }

        rootLayout = FrameLayout(this).apply { setBackgroundColor(colDarkInk) }

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            renderer = GameRenderer(this@MainActivity, world) {
                runOnUiThread {
                    if (lan.role != NetRole.OFFLINE) {
                        world.lanBannerText = lan.statusText
                    }
                    hudView.invalidate()
                    val target = pendingTargetPhase
                    if (target != null) {
                        if (world.phase == target) {
                            pendingTargetPhase = null
                            lastObservedPhase = world.phase
                        }
                    } else if (world.phase != lastObservedPhase) {
                        // LAN host started a new round: let the next result count towards career stats.
                        if (lastObservedPhase == MatchPhase.MATCH_OVER && world.phase == MatchPhase.PLAYING) {
                            matchStatsRecorded = false
                            lastMatchExpResult = null
                        }
                        lastObservedPhase = world.phase
                        syncOverlays()
                    }
                }
            }
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }

        hudView = HudView(
            context = this,
            world = world,
            onPauseClick = { pauseMatch() },
            onMuteToggle = {
                sound.muted = !sound.muted
                refreshDynamicLabels()
            },
            isMuted = { sound.muted }
        ).apply {
            cameraSensitivity = prefs.getFloat("cam_sensitivity", 1.0f).coerceIn(0.30f, 2.50f)
            importLayoutString(prefs.getString("hud_layout_v1", "") ?: "")
        }

        menuOverlay = buildBorderlessLobby()
        loadoutOverlay = buildLoadoutScreen()
        settingsOverlay = buildSettingsScreen()
        customizeOverlay = buildCustomizeControlsBar()
        lanOverlay = buildLanScreen()
        ranksOverlay = buildRanksScreen()
        pauseOverlay = buildPauseScreen()
        matchOverOverlay = buildMatchOverScreen()

        rootLayout.addView(glView, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(hudView, FrameLayout.LayoutParams(-1, -1))

        // Background-free floating 1P/3P camera switch right below circular radar
        camTogglePill = cleanText("1P FPS", 10.5f, colGold, true).apply {
            setPadding(dp(4), dp(4), dp(8), dp(4))
            setOnClickListener {
                renderer.firstPerson = !renderer.firstPerson
                refreshDynamicLabels()
            }
        }
        rootLayout.addView(camTogglePill, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(20); topMargin = dp(104)
        })

        rootLayout.addView(menuOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(loadoutOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(settingsOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(customizeOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(lanOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(ranksOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(pauseOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(matchOverOverlay, FrameLayout.LayoutParams(-1, -1))

        setContentView(rootLayout)
        refreshDynamicLabels()
        syncOverlays()

        UpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME) { updateInfo ->
            if (updateInfo != null) {
                runOnUiThread { showForceUpdateScreen(updateInfo) }
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** Crisp floating typography with subtle drop shadow so it pops cleanly over any scene with ZERO box */
    private fun cleanText(text: String, sizeSp: Float, color: Int = colText, bold: Boolean = true): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            typeface = GameFont.bold(this@MainActivity)
            setShadowLayer(dp(4).toFloat(), 0f, dp(1).toFloat(), Color.argb(220, 0, 0, 0))
            isSingleLine = true
        }

    /** Underline-only drawable attached directly to TextView so it NEVER stretches wider than the text */
    private fun underlineDrawable(color: Int): LayerDrawable {
        val bar = GradientDrawable().apply { setColor(color) }
        return LayerDrawable(arrayOf(bar)).apply {
            setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
            setLayerHeight(0, dp(2))
        }
    }

    /** Compact, background-free clickable text button (strictly wraps text width, never stretches) */
    private fun ghostButton(
        label: String,
        sizeSp: Float = 13f,
        color: Int = colText,
        underlineColor: Int? = null,
        onClick: () -> Unit
    ): TextView = cleanText(label, sizeSp, color, true).apply {
        letterSpacing = 0.06f
        setPadding(dp(4), dp(6), dp(4), if (underlineColor != null) dp(8) else dp(6))
        if (underlineColor != null) {
            background = underlineDrawable(underlineColor)
        }
        setOnClickListener {
            onClick()
            animate().cancel()
            alpha = 0.65f
            animate().alpha(1f).setDuration(110).start()
        }
    }

    private fun hairlineH(color: Int = colHairline): View = View(this).apply { setBackgroundColor(color) }

    /** Clean underlined input field with zero boxed background */
    private fun underlinedInput(hintText: String, initial: String = ""): EditText =
        EditText(this).apply {
            if (initial.isNotEmpty()) setText(initial)
            hint = hintText
            setTextColor(colText)
            setHintTextColor(colMuted)
            textSize = 13f
            typeface = GameFont.bold(this@MainActivity)
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(0, dp(6), 0, dp(6))
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
        }

    private fun cycleArena() {
        val maps = ArenaType.values()
        selectedArena = maps[(maps.indexOf(selectedArena) + 1) % maps.size]
        val arena = selectedArena
        glView.queueEvent { world.map.loadArena(arena) }
        refreshDynamicLabels()
    }

    private fun clearKeyboardFocus() {
        currentFocus?.let { v ->
            v.clearFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(v.windowToken, 0)
        }
        hideSystemUi()
    }

    private fun formatClock(sec: Float): String {
        val s = sec.toInt().coerceAtLeast(0)
        return String.format("%d:%02d", s / 60, s % 60)
    }

    private fun recordMatchCareerStats(won: Boolean): MatchExpResult {
        val existing = lastMatchExpResult
        if (matchStatsRecorded && existing != null) return existing
        matchStatsRecorded = true
        val p = world.playerOrNull
        val kills = p?.kills ?: 0
        val prevExp = prefs.getInt("career_exp", 0)
        val prevKills = prefs.getInt("career_kills", 0)
        val prevWins = prefs.getInt("career_wins", 0)
        val prevBest = prefs.getInt("career_best_streak", 0)
        val res = RankSystem.calculateMatchExp(prevExp, kills, won)
        lastMatchExpResult = res
        prefs.edit()
            .putInt("career_exp", res.totalExpAfter)
            .putInt("career_kills", prevKills + kills)
            .putInt("career_wins", prevWins + if (won) 1 else 0)
            .putInt("career_best_streak", maxOf(prevBest, world.bestStreak))
            .apply()
        return res
    }

    private fun cycleRules() {
        val diffs = Difficulty.values()
        selectedDifficulty = diffs[(diffs.indexOf(selectedDifficulty) + 1) % diffs.size]
        selectedDurationSec = when (selectedDifficulty) {
            Difficulty.RECRUIT -> 120
            Difficulty.VETERAN -> 180
            Difficulty.COMMANDO -> 240
        }
        refreshDynamicLabels()
    }

    private fun launchOfflineMatch() {
        clearKeyboardFocus()
        lan.stop()
        hudView.clearAllInputs()
        matchStatsRecorded = false
        lastMatchExpResult = null
        val arena = selectedArena
        val diff = selectedDifficulty
        val dur = selectedDurationSec
        val primary = selectedPrimary
        pendingTargetPhase = MatchPhase.PLAYING
        glView.queueEvent {
            world.map.loadArena(arena)
            world.playerLoadout = primary
            world.startNewMatch(diff, dur)
            pendingTargetPhase = null
        }
        lastObservedPhase = MatchPhase.PLAYING
        syncOverlays()
    }

    private fun openLanLobby() {
        lanMenuOpen = true
        lanIpLabel.text = "LOCAL WI-FI IP · ${lan.getLocalIpAddress()}"
        lan.startDiscoveryListener()
        refreshDynamicLabels()
        syncOverlays()
        uiHandler.removeCallbacks(lanRefreshRunnable)
        uiHandler.post(lanRefreshRunnable)
    }

    private fun refreshDynamicLabels() {
        val fpsLabel = if (::renderer.isInitialized && renderer.firstPerson) "1P FPS" else "3P OTS"
        if (::camTogglePill.isInitialized) {
            camTogglePill.text = fpsLabel
            camTogglePill.setTextColor(if (renderer.firstPerson) colGold else colText)
        }
        if (::menuAudioBtn.isInitialized) {
            menuAudioBtn.text = if (sound.muted) "SFX OFF" else "SFX ON"
            menuAudioBtn.setTextColor(if (sound.muted) colMuted else colGold)
        }
        if (::menuViewBtn.isInitialized) {
            menuViewBtn.text = fpsLabel
        }
        if (::menuMapValue.isInitialized) {
            menuMapValue.text = "${selectedArena.displayName} · ${selectedArena.subtitle}"
        }
        if (::menuLoadoutValue.isInitialized) {
            menuLoadoutValue.text = "${selectedPrimary.shortName} + PISTOL"
        }
        if (::menuRulesValue.isInitialized) {
            menuRulesValue.text = "${selectedDifficulty.label} · ${selectedDurationSec / 60}:00 TIMED"
        }
        if (::menuCareerLabel.isInitialized) {
            val exp = prefs.getInt("career_exp", 0)
            val rank = RankSystem.rankForExp(exp)
            val next = RankSystem.nextRank(rank)
            val expStr = if (next != null) "$exp/${next.minExp} EXP" else "$exp EXP · MAX"
            menuCareerLabel.text = "LVL ${rank.level} ${rank.title} · $expStr"
            if (::menuRankBadge.isInitialized) menuRankBadge.insignia = rank.insignia
            if (::menuExpFill.isInitialized) {
                val frac = RankSystem.progressFraction(exp).coerceIn(0.04f, 1f)
                val lp = menuExpFill.layoutParams
                lp.width = (dp(140) * frac).toInt()
                menuExpFill.layoutParams = lp
            }
        }
        if (::menuDeployMeta.isInitialized) {
            menuDeployMeta.text = "${selectedArena.displayName} / ${selectedPrimary.shortName} / ${selectedDifficulty.label}"
        }
        if (::lanArenaBtn.isInitialized) {
            lanArenaBtn.text = "MAP: ${selectedArena.displayName}"
        }
        if (::pauseViewBtn.isInitialized) {
            pauseViewBtn.text = "CAM · $fpsLabel"
        }
        if (::pauseAudioBtn.isInitialized) {
            pauseAudioBtn.text = if (sound.muted) "SFX · OFF" else "SFX · ON"
        }
        if (::sensValueLabel.isInitialized) {
            val pct = (hudView.cameraSensitivity * 100f).toInt()
            val tier = when {
                pct < 75 -> "LOW"
                pct <= 125 -> "NORMAL"
                pct <= 185 -> "HIGH"
                else -> "ULTRA"
            }
            sensValueLabel.text = "$pct% ($tier)"
        }
        if (::settingsCamBtn.isInitialized) {
            settingsCamBtn.text = "CAM · $fpsLabel"
        }
        if (::settingsAudioBtn.isInitialized) {
            settingsAudioBtn.text = if (sound.muted) "SFX · OFF" else "SFX · ON"
            settingsAudioBtn.setTextColor(if (sound.muted) colMuted else colGold)
        }
        if (::settingsLayoutStatus.isInitialized) {
            settingsLayoutStatus.text = if (hudView.hasCustomLayout()) "CUSTOM HUD ACTIVE" else "DEFAULT HUD ACTIVE"
        }
    }

    // =========================================================================
    // 1. BORDERLESS CINEMATIC MAIN LOBBY (COMPACT, PROPERLY ANCHORED)
    // =========================================================================
    private fun buildBorderlessLobby(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colDarkInk); isClickable = true }

        val bg = ImageView(this).apply {
            setImageResource(R.drawable.menu_bg_cod)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        wrap.addView(bg, FrameLayout.LayoutParams(-1, -1))

        // Atmospheric edge vignettes so floating typography stays sharp while hero shines in the center
        wrap.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#CC06080C"), Color.parseColor("#3806080C"), Color.TRANSPARENT, Color.parseColor("#C006080C"))
            )
        }, FrameLayout.LayoutParams(-1, -1))

        wrap.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(Color.parseColor("#D806080C"), Color.TRANSPARENT)
            )
        }, FrameLayout.LayoutParams(-1, dp(88), Gravity.BOTTOM))

        // Structured 3-band layout (Top Bar -> Middle Side Columns -> Bottom Bar) so nothing overlaps
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(12))
        }

        // --- TOP BAR ---
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val topLeft = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener {
                ranksMenuOpen = true
                populateRanksScreen()
                syncOverlays()
            }
        }
        menuRankBadge = RankBadgeView(this)
        topLeft.addView(menuRankBadge, LinearLayout.LayoutParams(dp(34), dp(34)))
        val idCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0) }
        idCol.addView(cleanText("DIEFORWIN · v${BuildConfig.VERSION_NAME}", 13f, colText, true).apply { letterSpacing = 0.10f })
        menuCareerLabel = cleanText("LVL 1 PRIVATE · 0/20 EXP", 9f, colGold, true).apply { letterSpacing = 0.05f }
        idCol.addView(menuCareerLabel)
        val expTrack = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#32FFFFFF")) }
        menuExpFill = View(this).apply { setBackgroundColor(colGold) }
        expTrack.addView(menuExpFill, FrameLayout.LayoutParams(dp(8), dp(2)))
        idCol.addView(expTrack, LinearLayout.LayoutParams(dp(140), dp(2)).apply { topMargin = dp(3) })
        topLeft.addView(idCol)

        val topRight = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        menuViewBtn = cleanText("1P FPS", 11f, colText, true).apply {
            letterSpacing = 0.05f
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { renderer.firstPerson = !renderer.firstPerson; refreshDynamicLabels() }
        }
        menuAudioBtn = cleanText("SFX ON", 11f, colGold, true).apply {
            letterSpacing = 0.05f
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { sound.muted = !sound.muted; refreshDynamicLabels() }
        }
        val menuSettingsBtn = ghostButton("SETTINGS", 11f, colText, colGold) {
            settingsMenuOpen = true
            refreshDynamicLabels()
            syncOverlays()
        }
        topRight.addView(menuViewBtn)
        topRight.addView(cleanText("·", 11f, colMuted, false))
        topRight.addView(menuAudioBtn)
        topRight.addView(cleanText("·", 11f, colMuted, false).apply { setPadding(0, 0, dp(6), 0) })
        topRight.addView(menuSettingsBtn, LinearLayout.LayoutParams(-2, -2))

        topBar.addView(topLeft, LinearLayout.LayoutParams(0, -2, 1f))
        topBar.addView(topRight, LinearLayout.LayoutParams(-2, -2))
        shell.addView(topBar, LinearLayout.LayoutParams(-1, -2))

        // --- MIDDLE BAND (Left Stack + Center Hero Open Space + Right Stack) ---
        val midRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        menuLeftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun leftMenuItem(tag: String, value: String, onClick: () -> Unit): Pair<LinearLayout, TextView> {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(7), dp(12), dp(7))
                setOnClickListener {
                    onClick()
                    animate().cancel()
                    alpha = 0.65f
                    animate().alpha(1f).setDuration(110).start()
                }
            }
            item.addView(cleanText(tag, 12.5f, colText, true).apply { letterSpacing = 0.08f })
            val valTv = cleanText(value, 9.5f, colMuted, false).apply {
                letterSpacing = 0.03f
                setPadding(0, dp(1), 0, 0)
            }
            item.addView(valTv)
            return Pair(item, valTv)
        }

        val (mapItem, mapVal) = leftMenuItem("MAP", "${selectedArena.displayName} · ${selectedArena.subtitle}") { cycleArena() }
        val (loadoutItem, loadoutVal) = leftMenuItem("LOADOUT", "${selectedPrimary.shortName} + PISTOL") {
            loadoutMenuOpen = true
            syncOverlays()
        }
        val (rulesItem, rulesVal) = leftMenuItem("RULES", "${selectedDifficulty.label} · ${selectedDurationSec / 60}:00 TIMED") { cycleRules() }
        menuMapValue = mapVal
        menuLoadoutValue = loadoutVal
        menuRulesValue = rulesVal

        menuLeftCol.addView(mapItem, LinearLayout.LayoutParams(-2, -2))
        menuLeftCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(120), dp(1)))
        menuLeftCol.addView(loadoutItem, LinearLayout.LayoutParams(-2, -2))
        menuLeftCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(120), dp(1)))
        menuLeftCol.addView(rulesItem, LinearLayout.LayoutParams(-2, -2))

        menuRightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        fun rightModeItem(title: String, sub: String, highlightGold: Boolean, onClick: () -> Unit): LinearLayout {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                setPadding(dp(12), dp(8), 0, dp(8))
                setOnClickListener {
                    onClick()
                    animate().cancel()
                    alpha = 0.65f
                    animate().alpha(1f).setDuration(110).start()
                }
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(cleanText(title, 14f, if (highlightGold) colGold else colText, true).apply { letterSpacing = 0.08f })
            row.addView(View(this).apply {
                setBackgroundColor(if (highlightGold) colGold else Color.parseColor("#88FFFFFF"))
            }, LinearLayout.LayoutParams(dp(3), dp(14)).apply { leftMargin = dp(8) })
            item.addView(row, LinearLayout.LayoutParams(-2, -2))
            item.addView(cleanText(sub, 9f, colMuted, false).apply {
                letterSpacing = 0.04f
                setPadding(0, dp(1), dp(11), 0)
            })
            return item
        }

        menuRightCol.addView(rightModeItem("MULTIPLAYER", "LOCAL WI-FI LAN", true) { openLanLobby() }, LinearLayout.LayoutParams(-2, -2))
        menuRightCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(125), dp(1)))
        menuRightCol.addView(rightModeItem("SKIRMISH", "OFFLINE BOTS", false) { launchOfflineMatch() }, LinearLayout.LayoutParams(-2, -2))

        midRow.addView(menuLeftCol, LinearLayout.LayoutParams(-2, -2))
        midRow.addView(View(this), LinearLayout.LayoutParams(0, dp(1), 1f))
        midRow.addView(menuRightCol, LinearLayout.LayoutParams(-2, -2))
        shell.addView(midRow, LinearLayout.LayoutParams(-1, 0, 1f))

        // --- BOTTOM BAR ---
        menuBottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        menuDeployMeta = cleanText(
            "${selectedArena.displayName} / ${selectedPrimary.shortName} / ${selectedDifficulty.label}",
            10f, colMuted, true
        ).apply { letterSpacing = 0.06f }

        val playTrigger = ghostButton("DEPLOY ▸", 16f, colGold, colGold) { launchOfflineMatch() }

        menuBottomRow.addView(menuDeployMeta, LinearLayout.LayoutParams(0, -2, 1f))
        menuBottomRow.addView(playTrigger, LinearLayout.LayoutParams(-2, -2))
        shell.addView(menuBottomRow, LinearLayout.LayoutParams(-1, -2))

        wrap.addView(shell, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    // =========================================================================
    // 1B. BORDERLESS SETTINGS SCREEN (CAMERA SENSITIVITY + CUSTOMIZE CONTROLS)
    // =========================================================================
    private fun buildSettingsScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim); isClickable = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(16), dp(28), dp(16))
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(cleanText("SETTINGS", 18f, colText, true).apply { letterSpacing = 0.12f }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ghostButton("DONE ▸", 12.5f, colGold, colGold) {
            settingsMenuOpen = false
            prefs.edit().putFloat("cam_sensitivity", hudView.cameraSensitivity).apply()
            refreshDynamicLabels()
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2))
        root.addView(header)
        root.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(8); bottomMargin = dp(16) })

        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        // Left column: Camera Sensitivity
        val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        leftCol.addView(cleanText("CAMERA SENSITIVITY", 11f, colGold, true).apply { letterSpacing = 0.08f })
        sensValueLabel = cleanText("100% (NORMAL)", 13.5f, colText, true).apply {
            setPadding(0, dp(4), 0, dp(8))
        }
        leftCol.addView(sensValueLabel)

        sensSeekBar = SeekBar(this).apply {
            max = 220 // 30%..250%
            progress = ((hudView.cameraSensitivity * 100f).toInt() - 30).coerceIn(0, 220)
            progressTintList = ColorStateList.valueOf(colGold)
            thumbTintList = ColorStateList.valueOf(colGold)
            progressBackgroundTintList = ColorStateList.valueOf(colHairline)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, prog: Int, fromUser: Boolean) {
                    hudView.cameraSensitivity = (30 + prog) / 100f
                    refreshDynamicLabels()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    prefs.edit().putFloat("cam_sensitivity", hudView.cameraSensitivity).apply()
                }
            })
        }
        leftCol.addView(sensSeekBar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val sensStepRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        sensStepRow.addView(ghostButton("-10%", 11f, colMuted, null) {
            val next = (hudView.cameraSensitivity - 0.10f).coerceIn(0.30f, 2.50f)
            hudView.cameraSensitivity = next
            sensSeekBar.progress = ((next * 100f).toInt() - 30).coerceIn(0, 220)
            prefs.edit().putFloat("cam_sensitivity", next).apply()
            refreshDynamicLabels()
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(14) })
        sensStepRow.addView(ghostButton("RESET", 11f, colText, null) {
            hudView.cameraSensitivity = 1.0f
            sensSeekBar.progress = 70
            prefs.edit().putFloat("cam_sensitivity", 1.0f).apply()
            refreshDynamicLabels()
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(14) })
        sensStepRow.addView(ghostButton("+10%", 11f, colMuted, null) {
            val next = (hudView.cameraSensitivity + 0.10f).coerceIn(0.30f, 2.50f)
            hudView.cameraSensitivity = next
            sensSeekBar.progress = ((next * 100f).toInt() - 30).coerceIn(0, 220)
            prefs.edit().putFloat("cam_sensitivity", next).apply()
            refreshDynamicLabels()
        }, LinearLayout.LayoutParams(-2, -2))
        leftCol.addView(sensStepRow, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(14) })

        val prefRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        settingsCamBtn = cleanText("CAM · 1P FPS", 11f, colText, true).apply {
            setPadding(0, dp(6), dp(12), dp(6))
            setOnClickListener { renderer.firstPerson = !renderer.firstPerson; refreshDynamicLabels() }
        }
        settingsAudioBtn = cleanText("SFX · ON", 11f, colGold, true).apply {
            setPadding(dp(10), dp(6), 0, dp(6))
            setOnClickListener { sound.muted = !sound.muted; refreshDynamicLabels() }
        }
        prefRow.addView(settingsCamBtn)
        prefRow.addView(cleanText("·", 11f, colMuted, false))
        prefRow.addView(settingsAudioBtn)
        leftCol.addView(prefRow, LinearLayout.LayoutParams(-2, -2))

        // Right column: Customize Controls
        val rightCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rightCol.addView(cleanText("CUSTOMIZE CONTROLS", 11f, colGold, true).apply { letterSpacing = 0.08f })
        settingsLayoutStatus = cleanText("DEFAULT HUD ACTIVE", 10.5f, colMuted, false).apply {
            setPadding(0, dp(4), 0, dp(6))
        }
        rightCol.addView(settingsLayoutStatus)
        val descTv = TextView(this).apply {
            text = "Drag Fire, Scope, Jump, Crouch, Melee, Grenade, Reload, Pickup, Joystick, and Gun Bar anywhere."
            textSize = 11f
            setTextColor(colText)
            typeface = GameFont.bold(this@MainActivity)
            setPadding(0, 0, 0, dp(14))
        }
        rightCol.addView(descTv)

        val ctrlBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        ctrlBtnRow.addView(ghostButton("EDIT HUD ▸", 13f, colGold, colGold) {
            savedLayoutBackup = hudView.exportLayoutString()
            settingsMenuOpen = false
            customizeHudOpen = true
            hudView.editMode = true
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(20) })

        ctrlBtnRow.addView(ghostButton("RESET HUD", 11.5f, colMuted, null) {
            hudView.resetLayoutToDefaults()
            prefs.edit().remove("hud_layout_v1").apply()
            refreshDynamicLabels()
        }, LinearLayout.LayoutParams(-2, -2))
        rightCol.addView(ctrlBtnRow, LinearLayout.LayoutParams(-2, -2))

        cols.addView(leftCol, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(24) })
        cols.addView(View(this).apply { setBackgroundColor(colHairline) }, LinearLayout.LayoutParams(dp(1), dp(170)).apply { rightMargin = dp(24) })
        cols.addView(rightCol, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(cols)

        wrap.addView(root, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    /** Compact floating toolbar at bottom-center while dragging controls in Customize Controls mode */
    private fun buildCustomizeControlsBar(): FrameLayout {
        val wrap = FrameLayout(this)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        bar.addView(ghostButton("RESET", 11.5f, colMuted, null) {
            hudView.resetLayoutToDefaults()
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(16) })
        bar.addView(ghostButton("CANCEL", 11.5f, colCrimson, null) { cancelHudEdit() }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(16) })
        bar.addView(ghostButton("SAVE ▸", 12.5f, colGold, colGold) {
            prefs.edit().putString("hud_layout_v1", hudView.exportLayoutString()).apply()
            hudView.editMode = false
            customizeHudOpen = false
            settingsMenuOpen = true
            refreshDynamicLabels()
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2))

        wrap.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(12)
        })
        return wrap
    }

    // =========================================================================
    // 2. BORDERLESS FULL-SCREEN GUNSMITH / LOADOUT SCREEN
    // =========================================================================
    private fun buildLoadoutScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim); isClickable = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(16), dp(28), dp(16))
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(cleanText("LOADOUT", 18f, colText, true).apply { letterSpacing = 0.12f }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ghostButton("DONE ▸", 12.5f, colGold, colGold) {
            loadoutMenuOpen = false
            refreshDynamicLabels()
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2))
        root.addView(header)
        root.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(8); bottomMargin = dp(14) })

        val primaries = listOf(WeaponType.RIFLE, WeaponType.SHOTGUN, WeaponType.SNIPER)
        val topBars = mutableListOf<View>()
        val titleViews = mutableListOf<TextView>()
        val eqLabels = mutableListOf<TextView>()

        fun refreshSelection() {
            primaries.forEachIndexed { idx, wt ->
                val active = wt == selectedPrimary
                topBars[idx].setBackgroundColor(if (active) colGold else colHairline)
                titleViews[idx].setTextColor(if (active) colGold else colText)
                eqLabels[idx].text = if (active) "EQUIPPED" else "EQUIP"
                eqLabels[idx].setTextColor(if (active) colGold else colMuted)
            }
        }

        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (wt in primaries) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setOnClickListener {
                    selectedPrimary = wt
                    refreshSelection()
                    refreshDynamicLabels()
                }
            }
            val topBar = View(this)
            topBars.add(topBar)
            col.addView(topBar, LinearLayout.LayoutParams(-1, dp(2)).apply { bottomMargin = dp(8) })

            val tView = cleanText(wt.shortName, 14.5f, colText, true).apply { letterSpacing = 0.08f }
            titleViews.add(tView)
            col.addView(tView)

            val roleDesc = when (wt) {
                WeaponType.RIFLE -> "AUTO · VERSATILE"
                WeaponType.SHOTGUN -> "7 PELLETS · CQB"
                WeaponType.SNIPER -> "OPTIC · HIGH DMG"
                else -> "SIDEARM"
            }
            col.addView(cleanText(roleDesc, 9f, colMuted, false).apply { setPadding(0, dp(2), 0, dp(10)) })

            fun addStat(name: String, frac: Float) {
                col.addView(cleanText(name, 8.5f, colMuted, true))
                val track = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#2AFFFFFF")) }
                val fill = View(this).apply { setBackgroundColor(colGold) }
                track.addView(fill, FrameLayout.LayoutParams((dp(120) * frac.coerceIn(0.15f, 1f)).toInt(), dp(3)))
                col.addView(track, LinearLayout.LayoutParams(-1, dp(3)).apply { topMargin = dp(3); bottomMargin = dp(7) })
            }
            addStat("DAMAGE", (wt.damage * wt.pellets) / 115f)
            addStat("FIRE RATE", (0.14f / wt.fireInterval).coerceIn(0.15f, 1f))
            addStat("RANGE", wt.range / 95f)
            addStat("MAG (${wt.magSize})", wt.magSize / 30f)

            val eqTv = cleanText("", 9.5f, colGold, true).apply {
                letterSpacing = 0.08f
                setPadding(0, dp(4), 0, 0)
            }
            eqLabels.add(eqTv)
            col.addView(eqTv)

            cols.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(12) })
        }
        refreshSelection()
        root.addView(cols, LinearLayout.LayoutParams(-1, 0, 1f))

        root.addView(cleanText("SECONDARY: PISTOL (12 RD) · LETHAL: 3× GRENADE", 9.5f, colMuted, false))
        wrap.addView(root, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    // =========================================================================
    // 3. BORDERLESS FULL-SCREEN LOCAL WI-FI / LAN LOBBY
    // =========================================================================
    private fun buildLanScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim); isClickable = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(16), dp(28), dp(16))
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(cleanText("LOCAL WI-FI LAN", 18f, colText, true).apply { letterSpacing = 0.10f }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ghostButton("BACK", 12f, colMuted, null) {
            clearKeyboardFocus()
            lanMenuOpen = false
            lan.stop()
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2))
        root.addView(header)
        lanIpLabel = cleanText("LOCAL WI-FI IP · ...", 10f, colGold, true).apply {
            setPadding(0, dp(2), 0, dp(6))
        }
        root.addView(lanIpLabel)
        root.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(14) })

        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        // Left: Host Setup
        val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        leftCol.addView(cleanText("HOST MATCH", 10.5f, colGold, true).apply { setPadding(0, 0, 0, dp(6)) })

        callsignInput = underlinedInput("CALLSIGN", "SOLDIER")
        leftCol.addView(callsignInput, LinearLayout.LayoutParams(-1, -2))
        leftCol.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(10) })

        val optRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val botOptions = listOf(0, 2, 4)
        val botTv = cleanText("BOTS: $lanBotCount", 11.5f, colText, true).apply {
            setPadding(0, dp(6), dp(12), dp(6))
            setOnClickListener {
                lanBotCount = botOptions[(botOptions.indexOf(lanBotCount) + 1) % botOptions.size]
                text = "BOTS: $lanBotCount"
            }
        }
        lanArenaBtn = cleanText("MAP: ${selectedArena.displayName}", 11.5f, colText, true).apply {
            setPadding(dp(8), dp(6), 0, dp(6))
            setOnClickListener { cycleArena() }
        }
        optRow.addView(botTv)
        optRow.addView(cleanText("·", 11.5f, colMuted, false))
        optRow.addView(lanArenaBtn)
        leftCol.addView(optRow, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(14) })

        leftCol.addView(ghostButton("HOST & PLAY ▸", 13.5f, colGold, colGold) {
            clearKeyboardFocus()
            lanMenuOpen = false
            hudView.clearAllInputs()
            matchStatsRecorded = false
            lastMatchExpResult = null
            val arena = selectedArena
            val callsign = callsignInput.text.toString()
            val bots = lanBotCount
            val diff = selectedDifficulty
            val dur = selectedDurationSec
            val primary = selectedPrimary
            pendingTargetPhase = MatchPhase.PLAYING
            glView.queueEvent {
                world.map.loadArena(arena)
                world.playerLoadout = primary
                lan.startHost(callsign, bots, diff, dur)
                pendingTargetPhase = null
            }
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2))

        // Right: Join Setup
        val rightCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rightCol.addView(cleanText("JOIN NEARBY MATCH", 10.5f, colGold, true).apply { setPadding(0, 0, 0, dp(6)) })

        val joinRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        manualIpInput = underlinedInput("HOST IP (192.168.43.1)")
        joinRow.addView(manualIpInput, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10) })
        joinRow.addView(ghostButton("JOIN ▸", 12.5f, colGold, colGold) {
            val ip = manualIpInput.text.toString().trim()
            if (ip.isNotEmpty()) {
                clearKeyboardFocus()
                lanMenuOpen = false
                hudView.clearAllInputs()
                matchStatsRecorded = false
                lastMatchExpResult = null
                val callsign = callsignInput.text.toString()
                val primary = selectedPrimary
                pendingTargetPhase = MatchPhase.PLAYING
                glView.queueEvent {
                    world.playerLoadout = primary
                    lan.joinHost(ip, callsign)
                    pendingTargetPhase = null
                }
                lastObservedPhase = MatchPhase.PLAYING
                syncOverlays()
            }
        }, LinearLayout.LayoutParams(-2, -2))
        rightCol.addView(joinRow)
        rightCol.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(10) })

        val scroll = ScrollView(this)
        lanRoomsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(lanRoomsContainer)
        rightCol.addView(scroll, LinearLayout.LayoutParams(-1, dp(105)))

        cols.addView(leftCol, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(20) })
        cols.addView(View(this).apply { setBackgroundColor(colHairline) }, LinearLayout.LayoutParams(dp(1), dp(165)).apply { rightMargin = dp(20) })
        cols.addView(rightCol, LinearLayout.LayoutParams(0, -2, 1.15f))
        root.addView(cols)

        wrap.addView(root, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    private fun refreshLanRoomsUi() {
        lanRoomsContainer.removeAllViews()
        val rooms = lan.discoveredRooms
        if (rooms.isEmpty()) {
            lanRoomsContainer.addView(cleanText("Scanning same Wi-Fi / Hotspot...", 11f, colMuted, false))
            return
        }
        for (r in rooms) {
            val row = ghostButton("${r.hostName} · ${r.hostIp} (${r.playerCount}/${r.maxPlayers}) ▸", 11.5f, colText, colHairline) {
                clearKeyboardFocus()
                lanMenuOpen = false
                hudView.clearAllInputs()
                matchStatsRecorded = false
                lastMatchExpResult = null
                val callsign = callsignInput.text.toString()
                val primary = selectedPrimary
                pendingTargetPhase = MatchPhase.PLAYING
                glView.queueEvent {
                    world.playerLoadout = primary
                    lan.joinHost(r.hostIp, callsign)
                    pendingTargetPhase = null
                }
                lastObservedPhase = MatchPhase.PLAYING
                syncOverlays()
            }
            lanRoomsContainer.addView(row, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(6) })
        }
    }

    // =========================================================================
    // 3B. BORDERLESS MINI MILITIA DA2 RANKS & SERVICE RECORD SCREEN
    // =========================================================================
    private fun buildRanksScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim); isClickable = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(14), dp(28), dp(14))
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(cleanText("MILITARY RANKS", 17.5f, colText, true).apply { letterSpacing = 0.12f }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ghostButton("DONE ▸", 12.5f, colGold, colGold) {
            ranksMenuOpen = false
            refreshDynamicLabels()
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2))
        root.addView(header)
        root.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(6); bottomMargin = dp(10) })

        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        // Left: Current DA2 Rank Profile
        val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        ranksSummaryBadge = RankBadgeView(this)
        leftCol.addView(ranksSummaryBadge, LinearLayout.LayoutParams(dp(64), dp(64)).apply { bottomMargin = dp(8) })
        ranksSummaryTitle = cleanText("LVL 1 · PRIVATE", 13.5f, colGold, true).apply { letterSpacing = 0.08f }
        leftCol.addView(ranksSummaryTitle, LinearLayout.LayoutParams(-2, -2))
        ranksSummaryStats = cleanText("", 9.5f, colMuted, true).apply { setPadding(0, dp(4), 0, dp(8)) }
        leftCol.addView(ranksSummaryStats, LinearLayout.LayoutParams(-2, -2))
        val sumTrack = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#2EFFFFFF")) }
        ranksSummaryExpFill = View(this).apply { setBackgroundColor(colGold) }
        sumTrack.addView(ranksSummaryExpFill, FrameLayout.LayoutParams(dp(12), dp(4)))
        leftCol.addView(sumTrack, LinearLayout.LayoutParams(dp(170), dp(4)).apply { bottomMargin = dp(10) })
        leftCol.addView(cleanText("DA2 EXP: +1 KILL · +10 MATCH · +5 WIN", 8.5f, colMuted, false), LinearLayout.LayoutParams(-2, -2))

        // Right: All 23 DA2 Military Ranks
        val scroll = ScrollView(this)
        ranksListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(ranksListContainer)

        cols.addView(leftCol, LinearLayout.LayoutParams(0, -2, 0.85f).apply { rightMargin = dp(20) })
        cols.addView(View(this).apply { setBackgroundColor(colHairline) }, LinearLayout.LayoutParams(dp(1), dp(185)).apply { rightMargin = dp(20) })
        cols.addView(scroll, LinearLayout.LayoutParams(0, dp(195), 1.25f))
        root.addView(cols)

        wrap.addView(root, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    private fun populateRanksScreen() {
        val exp = prefs.getInt("career_exp", 0)
        val kills = prefs.getInt("career_kills", 0)
        val wins = prefs.getInt("career_wins", 0)
        val best = prefs.getInt("career_best_streak", 0)
        val cur = RankSystem.rankForExp(exp)
        val nxt = RankSystem.nextRank(cur)

        ranksSummaryBadge.insignia = cur.insignia
        ranksSummaryTitle.text = "LVL ${cur.level} · ${cur.title}"
        val nextText = if (nxt != null) "$exp / ${nxt.minExp} EXP" else "$exp EXP · MAX RANK"
        ranksSummaryStats.text = "$nextText · $kills KILLS · $wins WINS · ${best}x STREAK"
        val lp = ranksSummaryExpFill.layoutParams
        lp.width = (dp(170) * RankSystem.progressFraction(exp).coerceIn(0.04f, 1f)).toInt()
        ranksSummaryExpFill.layoutParams = lp

        ranksListContainer.removeAllViews()
        for (r in RankSystem.RANKS) {
            val isCur = r.level == cur.level
            val unlocked = exp >= r.minExp
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
            val badge = RankBadgeView(this).apply {
                insignia = r.insignia
                alpha = if (unlocked) 1f else 0.38f
            }
            row.addView(badge, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(10) })
            val nameCol = if (isCur) colGold else if (unlocked) colText else colMuted
            row.addView(cleanText("LVL ${r.level} · ${r.title}", 10.5f, nameCol, isCur || unlocked), LinearLayout.LayoutParams(0, -2, 1f))
            val tag = if (isCur) "CURRENT" else "${r.minExp} EXP"
            row.addView(cleanText(tag, 9.5f, if (isCur) colGold else colMuted, isCur), LinearLayout.LayoutParams(-2, -2))
            ranksListContainer.addView(row)
            ranksListContainer.addView(hairlineH(Color.parseColor("#18FFFFFF")), LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    // =========================================================================
    // 4. BORDERLESS FULL-SCREEN PAUSE MENU (COMPACT & CENTERED)
    // =========================================================================
    private fun buildPauseScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim); isClickable = true }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(18), dp(24), dp(18))
        }

        col.addView(cleanText("PAUSED", 24f, colText, true).apply { letterSpacing = 0.16f }, LinearLayout.LayoutParams(-2, -2))
        pauseTelemetry = cleanText("", 10.5f, colGold, true).apply {
            setPadding(0, dp(4), 0, dp(8))
        }
        col.addView(pauseTelemetry, LinearLayout.LayoutParams(-2, -2))
        col.addView(View(this).apply { setBackgroundColor(colGold) }, LinearLayout.LayoutParams(dp(44), dp(2)).apply { bottomMargin = dp(16) })

        col.addView(ghostButton("RESUME ▸", 15f, colGold, colGold) { resumeMatch() }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(12) })

        val midRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        pauseViewBtn = cleanText("CAM · 1P FPS", 12f, colText, true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { renderer.firstPerson = !renderer.firstPerson; refreshDynamicLabels() }
        }
        pauseAudioBtn = cleanText("SFX · ON", 12f, colText, true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { sound.muted = !sound.muted; refreshDynamicLabels() }
        }
        midRow.addView(pauseViewBtn)
        midRow.addView(cleanText("·", 12f, colMuted, false))
        midRow.addView(pauseAudioBtn)
        col.addView(midRow, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(10) })

        val botRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        pauseRestartBtn = ghostButton("RESTART", 11.5f, colMuted, null) {
            when (lan.role) {
                NetRole.OFFLINE -> launchOfflineMatch()
                NetRole.HOST -> restartLanMatch()
                NetRole.CLIENT -> Unit
            }
        }
        botRow.addView(pauseRestartBtn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(24) })
        botRow.addView(ghostButton("QUIT", 11.5f, colCrimson, null) { quitToLobby() }, LinearLayout.LayoutParams(-2, -2))
        col.addView(botRow, LinearLayout.LayoutParams(-2, -2))

        wrap.addView(col, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        return wrap
    }

    // =========================================================================
    // 5. BORDERLESS FULL-SCREEN VICTORY / DEFEAT SCOREBOARD
    // =========================================================================
    private fun buildMatchOverScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim); isClickable = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(36), dp(16), dp(36), dp(16))
        }

        matchOverBanner = cleanText("VICTORY", 26f, colGold, true).apply { letterSpacing = 0.16f }
        matchOverSub = cleanText("", 10f, colMuted, true).apply {
            setPadding(0, dp(2), 0, dp(6))
        }
        matchOverRule = View(this).apply { setBackgroundColor(colGold) }
        root.addView(matchOverBanner, LinearLayout.LayoutParams(-2, -2))
        root.addView(matchOverSub, LinearLayout.LayoutParams(-2, -2))
        matchOverPromoBanner = cleanText("", 11f, colGold, true).apply {
            letterSpacing = 0.10f
            setPadding(0, dp(2), 0, dp(2))
            visibility = View.GONE
        }
        root.addView(matchOverPromoBanner, LinearLayout.LayoutParams(-2, -2))
        root.addView(matchOverRule, LinearLayout.LayoutParams(dp(52), dp(2)).apply { bottomMargin = dp(8) })

        // DA2 EXP & Rank Progress Strip
        val expRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        matchOverRankBadge = RankBadgeView(this)
        expRow.addView(matchOverRankBadge, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(8) })
        val expCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        matchOverExpText = cleanText("", 9.5f, colGold, true)
        expCol.addView(matchOverExpText, LinearLayout.LayoutParams(-2, -2))
        val moTrack = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#2EFFFFFF")) }
        matchOverExpFill = View(this).apply { setBackgroundColor(colGold) }
        moTrack.addView(matchOverExpFill, FrameLayout.LayoutParams(dp(12), dp(3)))
        expCol.addView(moTrack, LinearLayout.LayoutParams(dp(260), dp(3)).apply { topMargin = dp(3) })
        expRow.addView(expCol, LinearLayout.LayoutParams(-2, -2))
        root.addView(expRow, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(8) })

        val colHead = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(4), dp(4), dp(4), dp(5)) }
        colHead.addView(cleanText("#", 9.5f, colMuted, true), LinearLayout.LayoutParams(dp(26), -2))
        colHead.addView(cleanText("PLAYER", 9.5f, colMuted, true), LinearLayout.LayoutParams(0, -2, 1.6f))
        colHead.addView(cleanText("K", 9.5f, colMuted, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
        colHead.addView(cleanText("D", 9.5f, colMuted, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
        colHead.addView(cleanText("K/D", 9.5f, colMuted, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.8f))
        root.addView(colHead, LinearLayout.LayoutParams(dp(420), -2))
        root.addView(hairlineH(), LinearLayout.LayoutParams(dp(420), dp(1)))

        val scroll = ScrollView(this)
        matchOverTable = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(matchOverTable)
        root.addView(scroll, LinearLayout.LayoutParams(dp(420), dp(116)).apply { bottomMargin = dp(12) })

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        btnRow.addView(ghostButton("LOBBY", 12.5f, colMuted, null) { quitToLobby() }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(28) })
        playAgainBtn = ghostButton("PLAY AGAIN ▸", 14f, colGold, colGold) {
            if (lan.role == NetRole.CLIENT) return@ghostButton
            hudView.clearAllInputs()
            matchStatsRecorded = false
            lastMatchExpResult = null
            val arena = selectedArena
            val bots = lanBotCount
            val diff = selectedDifficulty
            val dur = selectedDurationSec
            val primary = selectedPrimary
            pendingTargetPhase = MatchPhase.PLAYING
            glView.queueEvent {
                world.playerLoadout = primary
                if (lan.role == NetRole.HOST) {
                    lan.restartHostMatch(bots, diff, dur)
                } else {
                    lan.stop()
                    world.map.loadArena(arena)
                    world.startNewMatch(diff, dur)
                }
                pendingTargetPhase = null
            }
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }
        btnRow.addView(playAgainBtn, LinearLayout.LayoutParams(-2, -2))
        root.addView(btnRow, LinearLayout.LayoutParams(-2, -2))

        wrap.addView(root, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    private fun populateMatchOverScoreboard() {
        val isDraw = world.winnerName == "DRAW"
        val won = !isDraw && world.winnerName == world.player.name
        val accent = when {
            isDraw -> colText
            won -> colGold
            else -> colCrimson
        }
        matchOverRule.setBackgroundColor(accent)
        matchOverBanner.text = when {
            isDraw -> "DRAW"
            won -> "VICTORY"
            else -> "DEFEAT"
        }
        matchOverBanner.setTextColor(accent)
        val expRes = recordMatchCareerStats(won)
        val bestStr = if (world.bestStreak >= 2) " · BEST STREAK ${world.bestStreak}" else ""
        matchOverSub.text = if (isDraw) {
            "${world.map.arenaType.displayName} · MATCH TIED$bestStr"
        } else {
            "${world.map.arenaType.displayName} · WINNER: ${world.winnerName}$bestStr"
        }
        matchOverRankBadge.insignia = expRes.newRank.insignia
        val winPart = if (expRes.winBonusExp > 0) " +${expRes.winBonusExp} WIN" else ""
        val nextR = RankSystem.nextRank(expRes.newRank)
        val progStr = if (nextR != null) "${expRes.totalExpAfter}/${nextR.minExp} EXP" else "MAX RANK"
        matchOverExpText.text = "LVL ${expRes.newRank.level} ${expRes.newRank.title} · +${expRes.totalGained} EXP (+${expRes.killExp}K +${expRes.completionExp}M$winPart) · $progStr"
        val moLp = matchOverExpFill.layoutParams
        moLp.width = (dp(260) * RankSystem.progressFraction(expRes.totalExpAfter).coerceIn(0.04f, 1f)).toInt()
        matchOverExpFill.layoutParams = moLp
        if (expRes.promoted) {
            matchOverPromoBanner.text = "★ PROMOTED TO LVL ${expRes.newRank.level} ${expRes.newRank.title}! ★"
            matchOverPromoBanner.visibility = View.VISIBLE
        } else {
            matchOverPromoBanner.visibility = View.GONE
        }
        if (::playAgainBtn.isInitialized) {
            if (lan.role == NetRole.CLIENT) {
                playAgainBtn.text = "WAITING FOR HOST..."
                playAgainBtn.setTextColor(colMuted)
                playAgainBtn.background = null
            } else {
                playAgainBtn.text = "PLAY AGAIN ▸"
                playAgainBtn.setTextColor(colGold)
                playAgainBtn.background = underlineDrawable(colGold)
            }
        }

        matchOverTable.removeAllViews()
        val ranked = world.soldiers.sortedByDescending { it.kills }
        ranked.forEachIndexed { idx, s ->
            val isMe = s.isPlayer
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(4), dp(5), dp(4), dp(5))
            }
            val kd = if (s.deaths == 0) s.kills.toFloat() else s.kills.toFloat() / s.deaths.toFloat()
            val tc = if (isMe) colGold else colText
            row.addView(cleanText("${idx + 1}", 11.5f, tc, true), LinearLayout.LayoutParams(dp(26), -2))
            row.addView(cleanText(if (isMe) "${s.name} (YOU)" else s.name, 11.5f, tc, isMe), LinearLayout.LayoutParams(0, -2, 1.6f))
            row.addView(cleanText("${s.kills}", 11.5f, tc, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
            row.addView(cleanText("${s.deaths}", 11.5f, colMuted, false).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
            row.addView(cleanText(String.format("%.2f", kd), 11.5f, tc, false).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.8f))
            matchOverTable.addView(row)
            matchOverTable.addView(hairlineH(Color.parseColor("#1EFFFFFF")), LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    // =========================================================================
    // 6. BORDERLESS FULL-SCREEN FORCE UPDATE SCREEN
    // =========================================================================
    private fun showForceUpdateScreen(info: ReleaseUpdateInfo) {
        val wrap = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#F0070A0F"))
            isClickable = true
            isFocusable = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(36), dp(20), dp(36), dp(20))
        }
        col.addView(cleanText("UPDATE AVAILABLE · v${info.latestVersion}", 16.5f, colGold, true), LinearLayout.LayoutParams(-2, -2))
        col.addView(cleanText(info.title, 12f, colText, false).apply { setPadding(0, dp(4), 0, dp(8)) }, LinearLayout.LayoutParams(-2, -2))
        col.addView(hairlineH(), LinearLayout.LayoutParams(dp(400), dp(1)).apply { bottomMargin = dp(10) })

        val scroll = ScrollView(this)
        val logTv = TextView(this).apply {
            text = info.changelog
            textSize = 11.5f
            setTextColor(colMuted)
            typeface = GameFont.bold(this@MainActivity)
        }
        scroll.addView(logTv)
        col.addView(scroll, LinearLayout.LayoutParams(dp(400), dp(110)).apply { bottomMargin = dp(14) })

        col.addView(ghostButton("DOWNLOAD APK ▸", 14f, colGold, colGold) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl)))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this@MainActivity, "No browser found to download the update", Toast.LENGTH_LONG).show()
            }
        }, LinearLayout.LayoutParams(-2, -2))

        wrap.addView(col, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        forceUpdateShown = true
        wrap.alpha = 0f
        rootLayout.addView(wrap, FrameLayout.LayoutParams(-1, -1))
        wrap.animate().alpha(1f).setDuration(220).start()
    }

    private fun pauseMatch() {
        hudView.clearAllInputs()
        pendingTargetPhase = null
        world.phase = MatchPhase.PAUSED
        lastObservedPhase = MatchPhase.PAUSED
        syncOverlays()
    }

    private fun resumeMatch() {
        pendingTargetPhase = null
        world.phase = MatchPhase.PLAYING
        lastObservedPhase = MatchPhase.PLAYING
        syncOverlays()
    }

    private fun quitToLobby() {
        lan.stop()
        hudView.clearAllInputs()
        world.lanBannerText = ""
        pendingTargetPhase = null
        world.phase = MatchPhase.MENU
        lastObservedPhase = MatchPhase.MENU
        syncOverlays()
    }

    private fun restartLanMatch() {
        hudView.clearAllInputs()
        matchStatsRecorded = false
        lastMatchExpResult = null
        val bots = lanBotCount
        val diff = selectedDifficulty
        val dur = selectedDurationSec
        val primary = selectedPrimary
        pendingTargetPhase = MatchPhase.PLAYING
        glView.queueEvent {
            world.playerLoadout = primary
            lan.restartHostMatch(bots, diff, dur)
            pendingTargetPhase = null
        }
        lastObservedPhase = MatchPhase.PLAYING
        syncOverlays()
    }

    private fun cancelHudEdit() {
        hudView.importLayoutString(savedLayoutBackup)
        hudView.editMode = false
        customizeHudOpen = false
        settingsMenuOpen = true
        refreshDynamicLabels()
        syncOverlays()
    }

    /** System back steps out of the current screen instead of closing the game mid-match. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val phase = pendingTargetPhase ?: world.phase
        when {
            forceUpdateShown -> @Suppress("DEPRECATION") super.onBackPressed()
            phase == MatchPhase.PLAYING -> pauseMatch()
            phase == MatchPhase.PAUSED -> resumeMatch()
            phase == MatchPhase.MATCH_OVER -> quitToLobby()
            customizeHudOpen -> cancelHudEdit()
            settingsMenuOpen || loadoutMenuOpen || ranksMenuOpen || lanMenuOpen -> {
                if (lanMenuOpen) {
                    clearKeyboardFocus()
                    lan.stop()
                }
                if (settingsMenuOpen) prefs.edit().putFloat("cam_sensitivity", hudView.cameraSensitivity).apply()
                settingsMenuOpen = false
                loadoutMenuOpen = false
                ranksMenuOpen = false
                lanMenuOpen = false
                refreshDynamicLabels()
                syncOverlays()
            }
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun syncOverlays() {
        val activePhase = pendingTargetPhase ?: world.phase
        val showMain = activePhase == MatchPhase.MENU && !lanMenuOpen && !loadoutMenuOpen && !settingsMenuOpen && !customizeHudOpen && !ranksMenuOpen
        val wasMainHidden = menuOverlay.visibility != View.VISIBLE
        if (showMain) refreshDynamicLabels()
        animateVisibility(menuOverlay, showMain)
        if (showMain && wasMainHidden) {
            menuLeftCol.translationX = -dp(14).toFloat(); menuLeftCol.alpha = 0f
            menuLeftCol.animate().translationX(0f).alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
            menuRightCol.translationX = dp(14).toFloat(); menuRightCol.alpha = 0f
            menuRightCol.animate().translationX(0f).alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
            menuBottomRow.translationY = dp(12).toFloat(); menuBottomRow.alpha = 0f
            menuBottomRow.animate().translationY(0f).alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        }
        animateVisibility(loadoutOverlay, activePhase == MatchPhase.MENU && loadoutMenuOpen)
        animateVisibility(settingsOverlay, activePhase == MatchPhase.MENU && settingsMenuOpen)
        animateVisibility(customizeOverlay, activePhase == MatchPhase.MENU && customizeHudOpen)
        animateVisibility(lanOverlay, activePhase == MatchPhase.MENU && lanMenuOpen)
        animateVisibility(ranksOverlay, activePhase == MatchPhase.MENU && ranksMenuOpen)

        val paused = activePhase == MatchPhase.PAUSED
        if (paused) {
            pauseTelemetry.text = "${world.map.arenaType.displayName} · KILLS ${world.playerOrNull?.kills ?: 0} · ${formatClock(world.matchTimeRemaining)} · ${world.playerOrNull?.activeWeapon?.type?.shortName ?: ""}"
            refreshDynamicLabels()
            // Only the host can restart a LAN round.
            pauseRestartBtn.visibility = if (lan.role == NetRole.CLIENT) View.GONE else View.VISIBLE
        }
        animateVisibility(pauseOverlay, paused)

        val over = activePhase == MatchPhase.MATCH_OVER
        if (over) populateMatchOverScoreboard()
        animateVisibility(matchOverOverlay, over)

        camTogglePill.visibility = if (activePhase == MatchPhase.PLAYING) View.VISIBLE else View.GONE
    }

    private fun animateVisibility(view: View, show: Boolean) {
        if (show) {
            if (view.visibility == View.VISIBLE) return
            view.animate().cancel()
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.animate().alpha(1f).setDuration(150).start()
        } else {
            if (view.visibility == View.GONE) return
            view.animate().cancel()
            view.visibility = View.GONE
        }
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    override fun onResume() {
        super.onResume()
        glView.onResume()
    }

    override fun onPause() {
        super.onPause()
        hudView.clearAllInputs()
        if (world.phase == MatchPhase.PLAYING && lan.role == NetRole.OFFLINE) {
            pendingTargetPhase = null
            world.phase = MatchPhase.PAUSED
            lastObservedPhase = MatchPhase.PAUSED
            syncOverlays()
        }
        glView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        lanMenuOpen = false
        loadoutMenuOpen = false
        settingsMenuOpen = false
        customizeHudOpen = false
        ranksMenuOpen = false
        lan.stop()
        sound.release()
    }
}
