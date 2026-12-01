package com.xcluice.dieforwin

import android.app.Activity
import android.content.Intent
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
    private lateinit var lanOverlay: FrameLayout
    private lateinit var pauseOverlay: FrameLayout
    private lateinit var matchOverOverlay: FrameLayout

    private lateinit var menuAudioPill: TextView
    private lateinit var menuViewPill: TextView
    private lateinit var menuLeftWeaponTitle: TextView
    private lateinit var menuLeftRulesSub: TextView
    private lateinit var menuRightArenaBadge: TextView
    private lateinit var menuRightMapSub: TextView
    private lateinit var menuRightSkirmishSub: TextView
    private lateinit var menuBottomArenaTab: TextView
    private lateinit var menuBottomRulesTab: TextView
    private lateinit var menuLeftStack: LinearLayout
    private lateinit var menuRightStack: LinearLayout
    private lateinit var menuBottomBar: LinearLayout

    private lateinit var pauseTelemetry: TextView
    private lateinit var pauseViewBtn: TextView
    private lateinit var pauseAudioBtn: TextView

    private lateinit var matchOverBanner: TextView
    private lateinit var matchOverSub: TextView
    private lateinit var matchOverHeaderBar: View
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

    private val uiHandler = Handler(Looper.getMainLooper())
    private val lanRefreshRunnable = object : Runnable {
        override fun run() {
            if (lanMenuOpen) {
                refreshLanRoomsUi()
                uiHandler.postDelayed(this, 1000)
            }
        }
    }

    private val colScrim = Color.parseColor("#DC090C11")
    private val colGlass = Color.parseColor("#990D1118")
    private val colGlassLight = Color.parseColor("#B8161C26")
    private val colCard = Color.parseColor("#EA10151D")
    private val colCardDark = Color.parseColor("#C80A0D12")
    private val colStroke = Color.parseColor("#55F0F4F8")
    private val colText = Color.parseColor("#F5F7FA")
    private val colMuted = Color.parseColor("#AAB4C2")
    private val colGoldTop = Color.parseColor("#FFE454")
    private val colGoldBot = Color.parseColor("#E2A910")
    private val colGold = Color.parseColor("#F5C836")
    private val colCrimson = Color.parseColor("#D9423A")
    private val colDarkInk = Color.parseColor("#0C0F14")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUi()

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
        )

        menuOverlay = buildCodMobileLobby()
        loadoutOverlay = buildLoadoutOverlay()
        lanOverlay = buildLanOverlay()
        pauseOverlay = buildPauseOverlay()
        matchOverOverlay = buildMatchOverOverlay()

        rootLayout.addView(glView, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(hudView, FrameLayout.LayoutParams(-1, -1))
        camTogglePill = codText("1P FPS", 9.5f, colGold, true).apply {
            background = codBox(fill = colGlass, stroke = colStroke)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener {
                renderer.firstPerson = !renderer.firstPerson
                refreshDynamicLabels()
            }
        }
        rootLayout.addView(camTogglePill, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(16); topMargin = dp(110)
        })
        rootLayout.addView(menuOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(loadoutOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(lanOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(pauseOverlay, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(matchOverOverlay, FrameLayout.LayoutParams(-1, -1))

        setContentView(rootLayout)
        refreshDynamicLabels()
        syncOverlays()

        UpdateChecker.checkForUpdate(BuildConfig.VERSION_NAME) { updateInfo ->
            if (updateInfo != null) {
                runOnUiThread { showForceUpdateOverlay(updateInfo) }
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun codBox(fill: Int = colGlass, stroke: Int = colStroke, radiusDp: Int = 2): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), stroke)
        }

    private fun codGoldGradient(radiusDp: Int = 2): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(colGoldTop, colGoldBot)
        ).apply {
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor("#FFF6C4"))
        }

    private fun codText(text: String, sizeSp: Float, color: Int = colText, bold: Boolean = true): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun codActionBtn(label: String, primaryGold: Boolean, danger: Boolean = false, onClick: () -> Unit): TextView =
        codText(label, 12.5f, if (primaryGold) colDarkInk else colText, true).apply {
            letterSpacing = 0.10f
            gravity = Gravity.CENTER
            background = when {
                primaryGold -> codGoldGradient(2)
                danger -> codBox(fill = Color.parseColor("#993A1515"), stroke = colCrimson, radiusDp = 2)
                else -> codBox(fill = colGlassLight, stroke = colStroke, radiusDp = 2)
            }
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener {
                animate().scaleX(0.95f).scaleY(0.95f).setDuration(55).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                    onClick()
                }.start()
            }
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
        lanIpLabel.text = "YOUR WI-FI IP: ${lan.getLocalIpAddress()}"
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
        if (::menuAudioPill.isInitialized) {
            menuAudioPill.text = if (sound.muted) "SFX: OFF" else "SFX: ON"
            menuAudioPill.setTextColor(if (sound.muted) colMuted else colGold)
        }
        if (::menuViewPill.isInitialized) {
            menuViewPill.text = "CAM: $fpsLabel"
        }
        if (::menuLeftWeaponTitle.isInitialized) {
            menuLeftWeaponTitle.text = selectedPrimary.displayName
        }
        if (::menuLeftRulesSub.isInitialized) {
            menuLeftRulesSub.text = "${selectedDifficulty.label} • $selectedKills KILLS"
        }
        if (::menuRightArenaBadge.isInitialized) {
            menuRightArenaBadge.text = "MAP  •  ${selectedArena.displayName}"
        }
        if (::menuRightMapSub.isInitialized) {
            menuRightMapSub.text = "${selectedArena.displayName}  (${selectedArena.subtitle})"
        }
        if (::menuRightSkirmishSub.isInitialized) {
            menuRightSkirmishSub.text = "${selectedDifficulty.label} BOTS • $selectedKills KILLS"
        }
        if (::menuBottomArenaTab.isInitialized) {
            menuBottomArenaTab.text = selectedArena.displayName
        }
        if (::menuBottomRulesTab.isInitialized) {
            menuBottomRulesTab.text = selectedDifficulty.label
        }
        if (::lanArenaBtn.isInitialized) {
            lanArenaBtn.text = "MAP: ${selectedArena.displayName}"
        }
        if (::pauseViewBtn.isInitialized) {
            pauseViewBtn.text = "CAMERA: $fpsLabel"
        }
        if (::pauseAudioBtn.isInitialized) {
            pauseAudioBtn.text = if (sound.muted) "AUDIO: MUTED" else "AUDIO: ON"
        }
    }

    private fun buildCodMobileLobby(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colDarkInk) }

        val bg = ImageView(this).apply {
            setImageResource(R.drawable.menu_bg_cod)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        wrap.addView(bg, FrameLayout.LayoutParams(-1, -1))

        wrap.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#B8080B10"), Color.TRANSPARENT)
            )
        }, FrameLayout.LayoutParams(-1, dp(70), Gravity.TOP))

        wrap.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(Color.parseColor("#D4080B10"), Color.TRANSPARENT)
            )
        }, FrameLayout.LayoutParams(-1, dp(88), Gravity.BOTTOM))

        val profileWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = Color.parseColor("#C40B0E14"), stroke = Color.parseColor("#70F5C836"), radiusDp = 2)
        }
        val profileRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(5), dp(14), dp(5))
        }
        val avatar = codText("DFW", 10.5f, colDarkInk, true).apply {
            gravity = Gravity.CENTER
            background = codGoldGradient(1)
            setPadding(dp(7), dp(7), dp(7), dp(7))
        }
        val nameCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, 0, 0)
        }
        nameCol.addView(codText("OPERATOR", 11f, colText, true).apply { letterSpacing = 0.06f })
        nameCol.addView(codText("★ 01   DIEFORWIN", 9f, colGold, true))
        profileRow.addView(avatar)
        profileRow.addView(nameCol)
        profileWrap.addView(profileRow)
        profileWrap.addView(View(this).apply { setBackgroundColor(colGold) }, LinearLayout.LayoutParams(-1, dp(3)))
        wrap.addView(profileWrap, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(12); topMargin = dp(10)
        })

        val topRight = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        menuViewPill = codText("CAM: 1P FPS", 9.5f, colText, true).apply {
            background = codBox(fill = colGlass, stroke = colStroke)
            setPadding(dp(9), dp(5), dp(9), dp(5))
            setOnClickListener {
                renderer.firstPerson = !renderer.firstPerson
                refreshDynamicLabels()
            }
        }
        menuAudioPill = codText("SFX: ON", 9.5f, colGold, true).apply {
            background = codBox(fill = colGlass, stroke = colStroke)
            setPadding(dp(9), dp(5), dp(9), dp(5))
            setOnClickListener {
                sound.muted = !sound.muted
                refreshDynamicLabels()
            }
        }
        val verPill = codText("v${BuildConfig.VERSION_NAME}", 9.5f, colMuted, true).apply {
            background = codBox(fill = colGlass, stroke = colStroke)
            setPadding(dp(9), dp(5), dp(9), dp(5))
        }
        topRight.addView(menuViewPill, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        topRight.addView(menuAudioPill, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        topRight.addView(verPill)
        wrap.addView(topRight, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            rightMargin = dp(12); topMargin = dp(10)
        })

        menuLeftStack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val leftWeaponCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = Color.parseColor("#B010151E"), stroke = colStroke, radiusDp = 2)
            setOnClickListener {
                loadoutMenuOpen = true
                syncOverlays()
            }
        }
        val activeTag = codText("EQUIPPED", 8f, colText, true).apply {
            setBackgroundColor(colCrimson)
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        leftWeaponCard.addView(activeTag, LinearLayout.LayoutParams(-2, -2))
        menuLeftWeaponTitle = codText(selectedPrimary.displayName, 10.5f, colText, true).apply {
            setPadding(dp(8), dp(8), dp(8), dp(2))
        }
        leftWeaponCard.addView(menuLeftWeaponTitle)
        leftWeaponCard.addView(codText("TAP TO CUSTOMIZE GUNSMITH", 8f, colGold, true).apply {
            setBackgroundColor(Color.parseColor("#CC090C11"))
            setPadding(dp(8), dp(4), dp(8), dp(5))
        }, LinearLayout.LayoutParams(-1, -2))
        menuLeftStack.addView(leftWeaponCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val leftRulesCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = Color.parseColor("#B010151E"), stroke = colStroke, radiusDp = 2)
            setOnClickListener { cycleRules() }
        }
        leftRulesCard.addView(codText("SEASON 1  •  RULES", 8f, colDarkInk, true).apply {
            setBackgroundColor(colGold)
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }, LinearLayout.LayoutParams(-2, -2))
        menuLeftRulesSub = codText("${selectedDifficulty.label} • $selectedKills KILLS", 10f, colText, true).apply {
            setPadding(dp(8), dp(7), dp(8), dp(6))
        }
        leftRulesCard.addView(menuLeftRulesSub)
        menuLeftStack.addView(leftRulesCard, LinearLayout.LayoutParams(-1, -2))

        wrap.addView(menuLeftStack, FrameLayout.LayoutParams(dp(158), -2, Gravity.CENTER_VERTICAL or Gravity.START).apply {
            leftMargin = dp(12)
        })

        menuRightStack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        menuRightArenaBadge = codText("MAP  •  ${selectedArena.displayName}", 9.5f, colDarkInk, true).apply {
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            background = codGoldGradient(2)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { cycleArena() }
        }
        menuRightStack.addView(menuRightArenaBadge, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        fun codModeCard(codeBadge: String, title: String, sub: String, accentGold: Boolean, onClick: () -> Unit): Pair<LinearLayout, TextView> {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = codBox(
                    fill = Color.parseColor("#C20F141D"),
                    stroke = if (accentGold) colGold else colStroke,
                    radiusDp = 2
                )
                setPadding(dp(10), dp(9), dp(10), dp(9))
                setOnClickListener {
                    animate().scaleX(0.96f).scaleY(0.96f).setDuration(55).withEndAction {
                        animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                        onClick()
                    }.start()
                }
            }
            val iconBox = codText(codeBadge, 11f, if (accentGold) colDarkInk else colText, true).apply {
                gravity = Gravity.CENTER
                background = if (accentGold) codGoldGradient(1) else codBox(fill = Color.parseColor("#2A3240"), stroke = colStroke, radiusDp = 1)
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(9), 0, 0, 0)
            }
            col.addView(codText(title, 12f, colText, true).apply { letterSpacing = 0.08f })
            val subTv = codText(sub, 8.5f, if (accentGold) colGold else colMuted, false)
            col.addView(subTv)
            card.addView(iconBox, LinearLayout.LayoutParams(dp(34), dp(34)))
            card.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            return Pair(card, subTv)
        }

        val (mpCard, _) = codModeCard("M", "MULTIPLAYER", "LOCAL WI-FI / HOTSPOT LAN", true) { openLanLobby() }
        val (skirmishCard, skirmishSub) = codModeCard("DM", "OFFLINE MATCH", "${selectedDifficulty.label} BOTS • $selectedKills KILLS", false) { launchOfflineMatch() }
        val (mapCard, mapSub) = codModeCard("3D", "SWITCH MAP", "${selectedArena.displayName} (${selectedArena.subtitle})", false) { cycleArena() }
        menuRightSkirmishSub = skirmishSub
        menuRightMapSub = mapSub

        menuRightStack.addView(mpCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        menuRightStack.addView(skirmishCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        menuRightStack.addView(mapCard, LinearLayout.LayoutParams(-1, -2))

        wrap.addView(menuRightStack, FrameLayout.LayoutParams(dp(194), -2, Gravity.CENTER_VERTICAL or Gravity.END).apply {
            rightMargin = dp(12)
        })

        menuBottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), dp(10))
        }

        val bottomLeftGold = codActionBtn("LOADOUT", true) {
            loadoutMenuOpen = true
            syncOverlays()
        }

        fun centerGlassTab(label: String, sub: String, onClick: () -> Unit): Pair<LinearLayout, TextView> {
            val tab = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = codBox(fill = Color.parseColor("#9A121720"), stroke = colStroke, radiusDp = 1)
                setPadding(dp(6), dp(6), dp(6), dp(5))
                setOnClickListener { onClick() }
            }
            tab.addView(codText(label, 9.5f, colText, true).apply { letterSpacing = 0.06f })
            val subTv = codText(sub, 8f, colGold, true)
            tab.addView(subTv)
            return Pair(tab, subTv)
        }

        val (tab1, _) = centerGlassTab("GUNSMITH", "WEAPONS") { loadoutMenuOpen = true; syncOverlays() }
        val (tab2, tab2Sub) = centerGlassTab("ARENA", selectedArena.displayName) { cycleArena() }
        val (tab3, tab3Sub) = centerGlassTab("RULES", selectedDifficulty.label) { cycleRules() }
        val (tab4, _) = centerGlassTab("LAN ROOM", "WI-FI") { openLanLobby() }
        menuBottomArenaTab = tab2Sub
        menuBottomRulesTab = tab3Sub

        val bottomRightGold = codActionBtn("PLAY  ▸", true) { launchOfflineMatch() }

        menuBottomBar.addView(bottomLeftGold, LinearLayout.LayoutParams(dp(122), dp(42)).apply { rightMargin = dp(10) })
        menuBottomBar.addView(tab1, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) })
        menuBottomBar.addView(tab2, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) })
        menuBottomBar.addView(tab3, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) })
        menuBottomBar.addView(tab4, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(10) })
        menuBottomBar.addView(bottomRightGold, LinearLayout.LayoutParams(dp(136), dp(42)))

        wrap.addView(menuBottomBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        return wrap
    }

    private fun buildLoadoutOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colScrim) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCard, stroke = colStroke, radiusDp = 2)
        }
        card.addView(View(this).apply { setBackgroundColor(colGold) }, LinearLayout.LayoutParams(-1, dp(3)))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(16))
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(codText("GUNSMITH  //  LOADOUT", 16.5f, colText, true).apply { letterSpacing = 0.12f }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(codActionBtn("EQUIP & BACK", true) {
            loadoutMenuOpen = false
            refreshDynamicLabels()
            syncOverlays()
        })
        body.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val primaries = listOf(WeaponType.RIFLE, WeaponType.SHOTGUN, WeaponType.SNIPER)
        val weaponCards = mutableListOf<LinearLayout>()
        val equipBadges = mutableListOf<TextView>()

        fun refreshWeaponSelection() {
            primaries.forEachIndexed { idx, wt ->
                val active = wt == selectedPrimary
                weaponCards[idx].background = codBox(
                    fill = if (active) Color.parseColor("#2E2816") else colCardDark,
                    stroke = if (active) colGold else colStroke,
                    radiusDp = 2
                )
                equipBadges[idx].visibility = if (active) View.VISIBLE else View.INVISIBLE
            }
        }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (wt in primaries) {
            val wCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener {
                    selectedPrimary = wt
                    refreshWeaponSelection()
                    refreshDynamicLabels()
                }
            }
            val topLine = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            topLine.addView(codText(wt.shortName, 12.5f, colText, true).apply { letterSpacing = 0.08f }, LinearLayout.LayoutParams(0, -2, 1f))
            val eqBadge = codText("EQUIPPED", 8f, colDarkInk, true).apply {
                setBackgroundColor(colGold)
                setPadding(dp(5), dp(2), dp(5), dp(2))
            }
            equipBadges.add(eqBadge)
            topLine.addView(eqBadge)
            wCard.addView(topLine)

            val roleDesc = when (wt) {
                WeaponType.RIFLE -> "FULL-AUTO • MID RANGE"
                WeaponType.SHOTGUN -> "7 PELLETS • CQC BREACH"
                WeaponType.SNIPER -> "OPTIC SCOPE • 1-TAP DMG"
                else -> "SIDEARM"
            }
            wCard.addView(codText(roleDesc, 8.5f, colGold, true).apply { setPadding(0, dp(2), 0, dp(8)) })

            fun addStat(name: String, frac: Float) {
                wCard.addView(codText(name, 8f, colMuted, true))
                val track = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#252C36")) }
                val bar = View(this).apply { setBackgroundColor(colGold) }
                track.addView(bar, FrameLayout.LayoutParams((dp(120) * frac.coerceIn(0.15f, 1f)).toInt(), dp(4)))
                wCard.addView(track, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(2); bottomMargin = dp(6) })
            }
            addStat("DAMAGE", (wt.damage * wt.pellets) / 115f)
            addStat("FIRE RATE", (0.14f / wt.fireInterval).coerceIn(0.15f, 1f))
            addStat("RANGE", wt.range / 95f)
            addStat("MAGAZINE (${wt.magSize})", wt.magSize / 30f)

            weaponCards.add(wCard)
            row.addView(wCard, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        }
        refreshWeaponSelection()
        body.addView(row)
        body.addView(codText("SECONDARY: TACTICAL PISTOL (12 RD)   •   LETHAL: 3× FRAG GRENADE   •   MELEE: COMBAT KNIFE", 9f, colMuted, false).apply {
            setPadding(0, dp(10), 0, 0)
        })

        card.addView(body)
        wrap.addView(card, FrameLayout.LayoutParams(dp(560), -2, Gravity.CENTER))
        return wrap
    }

    private fun buildLanOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colScrim) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCard, stroke = colStroke, radiusDp = 2)
        }
        card.addView(View(this).apply { setBackgroundColor(colGold) }, LinearLayout.LayoutParams(-1, dp(3)))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(16))
        }

        val headerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        headerRow.addView(codText("MULTIPLAYER  //  LOCAL WI-FI LAN", 16.5f, colText, true).apply { letterSpacing = 0.08f }, LinearLayout.LayoutParams(0, -2, 1f))
        headerRow.addView(codActionBtn("BACK", false) {
            lanMenuOpen = false
            lan.stop()
            syncOverlays()
        })
        body.addView(headerRow)

        lanIpLabel = codText("YOUR WI-FI IP: ...", 10.5f, colGold, true).apply { setPadding(0, dp(4), 0, dp(10)) }
        body.addView(lanIpLabel)

        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCardDark, stroke = colStroke, radiusDp = 2)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        leftCol.addView(codText("HOST PRIVATE ROOM", 10f, colGold, true).apply { setPadding(0, 0, 0, dp(8)) })

        callsignInput = EditText(this).apply {
            setText("SOLDIER")
            hint = "CALLSIGN"
            setTextColor(colText)
            setHintTextColor(colMuted)
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            background = codBox(fill = Color.parseColor("#141922"), stroke = colStroke)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            isSingleLine = true
        }
        leftCol.addView(callsignInput, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val optRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val botOptions = listOf(0, 2, 4)
        val botBtn = codActionBtn("BOTS: $lanBotCount", false) {}
        botBtn.setOnClickListener {
            lanBotCount = botOptions[(botOptions.indexOf(lanBotCount) + 1) % botOptions.size]
            botBtn.text = "BOTS: $lanBotCount"
        }
        lanArenaBtn = codActionBtn("MAP: ${selectedArena.displayName}", false) { cycleArena() }
        optRow.addView(botBtn, LinearLayout.LayoutParams(0, -2, 0.85f).apply { rightMargin = dp(6) })
        optRow.addView(lanArenaBtn, LinearLayout.LayoutParams(0, -2, 1.15f))
        leftCol.addView(optRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        leftCol.addView(codActionBtn("HOST MATCH  ▸", true) {
            lanMenuOpen = false
            world.map.loadArena(selectedArena)
            lan.startHost(callsignInput.text.toString(), lanBotCount, selectedDifficulty, selectedKills)
            world.player.slots[0] = WeaponSlot(selectedPrimary)
            world.player.activeSlot = 0
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(-1, -2))

        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCardDark, stroke = colStroke, radiusDp = 2)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        rightCol.addView(codText("JOIN NEARBY ROOM", 10f, colGold, true).apply { setPadding(0, 0, 0, dp(8)) })

        val joinRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        manualIpInput = EditText(this).apply {
            hint = "HOST IP (192.168.x.x)"
            setTextColor(colText)
            setHintTextColor(colMuted)
            textSize = 11.5f
            inputType = InputType.TYPE_CLASS_TEXT
            background = codBox(fill = Color.parseColor("#141922"), stroke = colStroke)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            isSingleLine = true
        }
        val joinIpBtn = codActionBtn("JOIN", false) {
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
        }
        joinRow.addView(manualIpInput, LinearLayout.LayoutParams(0, -2, 1.6f).apply { rightMargin = dp(6) })
        joinRow.addView(joinIpBtn, LinearLayout.LayoutParams(0, -2, 0.8f))
        rightCol.addView(joinRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val scroll = ScrollView(this)
        lanRoomsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(lanRoomsContainer)
        rightCol.addView(scroll, LinearLayout.LayoutParams(-1, dp(86)))

        cols.addView(leftCol, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10) })
        cols.addView(rightCol, LinearLayout.LayoutParams(0, -2, 1.1f))
        body.addView(cols)

        card.addView(body)
        wrap.addView(card, FrameLayout.LayoutParams(dp(580), -2, Gravity.CENTER))
        return wrap
    }

    private fun refreshLanRoomsUi() {
        lanRoomsContainer.removeAllViews()
        val rooms = lan.discoveredRooms
        if (rooms.isEmpty()) {
            lanRoomsContainer.addView(codText("Scanning same Wi-Fi / Hotspot for hosts...", 10.5f, colMuted, false))
            return
        }
        for (r in rooms) {
            val row = codActionBtn("${r.hostName}  •  ${r.hostIp} (${r.playerCount}/${r.maxPlayers})", false) {
                lanMenuOpen = false
                world.map.loadArena(selectedArena)
                lan.joinHost(r.hostIp, callsignInput.text.toString())
                world.player.slots[0] = WeaponSlot(selectedPrimary)
                world.player.activeSlot = 0
                lastObservedPhase = MatchPhase.PLAYING
                syncOverlays()
            }
            lanRoomsContainer.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
    }

    private fun buildPauseOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colScrim) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCard, stroke = colStroke, radiusDp = 2)
        }
        card.addView(View(this).apply { setBackgroundColor(colGold) }, LinearLayout.LayoutParams(-1, dp(3)))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(18), dp(24), dp(20))
        }

        body.addView(codText("MATCH PAUSED", 20f, colText, true).apply { letterSpacing = 0.14f })
        pauseTelemetry = codText("", 10f, colGold, true).apply {
            letterSpacing = 0.06f
            setPadding(0, dp(3), 0, dp(16))
        }
        body.addView(pauseTelemetry)

        body.addView(codActionBtn("RESUME  MATCH  ▸", true) {
            world.phase = MatchPhase.PLAYING
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val togglesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pauseViewBtn = codActionBtn("CAMERA: 1P FPS", false) {
            renderer.firstPerson = !renderer.firstPerson
            refreshDynamicLabels()
        }
        pauseAudioBtn = codActionBtn("AUDIO: ON", false) {
            sound.muted = !sound.muted
            refreshDynamicLabels()
        }
        togglesRow.addView(pauseViewBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        togglesRow.addView(pauseAudioBtn, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(togglesRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val bottomRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottomRow.addView(codActionBtn("RESTART", false) {
            if (lan.role == NetRole.OFFLINE) {
                launchOfflineMatch()
            } else {
                world.phase = MatchPhase.PLAYING
                lastObservedPhase = MatchPhase.PLAYING
                syncOverlays()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        bottomRow.addView(codActionBtn("QUIT TO LOBBY", false, danger = true) {
            lan.stop()
            world.lanBannerText = ""
            world.phase = MatchPhase.MENU
            lastObservedPhase = MatchPhase.MENU
            syncOverlays()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(bottomRow)

        card.addView(body)
        wrap.addView(card, FrameLayout.LayoutParams(dp(420), -2, Gravity.CENTER))
        return wrap
    }

    private fun buildMatchOverOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colScrim) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCard, stroke = colStroke, radiusDp = 2)
        }
        matchOverHeaderBar = View(this).apply { setBackgroundColor(colGold) }
        card.addView(matchOverHeaderBar, LinearLayout.LayoutParams(-1, dp(4)))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(18))
        }

        matchOverBanner = codText("VICTORY", 28f, colGold, true).apply {
            letterSpacing = 0.22f
            gravity = Gravity.CENTER
        }
        matchOverSub = codText("OUTPOST  •  FREE-FOR-ALL", 10.5f, colMuted, true).apply {
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(12))
        }
        body.addView(matchOverBanner)
        body.addView(matchOverSub)

        val colHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#22FFFFFF"))
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        colHead.addView(codText("#", 9.5f, colMuted, true), LinearLayout.LayoutParams(dp(28), -2))
        colHead.addView(codText("OPERATOR", 9.5f, colMuted, true), LinearLayout.LayoutParams(0, -2, 1.6f))
        colHead.addView(codText("KILLS", 9.5f, colMuted, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
        colHead.addView(codText("DEATHS", 9.5f, colMuted, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.8f))
        colHead.addView(codText("K/D", 9.5f, colMuted, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
        body.addView(colHead)

        val scroll = ScrollView(this)
        matchOverTable = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(matchOverTable)
        body.addView(scroll, LinearLayout.LayoutParams(-1, dp(132)).apply { bottomMargin = dp(14) })

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(codActionBtn("RETURN TO LOBBY", false) {
            lan.stop()
            world.lanBannerText = ""
            world.phase = MatchPhase.MENU
            lastObservedPhase = MatchPhase.MENU
            syncOverlays()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10) })
        btnRow.addView(codActionBtn("PLAY AGAIN  ▸", true) {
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
        }, LinearLayout.LayoutParams(0, -2, 1.15f))
        body.addView(btnRow)

        card.addView(body)
        wrap.addView(card, FrameLayout.LayoutParams(dp(490), -2, Gravity.CENTER))
        return wrap
    }

    private fun populateMatchOverScoreboard() {
        val won = world.winnerName == world.player.name
        val accent = if (won) colGold else colCrimson
        matchOverHeaderBar.setBackgroundColor(accent)
        matchOverBanner.text = if (won) "VICTORY" else "DEFEAT"
        matchOverBanner.setTextColor(accent)
        matchOverSub.text = "${selectedArena.displayName}  •  WINNER: ${world.winnerName}"

        matchOverTable.removeAllViews()
        val ranked = world.soldiers.sortedByDescending { it.kills }
        ranked.forEachIndexed { idx, s ->
            val isMe = s.isPlayer
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(
                    if (isMe) Color.parseColor("#38F5C836")
                    else if (idx % 2 == 0) Color.parseColor("#14FFFFFF")
                    else Color.TRANSPARENT
                )
                setPadding(dp(10), dp(6), dp(10), dp(6))
            }
            val kd = if (s.deaths == 0) s.kills.toFloat() else s.kills.toFloat() / s.deaths.toFloat()
            val tc = if (isMe) colGold else colText
            row.addView(codText("${idx + 1}", 11f, tc, true), LinearLayout.LayoutParams(dp(28), -2))
            row.addView(codText(if (isMe) "${s.name} (YOU)" else s.name, 11f, tc, isMe), LinearLayout.LayoutParams(0, -2, 1.6f))
            row.addView(codText("${s.kills}", 11f, tc, true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
            row.addView(codText("${s.deaths}", 11f, colMuted, false).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.8f))
            row.addView(codText(String.format("%.2f", kd), 11f, tc, false).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 0.7f))
            matchOverTable.addView(row)
        }
    }

    private fun showForceUpdateOverlay(info: ReleaseUpdateInfo) {
        val wrap = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#F2090C11"))
            isClickable = true
            isFocusable = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCard, stroke = colGold, radiusDp = 2)
        }
        card.addView(View(this).apply { setBackgroundColor(colGold) }, LinearLayout.LayoutParams(-1, dp(3)))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(18), dp(24), dp(20))
        }
        body.addView(codText("UPDATE REQUIRED  •  v${info.latestVersion}", 16.5f, colGold, true).apply { letterSpacing = 0.08f })
        body.addView(codText(info.title, 12.5f, colText, true).apply { setPadding(0, dp(4), 0, dp(12)) })

        val notesBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCardDark, stroke = colStroke)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        notesBox.addView(codText("WHAT'S NEW", 10f, colGold, true).apply { setPadding(0, 0, 0, dp(6)) })
        val scroll = ScrollView(this)
        scroll.addView(codText(info.changelog, 11f, colText, false))
        notesBox.addView(scroll, LinearLayout.LayoutParams(-1, dp(110)))

        body.addView(notesBox, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        body.addView(codActionBtn("DOWNLOAD UPDATE APK  ▸", true) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl)))
        }, LinearLayout.LayoutParams(-1, -2))

        card.addView(body)
        wrap.addView(card, FrameLayout.LayoutParams(dp(440), -2, Gravity.CENTER))
        wrap.alpha = 0f
        rootLayout.addView(wrap, FrameLayout.LayoutParams(-1, -1))
        wrap.animate().alpha(1f).setDuration(220).start()
    }

    private fun syncOverlays() {
        val showMain = world.phase == MatchPhase.MENU && !lanMenuOpen && !loadoutMenuOpen
        animateVisibility(menuOverlay, showMain)
        if (showMain) {
            menuLeftStack.translationX = -dp(18).toFloat(); menuLeftStack.alpha = 0f
            menuLeftStack.animate().translationX(0f).alpha(1f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
            menuRightStack.translationX = dp(18).toFloat(); menuRightStack.alpha = 0f
            menuRightStack.animate().translationX(0f).alpha(1f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
            menuBottomBar.translationY = dp(16).toFloat(); menuBottomBar.alpha = 0f
            menuBottomBar.animate().translationY(0f).alpha(1f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
        }
        animateVisibility(loadoutOverlay, world.phase == MatchPhase.MENU && loadoutMenuOpen)
        animateVisibility(lanOverlay, world.phase == MatchPhase.MENU && lanMenuOpen)

        val paused = world.phase == MatchPhase.PAUSED
        if (paused) {
            pauseTelemetry.text = "${selectedArena.displayName}  •  KILLS ${world.player.kills}/${world.killTarget}  •  ${world.player.activeWeapon.type.shortName}"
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
        lan.stop()
        sound.release()
    }
}
