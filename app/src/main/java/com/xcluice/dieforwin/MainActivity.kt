package com.xcluice.dieforwin

import com.xcluice.dieforwin.game.WeaponUnlocks
import com.xcluice.dieforwin.game.DailyChallenges
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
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
import android.widget.TextView
import com.xcluice.dieforwin.engine.GameRenderer
import com.xcluice.dieforwin.engine.GfxPreset
import com.xcluice.dieforwin.engine.GraphicsConfig
import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.game.ArenaType
import com.xcluice.dieforwin.game.CoinEconomy
import com.xcluice.dieforwin.game.MatchCoinReward
import com.xcluice.dieforwin.game.OperatorSkin
import com.xcluice.dieforwin.game.PlayerTitle
import com.xcluice.dieforwin.game.WeaponCamo
import com.xcluice.dieforwin.game.TacticalAbility
import com.xcluice.dieforwin.game.Difficulty
import com.xcluice.dieforwin.game.GameMode
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.MatchPhase
import com.xcluice.dieforwin.game.MatchExpResult
import com.xcluice.dieforwin.game.OutpostMap
import com.xcluice.dieforwin.game.RankSystem
import com.xcluice.dieforwin.game.SoldierEntity
import com.xcluice.dieforwin.game.WeaponSlot
import com.xcluice.dieforwin.game.WeaponType
import com.xcluice.dieforwin.net.LanMultiplayer
import com.xcluice.dieforwin.net.NetRole
import com.xcluice.dieforwin.ui.AbilitiesView
import com.xcluice.dieforwin.ui.GameFont
import com.xcluice.dieforwin.ui.OperatorView
import com.xcluice.dieforwin.ui.HudView
import com.xcluice.dieforwin.ui.IntroMotionView
import com.xcluice.dieforwin.ui.MenuMotionView
import com.xcluice.dieforwin.ui.RankBadgeView
import com.xcluice.dieforwin.ui.Outcome
import com.xcluice.dieforwin.ui.MatchAward
import com.xcluice.dieforwin.ui.ResultData
import com.xcluice.dieforwin.ui.ResultRow
import com.xcluice.dieforwin.ui.ResultView
import com.xcluice.dieforwin.ui.SettingsView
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
    private lateinit var operatorOverlay: FrameLayout
    private lateinit var abilitiesOverlay: FrameLayout
    private lateinit var settingsOverlay: FrameLayout
    private lateinit var customizeOverlay: FrameLayout
    private lateinit var lanOverlay: FrameLayout
    private lateinit var ranksOverlay: FrameLayout
    private lateinit var pauseOverlay: FrameLayout
    private lateinit var matchOverOverlay: FrameLayout

    private lateinit var menuShell: LinearLayout
    private var menuMotionView: MenuMotionView? = null
    private lateinit var menuAudioBtn: android.widget.ImageView
    private lateinit var menuViewBtn: android.widget.ImageView
    private lateinit var menuModeValue: TextView
    private lateinit var menuMapValue: TextView
    private lateinit var menuLoadoutValue: TextView
    private lateinit var menuAbilitiesValue: TextView
    private lateinit var menuCoinsBadge: TextView
    private lateinit var menuRulesValue: TextView
    private lateinit var menuDeployMeta: TextView
    private lateinit var menuLeftCol: LinearLayout
    private lateinit var menuRightCol: LinearLayout
    private lateinit var menuBottomRow: LinearLayout


    private lateinit var pauseTelemetry: TextView
    private lateinit var pauseViewBtn: TextView
    private lateinit var pauseAudioBtn: TextView

    private lateinit var resultView: ResultView
    private lateinit var settingsView: SettingsView
    private lateinit var operatorView: OperatorView
    private lateinit var abilitiesView: AbilitiesView

    private lateinit var menuRankBadge: RankBadgeView
    private lateinit var menuExpFill: View
    private lateinit var ranksSummaryBadge: RankBadgeView
    private lateinit var ranksSummaryTitle: TextView
    private lateinit var ranksSummaryStats: TextView
    private lateinit var ranksSummaryExpFill: View
    private lateinit var ranksOperatorTag: TextView
    private lateinit var ranksChallengesText: TextView
    private var loadoutRefresh: (() -> Unit)? = null
    private lateinit var ranksListContainer: LinearLayout

    private enum class LanSubScreen { NONE, HOST, JOIN, WAIT }
    private var lanSubScreen = LanSubScreen.NONE
    private var lanDotTick = 0
    private lateinit var lanHostPanel: LinearLayout
    private lateinit var lanJoinPanel: LinearLayout
    private lateinit var lanWaitPanel: LinearLayout
    private lateinit var lanHostIpText: TextView
    private lateinit var lanHostCountText: TextView
    private lateinit var lanHostStartBtn: TextView
    private lateinit var lanHostArenaBtns: List<TextView>
    private lateinit var lanHostSkillBtn: TextView
    private lateinit var lanHostTimeBtn: TextView
    private lateinit var lanHostModeBtn: TextView
    private lateinit var lanHostRuleHint: TextView
    private lateinit var lanHostBotBtn: TextView
    private lateinit var lanRoomsContainer: LinearLayout
    private lateinit var lanJoinEmptyBox: LinearLayout
    private lateinit var lanJoinScanningText: TextView
    private lateinit var lanWaitPlayersText: TextView
    private lateinit var lanWaitArenaText: TextView
    private lateinit var lanWaitDotsText: TextView
    private lateinit var lanHostCallsignText: TextView
    private lateinit var lanJoinCallsignText: TextView
    private var playerName = ""
    private lateinit var manualIpInput: EditText
    private lateinit var lanHostMembersContainer: LinearLayout
    private lateinit var lanHostTeamBtn: TextView
    private lateinit var lanJoinQuickRejoinBtn: TextView
    private lateinit var lanWaitMembersContainer: LinearLayout
    private lateinit var lanWaitTeamBtn: TextView
    private lateinit var lanWaitReadyBtn: TextView
    private var lastLanHostIp: String = ""
    private var autoReconnectTried: Boolean = false

    private var selectedGameMode = GameMode.TDM
    private var selectedArena = ArenaType.OUTPOST
    private var selectedDifficulty = Difficulty.AUTO
    private var selectedDurationSec = 180
    private var selectedPrimary = WeaponType.RIFLE
    @Volatile private var pendingTargetPhase: MatchPhase? = null
    private var matchStatsRecorded = false
    private var lastMatchExpResult: MatchExpResult? = null
    private lateinit var menuCareerLabel: TextView
    private var ranksMenuOpen = false
    private var lanBotCount = 4
    private var lastObservedPhase = MatchPhase.MENU
    private var lanMenuOpen = false
    private var loadoutMenuOpen = false
    private var operatorMenuOpen = false
    private var abilitiesMenuOpen = false
    private var settingsMenuOpen = false
    private val PROGRESS_EPOCH = 2
    private var playerCoins = 0
    private var selectedSkin = OperatorSkin.RANGER
    private var selectedCamo = WeaponCamo.STANDARD
    private var selectedTitle = PlayerTitle.ROOKIE
    private var selectedAbility = TacticalAbility.UAV_RECON
    private val unlockedSkins = mutableSetOf(OperatorSkin.RANGER.id)
    private val unlockedAbilities = mutableSetOf(TacticalAbility.UAV_RECON.id)
    private var pendingMatchCoinReward: MatchCoinReward? = null
    private var matchCoinsClaimed = false
    private var lastResultData: ResultData? = null
    private var customizeHudOpen = false
    private var savedLayoutBackup = ""
    private var lastHudInvalidateMs = 0L

    private val uiHandler = Handler(Looper.getMainLooper())
    private val lanRefreshRunnable = object : Runnable {
        override fun run() {
            if (lanSubScreen != LanSubScreen.NONE) {
                lanDotTick = (lanDotTick + 1) % 4
                refreshLanScreensUi()
                uiHandler.postDelayed(this, 500)
            }
        }
    }

    private val colFullScrim = Color.parseColor("#E4070A0F")
    private val colHairline = Color.parseColor("#38FFFFFF")
    private val colText = Color.parseColor("#F5F7FA")
    private val colMuted = Color.parseColor("#9DA8B8")
    private val colGold = Color.parseColor("#F5C836")
    private val colAlphaBlue = Color.parseColor("#38BDF8")
    private val colCrimson = Color.parseColor("#E04B42")
    private val colDarkInk = Color.parseColor("#080B10")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val trace = android.util.Log.getStackTraceString(throwable)
                getSharedPreferences("dieforwin_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putString("last_crash_trace", "Thread: ${thread.name}\n$trace")
                    .commit()
            } catch (_: Throwable) {}
            prevHandler?.uncaughtException(thread, throwable)
        }
        try {
            onCreateInternal()
        } catch (t: Throwable) {
            android.util.Log.e("DieforwinCrash", "Fatal error in onCreate", t)
            showCrashScreen("onCreate", t)
        }
    }

    private fun onCreateInternal() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            try {
                val lp = window.attributes
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = lp
            } catch (_: Throwable) {}
        }

        prefs = getSharedPreferences("dieforwin_prefs", Context.MODE_PRIVATE)
        // v1.20.0 starts a fresh progression for everyone: rank, coins, unlocks and daily challenges.
        if (prefs.getInt("progress_epoch", 0) < PROGRESS_EPOCH) {
            prefs.edit()
                .remove("career_exp").remove("career_kills").remove("career_wins").remove("career_best_streak")
                .remove("player_coins").remove("unlocked_skins").remove("unlocked_abilities")
                .remove("equipped_skin").remove("equipped_ability")
                .remove("daily_day").remove("daily_prog").remove("daily_done")
                .putInt("progress_epoch", PROGRESS_EPOCH)
                .apply()
        }
        sound = SoundEngine(this)
        selectedDifficulty = Difficulty.values().firstOrNull { it.name == prefs.getString("bot_skill", null) } ?: Difficulty.AUTO
        selectedDurationSec = prefs.getInt("match_sec", 180)
        playerName = prefs.getString("callsign", "") ?: ""
        playerCoins = prefs.getInt("player_coins", 0).coerceAtLeast(0)
        selectedSkin = OperatorSkin.byId(prefs.getString("equipped_skin", OperatorSkin.RANGER.id))
        selectedCamo = WeaponCamo.byId(prefs.getString("equipped_camo", WeaponCamo.STANDARD.id))
        selectedTitle = PlayerTitle.byId(prefs.getString("equipped_title", PlayerTitle.ROOKIE.id))
        selectedAbility = TacticalAbility.byId(prefs.getString("equipped_ability", TacticalAbility.UAV_RECON.id))
        prefs.getStringSet("unlocked_skins", null)?.let { unlockedSkins.addAll(it) }
        prefs.getStringSet("unlocked_abilities", null)?.let { unlockedAbilities.addAll(it) }
        unlockedSkins.add(OperatorSkin.RANGER.id)
        unlockedAbilities.add(TacticalAbility.UAV_RECON.id)
        val map = OutpostMap()
        world = GameWorld(map, sound)
        world.applyLocalOperatorAppearance(playerName.ifBlank { "YOU" }, selectedSkin)
        world.equippedWeaponCamo = selectedCamo
        world.playerTitle = selectedTitle
        world.equippedAbility = selectedAbility
        lastLanHostIp = prefs.getString("last_lan_host_ip", "") ?: ""
        lan = LanMultiplayer(world, this).apply {
            onHostDisconnected = {
                runOnUiThread {
                    hudView.clearAllInputs()
                    val wasInMatch = world.phase == MatchPhase.PLAYING
                    val retryIp = lastLanHostIp
                    if (wasInMatch && !autoReconnectTried && retryIp.isNotEmpty()) {
                        autoReconnectTried = true
                        world.lanBannerText = "CONNECTION LOST · REJOINING $retryIp..."
                        android.widget.Toast.makeText(this@MainActivity, "Reconnecting to $retryIp...", android.widget.Toast.LENGTH_SHORT).show()
                        uiHandler.postDelayed({
                            if (!isFinishing && !isDestroyed && lan.role == NetRole.OFFLINE) {
                                connectToLanHost(retryIp)
                            }
                        }, 900L)
                        return@runOnUiThread
                    }
                    lanSubScreen = LanSubScreen.NONE
                    lanMenuOpen = false
                    world.lanBannerText = "HOST DISCONNECTED"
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
                    val nowMs = android.os.SystemClock.uptimeMillis()
                    val lowEndHud = android.os.Build.VERSION.SDK_INT <= 27 || renderer.gfx.fpsCap <= 30 || !renderer.gfx.animations
                    val hudIntervalMs = if (!renderer.gfx.animations) 66L else 42L
                    if (!lowEndHud || world.phase != MatchPhase.PLAYING || nowMs - lastHudInvalidateMs >= hudIntervalMs) {
                        lastHudInvalidateMs = nowMs
                        hudView.invalidate()
                    }
                    val target = pendingTargetPhase
                    if (target != null) {
                        if (world.phase == target) {
                            pendingTargetPhase = null
                            lastObservedPhase = world.phase
                        }
                    } else if (world.phase != lastObservedPhase) {
                        // LAN host started a new round: let the next result count towards career stats.
                        if (lastObservedPhase == MatchPhase.MATCH_OVER && world.phase == MatchPhase.PLAYING) {
                            if (!matchCoinsClaimed && pendingMatchCoinReward != null) claimPendingMatchCoins()
                            matchStatsRecorded = false
                            lastMatchExpResult = null
                            pendingMatchCoinReward = null
                            matchCoinsClaimed = false
                            lastResultData = null
                        }
                        lastObservedPhase = world.phase
                        if (world.phase == MatchPhase.PLAYING && lanSubScreen == LanSubScreen.WAIT) {
                            lanSubScreen = LanSubScreen.NONE
                            lanMenuOpen = false
                        }
                        syncOverlays()
                    }
                }
            }
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        loadGraphics()
        glView.post { applyRenderResolution() }

        hudView = HudView(
            context = this,
            world = world,
            onPauseClick = {
                hudView.clearAllInputs()
                pendingTargetPhase = null
                world.phase = MatchPhase.PAUSED
                lastObservedPhase = MatchPhase.PAUSED
                syncOverlays()
            },
            onMuteToggle = {
                sound.muted = !sound.muted
                refreshDynamicLabels()
            },
            isMuted = { sound.muted },
            onQuickChat = { msgIdx ->
                glView.queueEvent { lan.sendQuickChat(msgIdx) }
            }
        ).apply {
            cameraSensitivity = prefs.getFloat("cam_sensitivity", 1.0f).coerceIn(0.30f, 2.50f)
            sprintLockEnabled = prefs.getBoolean("sprint_lock_enabled", false)
            importLayoutString(prefs.getString("hud_layout_v1", "") ?: "")
        }

        menuOverlay = buildBorderlessLobby()
        loadoutOverlay = buildLoadoutScreen()
        operatorOverlay = buildOperatorScreen()
        abilitiesOverlay = buildAbilitiesScreen()
        settingsOverlay = buildSettingsScreen()
        customizeOverlay = buildCustomizeControlsBar()
        lanOverlay = buildLanScreen()
        ranksOverlay = buildRanksScreen()
        pauseOverlay = buildPauseScreen()
        matchOverOverlay = buildMatchOverScreen()

        rootLayout.addView(glView, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(hudView, FrameLayout.LayoutParams(-1, -1))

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
        rootLayout.addView(operatorOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(abilitiesOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(settingsOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(customizeOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(lanOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(ranksOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(pauseOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(matchOverOverlay, FrameLayout.LayoutParams(-1, -1))

        setContentView(rootLayout)
        hideSystemUi()
        // The window runs edge-to-edge under the camera notch; menu content is padded into the safe area.
        rootLayout.setOnApplyWindowInsetsListener { _, insets ->
            var l = 0; var r = 0
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                insets.displayCutout?.let { l = it.safeInsetLeft; r = it.safeInsetRight }
            }
            applyCutoutInsets(l, r)
            insets
        }
        applyPerformanceUiFlags()
        refreshDynamicLabels()
        syncOverlays()

        if (renderer.gfx.animations) {
            lateinit var introView: IntroMotionView
            introView = IntroMotionView(this, "v${BuildConfig.VERSION_NAME}") {
                rootLayout.removeView(introView)
            }
            rootLayout.addView(introView, FrameLayout.LayoutParams(-1, -1))
        }

        prefs.getString("last_crash_trace", null)?.let { trace ->
            prefs.edit().remove("last_crash_trace").apply()
            uiHandler.post { if (!isFinishing && !isDestroyed) showSavedCrashDialog(trace) }
        }

        UpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME) { updateInfo ->
            if (updateInfo != null) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) showForceUpdateScreen(updateInfo)
                }
            }
        }
    }

    private fun showCrashScreen(where: String, t: Throwable) {
        val trace = "Dieforwin v${BuildConfig.VERSION_NAME} ($where)\n" +
            "Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\n\n" +
            android.util.Log.getStackTraceString(t)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#10141B"))
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        val title = TextView(this).apply {
            text = "STARTUP ERROR — TAP COPY & SHARE"
            textSize = 15f
            setTextColor(colGold)
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val copyBtn = TextView(this).apply {
            text = "COPY ERROR"
            textSize = 13f
            setTextColor(colDarkInk)
            setBackgroundColor(colGold)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("Dieforwin Crash", trace))
                android.widget.Toast.makeText(this@MainActivity, "Copied crash log", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            addView(copyBtn, LinearLayout.LayoutParams(-2, -2))
        }
        val scroll = ScrollView(this)
        val body = TextView(this).apply {
            text = trace
            textSize = 10.5f
            setTextColor(colText)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(0, dp(10), 0, dp(10))
        }
        scroll.addView(body)
        root.addView(hdr, LinearLayout.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun showSavedCrashDialog(trace: String) {
        val full = "Dieforwin v${BuildConfig.VERSION_NAME} (Android ${android.os.Build.VERSION.RELEASE} / API ${android.os.Build.VERSION.SDK_INT})\n\n$trace"
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Previous Crash Log")
            .setMessage(full.take(2500))
            .setPositiveButton("COPY") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("Dieforwin Crash", full))
                android.widget.Toast.makeText(this, "Copied crash log", android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("OK", null)
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun cleanText(text: String, sizeSp: Float, color: Int = colText, bold: Boolean = true): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            typeface = GameFont.bold(this@MainActivity)
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                setShadowLayer(dp(4).toFloat(), 0f, dp(1).toFloat(), Color.argb(220, 0, 0, 0))
            }
            isSingleLine = true
        }

    private fun underlineDrawable(color: Int): LayerDrawable {
        val bar = GradientDrawable().apply { setColor(color) }
        return LayerDrawable(arrayOf(bar)).apply {
            setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
            setLayerHeight(0, dp(2))
        }
    }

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
            if (::renderer.isInitialized && renderer.gfx.animations) {
                animate().cancel()
                alpha = 0.65f
                animate().alpha(1f).setDuration(110).start()
            }
        }
    }

    private fun tintedIcon(res: Int, color: Int): android.graphics.drawable.Drawable =
        resources.getDrawable(res, theme).mutate().apply { setTint(color) }

    private fun sizedIcon(res: Int, color: Int, sizeDp: Int): android.graphics.drawable.Drawable =
        tintedIcon(res, color).apply { setBounds(0, 0, dp(sizeDp), dp(sizeDp)) }

    /** Square tappable icon (no letters) with the same soft press feedback as the text buttons. */
    private fun iconButton(res: Int, color: Int, sizeDp: Int = 38, onClick: () -> Unit): android.widget.ImageView =
        android.widget.ImageView(this).apply {
            setImageDrawable(tintedIcon(res, color))
            setPadding(dp(9), dp(9), dp(9), dp(9))
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setOnClickListener {
                onClick()
                if (::renderer.isInitialized && renderer.gfx.animations) {
                    animate().cancel()
                    scaleX = 0.82f; scaleY = 0.82f
                    animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                }
            }
        }

    private fun hairlineH(color: Int = colHairline): View = View(this).apply { setBackgroundColor(color) }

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

    private fun cycleMode() {
        val modes = GameMode.values()
        selectedGameMode = modes[(modes.indexOf(selectedGameMode) + 1) % modes.size]
        val mode = selectedGameMode
        glView.queueEvent { world.gameMode = mode }
        refreshDynamicLabels()
    }

    private fun saveProgression() {
        prefs.edit()
            .putInt("player_coins", playerCoins)
            .putString("equipped_skin", selectedSkin.id)
            .putString("equipped_camo", selectedCamo.id)
            .putString("equipped_title", selectedTitle.id)
            .putString("equipped_ability", selectedAbility.id)
            .putStringSet("unlocked_skins", HashSet(unlockedSkins))
            .putStringSet("unlocked_abilities", HashSet(unlockedAbilities))
            .putString("callsign", playerName)
            .apply()
    }

    private fun showEditCallsignDialog() {
        val input = EditText(this).apply {
            setText(playerName)
            hint = "ENTER CALLSIGN"
            setTextColor(colText)
            setHintTextColor(colMuted)
            textSize = 15f
            typeface = GameFont.bold(this@MainActivity)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            filters = arrayOf(android.text.InputFilter.LengthFilter(10))
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setSelection(text.length)
        }
        val box = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#111722"))
            addView(input, FrameLayout.LayoutParams(-1, -2))
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("OPERATOR CALLSIGN")
            .setView(box)
            .setPositiveButton("SAVE") { _, _ ->
                playerName = input.text.toString().trim().uppercase().take(10)
                saveProgression()
                val display = playerName.ifBlank { "YOU" }
                val skin = selectedSkin
                glView.queueEvent { world.applyLocalOperatorAppearance(display, skin) }
                refreshDynamicLabels()
                if (::operatorView.isInitialized) operatorView.invalidate()
                hideSystemUi()
            }
            .setNegativeButton("CANCEL") { _, _ -> hideSystemUi() }
            .setOnDismissListener { hideSystemUi() }
            .show()
    }

    private fun claimPendingMatchCoins() {
        val reward = pendingMatchCoinReward ?: return
        if (matchCoinsClaimed) return
        matchCoinsClaimed = true
        playerCoins += reward.total
        saveProgression()
        sound.playPickup()
        lastResultData = lastResultData?.copy(coinsClaimed = true)?.also { resultView.bind(it) }
        refreshDynamicLabels()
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

    private fun currentRankLevel(): Int = RankSystem.rankForExp(prefs.getInt("career_exp", 0)).level

    private fun todayIndex(): Long {
        val now = System.currentTimeMillis()
        return (now + java.util.TimeZone.getDefault().getOffset(now)) / 86_400_000L
    }

    /** Progress for today's challenges; resets on a new day. Returns how many are done as a list of flags. */
    private fun challengeProgress(): IntArray {
        val today = todayIndex()
        if (prefs.getLong("daily_day", -1L) != today) {
            prefs.edit().putLong("daily_day", today).putString("daily_prog", "0,0,0").putString("daily_done", "0,0,0").apply()
        }
        return (prefs.getString("daily_prog", "0,0,0") ?: "0,0,0").split(",").map { it.toIntOrNull() ?: 0 }.let { l ->
            IntArray(3) { l.getOrElse(it) { 0 } }
        }
    }

    private fun updateDailyChallenges(kills: Int, headshots: Int, won: Boolean, bestStreak: Int) {
        val list = DailyChallenges.forDay(todayIndex())
        val prog = challengeProgress()
        val done = (prefs.getString("daily_done", "0,0,0") ?: "0,0,0").split(",").map { it == "1" }.let { l -> BooleanArray(3) { l.getOrElse(it) { false } } }
        var earned = 0
        for ((i, c) in list.withIndex()) {
            if (done[i]) continue
            prog[i] = DailyChallenges.advance(c, prog[i], kills, headshots, won, bestStreak)
            if (prog[i] >= c.target) { done[i] = true; earned += c.reward }
        }
        prefs.edit()
            .putString("daily_prog", prog.joinToString(","))
            .putString("daily_done", done.joinToString(",") { if (it) "1" else "0" })
            .apply()
        if (earned > 0) {
            playerCoins += earned
            saveProgression()
            runOnUiThread {
                android.widget.Toast.makeText(this, "DAILY CHALLENGE COMPLETE  +$earned COINS", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun challengeText(): String {
        val list = DailyChallenges.forDay(todayIndex())
        val prog = challengeProgress()
        val done = (prefs.getString("daily_done", "0,0,0") ?: "0,0,0").split(",")
        return list.withIndex().joinToString("\n") { (i, c) ->
            val mark = if (done.getOrNull(i) == "1") "✓" else "${prog[i]}/${c.target}"
            "${c.title}  ·  $mark  ·  +${c.reward} C"
        }
    }

    private fun recordMatchCareerStats(won: Boolean): MatchExpResult {
        val existing = lastMatchExpResult
        if (matchStatsRecorded && existing != null) return existing
        matchStatsRecorded = true
        val p = world.playerOrNull
        val kills = p?.kills ?: 0
        val prevExp = prefs.getInt("career_exp", 0)
        val prevKills = prefs.getInt("career_kills", 0)
        val prevHeadshots = prefs.getInt("career_headshots", 0)
        val prevWins = prefs.getInt("career_wins", 0)
        val prevBest = prefs.getInt("career_best_streak", 0)
        val baseRes = RankSystem.calculateMatchExp(prevExp, kills, won)
        val contractXp = world.contractXpEarned.coerceAtLeast(0)
        val totalAfter = baseRes.totalExpAfter + contractXp
        val newRankAfter = RankSystem.rankForExp(totalAfter)
        val res = baseRes.copy(
            totalGained = baseRes.totalGained + contractXp,
            totalExpAfter = totalAfter,
            newRank = newRankAfter
        )
        lastMatchExpResult = res
        updateDailyChallenges(kills, world.playerHeadshots, won, world.bestStreak)
        prefs.edit()
            .putInt("career_exp", res.totalExpAfter)
            .putInt("career_kills", prevKills + kills)
            .putInt("career_headshots", prevHeadshots + world.playerHeadshots)
            .putInt("career_wins", prevWins + if (won) 1 else 0)
            .putInt("career_best_streak", maxOf(prevBest, world.bestStreak))
            .apply()
        return res
    }

    private fun cycleRules() {
        val lengths = listOf(120, 180, 240, 300)
        selectedDurationSec = lengths[(lengths.indexOf(selectedDurationSec) + 1) % lengths.size]
        prefs.edit().putInt("match_sec", selectedDurationSec).apply()
        refreshDynamicLabels()
    }

    private fun chooseBotSkill(skill: Difficulty) {
        selectedDifficulty = skill
        prefs.edit().putString("bot_skill", skill.name).apply()
        refreshDynamicLabels()
    }

    /** "MY RANK (SGT)" when bots follow the career rank, otherwise the fixed level. */
    private fun botSkillLabel(): String =
        if (selectedDifficulty == Difficulty.AUTO) {
            "MY RANK (${RankSystem.rankForExp(prefs.getInt("career_exp", 0)).abbr})"
        } else {
            selectedDifficulty.label
        }

    private fun clockLabel(): String = "${selectedDurationSec / 60}:00"

    private fun launchOfflineMatch() {
        clearKeyboardFocus()
        lan.stop()
        hudView.clearAllInputs()
        matchStatsRecorded = false
        lastMatchExpResult = null
        pendingMatchCoinReward = null
        matchCoinsClaimed = false
        lastResultData = null
        val mode = selectedGameMode
        val arena = selectedArena
        val diff = selectedDifficulty
        val dur = selectedDurationSec
        val primary = selectedPrimary
        val callsign = playerName.ifBlank { "YOU" }
        val skin = selectedSkin
        val ability = selectedAbility
        pendingTargetPhase = MatchPhase.PLAYING
        glView.queueEvent {
            world.gameMode = mode
            world.preferredPrimary = primary
            world.applyLocalOperatorAppearance(callsign, skin)
            world.equippedAbility = ability
            world.map.loadArena(arena)
            world.startNewMatch(diff, dur)
            world.player.chosenPrimary = primary
            world.player.slots[0] = WeaponSlot(primary)
            world.player.activeSlot = 0
            if (renderer.gfx.animations) world.triggerMatchIntro(2.6f) else world.triggerMatchIntro(0f)
            pendingTargetPhase = null
        }
        lastObservedPhase = MatchPhase.PLAYING
        syncOverlays()
    }

    private fun openHostLanScreen() {
        lanSubScreen = LanSubScreen.HOST
        lanMenuOpen = true
        val mode = selectedGameMode
        val arena = selectedArena
        val callsign = playerName.ifBlank { "HOST" }
        val skin = selectedSkin
        val ability = selectedAbility
        val bots = lanBotCount
        val diff = selectedDifficulty
        val dur = selectedDurationSec
        val primary = selectedPrimary
        glView.queueEvent {
            world.gameMode = mode
            world.preferredPrimary = primary
            world.applyLocalOperatorAppearance(callsign, skin)
            world.equippedAbility = ability
            world.map.loadArena(arena)
            lan.openHostLobby(callsign, bots, diff, dur)
        }
        refreshLanScreensUi()
        syncOverlays()
        uiHandler.removeCallbacks(lanRefreshRunnable)
        uiHandler.post(lanRefreshRunnable)
    }

    private fun openJoinLanScreen() {
        lanSubScreen = LanSubScreen.JOIN
        lanMenuOpen = true
        lan.startDiscoveryListener()
        refreshLanScreensUi()
        syncOverlays()
        uiHandler.removeCallbacks(lanRefreshRunnable)
        uiHandler.post(lanRefreshRunnable)
    }

    private fun closeLanScreens() {
        lanSubScreen = LanSubScreen.NONE
        lanMenuOpen = false
        uiHandler.removeCallbacks(lanRefreshRunnable)
        lan.stop()
        syncOverlays()
    }

    private fun autoGfxPreset(): GfxPreset {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        return GraphicsConfig.autoPreset(am.isLowRamDevice, am.memoryClass, Runtime.getRuntime().availableProcessors(), android.os.Build.VERSION.SDK_INT)
    }

    /** First launch: pick settings that suit this phone. Later launches: restore what the player chose. */
    private fun loadGraphics() {
        val g = renderer.gfx
        val auto = autoGfxPreset()
        val saved = prefs.getString("gfx_preset", null)?.let { n -> GfxPreset.values().firstOrNull { it.name == n } }
        if (saved == null || saved == GfxPreset.AUTO) {
            g.apply(GfxPreset.AUTO, auto)
        } else {
            g.preset = saved
            g.shadows = prefs.getBoolean("gfx_shadows", saved != GfxPreset.LOW)
            g.bloom = prefs.getBoolean("gfx_bloom", saved == GfxPreset.HIGH)
            g.animations = prefs.getBoolean("gfx_anim", saved != GfxPreset.LOW)
            g.resolution = prefs.getFloat("gfx_res", if (saved == GfxPreset.LOW) 0.5f else 1f).coerceIn(0.5f, 1f)
            g.fpsCap = prefs.getInt("gfx_fps", if (saved == GfxPreset.LOW) 30 else 60)
        }
    }

    private fun applyPerformanceUiFlags() {
        val animOn = ::renderer.isInitialized && renderer.gfx.animations
        if (::hudView.isInitialized) hudView.animationsEnabled = animOn
        menuMotionView?.visibility = if (animOn) View.VISIBLE else View.GONE
    }

    /** Draws the 3D scene at a fraction of the screen size; Android scales it up while the HUD stays crisp. */
    private fun applyRenderResolution() {
        val w = glView.width
        val h = glView.height
        if (w <= 0 || h <= 0) { glView.post { applyRenderResolution() }; return }
        val s = renderer.gfx.resolution
        if (s >= 0.99f) glView.holder.setSizeFromLayout()
        else glView.holder.setFixedSize((w * s).toInt().coerceAtLeast(320), (h * s).toInt().coerceAtLeast(180))
    }

    private fun refreshDynamicLabels() {
        val fpsLabel = if (::renderer.isInitialized && renderer.firstPerson) "1P FPS" else "3P OTS"
        if (::camTogglePill.isInitialized) {
            camTogglePill.text = fpsLabel
            camTogglePill.setTextColor(if (renderer.firstPerson) colGold else colText)
        }
        if (::menuAudioBtn.isInitialized) {
            menuAudioBtn.setImageDrawable(tintedIcon(if (sound.muted) R.drawable.ic_m_speaker_off else R.drawable.ic_m_speaker_on, if (sound.muted) colMuted else colGold))
        }
        if (::menuViewBtn.isInitialized) {
            menuViewBtn.setImageDrawable(tintedIcon(if (renderer.firstPerson) R.drawable.ic_m_eye else R.drawable.ic_m_person, if (renderer.firstPerson) colGold else colText))
        }
        if (::menuModeValue.isInitialized) {
            menuModeValue.text = if (selectedGameMode == GameMode.TDM) "TEAM DEATHMATCH · 3V3 SQUAD" else "FREE FOR ALL · SOLO"
            menuModeValue.setTextColor(if (selectedGameMode == GameMode.TDM) colAlphaBlue else colGold)
        }
        if (::menuMapValue.isInitialized) {
            menuMapValue.text = "${selectedArena.displayName} · ${selectedArena.subtitle}"
        }
        if (::menuLoadoutValue.isInitialized) {
            menuLoadoutValue.text = "${selectedPrimary.shortName} + ${WeaponType.PISTOL.shortName}"
        }
        if (::ranksOperatorTag.isInitialized) {
            ranksOperatorTag.text = "OPERATOR: ${playerName.ifBlank { "YOU" }} · ${selectedSkin.displayName}"
        }
        if (::menuAbilitiesValue.isInitialized) {
            menuAbilitiesValue.text = "${selectedAbility.displayName} · ${selectedAbility.chargeSec.toInt()}S"
        }
        if (::menuCoinsBadge.isInitialized) {
            menuCoinsBadge.text = "$playerCoins"
        }
        if (::menuRulesValue.isInitialized) {
            menuRulesValue.text = "${clockLabel()} TIMED · BOTS ${botSkillLabel()}"
        }
        if (::world.isInitialized) {
            world.playerRankLevel = RankSystem.rankForExp(prefs.getInt("career_exp", 0)).level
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
            menuDeployMeta.text = "${selectedGameMode.shortLabel} / ${selectedArena.displayName} / ${selectedPrimary.shortName} / ${clockLabel()}"
        }
        if (::pauseViewBtn.isInitialized) {
            pauseViewBtn.text = "CAM · $fpsLabel"
        }
        if (::pauseAudioBtn.isInitialized) {
            pauseAudioBtn.text = if (sound.muted) "SFX · OFF" else "SFX · ON"
        }
    }

    private fun buildBorderlessLobby(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colDarkInk); isClickable = true }

        // Dark blurred copy fills the whole screen; the sharp picture sits on top at full height, so nothing is cropped.
        wrap.addView(ImageView(this).apply {
            setImageResource(R.drawable.menu_bg_fill)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }, FrameLayout.LayoutParams(-1, -1))
        wrap.addView(ImageView(this).apply {
            setImageResource(R.drawable.menu_bg_cod)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, FrameLayout.LayoutParams(-1, -1))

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

        menuMotionView = MenuMotionView(this).also {
            it.visibility = if (::renderer.isInitialized && renderer.gfx.animations) View.VISIBLE else View.GONE
            wrap.addView(it, FrameLayout.LayoutParams(-1, -1))
        }

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(12))
        }
        menuShell = shell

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
        menuCoinsBadge = cleanText("0", 12.5f, colGold, true).apply {
            letterSpacing = 0.04f
            setPadding(dp(8), dp(6), dp(10), dp(6))
            compoundDrawablePadding = dp(6)
            gravity = Gravity.CENTER_VERTICAL
            setCompoundDrawablesRelative(sizedIcon(R.drawable.ic_m_coin, colGold, 20), null, null, null)
            setOnClickListener {
                abilitiesMenuOpen = true
                syncOverlays()
            }
        }
        menuViewBtn = iconButton(R.drawable.ic_m_eye, colGold) { renderer.firstPerson = !renderer.firstPerson; refreshDynamicLabels() }
        menuAudioBtn = iconButton(R.drawable.ic_m_speaker_on, colGold) { sound.muted = !sound.muted; refreshDynamicLabels() }
        val menuSettingsBtn = iconButton(R.drawable.ic_m_gear, colText) {
            settingsMenuOpen = true
            refreshDynamicLabels()
            syncOverlays()
        }
        topRight.addView(menuCoinsBadge)
        topRight.addView(menuViewBtn, LinearLayout.LayoutParams(dp(38), dp(38)))
        topRight.addView(menuAudioBtn, LinearLayout.LayoutParams(dp(38), dp(38)))
        topRight.addView(menuSettingsBtn, LinearLayout.LayoutParams(dp(38), dp(38)))

        topBar.addView(topLeft, LinearLayout.LayoutParams(0, -2, 1f))
        topBar.addView(topRight, LinearLayout.LayoutParams(-2, -2))
        shell.addView(topBar, LinearLayout.LayoutParams(-1, -2))

        val midRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        menuLeftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun leftMenuItem(icon: Int, tag: String, value: String, onClick: () -> Unit): Pair<LinearLayout, TextView> {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(5), dp(12), dp(5))
                setOnClickListener {
                    onClick()
                    if (::renderer.isInitialized && renderer.gfx.animations) {
                        animate().cancel()
                        alpha = 0.65f
                        animate().alpha(1f).setDuration(110).start()
                    }
                }
            }
            val tagRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            tagRow.addView(android.widget.ImageView(this).apply { setImageDrawable(tintedIcon(icon, colGold)) }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(8) })
            tagRow.addView(cleanText(tag, 12.5f, colText, true).apply { letterSpacing = 0.08f })
            item.addView(tagRow, LinearLayout.LayoutParams(-2, -2))
            val valTv = cleanText(value, 9.5f, colMuted, false).apply {
                letterSpacing = 0.03f
                setPadding(0, dp(1), 0, 0)
            }
            valTv.setPadding(dp(26), dp(1), 0, 0)
            item.addView(valTv, LinearLayout.LayoutParams(-2, -2))
            return Pair(item, valTv)
        }

        val (modeItem, modeVal) = leftMenuItem(R.drawable.ic_m_team, "MODE", "TEAM DEATHMATCH · 3V3 SQUAD") { cycleMode() }
        val (mapItem, mapVal) = leftMenuItem(R.drawable.ic_m_map, "MAP", "${selectedArena.displayName} · ${selectedArena.subtitle}") { cycleArena() }
        val (loadoutItem, loadoutVal) = leftMenuItem(R.drawable.ic_m_rifle, "LOADOUT", "${selectedPrimary.shortName} + ${WeaponType.PISTOL.shortName}") {
            loadoutMenuOpen = true
            loadoutRefresh?.invoke()
            syncOverlays()
        }
        val (abilitiesItem, abilitiesVal) = leftMenuItem(R.drawable.ic_m_bolt, "ABILITIES", "${selectedAbility.displayName}") {
            abilitiesMenuOpen = true
            syncOverlays()
        }
        val (rulesItem, rulesVal) = leftMenuItem(R.drawable.ic_m_clock, "MATCH LENGTH", "${clockLabel()} TIMED") { cycleRules() }
        menuModeValue = modeVal
        menuMapValue = mapVal
        menuLoadoutValue = loadoutVal
        menuAbilitiesValue = abilitiesVal
        menuRulesValue = rulesVal

        menuLeftCol.addView(modeItem, LinearLayout.LayoutParams(-2, -2))
        menuLeftCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(128), dp(1)))
        menuLeftCol.addView(mapItem, LinearLayout.LayoutParams(-2, -2))
        menuLeftCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(128), dp(1)))
        menuLeftCol.addView(loadoutItem, LinearLayout.LayoutParams(-2, -2))
        menuLeftCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(128), dp(1)))
        menuLeftCol.addView(abilitiesItem, LinearLayout.LayoutParams(-2, -2))
        menuLeftCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(128), dp(1)))
        menuLeftCol.addView(rulesItem, LinearLayout.LayoutParams(-2, -2))

        menuRightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        fun rightModeItem(icon: Int, title: String, sub: String, highlightGold: Boolean, onClick: () -> Unit): LinearLayout {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                setPadding(dp(12), dp(6), 0, dp(6))
                setOnClickListener {
                    onClick()
                    if (::renderer.isInitialized && renderer.gfx.animations) {
                        animate().cancel()
                        alpha = 0.65f
                        animate().alpha(1f).setDuration(110).start()
                    }
                }
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(cleanText(title, 13.5f, if (highlightGold) colGold else colText, true).apply { letterSpacing = 0.08f })
            row.addView(android.widget.ImageView(this).apply {
                setImageDrawable(tintedIcon(icon, if (highlightGold) colGold else colText))
            }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { leftMargin = dp(8) })
            item.addView(row, LinearLayout.LayoutParams(-2, -2))
            item.addView(cleanText(sub, 8.5f, colMuted, false).apply {
                letterSpacing = 0.04f
                setPadding(0, dp(1), dp(11), 0)
            }, LinearLayout.LayoutParams(-2, -2))
            return item
        }

        menuRightCol.addView(rightModeItem(R.drawable.ic_m_host, "HOST LAN", "CREATE WI-FI ROOM", true) { openHostLanScreen() }, LinearLayout.LayoutParams(-2, -2))
        menuRightCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(125), dp(1)))
        menuRightCol.addView(rightModeItem(R.drawable.ic_m_join, "JOIN LAN", "FIND NEARBY HOST", true) { openJoinLanScreen() }, LinearLayout.LayoutParams(-2, -2))
        menuRightCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(125), dp(1)))
        menuRightCol.addView(rightModeItem(R.drawable.ic_m_crosshair, "SKIRMISH", "OFFLINE BOTS", false) { launchOfflineMatch() }, LinearLayout.LayoutParams(-2, -2))

        midRow.addView(menuLeftCol, LinearLayout.LayoutParams(-2, -2))
        midRow.addView(View(this), LinearLayout.LayoutParams(0, dp(1), 1f))
        midRow.addView(menuRightCol, LinearLayout.LayoutParams(-2, -2))
        shell.addView(midRow, LinearLayout.LayoutParams(-1, 0, 1f))

        menuBottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        menuDeployMeta = cleanText(
            "${selectedArena.displayName} / ${selectedPrimary.shortName} / ${clockLabel()}",
            10f, colMuted, true
        ).apply { letterSpacing = 0.06f }

        val playTrigger = ghostButton("DEPLOY", 16f, colGold, colGold) { launchOfflineMatch() }.apply {
            compoundDrawablePadding = dp(8)
            setCompoundDrawablesRelative(null, null, sizedIcon(R.drawable.ic_m_play, colGold, 18), null)
            gravity = Gravity.CENTER_VERTICAL
        }

        menuBottomRow.addView(menuDeployMeta, LinearLayout.LayoutParams(0, -2, 1f))
        menuBottomRow.addView(playTrigger, LinearLayout.LayoutParams(-2, -2))
        shell.addView(menuBottomRow, LinearLayout.LayoutParams(-1, -2))

        wrap.addView(shell, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    private fun buildOperatorScreen(): FrameLayout {
        operatorView = OperatorView(this, object : OperatorView.Host {
            override val callsign: String get() = playerName.ifBlank { "YOU" }
            override val coins: Int get() = playerCoins
            override val rank get() = RankSystem.rankForExp(prefs.getInt("career_exp", 0))
            override val equippedSkin: OperatorSkin get() = selectedSkin
            override val equippedCamo: WeaponCamo get() = selectedCamo
            override val equippedTitle: PlayerTitle get() = selectedTitle
            override val careerKills: Int get() = prefs.getInt("career_kills", 0)
            override fun isSkinUnlocked(skin: OperatorSkin): Boolean = skin.cost == 0 || unlockedSkins.contains(skin.id)
            override fun onCycleCamo() {
                val kills = prefs.getInt("career_kills", 0)
                val unlocked = WeaponCamo.values().filter { it.isUnlocked(kills) }
                if (unlocked.size <= 1) {
                    val next = WeaponCamo.values().firstOrNull { !it.isUnlocked(kills) }
                    val msg = if (next != null) "Get ${next.unlockKills - kills} more kills to unlock ${next.displayName}" else "All camos unlocked"
                    android.widget.Toast.makeText(this@MainActivity, msg, android.widget.Toast.LENGTH_SHORT).show()
                    return
                }
                val idx = unlocked.indexOf(selectedCamo).coerceAtLeast(0)
                selectedCamo = unlocked[(idx + 1) % unlocked.size]
                saveProgression()
                val camo = selectedCamo
                glView.queueEvent { world.equippedWeaponCamo = camo }
                sound.playSwap()
                operatorView.invalidate()
            }
            override fun onCycleTitle() {
                val k = prefs.getInt("career_kills", 0)
                val hs = prefs.getInt("career_headshots", 0)
                val w = prefs.getInt("career_wins", 0)
                val st = prefs.getInt("career_best_streak", 0)
                val unlocked = PlayerTitle.values().filter { it.isUnlocked(k, hs, w, st) }
                if (unlocked.size <= 1) {
                    val next = PlayerTitle.values().firstOrNull { !it.isUnlocked(k, hs, w, st) }
                    val msg = if (next != null) "Unlock ${next.label}: ${next.requirement}" else "All titles unlocked"
                    android.widget.Toast.makeText(this@MainActivity, msg, android.widget.Toast.LENGTH_SHORT).show()
                    return
                }
                val idx = unlocked.indexOf(selectedTitle).coerceAtLeast(0)
                selectedTitle = unlocked[(idx + 1) % unlocked.size]
                saveProgression()
                val title = selectedTitle
                glView.queueEvent { world.playerTitle = title }
                sound.playSwap()
                operatorView.invalidate()
            }
            override fun onEditCallsign() = showEditCallsignDialog()
            override fun onSelectOrBuySkin(skin: OperatorSkin) {
                if (isSkinUnlocked(skin)) {
                    selectedSkin = skin
                    saveProgression()
                    val name = playerName.ifBlank { "YOU" }
                    glView.queueEvent { world.applyLocalOperatorAppearance(name, skin) }
                    sound.playSwap()
                    refreshDynamicLabels()
                    operatorView.invalidate()
                } else if (playerCoins >= skin.cost) {
                    playerCoins -= skin.cost
                    unlockedSkins.add(skin.id)
                    selectedSkin = skin
                    saveProgression()
                    val name = playerName.ifBlank { "YOU" }
                    glView.queueEvent { world.applyLocalOperatorAppearance(name, skin) }
                    sound.playPickup()
                    refreshDynamicLabels()
                    operatorView.invalidate()
                } else {
                    android.widget.Toast.makeText(
                        this@MainActivity,
                        "Need ${skin.cost - playerCoins} more coins — earn coins from kills!",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
            override fun onDone() {
                operatorMenuOpen = false
                ranksMenuOpen = true
                populateRanksScreen()
                refreshDynamicLabels()
                syncOverlays()
            }
        })
        return FrameLayout(this).apply {
            isClickable = true
            addView(operatorView, FrameLayout.LayoutParams(-1, -1))
        }
    }

    private fun buildAbilitiesScreen(): FrameLayout {
        abilitiesView = AbilitiesView(this, object : AbilitiesView.Host {
            override val coins: Int get() = playerCoins
            override val equippedAbility: TacticalAbility get() = selectedAbility
            override fun isAbilityUnlocked(ability: TacticalAbility): Boolean = ability.cost == 0 || unlockedAbilities.contains(ability.id)
            override fun onSelectOrBuyAbility(ability: TacticalAbility) {
                if (isAbilityUnlocked(ability)) {
                    selectedAbility = ability
                    saveProgression()
                    glView.queueEvent { world.equippedAbility = ability }
                    sound.playSwap()
                    refreshDynamicLabels()
                    abilitiesView.invalidate()
                } else if (playerCoins >= ability.cost) {
                    playerCoins -= ability.cost
                    unlockedAbilities.add(ability.id)
                    selectedAbility = ability
                    saveProgression()
                    glView.queueEvent { world.equippedAbility = ability }
                    sound.playPickup()
                    refreshDynamicLabels()
                    abilitiesView.invalidate()
                } else {
                    android.widget.Toast.makeText(
                        this@MainActivity,
                        "Need ${ability.cost - playerCoins} more coins — earn coins from kills!",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
            override fun onDone() {
                abilitiesMenuOpen = false
                refreshDynamicLabels()
                syncOverlays()
            }
        })
        return FrameLayout(this).apply {
            isClickable = true
            addView(abilitiesView, FrameLayout.LayoutParams(-1, -1))
        }
    }

    private fun buildSettingsScreen(): FrameLayout {
        val activity = this
        settingsView = SettingsView(this, object : SettingsView.Host {
            override var sensitivity: Float
                get() = hudView.cameraSensitivity
                set(value) { hudView.cameraSensitivity = value }
            override var botSkill: Difficulty
                get() = selectedDifficulty
                set(value) { chooseBotSkill(value) }
            override val rank get() = RankSystem.rankForExp(prefs.getInt("career_exp", 0))
            override var firstPerson: Boolean
                get() = renderer.firstPerson
                set(value) { renderer.firstPerson = value; refreshDynamicLabels() }
            override var muted: Boolean
                get() = sound.muted
                set(value) { sound.muted = value; refreshDynamicLabels() }
            override val gfx get() = renderer.gfx
            override val autoGfxLabel: String get() = autoGfxPreset().label
            override fun setGfxPreset(p: GfxPreset) {
                renderer.gfx.apply(p, autoGfxPreset())
                gfxChanged()
            }
            override fun gfxChanged() {
                val g = renderer.gfx
                prefs.edit().putString("gfx_preset", g.preset.name).putBoolean("gfx_shadows", g.shadows)
                    .putBoolean("gfx_bloom", g.bloom).putBoolean("gfx_anim", g.animations)
                    .putFloat("gfx_res", g.resolution).putInt("gfx_fps", g.fpsCap).apply()
                applyRenderResolution()
                applyPerformanceUiFlags()
            }
            override var sprintLockEnabled: Boolean
                get() = hudView.sprintLockEnabled
                set(value) {
                    hudView.sprintLockEnabled = value
                    if (!value) world.input.sprintLock = false
                    prefs.edit().putBoolean("sprint_lock_enabled", value).apply()
                }
            override val customHud: Boolean get() = hudView.hasCustomLayout()
            override fun hudLayout(): List<FloatArray> = hudView.layoutPreview()
            override fun editHud() {
                savedLayoutBackup = hudView.exportLayoutString()
                settingsMenuOpen = false
                customizeHudOpen = true
                hudView.editMode = true
                activity.syncOverlays()
            }
            override fun resetHud() {
                hudView.resetLayoutToDefaults()
                prefs.edit().remove("hud_layout_v1").apply()
            }
            override fun done() {
                settingsMenuOpen = false
                saveSensitivity()
                refreshDynamicLabels()
                activity.syncOverlays()
            }
            override fun saveSensitivity() {
                prefs.edit().putFloat("cam_sensitivity", hudView.cameraSensitivity).apply()
            }
        })
        return FrameLayout(this).apply {
            isClickable = true
            addView(settingsView, FrameLayout.LayoutParams(-1, -1))
        }
    }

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
        bar.addView(ghostButton("CANCEL", 11.5f, colCrimson, null) {
            hudView.importLayoutString(savedLayoutBackup)
            hudView.editMode = false
            customizeHudOpen = false
            settingsMenuOpen = true
            refreshDynamicLabels()
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(16) })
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
                val open = WeaponUnlocks.isUnlocked(wt, currentRankLevel())
                eqLabels[idx].text = if (!open) "LOCKED · RANK LVL ${WeaponUnlocks.requiredLevel(wt)}" else if (active) "EQUIPPED" else "EQUIP"
                eqLabels[idx].setTextColor(if (active) colGold else colMuted)
                titleViews[idx].alpha = if (open) 1f else 0.45f
            }
        }

        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (wt in primaries) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setOnClickListener {
                    if (!WeaponUnlocks.isUnlocked(wt, currentRankLevel())) {
                        android.widget.Toast.makeText(this@MainActivity, "${wt.shortName} UNLOCKS AT RANK LVL ${WeaponUnlocks.requiredLevel(wt)}", android.widget.Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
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
        loadoutRefresh = { refreshSelection() }
        refreshSelection()
        root.addView(cols, LinearLayout.LayoutParams(-1, 0, 1f))

        root.addView(cleanText("SECONDARY: ${WeaponType.PISTOL.shortName} (12 RD) · LETHAL: 3× GRENADE", 9.5f, colMuted, false))
        wrap.addView(root, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    // =========================================================================
    // 3. JETSTRIKE-STYLE LAN MULTIPLAYER SCREENS (HOSTING ON LAN / JOIN LAN GAME / CONNECTED)
    // =========================================================================
    private fun buildLanScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim); isClickable = true }

        lanHostPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(14), dp(28), dp(12))
        }
        val hostHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        hostHeader.addView(cleanText("HOSTING ON LAN", 20f, colText, true).apply { letterSpacing = 0.06f }, LinearLayout.LayoutParams(0, -2, 1f))
        hostHeader.addView(ghostButton("BACK", 12f, colMuted, null) { closeLanScreens() }, LinearLayout.LayoutParams(-2, -2))
        lanHostPanel.addView(hostHeader)

        val hostSubRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val hostInfoCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lanHostIpText = cleanText("Your address: ...", 11.5f, colMuted, false)
        hostInfoCol.addView(lanHostIpText)
        hostInfoCol.addView(cleanText("Friends tap JOIN LAN on the same Wi-Fi or hotspot.", 10.5f, colMuted, false).apply {
            setPadding(0, dp(2), 0, 0)
        })
        lanHostCountText = cleanText("1/6", 20f, colGold, true)
        hostSubRow.addView(hostInfoCol, LinearLayout.LayoutParams(0, -2, 1f))
        hostSubRow.addView(lanHostCountText, LinearLayout.LayoutParams(-2, -2))
        lanHostPanel.addView(hostSubRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(10) })
        lanHostPanel.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(10) })

        val arenaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val aBtns = mutableListOf<TextView>()
        for (a in ArenaType.values()) {
            val tv = ghostButton(a.displayName, 12f, colText, null) {
                selectedArena = a
                glView.queueEvent {
                    world.map.loadArena(a)
                    lan.updateHostLobbyConfig(lanBotCount, selectedDurationSec)
                }
                refreshDynamicLabels()
                refreshLanScreensUi()
            }
            aBtns.add(tv)
            arenaRow.addView(tv, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(18) })
        }
        lanHostArenaBtns = aBtns
        lanHostPanel.addView(arenaRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        val diffRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        lanHostSkillBtn = ghostButton("BOT SKILL", 11f, colGold, null) {
            val order = listOf(Difficulty.AUTO, Difficulty.RECRUIT, Difficulty.VETERAN, Difficulty.COMMANDO)
            chooseBotSkill(order[(order.indexOf(selectedDifficulty) + 1) % order.size])
            refreshLanScreensUi()
        }
        diffRow.addView(lanHostSkillBtn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(10) })
        lanHostTimeBtn = ghostButton("TIME", 11f, colText, null) {
            cycleRules()
            glView.queueEvent { lan.updateHostLobbyConfig(lanBotCount, selectedDurationSec) }
            refreshLanScreensUi()
        }
        diffRow.addView(lanHostTimeBtn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(4) })
        lanHostModeBtn = ghostButton("MODE: TDM", 11f, colAlphaBlue, colAlphaBlue) {
            cycleMode()
            glView.queueEvent {
                world.gameMode = selectedGameMode
                lan.updateHostLobbyConfig(lanBotCount, selectedDurationSec)
            }
            refreshLanScreensUi()
        }
        diffRow.addView(cleanText("·", 11f, colMuted, false).apply { setPadding(0, 0, dp(6), 0) })
        diffRow.addView(lanHostModeBtn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(10) })
        val botOptions = listOf(0, 3, 4, 5)
        lanHostBotBtn = ghostButton("BOTS: $lanBotCount", 11f, colText, null) {
            lanBotCount = botOptions[(botOptions.indexOf(lanBotCount) + 1) % botOptions.size]
            glView.queueEvent { lan.updateHostLobbyConfig(lanBotCount, selectedDurationSec) }
            refreshLanScreensUi()
        }
        diffRow.addView(lanHostBotBtn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(10) })

        lanHostTeamBtn = ghostButton("TEAM: ALPHA", 11f, colAlphaBlue, colAlphaBlue) {
            val nextTm = 1 - lan.localTeam
            glView.queueEvent { lan.setHostTeam(nextTm) }
            refreshLanScreensUi()
        }
        diffRow.addView(lanHostTeamBtn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(10) })

        lanHostCallsignText = cleanText("OP: ${playerName.ifBlank { "HOST" }}", 10.5f, colGold, true)
        diffRow.addView(lanHostCallsignText, LinearLayout.LayoutParams(-2, -2))
        lanHostPanel.addView(diffRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val hostListScroll = ScrollView(this)
        lanHostMembersContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        hostListScroll.addView(lanHostMembersContainer)
        lanHostPanel.addView(hostListScroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = dp(8) })

        lanHostStartBtn = ghostButton("START (WAITING FOR PLAYERS)", 15f, colGold, colGold) {
            clearKeyboardFocus()
            lanSubScreen = LanSubScreen.NONE
            lanMenuOpen = false
            uiHandler.removeCallbacks(lanRefreshRunnable)
            hudView.clearAllInputs()
            matchStatsRecorded = false
            lastMatchExpResult = null
            pendingMatchCoinReward = null
            matchCoinsClaimed = false
            lastResultData = null
            val mode = selectedGameMode
            val bots = lanBotCount
            val diff = selectedDifficulty
            val dur = selectedDurationSec
            val primary = selectedPrimary
            val hostName = playerName
            val skin = selectedSkin
            val ability = selectedAbility
            pendingTargetPhase = MatchPhase.PLAYING
            glView.queueEvent {
                world.gameMode = mode
                world.preferredPrimary = primary
                world.applyLocalOperatorAppearance(hostName.ifBlank { "HOST" }, skin)
                world.equippedAbility = ability
                lan.setHostName(hostName)
                lan.restartHostMatch(bots, diff, dur)
                world.player.chosenPrimary = primary
                world.player.slots[0] = WeaponSlot(primary)
                world.player.activeSlot = 0
                world.triggerMatchIntro(2.6f)
                pendingTargetPhase = null
            }
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }
        lanHostPanel.addView(lanHostStartBtn, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(10)
        })
        lanHostRuleHint = cleanText("Team Deathmatch: humans team up on Alpha with bots filling seats vs Bravo.", 10f, colMuted, false).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
        lanHostPanel.addView(lanHostRuleHint, LinearLayout.LayoutParams(-1, -2))

        lanJoinPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(14), dp(28), dp(12))
        }
        val joinHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        joinHeader.addView(cleanText("JOIN LAN GAME", 20f, colText, true).apply { letterSpacing = 0.06f }, LinearLayout.LayoutParams(0, -2, 1f))
        joinHeader.addView(ghostButton("BACK", 12f, colMuted, null) { closeLanScreens() }, LinearLayout.LayoutParams(-2, -2))
        lanJoinPanel.addView(joinHeader)
        lanJoinPanel.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(6); bottomMargin = dp(10) })

        lanJoinCallsignText = cleanText("OPERATOR: ${playerName.ifBlank { "SOLDIER" }} · EDIT IN OPERATOR SCREEN", 10.5f, colMuted, true)
        lanJoinPanel.addView(lanJoinCallsignText, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        lanJoinEmptyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        lanJoinScanningText = cleanText("Looking for games on your Wi-Fi...", 14.5f, colText, true)
        lanJoinEmptyBox.addView(lanJoinScanningText, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(6) })
        lanJoinEmptyBox.addView(cleanText("Ask a friend to tap HOST LAN. Both phones need the same Wi-Fi or hotspot.", 10.5f, colMuted, false), LinearLayout.LayoutParams(-2, -2))
        lanJoinPanel.addView(lanJoinEmptyBox, LinearLayout.LayoutParams(-1, 0, 1f))

        val joinScroll = ScrollView(this)
        lanRoomsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        joinScroll.addView(lanRoomsContainer)
        lanJoinPanel.addView(joinScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        lanJoinQuickRejoinBtn = ghostButton("QUICK REJOIN ▸", 12f, colGold, colGold) {
            if (lastLanHostIp.isNotEmpty()) connectToLanHost(lastLanHostIp)
        }.apply {
            visibility = View.GONE
        }
        lanJoinPanel.addView(lanJoinQuickRejoinBtn, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4); bottomMargin = dp(4) })

        val manualRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        manualIpInput = underlinedInput("Direct IP fallback (e.g. 192.168.43.1)")
        manualRow.addView(manualIpInput, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(12) })
        manualRow.addView(ghostButton("JOIN IP ▸", 12f, colGold, colGold) {
            val ip = manualIpInput.text.toString().trim()
            if (ip.isNotEmpty()) connectToLanHost(ip)
        }, LinearLayout.LayoutParams(-2, -2))
        lanJoinPanel.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(6); bottomMargin = dp(4) })
        lanJoinPanel.addView(manualRow, LinearLayout.LayoutParams(-1, -2))

        lanWaitPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(14), dp(28), dp(12))
        }
        val waitHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        waitHeader.addView(cleanText("CONNECTED", 20f, colText, true).apply { letterSpacing = 0.06f }, LinearLayout.LayoutParams(0, -2, 1f))
        waitHeader.addView(ghostButton("LEAVE", 12f, colCrimson, null) { closeLanScreens() }, LinearLayout.LayoutParams(-2, -2))
        lanWaitPanel.addView(waitHeader)
        lanWaitPanel.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(6); bottomMargin = dp(10) })

        lanWaitPlayersText = cleanText("Players in lobby: 1", 15f, colGold, true)
        lanWaitArenaText = cleanText("Map: OUTPOST · TDM · 3:00 · 4 BOTS", 11.5f, colMuted, true).apply { setPadding(0, dp(3), 0, dp(8)) }
        lanWaitPanel.addView(lanWaitPlayersText, LinearLayout.LayoutParams(-1, -2))
        lanWaitPanel.addView(lanWaitArenaText, LinearLayout.LayoutParams(-1, -2))

        val waitListScroll = ScrollView(this)
        lanWaitMembersContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        waitListScroll.addView(lanWaitMembersContainer)
        lanWaitPanel.addView(waitListScroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = dp(8) })

        val waitActionsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        lanWaitTeamBtn = ghostButton("TEAM: ALPHA", 12.5f, colAlphaBlue, colAlphaBlue) {
            val nextTm = 1 - lan.localTeam
            glView.queueEvent { lan.setClientTeam(nextTm) }
            refreshLanScreensUi()
        }
        lanWaitReadyBtn = ghostButton("TAP READY", 13f, colGold, colGold) {
            glView.queueEvent { lan.toggleClientReady() }
            refreshLanScreensUi()
        }
        lanWaitDotsText = cleanText("Waiting for host...", 11.5f, colMuted, true)
        waitActionsRow.addView(lanWaitTeamBtn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(16) })
        waitActionsRow.addView(lanWaitReadyBtn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(16) })
        waitActionsRow.addView(lanWaitDotsText, LinearLayout.LayoutParams(0, -2, 1f))
        lanWaitPanel.addView(waitActionsRow, LinearLayout.LayoutParams(-1, -2))

        wrap.addView(lanHostPanel, FrameLayout.LayoutParams(-1, -1))
        wrap.addView(lanJoinPanel, FrameLayout.LayoutParams(-1, -1))
        wrap.addView(lanWaitPanel, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    private fun connectToLanHost(ip: String) {
        clearKeyboardFocus()
        lastLanHostIp = ip.trim()
        autoReconnectTried = false
        prefs.edit().putString("last_lan_host_ip", lastLanHostIp).apply()
        hudView.clearAllInputs()
        matchStatsRecorded = false
        lastMatchExpResult = null
        pendingMatchCoinReward = null
        matchCoinsClaimed = false
        lastResultData = null
        val callsign = playerName.ifBlank { "SOLDIER" }
        val primary = selectedPrimary
        val skin = selectedSkin
        val ability = selectedAbility
        lanSubScreen = LanSubScreen.WAIT
        lanMenuOpen = true
        glView.queueEvent {
            world.preferredPrimary = primary
            world.applyLocalOperatorAppearance(callsign, skin)
            world.equippedAbility = ability
            lan.joinHostLobby(ip, callsign, primary.id)
        }
        refreshLanScreensUi()
        syncOverlays()
        uiHandler.removeCallbacks(lanRefreshRunnable)
        uiHandler.post(lanRefreshRunnable)
    }

    private fun refreshLanScreensUi() {
        val dots = ".".repeat(lanDotTick)
        lanHostPanel.visibility = if (lanSubScreen == LanSubScreen.HOST) View.VISIBLE else View.GONE
        lanJoinPanel.visibility = if (lanSubScreen == LanSubScreen.JOIN) View.VISIBLE else View.GONE
        lanWaitPanel.visibility = if (lanSubScreen == LanSubScreen.WAIT) View.VISIBLE else View.GONE

        when (lanSubScreen) {
            LanSubScreen.HOST -> {
                val ip = lan.getLocalIpAddress()
                lanHostIpText.text = "Your address: ${if (ip == "127.0.0.1") "no Wi-Fi found" else ip}"
                val n = lan.activeHumanCount()
                lanHostCountText.text = "$n/${LanMultiplayer.MAX_REMOTE_CLIENTS + 1}"
                lanHostStartBtn.text = if (n > 1) "START MATCH ▸" else "START (WAITING FOR PLAYERS)"
                val arenas = ArenaType.values()
                lanHostArenaBtns.forEachIndexed { i, tv ->
                    val active = arenas[i] == selectedArena
                    tv.setTextColor(if (active) colGold else colMuted)
                    tv.background = if (active) underlineDrawable(colGold) else null
                }
                lanHostSkillBtn.text = "BOTS ${botSkillLabel()}"
                lanHostTimeBtn.text = "TIME ${clockLabel()}"
                lanHostModeBtn.text = "MODE: ${selectedGameMode.shortLabel}"
                val mCol = if (selectedGameMode == GameMode.TDM) colAlphaBlue else colGold
                lanHostModeBtn.setTextColor(mCol)
                lanHostModeBtn.background = underlineDrawable(mCol)
                lanHostBotBtn.text = "BOTS: $lanBotCount"
                if (::lanHostCallsignText.isInitialized) lanHostCallsignText.text = "OP: ${playerName.ifBlank { "HOST" }}"
                if (::lanHostTeamBtn.isInitialized) {
                    val isAlpha = lan.localTeam == 0
                    lanHostTeamBtn.visibility = if (selectedGameMode == GameMode.TDM) View.VISIBLE else View.GONE
                    lanHostTeamBtn.text = if (isAlpha) "TEAM: ALPHA" else "TEAM: BRAVO"
                    val tc = if (isAlpha) colAlphaBlue else colCrimson
                    lanHostTeamBtn.setTextColor(tc)
                    lanHostTeamBtn.background = underlineDrawable(tc)
                }
                if (::lanHostMembersContainer.isInitialized) {
                    populateLobbyMembers(lanHostMembersContainer, selectedGameMode == GameMode.TDM)
                }
                lanHostRuleHint.text = if (selectedGameMode == GameMode.TDM) {
                    "Team Deathmatch: pick ALPHA or BRAVO above, wait for squad READY, then START."
                } else {
                    "Free for all timed match: most kills when the clock hits zero wins."
                }
            }
            LanSubScreen.JOIN -> {
                if (::lanJoinCallsignText.isInitialized) {
                    lanJoinCallsignText.text = "OPERATOR: ${playerName.ifBlank { "SOLDIER" }} · ${selectedSkin.displayName} (EDIT IN OPERATOR)"
                }
                if (::lanJoinQuickRejoinBtn.isInitialized) {
                    if (lastLanHostIp.isNotEmpty()) {
                        lanJoinQuickRejoinBtn.visibility = View.VISIBLE
                        lanJoinQuickRejoinBtn.text = "QUICK REJOIN LAST HOST ($lastLanHostIp) ▸"
                    } else {
                        lanJoinQuickRejoinBtn.visibility = View.GONE
                    }
                }
                val rooms = lan.discoveredRooms
                if (rooms.isEmpty()) {
                    lanJoinEmptyBox.visibility = View.VISIBLE
                    (lanRoomsContainer.parent as? View)?.visibility = View.GONE
                    lanJoinScanningText.text = "Looking for games on your Wi-Fi$dots"
                } else {
                    lanJoinEmptyBox.visibility = View.GONE
                    (lanRoomsContainer.parent as? View)?.visibility = View.VISIBLE
                    lanRoomsContainer.removeAllViews()
                    val arenas = ArenaType.values()
                    for (r in rooms.take(4)) {
                        val aName = arenas.getOrElse(r.arenaOrd) { ArenaType.OUTPOST }.displayName
                        val mName = GameMode.values().getOrElse(r.gameModeOrd) { GameMode.TDM }.shortLabel
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(12), dp(10), dp(12), dp(10))
                            setBackgroundColor(Color.parseColor("#1EFFFFFF"))
                            setOnClickListener { connectToLanHost(r.hostIp) }
                        }
                        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                        left.addView(cleanText("${r.hostName} · ${r.hostIp}", 13.5f, colText, true))
                        left.addView(cleanText("$aName · $mName", 10f, colMuted, false).apply { letterSpacing = 0.08f })
                        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
                        row.addView(cleanText("${r.playerCount}/${r.maxPlayers}   JOIN", 13.5f, colGold, true), LinearLayout.LayoutParams(-2, -2))
                        lanRoomsContainer.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
                    }
                }
            }
            LanSubScreen.WAIT -> {
                val members = lan.lobbyMembers
                val count = if (members.isNotEmpty()) members.size else world.lanLobbyHumans
                lanWaitPlayersText.text = "SQUAD LOBBY · $count/${LanMultiplayer.MAX_REMOTE_CLIENTS + 1} PLAYERS"
                val arenas = ArenaType.values()
                val modes = GameMode.values()
                val aName = arenas.getOrElse(lan.lobbyArenaOrd) { world.map.arenaType }.displayName
                val mObj = modes.getOrElse(lan.lobbyModeOrd) { world.gameMode }
                val mins = (lan.lobbyDurationSec.coerceAtLeast(60) / 60)
                lanWaitArenaText.text = "HOST CONFIG · $aName · ${mObj.label} · ${mins}:00 · ${lan.lobbyBotCount} BOTS"
                lanWaitDotsText.text = "Waiting for host to launch$dots"
                if (::lanWaitTeamBtn.isInitialized) {
                    val isAlpha = lan.localTeam == 0
                    lanWaitTeamBtn.visibility = if (mObj == GameMode.TDM) View.VISIBLE else View.GONE
                    lanWaitTeamBtn.text = if (isAlpha) "TEAM: ALPHA" else "TEAM: BRAVO"
                    val tc = if (isAlpha) colAlphaBlue else colCrimson
                    lanWaitTeamBtn.setTextColor(tc)
                    lanWaitTeamBtn.background = underlineDrawable(tc)
                }
                if (::lanWaitReadyBtn.isInitialized) {
                    val rdy = lan.localReady
                    lanWaitReadyBtn.text = if (rdy) "READY ✓" else "TAP READY"
                    val rc = if (rdy) Color.parseColor("#4ADE80") else colGold
                    lanWaitReadyBtn.setTextColor(rc)
                    lanWaitReadyBtn.background = underlineDrawable(rc)
                }
                if (::lanWaitMembersContainer.isInitialized) {
                    populateLobbyMembers(lanWaitMembersContainer, mObj == GameMode.TDM)
                }
            }
            LanSubScreen.NONE -> {}
        }
    }

    private fun populateLobbyMembers(container: LinearLayout, showTeams: Boolean) {
        container.removeAllViews()
        val list = lan.lobbyMembers
        if (list.isEmpty()) {
            container.addView(cleanText("Syncing lobby roster...", 11f, colMuted, false))
            return
        }
        for (m in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setBackgroundColor(Color.parseColor("#18FFFFFF"))
            }
            val roleTag = if (m.isHost) " [HOST]" else ""
            row.addView(cleanText("${m.name}$roleTag", 12f, colText, true), LinearLayout.LayoutParams(0, -2, 1f))
            if (showTeams) {
                val tmLabel = if (m.team == 0) "ALPHA" else "BRAVO"
                val tmCol = if (m.team == 0) colAlphaBlue else colCrimson
                row.addView(cleanText(tmLabel, 10.5f, tmCol, true).apply { setPadding(0, 0, dp(14), 0) }, LinearLayout.LayoutParams(-2, -2))
            }
            val stLabel = if (m.isHost) "HOST" else if (m.ready) "READY ✓" else "WAITING"
            val stCol = if (m.ready || m.isHost) Color.parseColor("#4ADE80") else colMuted
            row.addView(cleanText(stLabel, 10.5f, stCol, true), LinearLayout.LayoutParams(-2, -2))
            container.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }
    }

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
        leftCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(170), dp(1)).apply { topMargin = dp(8); bottomMargin = dp(6) })
        leftCol.addView(cleanText("DAILY CHALLENGES", 9.5f, colGold, true).apply { letterSpacing = 0.08f })
        ranksChallengesText = cleanText(challengeText(), 8.5f, colText, false).apply { setLineSpacing(0f, 1.15f); setPadding(0, dp(2), 0, dp(6)) }
        leftCol.addView(ranksChallengesText, LinearLayout.LayoutParams(-2, -2))
        ranksOperatorTag = cleanText("OPERATOR: ${playerName.ifBlank { "YOU" }} · ${selectedSkin.displayName}", 9.5f, colText, true)
        leftCol.addView(ranksOperatorTag, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(4) })
        leftCol.addView(ghostButton("CUSTOMIZE OPERATOR ▸", 11.5f, colGold, colGold) {
            ranksMenuOpen = false
            operatorMenuOpen = true
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2))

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
        if (::ranksOperatorTag.isInitialized) {
            ranksOperatorTag.text = "OPERATOR: ${playerName.ifBlank { "YOU" }} · ${selectedSkin.displayName}"
        }
        if (::ranksChallengesText.isInitialized) ranksChallengesText.text = challengeText()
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

        col.addView(ghostButton("RESUME ▸", 15f, colGold, colGold) {
            pendingTargetPhase = null
            world.phase = MatchPhase.PLAYING
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(12) })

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
        botRow.addView(ghostButton("RESTART", 11.5f, colMuted, null) {
            if (lan.role == NetRole.OFFLINE) {
                launchOfflineMatch()
            } else {
                world.phase = MatchPhase.PLAYING
                lastObservedPhase = MatchPhase.PLAYING
                syncOverlays()
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(24) })
        botRow.addView(ghostButton("QUIT", 11.5f, colCrimson, null) {
            lan.stop()
            hudView.clearAllInputs()
            world.lanBannerText = ""
            pendingTargetPhase = null
            world.phase = MatchPhase.MENU
            lastObservedPhase = MatchPhase.MENU
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2))
        col.addView(botRow, LinearLayout.LayoutParams(-2, -2))

        wrap.addView(col, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        return wrap
    }

    private fun buildMatchOverScreen(): FrameLayout {
        resultView = ResultView(
            this,
            onLobby = { leaveMatchToLobby() },
            onPlayAgain = { playAgain() },
            onClaimCoins = { claimPendingMatchCoins() },
            onSelectNextMap = { arena ->
                selectedArena = arena
                sound.playSwap()
                lastResultData = lastResultData?.copy(selectedNextMap = arena)?.also { resultView.bind(it) }
            }
        )
        return FrameLayout(this).apply {
            isClickable = true
            addView(resultView, FrameLayout.LayoutParams(-1, -1))
        }
    }

    private fun leaveMatchToLobby() {
        if (!matchCoinsClaimed && pendingMatchCoinReward != null) claimPendingMatchCoins()
        lan.stop()
        hudView.clearAllInputs()
        world.lanBannerText = ""
        pendingTargetPhase = null
        world.phase = MatchPhase.MENU
        lastObservedPhase = MatchPhase.MENU
        syncOverlays()
    }

    private fun playAgain() {
        if (lan.role == NetRole.CLIENT) return
        if (!matchCoinsClaimed && pendingMatchCoinReward != null) claimPendingMatchCoins()
        hudView.clearAllInputs()
        matchStatsRecorded = false
        lastMatchExpResult = null
        pendingMatchCoinReward = null
        matchCoinsClaimed = false
        lastResultData = null
        val mode = selectedGameMode
        val arena = selectedArena
        val bots = lanBotCount
        val diff = selectedDifficulty
        val dur = selectedDurationSec
        val primary = selectedPrimary
        val callsign = playerName.ifBlank { "YOU" }
        val skin = selectedSkin
        val ability = selectedAbility
        pendingTargetPhase = MatchPhase.PLAYING
        glView.queueEvent {
            world.gameMode = mode
            world.preferredPrimary = primary
            world.applyLocalOperatorAppearance(callsign, skin)
            world.equippedAbility = ability
            world.equippedWeaponCamo = selectedCamo
            world.playerTitle = selectedTitle
            if (lan.role == NetRole.HOST) {
                world.map.loadArena(arena)
                lan.restartHostMatch(bots, diff, dur)
            } else {
                lan.stop()
                world.map.loadArena(arena)
                world.startNewMatch(diff, dur)
            }
            world.player.chosenPrimary = primary
            world.player.slots[0] = WeaponSlot(primary)
            world.player.activeSlot = 0
            world.triggerMatchIntro(2.6f)
            pendingTargetPhase = null
        }
        lastObservedPhase = MatchPhase.PLAYING
        syncOverlays()
    }

    private fun populateMatchOverScoreboard() {
        val me = world.playerOrNull ?: return
        val teamMode = world.gameMode == GameMode.TDM
        val outcome = when {
            world.winnerName == "DRAW" -> Outcome.DRAW
            teamMode && world.winnerName == (if (me.team == 0) "ALPHA" else "BRAVO") -> Outcome.WIN
            !teamMode && world.winnerName == me.name -> Outcome.WIN
            else -> Outcome.LOSS
        }
        fun row(s: SoldierEntity) = ResultRow(
            s.name, s.kills, s.deaths, s.isPlayer,
            if (teamMode) s.team == me.team else s.isPlayer,
            if (s.isPlayer && selectedTitle != PlayerTitle.ROOKIE) selectedTitle.label else ""
        )
        val ranked = world.soldiers.sortedWith(compareByDescending<SoldierEntity> { it.kills }.thenBy { it.deaths })
        val mvp = world.mvpSoldier() ?: me
        val expRes = recordMatchCareerStats(outcome == Outcome.WIN)
        world.playerRankLevel = expRes.newRank.level
        val caption = buildString {
            append(world.map.arenaType.displayName).append(" · ").append(world.gameMode.label)
            if (teamMode && outcome != Outcome.DRAW) append(" · ").append(world.winnerName).append(" WINS")
            else if (!teamMode && outcome == Outcome.LOSS) append(" · ").append(world.winnerName).append(" WINS")
        }
        val deadeye = ranked.maxByOrNull { world.soldierHeadshots[it.id] ?: 0 } ?: mvp
        val deadeyeHs = world.soldierHeadshots[deadeye.id] ?: 0
        val brawler = ranked.maxByOrNull { world.soldierDamageDealt[it.id] ?: (it.kills * 100) } ?: mvp
        val brawlerDmg = world.soldierDamageDealt[brawler.id] ?: (brawler.kills * 100)
        val ghost = ranked.maxWithOrNull(compareBy<SoldierEntity> { world.soldierBestStreak[it.id] ?: 0 }.thenBy { -it.deaths }) ?: mvp
        val ghostStreak = maxOf(world.soldierBestStreak[ghost.id] ?: 0, if (ghost.isPlayer) world.bestStreak else 0)
        val awards = listOf(
            MatchAward("DEADEYE", deadeye.name, if (deadeyeHs > 0) "$deadeyeHs HS" else "${deadeye.kills} KILLS"),
            MatchAward("BRAWLER", brawler.name, "${brawlerDmg} DMG"),
            MatchAward("GHOST", ghost.name, if (ghostStreak >= 2) "$ghostStreak STREAK" else "${ghost.deaths} DEATHS")
        )
        val coinReward = pendingMatchCoinReward ?: CoinEconomy.calculateMatchReward(
            kills = me.kills,
            headshots = world.playerHeadshots,
            won = outcome == Outcome.WIN,
            isMvp = mvp.isPlayer,
            contractBonusCoins = world.contractCoinsEarned
        ).also { pendingMatchCoinReward = it }
        val resultData = ResultData(
            outcome = outcome,
            teamMode = teamMode,
            caption = caption,
            allyScore = if (me.team == 0) world.teamAlphaScore else world.teamBravoScore,
            enemyScore = if (me.team == 0) world.teamBravoScore else world.teamAlphaScore,
            rows = ranked.map { row(it) },
            mvp = row(mvp),
            mvpWeaponId = mvp.activeWeapon.type.id,
            mvpWeaponName = mvp.activeWeapon.type.shortName,
            exp = expRes,
            bestStreak = world.bestStreak,
            canReplay = lan.role != NetRole.CLIENT,
            coins = coinReward,
            coinsClaimed = matchCoinsClaimed,
            awards = awards,
            selectedNextMap = selectedArena
        )
        lastResultData = resultData
        resultView.bind(resultData)
    }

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

        val statusTv = cleanText("", 11f, colMuted, false).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, 0, 0, dp(8))
        }
        col.addView(statusTv, LinearLayout.LayoutParams(dp(400), -2))

        val barTrack = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#2A3544"))
            visibility = View.GONE
        }
        val barFill = View(this).apply {
            setBackgroundColor(colGold)
        }
        barTrack.addView(barFill, FrameLayout.LayoutParams(0, dp(6)))
        col.addView(barTrack, LinearLayout.LayoutParams(dp(400), dp(6)).apply { bottomMargin = dp(12) })

        var readyToInstall = false
        lateinit var actionBtn: TextView
        actionBtn = ghostButton("UPDATE NOW ▸", 14f, colGold, colGold) {
            if (readyToInstall) {
                UpdateChecker.installDownloadedApk(this@MainActivity) { err ->
                    statusTv.visibility = View.VISIBLE
                    statusTv.setTextColor(colCrimson)
                    statusTv.text = err
                }
                return@ghostButton
            }
            actionBtn.isEnabled = false
            actionBtn.text = "DOWNLOADING..."
            barTrack.visibility = View.VISIBLE
            statusTv.visibility = View.VISIBLE
            statusTv.setTextColor(colMuted)
            statusTv.text = "Connecting to GitHub..."
            UpdateChecker.downloadAndInstall(
                this@MainActivity,
                info.downloadUrl,
                onProgress = { frac, got, total ->
                    val pct = (frac * 100f).toInt().coerceIn(0, 100)
                    actionBtn.text = "DOWNLOADING $pct%..."
                    val lp = barFill.layoutParams
                    lp.width = (dp(400) * frac.coerceIn(0f, 1f)).toInt()
                    barFill.layoutParams = lp
                    statusTv.setTextColor(colMuted)
                    statusTv.text = if (total > 0L) {
                        String.format(java.util.Locale.US, "%.2f / %.2f MB", got / 1048576f, total / 1048576f)
                    } else {
                        String.format(java.util.Locale.US, "Downloaded %.2f MB...", got / 1048576f)
                    }
                },
                onReady = {
                    readyToInstall = true
                    actionBtn.isEnabled = true
                    actionBtn.text = "INSTALL APK ▸"
                    statusTv.setTextColor(colGold)
                    statusTv.text = "Download complete — opening Android installer..."
                },
                onError = { err ->
                    readyToInstall = false
                    actionBtn.isEnabled = true
                    actionBtn.text = "UPDATE NOW ▸"
                    statusTv.visibility = View.VISIBLE
                    statusTv.setTextColor(colCrimson)
                    statusTv.text = err
                }
            )
        }
        col.addView(actionBtn, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(8) })

        col.addView(ghostButton("OPEN IN BROWSER", 10.5f, colMuted, null) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl)))
            } catch (_: android.content.ActivityNotFoundException) {
                android.widget.Toast.makeText(this@MainActivity, "No browser found to download the update", android.widget.Toast.LENGTH_LONG).show()
            }
        }, LinearLayout.LayoutParams(-2, -2))

        wrap.addView(col, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        wrap.alpha = 0f
        rootLayout.addView(wrap, FrameLayout.LayoutParams(-1, -1))
        wrap.animate().alpha(1f).setDuration(220).start()
    }

    private fun applyCutoutInsets(l: Int, r: Int) {
        for (v in listOf(loadoutOverlay, operatorOverlay, abilitiesOverlay, settingsOverlay, customizeOverlay, lanOverlay, ranksOverlay)) v.setPadding(l, 0, r, 0)
        if (::menuShell.isInitialized) menuShell.setPadding(dp(24) + l, dp(12), dp(24) + r, dp(12))
    }

    private fun syncOverlays() {
        val activePhase = pendingTargetPhase ?: world.phase
        val showMain = activePhase == MatchPhase.MENU && !lanMenuOpen && !loadoutMenuOpen && !operatorMenuOpen && !abilitiesMenuOpen && !settingsMenuOpen && !customizeHudOpen && !ranksMenuOpen
        val wasMainHidden = menuOverlay.visibility != View.VISIBLE
        if (showMain) refreshDynamicLabels()
        animateVisibility(menuOverlay, showMain)
        if (showMain && wasMainHidden && ::renderer.isInitialized && renderer.gfx.animations) {
            menuLeftCol.translationX = -dp(14).toFloat(); menuLeftCol.alpha = 0f
            menuLeftCol.animate().translationX(0f).alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
            menuRightCol.translationX = dp(14).toFloat(); menuRightCol.alpha = 0f
            menuRightCol.animate().translationX(0f).alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
            menuBottomRow.translationY = dp(12).toFloat(); menuBottomRow.alpha = 0f
            menuBottomRow.animate().translationY(0f).alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        }
        animateVisibility(loadoutOverlay, activePhase == MatchPhase.MENU && loadoutMenuOpen)
        val showOperator = activePhase == MatchPhase.MENU && operatorMenuOpen
        if (showOperator && operatorOverlay.visibility != View.VISIBLE) operatorView.restart()
        animateVisibility(operatorOverlay, showOperator)
        glView.queueEvent { world.operatorPreviewMode = showOperator }
        val showAbilities = activePhase == MatchPhase.MENU && abilitiesMenuOpen
        if (showAbilities && abilitiesOverlay.visibility != View.VISIBLE) abilitiesView.restart()
        animateVisibility(abilitiesOverlay, showAbilities)
        val showSettings = activePhase == MatchPhase.MENU && settingsMenuOpen
        if (showSettings && settingsOverlay.visibility != View.VISIBLE) settingsView.restart()
        animateVisibility(settingsOverlay, showSettings)
        animateVisibility(customizeOverlay, activePhase == MatchPhase.MENU && customizeHudOpen)
        animateVisibility(lanOverlay, activePhase == MatchPhase.MENU && lanMenuOpen)
        animateVisibility(ranksOverlay, activePhase == MatchPhase.MENU && ranksMenuOpen)

        val paused = activePhase == MatchPhase.PAUSED
        if (paused) {
            pauseTelemetry.text = "${world.map.arenaType.displayName} · KILLS ${world.playerOrNull?.kills ?: 0} · ${formatClock(world.matchTimeRemaining)} · ${world.playerOrNull?.activeWeapon?.type?.shortName ?: ""}"
            refreshDynamicLabels()
        }
        animateVisibility(pauseOverlay, paused)

        val over = activePhase == MatchPhase.MATCH_OVER
        if (over) {
            populateMatchOverScoreboard()
            if (matchOverOverlay.visibility != View.VISIBLE) resultView.restart()
        }
        animateVisibility(matchOverOverlay, over)

        camTogglePill.visibility = if (activePhase == MatchPhase.PLAYING) View.VISIBLE else View.GONE
    }

    private fun animateVisibility(view: View, show: Boolean) {
        if (::renderer.isInitialized && !renderer.gfx.animations) {
            view.animate().cancel()
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
            view.visibility = if (show) View.VISIBLE else View.GONE
            return
        }
        if (show) {
            if (view.visibility == View.VISIBLE && view.alpha >= 0.99f) return
            view.animate().cancel()
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.scaleX = 0.97f
            view.scaleY = 0.97f
            view.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(175)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            if (view.visibility == View.GONE) return
            view.animate().cancel()
            view.animate()
                .alpha(0f)
                .setDuration(105)
                .withEndAction {
                    view.visibility = View.GONE
                    view.scaleX = 1f
                    view.scaleY = 1f
                }
                .start()
        }
    }

    private fun hideSystemUi() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30) {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    } else {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false)
                window.decorView.post {
                    try {
                        window.insetsController?.let { ic ->
                            ic.hide(
                                android.view.WindowInsets.Type.statusBars()
                                    or android.view.WindowInsets.Type.navigationBars()
                                    or android.view.WindowInsets.Type.systemBars()
                            )
                            ic.systemBarsBehavior =
                                android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        }
                    } catch (_: Throwable) {}
                }
            } else {
                @Suppress("DEPRECATION")
                val flags = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    )
                @Suppress("DEPRECATION")
                window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = flags
                @Suppress("DEPRECATION")
                window.decorView.setOnSystemUiVisibilityChangeListener { vis ->
                    if ((vis and View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
                        window.decorView.systemUiVisibility = flags
                    }
                }
            }
        } catch (_: Throwable) {}
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (!::world.isInitialized) {
            super.onBackPressed()
            return
        }
        when {
            customizeHudOpen -> {
                hudView.importLayoutString(savedLayoutBackup)
                hudView.editMode = false
                customizeHudOpen = false
                settingsMenuOpen = true
                refreshDynamicLabels()
                syncOverlays()
            }
            settingsMenuOpen -> {
                settingsMenuOpen = false
                prefs.edit().putFloat("cam_sensitivity", hudView.cameraSensitivity).apply()
                refreshDynamicLabels()
                syncOverlays()
            }
            loadoutMenuOpen -> {
                loadoutMenuOpen = false
                refreshDynamicLabels()
                syncOverlays()
            }
            operatorMenuOpen -> {
                operatorMenuOpen = false
                ranksMenuOpen = true
                populateRanksScreen()
                refreshDynamicLabels()
                syncOverlays()
            }
            abilitiesMenuOpen -> {
                abilitiesMenuOpen = false
                refreshDynamicLabels()
                syncOverlays()
            }
            ranksMenuOpen -> {
                ranksMenuOpen = false
                refreshDynamicLabels()
                syncOverlays()
            }
            lanSubScreen != LanSubScreen.NONE -> {
                closeLanScreens()
            }
            world.phase == MatchPhase.PLAYING -> {
                hudView.clearAllInputs()
                pendingTargetPhase = null
                world.phase = MatchPhase.PAUSED
                lastObservedPhase = MatchPhase.PAUSED
                syncOverlays()
            }
            world.phase == MatchPhase.PAUSED -> {
                pendingTargetPhase = null
                world.phase = MatchPhase.PLAYING
                lastObservedPhase = MatchPhase.PLAYING
                syncOverlays()
            }
            world.phase == MatchPhase.MATCH_OVER -> {
                if (!matchCoinsClaimed && pendingMatchCoinReward != null) claimPendingMatchCoins()
                lan.stop()
                hudView.clearAllInputs()
                world.lanBannerText = ""
                pendingTargetPhase = null
                world.phase = MatchPhase.MENU
                lastObservedPhase = MatchPhase.MENU
                syncOverlays()
            }
            else -> super.onBackPressed()
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemUi()
        if (::glView.isInitialized) glView.onResume()
    }

    override fun onPause() {
        super.onPause()
        if (::hudView.isInitialized) hudView.clearAllInputs()
        if (::world.isInitialized && ::lan.isInitialized && world.phase == MatchPhase.PLAYING && lan.role == NetRole.OFFLINE) {
            pendingTargetPhase = null
            world.phase = MatchPhase.PAUSED
            lastObservedPhase = MatchPhase.PAUSED
            syncOverlays()
        }
        if (::glView.isInitialized) glView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        lanSubScreen = LanSubScreen.NONE
        lanMenuOpen = false
        loadoutMenuOpen = false
        settingsMenuOpen = false
        customizeHudOpen = false
        ranksMenuOpen = false
        uiHandler.removeCallbacks(lanRefreshRunnable)
        if (::lan.isInitialized) lan.stop()
        if (::sound.isInitialized) sound.release()
    }
}
