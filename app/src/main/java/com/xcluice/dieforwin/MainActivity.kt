package com.xcluice.dieforwin

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.xcluice.dieforwin.engine.GameRenderer
import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.game.ArenaType
import com.xcluice.dieforwin.game.Difficulty
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.MatchPhase
import com.xcluice.dieforwin.game.OutpostMap
import com.xcluice.dieforwin.game.WeaponSlot
import com.xcluice.dieforwin.game.WeaponType
import com.xcluice.dieforwin.net.LanMultiplayer
import com.xcluice.dieforwin.net.NetRole
import com.xcluice.dieforwin.ui.HudView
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

    private lateinit var lanRoomsContainer: LinearLayout
    private lateinit var lanIpLabel: TextView
    private lateinit var lanArenaBtn: TextView
    private lateinit var callsignInput: EditText
    private lateinit var manualIpInput: EditText

    private var selectedArena = ArenaType.OUTPOST
    private var selectedDifficulty = Difficulty.VETERAN
    private var selectedKills = 15
    private var selectedPrimary = WeaponType.RIFLE
    private var lanBotCount = 2
    private var lastObservedPhase = MatchPhase.MENU
    private var lanMenuOpen = false
    private var loadoutMenuOpen = false
    private var settingsMenuOpen = false
    private var customizeHudOpen = false
    private var savedLayoutBackup = ""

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
    private val colFullScrim = Color.parseColor("#E0070A0F")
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
        lan = LanMultiplayer(world)

        rootLayout = FrameLayout(this).apply { setBackgroundColor(colDarkInk) }

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            renderer = GameRenderer(this@MainActivity, world) {
                runOnUiThread {
                    if (lan.role != NetRole.OFFLINE) {
                        world.lanBannerText = lan.statusText
                    }
                    hudView.invalidate()
                    if (world.phase != lastObservedPhase) {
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
            onPauseClick = {
                world.phase = MatchPhase.PAUSED
                lastObservedPhase = MatchPhase.PAUSED
                syncOverlays()
            },
            onMuteToggle = {
                sound.muted = !sound.muted
                refreshDynamicLabels()
                sound.muted
            }
        ).apply {
            cameraSensitivity = prefs.getFloat("cam_sensitivity", 1.0f).coerceIn(0.30f, 2.50f)
            importLayoutString(prefs.getString("hud_layout_v1", "") ?: "")
        }

        menuOverlay = buildBorderlessLobby()
        loadoutOverlay = buildLoadoutScreen()
        settingsOverlay = buildSettingsScreen()
        customizeOverlay = buildCustomizeControlsBar()
        lanOverlay = buildLanScreen()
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
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            setShadowLayer(dp(4).toFloat(), 0f, dp(1).toFloat(), Color.argb(215, 0, 0, 0))
        }

    /** Background-free clickable text button with subtle press glide and optional gold underline */
    private fun ghostButton(
        label: String,
        sizeSp: Float = 13f,
        color: Int = colText,
        underlineColor: Int? = null,
        onClick: () -> Unit
    ): LinearLayout {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(6), dp(8), dp(6), dp(6))
            setOnClickListener {
                animate().alpha(0.55f).scaleX(0.96f).scaleY(0.96f).setDuration(60).withEndAction {
                    animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(90).start()
                    onClick()
                }.start()
            }
        }
        val tv = cleanText(label, sizeSp, color, true).apply { letterSpacing = 0.14f }
        wrap.addView(tv)
        if (underlineColor != null) {
            wrap.addView(View(this).apply { setBackgroundColor(underlineColor) }, LinearLayout.LayoutParams(-1, dp(2)).apply {
                topMargin = dp(4)
            })
        }
        return wrap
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
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(0, dp(6), 0, dp(6))
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
        }

    private fun cycleArena() {
        val maps = ArenaType.values()
        selectedArena = maps[(maps.indexOf(selectedArena) + 1) % maps.size]
        world.map.loadArena(selectedArena)
        refreshDynamicLabels()
    }

    private fun cycleRules() {
        val diffs = Difficulty.values()
        selectedDifficulty = diffs[(diffs.indexOf(selectedDifficulty) + 1) % diffs.size]
        selectedKills = when (selectedDifficulty) {
            Difficulty.RECRUIT -> 10
            Difficulty.VETERAN -> 15
            Difficulty.COMMANDO -> 25
        }
        refreshDynamicLabels()
    }

    private fun launchOfflineMatch() {
        lan.stop()
        world.map.loadArena(selectedArena)
        world.startNewMatch(selectedDifficulty, selectedKills)
        world.player.slots[0] = WeaponSlot(selectedPrimary)
        world.player.activeSlot = 0
        lastObservedPhase = MatchPhase.PLAYING
        syncOverlays()
    }

    private fun openLanLobby() {
        lanMenuOpen = true
        lanIpLabel.text = "LOCAL WI-FI IP  ·  ${lan.getLocalIpAddress()}"
        lan.startDiscoveryListener()
        refreshDynamicLabels()
        syncOverlays()
        uiHandler.post(lanRefreshRunnable)
    }

    private fun refreshDynamicLabels() {
        val fpsLabel = if (::renderer.isInitialized && renderer.firstPerson) "1P FPS" else "3P OTS"
        if (::camTogglePill.isInitialized) {
            camTogglePill.text = fpsLabel
            camTogglePill.setTextColor(if (renderer.firstPerson) colGold else colText)
        }
        if (::menuAudioBtn.isInitialized) {
            menuAudioBtn.text = if (sound.muted) "AUDIO OFF" else "AUDIO ON"
            menuAudioBtn.setTextColor(if (sound.muted) colMuted else colGold)
        }
        if (::menuViewBtn.isInitialized) {
            menuViewBtn.text = fpsLabel
        }
        if (::menuMapValue.isInitialized) {
            menuMapValue.text = "${selectedArena.displayName}  ·  ${selectedArena.subtitle}"
        }
        if (::menuLoadoutValue.isInitialized) {
            menuLoadoutValue.text = "${selectedPrimary.displayName}  +  PISTOL"
        }
        if (::menuRulesValue.isInitialized) {
            menuRulesValue.text = "${selectedDifficulty.label}  ·  $selectedKills KILLS"
        }
        if (::menuDeployMeta.isInitialized) {
            menuDeployMeta.text = "${selectedArena.displayName}  /  ${selectedPrimary.shortName}  /  ${selectedDifficulty.label}"
        }
        if (::lanArenaBtn.isInitialized) {
            lanArenaBtn.text = "ARENA: ${selectedArena.displayName}"
        }
        if (::pauseViewBtn.isInitialized) {
            pauseViewBtn.text = "CAMERA  ·  $fpsLabel"
        }
        if (::pauseAudioBtn.isInitialized) {
            pauseAudioBtn.text = if (sound.muted) "AUDIO  ·  MUTED" else "AUDIO  ·  ON"
        }
        if (::sensValueLabel.isInitialized) {
            val pct = (hudView.cameraSensitivity * 100f).toInt()
            val tier = when {
                pct < 75 -> "LOW"
                pct <= 125 -> "STANDARD"
                pct <= 185 -> "HIGH"
                else -> "ULTRA"
            }
            sensValueLabel.text = "$pct%  ($tier)"
        }
        if (::settingsCamBtn.isInitialized) {
            settingsCamBtn.text = "CAMERA  ·  $fpsLabel"
        }
        if (::settingsAudioBtn.isInitialized) {
            settingsAudioBtn.text = if (sound.muted) "AUDIO  ·  OFF" else "AUDIO  ·  ON"
            settingsAudioBtn.setTextColor(if (sound.muted) colMuted else colGold)
        }
        if (::settingsLayoutStatus.isInitialized) {
            settingsLayoutStatus.text = if (hudView.hasCustomLayout()) "ACTIVE: CUSTOM LAYOUT" else "ACTIVE: DEFAULT LAYOUT"
        }
    }

    // =========================================================================
    // 1. BORDERLESS CINEMATIC MAIN LOBBY (ZERO BUTTON BACKGROUNDS!)
    // =========================================================================
    private fun buildBorderlessLobby(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colDarkInk) }

        val bg = ImageView(this).apply {
            setImageResource(R.drawable.menu_bg_cod)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        wrap.addView(bg, FrameLayout.LayoutParams(-1, -1))

        // Atmospheric edge vignettes so pure floating typography is razor-sharp while hero shines dead-center
        wrap.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#C806080C"), Color.parseColor("#4406080C"), Color.TRANSPARENT, Color.parseColor("#B806080C"))
            )
        }, FrameLayout.LayoutParams(-1, -1))

        wrap.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(Color.parseColor("#D406080C"), Color.TRANSPARENT)
            )
        }, FrameLayout.LayoutParams(-1, dp(105), Gravity.BOTTOM))

        // Top-Left: Floating Operator Header + thin gold accent bar (no box!)
        val topLeft = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        topLeft.addView(View(this).apply { setBackgroundColor(colGold) }, LinearLayout.LayoutParams(dp(3), dp(28)))
        val idCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        idCol.addView(cleanText("DIEFORWIN", 15f, colText, true).apply { letterSpacing = 0.22f })
        idCol.addView(cleanText("OPERATOR  ·  RANK 01", 9f, colGold, true).apply { letterSpacing = 0.12f })
        topLeft.addView(idCol)
        wrap.addView(topLeft, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(20); topMargin = dp(14)
        })

        // Top-Right: Floating borderless utility links + SETTINGS button on Home Screen
        val topRight = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        menuViewBtn = cleanText("1P FPS", 10.5f, colText, true).apply {
            letterSpacing = 0.10f
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { renderer.firstPerson = !renderer.firstPerson; refreshDynamicLabels() }
        }
        menuAudioBtn = cleanText("AUDIO ON", 10.5f, colGold, true).apply {
            letterSpacing = 0.10f
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { sound.muted = !sound.muted; refreshDynamicLabels() }
        }
        val menuSettingsBtn = cleanText("SETTINGS", 10.5f, colText, true).apply {
            letterSpacing = 0.12f
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener {
                settingsMenuOpen = true
                refreshDynamicLabels()
                syncOverlays()
            }
        }
        val verText = cleanText("v${BuildConfig.VERSION_NAME}", 10f, colMuted, false).apply {
            setPadding(dp(8), dp(6), 0, dp(6))
        }
        topRight.addView(menuViewBtn)
        topRight.addView(cleanText("·", 12f, colMuted, false))
        topRight.addView(menuAudioBtn)
        topRight.addView(cleanText("·", 12f, colMuted, false))
        topRight.addView(menuSettingsBtn)
        topRight.addView(cleanText("·", 12f, colMuted, false))
        topRight.addView(verText)
        wrap.addView(topRight, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            rightMargin = dp(20); topMargin = dp(14)
        })

        // Left floating borderless configuration stack (zero boxes!)
        menuLeftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun floatingItem(tag: String, value: String, accent: Boolean, onClick: () -> Unit): Pair<LinearLayout, TextView> {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), dp(10), dp(8))
                setOnClickListener {
                    animate().translationX(dp(6).toFloat()).setDuration(55).withEndAction {
                        animate().translationX(0f).setDuration(85).start()
                        onClick()
                    }.start()
                }
            }
            val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            if (accent) {
                titleRow.addView(View(this).apply { setBackgroundColor(colGold) }, LinearLayout.LayoutParams(dp(12), dp(2)).apply { rightMargin = dp(7) })
            }
            titleRow.addView(cleanText(tag, 13f, if (accent) colGold else colText, true).apply { letterSpacing = 0.14f })
            val valTv = cleanText(value, 9.5f, colMuted, false).apply {
                letterSpacing = 0.06f
                setPadding(if (accent) dp(19) else 0, dp(2), 0, 0)
            }
            item.addView(titleRow)
            item.addView(valTv)
            return Pair(item, valTv)
        }

        val (mapItem, mapVal) = floatingItem("ARENA MAP", "${selectedArena.displayName}  ·  ${selectedArena.subtitle}", false) { cycleArena() }
        val (loadoutItem, loadoutVal) = floatingItem("LOADOUT", "${selectedPrimary.displayName}  +  PISTOL", false) {
            loadoutMenuOpen = true
            syncOverlays()
        }
        val (rulesItem, rulesVal) = floatingItem("MATCH RULES", "${selectedDifficulty.label}  ·  $selectedKills KILLS", false) { cycleRules() }
        menuMapValue = mapVal
        menuLoadoutValue = loadoutVal
        menuRulesValue = rulesVal

        menuLeftCol.addView(mapItem)
        menuLeftCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(160), dp(1)))
        menuLeftCol.addView(loadoutItem)
        menuLeftCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(160), dp(1)))
        menuLeftCol.addView(rulesItem)

        wrap.addView(menuLeftCol, FrameLayout.LayoutParams(dp(230), -2, Gravity.CENTER_VERTICAL or Gravity.START).apply {
            leftMargin = dp(22)
        })

        // Right floating borderless mode selector (zero boxes!)
        menuRightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        fun rightModeLink(title: String, sub: String, highlightGold: Boolean, onClick: () -> Unit): LinearLayout {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                setPadding(dp(10), dp(10), 0, dp(10))
                setOnClickListener {
                    animate().translationX(-dp(6).toFloat()).setDuration(55).withEndAction {
                        animate().translationX(0f).setDuration(85).start()
                        onClick()
                    }.start()
                }
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(cleanText(title, 15.5f, if (highlightGold) colGold else colText, true).apply { letterSpacing = 0.16f })
            row.addView(View(this).apply {
                setBackgroundColor(if (highlightGold) colGold else Color.parseColor("#88FFFFFF"))
            }, LinearLayout.LayoutParams(dp(3), dp(16)).apply { leftMargin = dp(9) })
            item.addView(row)
            item.addView(cleanText(sub, 9f, colMuted, false).apply {
                letterSpacing = 0.08f
                setPadding(0, dp(2), dp(12), 0)
            })
            return item
        }

        menuRightCol.addView(rightModeLink("MULTIPLAYER", "LOCAL WI-FI & HOTSPOT LAN", true) { openLanLobby() })
        menuRightCol.addView(hairlineH(), LinearLayout.LayoutParams(dp(170), dp(1)))
        menuRightCol.addView(rightModeLink("SKIRMISH", "OFFLINE BOT DEATHMATCH", false) { launchOfflineMatch() })

        wrap.addView(menuRightCol, FrameLayout.LayoutParams(dp(220), -2, Gravity.CENTER_VERTICAL or Gravity.END).apply {
            rightMargin = dp(22)
        })

        // Bottom borderless bar: Left subtle meta, Right iconic gold-underlined PLAY trigger
        menuBottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), 0, dp(22), dp(14))
        }
        menuDeployMeta = cleanText(
            "${selectedArena.displayName}  /  ${selectedPrimary.shortName}  /  ${selectedDifficulty.label}",
            10f, colMuted, true
        ).apply { letterSpacing = 0.12f }

        val playTrigger = ghostButton("DEPLOY  ▸", 17.5f, colGold, colGold) { launchOfflineMatch() }

        menuBottomRow.addView(menuDeployMeta, LinearLayout.LayoutParams(0, -2, 1f))
        menuBottomRow.addView(playTrigger)
        wrap.addView(menuBottomRow, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        return wrap
    }

    // =========================================================================
    // 1B. BORDERLESS SETTINGS SCREEN (CAMERA SENSITIVITY + CUSTOMIZE CONTROLS)
    // =========================================================================
    private fun buildSettingsScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(36), dp(22), dp(36), dp(22))
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(cleanText("SETTINGS", 22f, colText, true).apply { letterSpacing = 0.20f }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ghostButton("DONE  ▸", 13.5f, colGold, colGold) {
            settingsMenuOpen = false
            prefs.edit().putFloat("cam_sensitivity", hudView.cameraSensitivity).apply()
            refreshDynamicLabels()
            syncOverlays()
        })
        root.addView(header)
        root.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(8); bottomMargin = dp(20) })

        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        // Left column: Camera Sensitivity
        val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        leftCol.addView(cleanText("CAMERA SENSITIVITY", 12f, colGold, true).apply { letterSpacing = 0.14f })
        sensValueLabel = cleanText("100%  (STANDARD)", 14f, colText, true).apply {
            letterSpacing = 0.08f
            setPadding(0, dp(6), 0, dp(10))
        }
        leftCol.addView(sensValueLabel)

        sensSeekBar = SeekBar(this).apply {
            max = 220 // 30% to 250% -> progress 0..220 => (30 + progress) / 100f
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
        sensStepRow.addView(ghostButton("-10%", 11.5f, colMuted, null) {
            val next = (hudView.cameraSensitivity - 0.10f).coerceIn(0.30f, 2.50f)
            hudView.cameraSensitivity = next
            sensSeekBar.progress = ((next * 100f).toInt() - 30).coerceIn(0, 220)
            prefs.edit().putFloat("cam_sensitivity", next).apply()
            refreshDynamicLabels()
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(16) })
        sensStepRow.addView(ghostButton("RESET 100%", 11.5f, colText, null) {
            hudView.cameraSensitivity = 1.0f
            sensSeekBar.progress = 70
            prefs.edit().putFloat("cam_sensitivity", 1.0f).apply()
            refreshDynamicLabels()
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(16) })
        sensStepRow.addView(ghostButton("+10%", 11.5f, colMuted, null) {
            val next = (hudView.cameraSensitivity + 0.10f).coerceIn(0.30f, 2.50f)
            hudView.cameraSensitivity = next
            sensSeekBar.progress = ((next * 100f).toInt() - 30).coerceIn(0, 220)
            prefs.edit().putFloat("cam_sensitivity", next).apply()
            refreshDynamicLabels()
        })
        leftCol.addView(sensStepRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })

        // Quick camera & audio switches
        val prefRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        settingsCamBtn = cleanText("CAMERA  ·  1P FPS", 11.5f, colText, true).apply {
            letterSpacing = 0.10f
            setPadding(0, dp(6), dp(14), dp(6))
            setOnClickListener { renderer.firstPerson = !renderer.firstPerson; refreshDynamicLabels() }
        }
        settingsAudioBtn = cleanText("AUDIO  ·  ON", 11.5f, colGold, true).apply {
            letterSpacing = 0.10f
            setPadding(dp(10), dp(6), 0, dp(6))
            setOnClickListener { sound.muted = !sound.muted; refreshDynamicLabels() }
        }
        prefRow.addView(settingsCamBtn)
        prefRow.addView(cleanText("·", 12f, colMuted, false))
        prefRow.addView(settingsAudioBtn)
        leftCol.addView(prefRow)

        // Right column: Customize Controls (Interactive Drag & Drop HUD Editor)
        val rightCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rightCol.addView(cleanText("CUSTOMIZE CONTROLS", 12f, colGold, true).apply { letterSpacing = 0.14f })
        settingsLayoutStatus = cleanText("ACTIVE: DEFAULT LAYOUT", 11f, colMuted, false).apply {
            letterSpacing = 0.08f
            setPadding(0, dp(6), 0, dp(6))
        }
        rightCol.addView(settingsLayoutStatus)
        rightCol.addView(cleanText(
            "Drag Fire, Scope, Jump, Crouch, Melee, Grenade, Reload, Fixed Joystick, and the Free Fire Gun Bar anywhere on screen.",
            11f, colText, false
        ).apply { setPadding(0, 0, 0, dp(16)) })

        rightCol.addView(ghostButton("EDIT HUD LAYOUT  ▸", 14.5f, colGold, colGold) {
            savedLayoutBackup = hudView.exportLayoutString()
            settingsMenuOpen = false
            customizeHudOpen = true
            hudView.editMode = true
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(10) })

        rightCol.addView(ghostButton("RESET DEFAULT CONTROLS", 11.5f, colMuted, null) {
            hudView.resetLayoutToDefaults()
            prefs.edit().remove("hud_layout_v1").apply()
            refreshDynamicLabels()
        }, LinearLayout.LayoutParams(-2, -2))

        cols.addView(leftCol, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(28) })
        cols.addView(View(this).apply { setBackgroundColor(colHairline) }, LinearLayout.LayoutParams(dp(1), dp(195)).apply { rightMargin = dp(28) })
        cols.addView(rightCol, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(cols)

        wrap.addView(root, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    /** Floating borderless top-center toolbar while dragging controls in Customize Controls mode */
    private fun buildCustomizeControlsBar(): FrameLayout {
        val wrap = FrameLayout(this)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }
        bar.addView(cleanText("DRAG ANY CONTROL TO MOVE", 11f, colText, true).apply {
            letterSpacing = 0.12f
            setPadding(0, 0, dp(18), 0)
        })
        bar.addView(ghostButton("RESET", 11.5f, colMuted, null) {
            hudView.resetLayoutToDefaults()
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(12) })
        bar.addView(ghostButton("CANCEL", 11.5f, colCrimson, null) {
            hudView.importLayoutString(savedLayoutBackup)
            hudView.editMode = false
            customizeHudOpen = false
            settingsMenuOpen = true
            refreshDynamicLabels()
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(14) })
        bar.addView(ghostButton("SAVE LAYOUT  ▸", 12.5f, colGold, colGold) {
            prefs.edit().putString("hud_layout_v1", hudView.exportLayoutString()).apply()
            hudView.editMode = false
            customizeHudOpen = false
            settingsMenuOpen = true
            refreshDynamicLabels()
            syncOverlays()
        })

        wrap.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(14)
        })
        return wrap
    }

    // =========================================================================
    // 2. BORDERLESS FULL-SCREEN GUNSMITH / LOADOUT SCREEN
    // =========================================================================
    private fun buildLoadoutScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32), dp(22), dp(32), dp(22))
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(cleanText("LOADOUT", 22f, colText, true).apply { letterSpacing = 0.20f }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ghostButton("DONE  ▸", 13.5f, colGold, colGold) {
            loadoutMenuOpen = false
            refreshDynamicLabels()
            syncOverlays()
        })
        root.addView(header)
        root.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(8); bottomMargin = dp(18) })

        val primaries = listOf(WeaponType.RIFLE, WeaponType.SHOTGUN, WeaponType.SNIPER)
        val topBars = mutableListOf<View>()
        val titleViews = mutableListOf<TextView>()
        val eqLabels = mutableListOf<TextView>()

        fun refreshSelection() {
            primaries.forEachIndexed { idx, wt ->
                val active = wt == selectedPrimary
                topBars[idx].setBackgroundColor(if (active) colGold else colHairline)
                titleViews[idx].setTextColor(if (active) colGold else colText)
                eqLabels[idx].text = if (active) "EQUIPPED" else "TAP TO EQUIP"
                eqLabels[idx].setTextColor(if (active) colGold else colMuted)
            }
        }

        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (wt in primaries) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener {
                    selectedPrimary = wt
                    refreshSelection()
                    refreshDynamicLabels()
                }
            }
            val topBar = View(this)
            topBars.add(topBar)
            col.addView(topBar, LinearLayout.LayoutParams(-1, dp(2)).apply { bottomMargin = dp(10) })

            val tView = cleanText(wt.shortName, 16f, colText, true).apply { letterSpacing = 0.14f }
            titleViews.add(tView)
            col.addView(tView)

            val roleDesc = when (wt) {
                WeaponType.RIFLE -> "FULL-AUTO  ·  VERSATILE"
                WeaponType.SHOTGUN -> "7 PELLETS  ·  CLOSE QUARTERS"
                WeaponType.SNIPER -> "OPTIC SCOPE  ·  HIGH IMPACT"
                else -> "SIDEARM"
            }
            col.addView(cleanText(roleDesc, 9f, colMuted, false).apply { setPadding(0, dp(2), 0, dp(12)) })

            fun addStat(name: String, frac: Float) {
                col.addView(cleanText(name, 8.5f, colMuted, true).apply { letterSpacing = 0.08f })
                val track = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#2AFFFFFF")) }
                val fill = View(this).apply { setBackgroundColor(colGold) }
                track.addView(fill, FrameLayout.LayoutParams((dp(140) * frac.coerceIn(0.15f, 1f)).toInt(), dp(3)))
                col.addView(track, LinearLayout.LayoutParams(-1, dp(3)).apply { topMargin = dp(3); bottomMargin = dp(9) })
            }
            addStat("DAMAGE", (wt.damage * wt.pellets) / 115f)
            addStat("FIRE RATE", (0.14f / wt.fireInterval).coerceIn(0.15f, 1f))
            addStat("RANGE", wt.range / 95f)
            addStat("MAGAZINE  (${wt.magSize})", wt.magSize / 30f)

            val eqTv = cleanText("", 9.5f, colGold, true).apply {
                letterSpacing = 0.14f
                setPadding(0, dp(6), 0, 0)
            }
            eqLabels.add(eqTv)
            col.addView(eqTv)

            cols.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(14) })
        }
        refreshSelection()
        root.addView(cols, LinearLayout.LayoutParams(-1, 0, 1f))

        root.addView(cleanText("SECONDARY: TACTICAL PISTOL (12 RD)   ·   LETHAL: 3× FRAG GRENADE", 9.5f, colMuted, false))
        wrap.addView(root, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    // =========================================================================
    // 3. BORDERLESS FULL-SCREEN LOCAL WI-FI / LAN LOBBY
    // =========================================================================
    private fun buildLanScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32), dp(20), dp(32), dp(20))
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(cleanText("LOCAL WI-FI  //  LAN", 20f, colText, true).apply { letterSpacing = 0.16f }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ghostButton("BACK", 12.5f, colMuted, null) {
            lanMenuOpen = false
            lan.stop()
            syncOverlays()
        })
        root.addView(header)
        lanIpLabel = cleanText("LOCAL WI-FI IP  ·  ...", 10.5f, colGold, true).apply {
            letterSpacing = 0.10f
            setPadding(0, dp(4), 0, dp(8))
        }
        root.addView(lanIpLabel)
        root.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(16) })

        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        // Left: Host Setup (no boxes!)
        val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        leftCol.addView(cleanText("HOST MATCH", 11f, colGold, true).apply { letterSpacing = 0.14f; setPadding(0, 0, 0, dp(8)) })

        callsignInput = underlinedInput("CALLSIGN", "SOLDIER")
        leftCol.addView(callsignInput, LinearLayout.LayoutParams(-1, -2))
        leftCol.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(12) })

        val optRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val botOptions = listOf(0, 2, 4)
        val botTv = cleanText("BOTS: $lanBotCount", 12f, colText, true).apply {
            letterSpacing = 0.10f
            setPadding(0, dp(6), dp(16), dp(6))
            setOnClickListener {
                lanBotCount = botOptions[(botOptions.indexOf(lanBotCount) + 1) % botOptions.size]
                text = "BOTS: $lanBotCount"
            }
        }
        lanArenaBtn = cleanText("ARENA: ${selectedArena.displayName}", 12f, colText, true).apply {
            letterSpacing = 0.10f
            setPadding(dp(8), dp(6), 0, dp(6))
            setOnClickListener { cycleArena() }
        }
        optRow.addView(botTv)
        optRow.addView(cleanText("·", 12f, colMuted, false))
        optRow.addView(lanArenaBtn)
        leftCol.addView(optRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })

        leftCol.addView(ghostButton("HOST & DEPLOY  ▸", 15f, colGold, colGold) {
            lanMenuOpen = false
            world.map.loadArena(selectedArena)
            lan.startHost(callsignInput.text.toString(), lanBotCount, selectedDifficulty, selectedKills)
            world.player.slots[0] = WeaponSlot(selectedPrimary)
            world.player.activeSlot = 0
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2))

        // Right: Join Setup
        val rightCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rightCol.addView(cleanText("JOIN NEARBY MATCH", 11f, colGold, true).apply { letterSpacing = 0.14f; setPadding(0, 0, 0, dp(8)) })

        val joinRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        manualIpInput = underlinedInput("HOST IP (e.g. 192.168.43.1)")
        joinRow.addView(manualIpInput, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(12) })
        joinRow.addView(ghostButton("JOIN  ▸", 13f, colGold, colGold) {
            val ip = manualIpInput.text.toString().trim()
            if (ip.isNotEmpty()) {
                lanMenuOpen = false
                world.map.loadArena(selectedArena)
                lan.joinHost(ip, callsignInput.text.toString())
                world.player.slots[0] = WeaponSlot(selectedPrimary)
                world.player.activeSlot = 0
                lastObservedPhase = MatchPhase.PLAYING
                syncOverlays()
            }
        })
        rightCol.addView(joinRow)
        rightCol.addView(hairlineH(), LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(12) })

        val scroll = ScrollView(this)
        lanRoomsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(lanRoomsContainer)
        rightCol.addView(scroll, LinearLayout.LayoutParams(-1, dp(110)))

        cols.addView(leftCol, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(24) })
        cols.addView(View(this).apply { setBackgroundColor(colHairline) }, LinearLayout.LayoutParams(dp(1), dp(175)).apply { rightMargin = dp(24) })
        cols.addView(rightCol, LinearLayout.LayoutParams(0, -2, 1.15f))
        root.addView(cols)

        wrap.addView(root, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    private fun refreshLanRoomsUi() {
        lanRoomsContainer.removeAllViews()
        val rooms = lan.discoveredRooms
        if (rooms.isEmpty()) {
            lanRoomsContainer.addView(cleanText("Scanning same Wi-Fi / Hotspot for hosts...", 11f, colMuted, false))
            return
        }
        for (r in rooms) {
            val row = ghostButton("${r.hostName}  ·  ${r.hostIp}  (${r.playerCount}/${r.maxPlayers})  ▸", 12f, colText, colHairline) {
                lanMenuOpen = false
                world.map.loadArena(selectedArena)
                lan.joinHost(r.hostIp, callsignInput.text.toString())
                world.player.slots[0] = WeaponSlot(selectedPrimary)
                world.player.activeSlot = 0
                lastObservedPhase = MatchPhase.PLAYING
                syncOverlays()
            }
            lanRoomsContainer.addView(row, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(6) })
        }
    }

    // =========================================================================
    // 4. BORDERLESS FULL-SCREEN PAUSE MENU (ZERO BOXES!)
    // =========================================================================
    private fun buildPauseScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(32), dp(24), dp(32), dp(24))
        }

        col.addView(cleanText("PAUSED", 28f, colText, true).apply { letterSpacing = 0.28f })
        pauseTelemetry = cleanText("", 10.5f, colGold, true).apply {
            letterSpacing = 0.12f
            setPadding(0, dp(4), 0, dp(10))
        }
        col.addView(pauseTelemetry)
        col.addView(View(this).apply { setBackgroundColor(colGold) }, LinearLayout.LayoutParams(dp(48), dp(2)).apply { bottomMargin = dp(18) })

        col.addView(ghostButton("RESUME  MATCH  ▸", 16f, colGold, colGold) {
            world.phase = MatchPhase.PLAYING
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(12) })

        val midRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        pauseViewBtn = cleanText("CAMERA  ·  1P FPS", 12.5f, colText, true).apply {
            letterSpacing = 0.12f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { renderer.firstPerson = !renderer.firstPerson; refreshDynamicLabels() }
        }
        pauseAudioBtn = cleanText("AUDIO  ·  ON", 12.5f, colText, true).apply {
            letterSpacing = 0.12f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { sound.muted = !sound.muted; refreshDynamicLabels() }
        }
        midRow.addView(pauseViewBtn)
        midRow.addView(cleanText("·", 14f, colMuted, false))
        midRow.addView(pauseAudioBtn)
        col.addView(midRow, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(10) })

        val botRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        botRow.addView(ghostButton("RESTART ARENA", 12f, colMuted, null) {
            if (lan.role == NetRole.OFFLINE) {
                launchOfflineMatch()
            } else {
                world.phase = MatchPhase.PLAYING
                lastObservedPhase = MatchPhase.PLAYING
                syncOverlays()
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(24) })
        botRow.addView(ghostButton("QUIT TO LOBBY", 12f, colCrimson, null) {
            lan.stop()
            world.lanBannerText = ""
            world.phase = MatchPhase.MENU
            lastObservedPhase = MatchPhase.MENU
            syncOverlays()
        })
        col.addView(botRow)

        wrap.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        return wrap
    }

    // =========================================================================
    // 5. BORDERLESS FULL-SCREEN VICTORY / DEFEAT SCOREBOARD
    // =========================================================================
    private fun buildMatchOverScreen(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colFullScrim) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(44), dp(20), dp(44), dp(20))
        }

        matchOverBanner = cleanText("VICTORY", 32f, colGold, true).apply { letterSpacing = 0.28f }
        matchOverSub = cleanText("", 10.5f, colMuted, true).apply {
            letterSpacing = 0.14f
            setPadding(0, dp(2), 0, dp(8))
        }
        matchOverRule = View(this).apply { setBackgroundColor(colGold) }
        root.addView(matchOverBanner)
        root.addView(matchOverSub)
        root.addView(matchOverRule, LinearLayout.LayoutParams(dp(64), dp(2)).apply { bottomMargin = dp(14) })

        val colHead = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(4), dp(4), dp(4), dp(6)) }
        colHead.addView(cleanText("#", 9.5f, colMuted, true), LinearLayout.LayoutParams(dp(28), -2))
        colHead.addView(cleanText("OPERATOR", 9.5f, colMuted, true), LinearLayout.LayoutParams(0, -2, 1.6f))
        colHead.addView(cleanText("KILLS", 9.5f, colMuted, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
        colHead.addView(cleanText("DEATHS", 9.5f, colMuted, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.8f))
        colHead.addView(cleanText("K/D", 9.5f, colMuted, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
        root.addView(colHead, LinearLayout.LayoutParams(dp(460), -2))
        root.addView(hairlineH(), LinearLayout.LayoutParams(dp(460), dp(1)))

        val scroll = ScrollView(this)
        matchOverTable = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(matchOverTable)
        root.addView(scroll, LinearLayout.LayoutParams(dp(460), dp(126)).apply { bottomMargin = dp(14) })

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        btnRow.addView(ghostButton("LOBBY", 13f, colMuted, null) {
            lan.stop()
            world.lanBannerText = ""
            world.phase = MatchPhase.MENU
            lastObservedPhase = MatchPhase.MENU
            syncOverlays()
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(32) })
        btnRow.addView(ghostButton("PLAY AGAIN  ▸", 15f, colGold, colGold) {
            world.map.loadArena(selectedArena)
            if (lan.role == NetRole.HOST) {
                lan.startHost(callsignInput.text.toString(), lanBotCount, selectedDifficulty, selectedKills)
            } else {
                lan.stop()
                world.startNewMatch(selectedDifficulty, selectedKills)
            }
            world.player.slots[0] = WeaponSlot(selectedPrimary)
            world.player.activeSlot = 0
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        })
        root.addView(btnRow)

        wrap.addView(root, FrameLayout.LayoutParams(-1, -1))
        return wrap
    }

    private fun populateMatchOverScoreboard() {
        val won = world.winnerName == world.player.name
        val accent = if (won) colGold else colCrimson
        matchOverRule.setBackgroundColor(accent)
        matchOverBanner.text = if (won) "VICTORY" else "DEFEAT"
        matchOverBanner.setTextColor(accent)
        matchOverSub.text = "${selectedArena.displayName}  ·  WINNER: ${world.winnerName}"

        matchOverTable.removeAllViews()
        val ranked = world.soldiers.sortedByDescending { it.kills }
        ranked.forEachIndexed { idx, s ->
            val isMe = s.isPlayer
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(4), dp(6), dp(4), dp(6))
            }
            val kd = if (s.deaths == 0) s.kills.toFloat() else s.kills.toFloat() / s.deaths.toFloat()
            val tc = if (isMe) colGold else colText
            row.addView(cleanText("${idx + 1}", 11.5f, tc, true), LinearLayout.LayoutParams(dp(28), -2))
            row.addView(cleanText(if (isMe) "${s.name} (YOU)" else s.name, 11.5f, tc, isMe), LinearLayout.LayoutParams(0, -2, 1.6f))
            row.addView(cleanText("${s.kills}", 11.5f, tc, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
            row.addView(cleanText("${s.deaths}", 11.5f, colMuted, false).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.8f))
            row.addView(cleanText(String.format("%.2f", kd), 11.5f, tc, false).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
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
            setPadding(dp(40), dp(24), dp(40), dp(24))
        }
        col.addView(cleanText("UPDATE AVAILABLE  ·  v${info.latestVersion}", 18f, colGold, true).apply { letterSpacing = 0.14f })
        col.addView(cleanText(info.title, 12.5f, colText, false).apply { setPadding(0, dp(4), 0, dp(10)) })
        col.addView(hairlineH(), LinearLayout.LayoutParams(dp(420), dp(1)).apply { bottomMargin = dp(12) })

        val scroll = ScrollView(this)
        scroll.addView(cleanText(info.changelog, 11.5f, colMuted, false))
        col.addView(scroll, LinearLayout.LayoutParams(dp(420), dp(115)).apply { bottomMargin = dp(16) })

        col.addView(ghostButton("DOWNLOAD UPDATE APK  ▸", 15f, colGold, colGold) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl)))
        })

        wrap.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        wrap.alpha = 0f
        rootLayout.addView(wrap, FrameLayout.LayoutParams(-1, -1))
        wrap.animate().alpha(1f).setDuration(220).start()
    }

    private fun syncOverlays() {
        val showMain = world.phase == MatchPhase.MENU && !lanMenuOpen && !loadoutMenuOpen && !settingsMenuOpen && !customizeHudOpen
        animateVisibility(menuOverlay, showMain)
        if (showMain) {
            menuLeftCol.translationX = -dp(16).toFloat(); menuLeftCol.alpha = 0f
            menuLeftCol.animate().translationX(0f).alpha(1f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
            menuRightCol.translationX = dp(16).toFloat(); menuRightCol.alpha = 0f
            menuRightCol.animate().translationX(0f).alpha(1f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
            menuBottomRow.translationY = dp(14).toFloat(); menuBottomRow.alpha = 0f
            menuBottomRow.animate().translationY(0f).alpha(1f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
        }
        animateVisibility(loadoutOverlay, world.phase == MatchPhase.MENU && loadoutMenuOpen)
        animateVisibility(settingsOverlay, world.phase == MatchPhase.MENU && settingsMenuOpen)
        animateVisibility(customizeOverlay, world.phase == MatchPhase.MENU && customizeHudOpen)
        animateVisibility(lanOverlay, world.phase == MatchPhase.MENU && lanMenuOpen)

        val paused = world.phase == MatchPhase.PAUSED
        if (paused) {
            pauseTelemetry.text = "${selectedArena.displayName}  ·  KILLS ${world.player.kills}/${world.killTarget}  ·  ${world.player.activeWeapon.type.shortName}"
            refreshDynamicLabels()
        }
        animateVisibility(pauseOverlay, paused)

        val over = world.phase == MatchPhase.MATCH_OVER
        if (over) populateMatchOverScoreboard()
        animateVisibility(matchOverOverlay, over)

        camTogglePill.visibility = if (world.phase == MatchPhase.PLAYING) View.VISIBLE else View.GONE
    }

    private fun animateVisibility(view: View, show: Boolean) {
        if (show) {
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.animate().alpha(1f).setDuration(180).start()
        } else {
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
        glView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        lanMenuOpen = false
        loadoutMenuOpen = false
        settingsMenuOpen = false
        customizeHudOpen = false
        lan.stop()
        sound.release()
    }
}
