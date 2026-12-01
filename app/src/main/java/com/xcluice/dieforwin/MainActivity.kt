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
    private lateinit var matchOverTitle: TextView
    private lateinit var matchOverStats: TextView
    private lateinit var lanRoomsContainer: LinearLayout
    private lateinit var lanIpLabel: TextView
    private lateinit var callsignInput: EditText
    private lateinit var manualIpInput: EditText

    private lateinit var menuMapSub: TextView
    private lateinit var menuLoadoutSub: TextView
    private lateinit var menuRulesSub: TextView
    private lateinit var menuDeployMeta: TextView
    private lateinit var menuAudioPill: TextView
    private lateinit var menuLeftCol: LinearLayout
    private lateinit var menuDeployBox: LinearLayout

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

    private val colBg = Color.parseColor("#D4090C10")
    private val colGlass = Color.parseColor("#880C1016")
    private val colGlassHover = Color.parseColor("#B4141A23")
    private val colCard = Color.parseColor("#E610151C")
    private val colCardDark = Color.parseColor("#B80A0D12")
    private val colStroke = Color.parseColor("#44F0F4F8")
    private val colText = Color.parseColor("#F4F6F8")
    private val colMuted = Color.parseColor("#A4AEBC")
    private val colGold = Color.parseColor("#F4C842")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUi()

        sound = SoundEngine(this)
        val map = OutpostMap()
        world = GameWorld(map, sound)
        lan = LanMultiplayer(world)

        rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0A0D12"))
        }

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
                updateAudioPill()
                sound.muted
            }
        )

        menuOverlay = buildCodMenuOverlay()
        loadoutOverlay = buildLoadoutOverlay()
        lanOverlay = buildLanOverlay()
        pauseOverlay = buildPauseOverlay()
        matchOverOverlay = buildMatchOverOverlay()

        rootLayout.addView(glView, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(hudView, FrameLayout.LayoutParams(-1, -1))
        camTogglePill = codText("1P FPS", 9.5f, colGold, true).apply {
            background = codBox(fill = Color.parseColor("#880C1016"), stroke = colStroke)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener {
                renderer.firstPerson = !renderer.firstPerson
                text = if (renderer.firstPerson) "1P FPS" else "3P OTS"
                setTextColor(if (renderer.firstPerson) colGold else colText)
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

    private fun codText(text: String, sizeSp: Float, color: Int = colText, bold: Boolean = true): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun codButton(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        codText(label, 12.5f, if (primary) Color.parseColor("#0D1014") else colText, true).apply {
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            background = codBox(
                fill = if (primary) colGold else colGlassHover,
                stroke = if (primary) colGold else colStroke,
                radiusDp = 2
            )
            setPadding(dp(18), dp(11), dp(18), dp(11))
            setOnClickListener {
                animate().scaleX(0.96f).scaleY(0.96f).setDuration(60).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                    onClick()
                }.start()
            }
        }

    private fun updateAudioPill() {
        if (::menuAudioPill.isInitialized) {
            menuAudioPill.text = if (sound.muted) "SFX OFF" else "SFX ON"
            menuAudioPill.setTextColor(if (sound.muted) colMuted else colGold)
        }
    }

    private fun refreshMenuDynamicText() {
        if (::menuMapSub.isInitialized) {
            menuMapSub.text = "${selectedArena.displayName}  •  ${selectedArena.subtitle}"
        }
        if (::menuLoadoutSub.isInitialized) {
            menuLoadoutSub.text = "${selectedPrimary.displayName} + PISTOL"
        }
        if (::menuRulesSub.isInitialized) {
            menuRulesSub.text = "${selectedDifficulty.label}  •  $selectedKills KILLS"
        }
        if (::menuDeployMeta.isInitialized) {
            menuDeployMeta.text = "${selectedArena.displayName}  •  ${selectedDifficulty.label}  •  ${selectedPrimary.shortName}"
        }
    }

    private fun buildCodMenuOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#0A0D12")) }

        val bgImage = ImageView(this).apply {
            setImageResource(R.drawable.menu_bg_cod)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        wrap.addView(bgImage, FrameLayout.LayoutParams(-1, -1))

        val leftScrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    Color.parseColor("#CC080B0F"),
                    Color.parseColor("#78080B0F"),
                    Color.parseColor("#18080B0F"),
                    Color.TRANSPARENT
                )
            )
        }
        wrap.addView(leftScrim, FrameLayout.LayoutParams(-1, -1))

        val bottomScrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(
                    Color.parseColor("#B8080B0F"),
                    Color.TRANSPARENT
                )
            )
        }
        wrap.addView(bottomScrim, FrameLayout.LayoutParams(-1, dp(110), Gravity.BOTTOM))

        val topLeft = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = codBox(fill = colGlass, stroke = colStroke)
            setPadding(dp(8), dp(6), dp(14), dp(6))
        }
        val emblem = codText("DFW", 10.5f, Color.parseColor("#0D1014"), true).apply {
            gravity = Gravity.CENTER
            background = codBox(fill = colGold, stroke = colGold, radiusDp = 1)
            setPadding(dp(7), dp(4), dp(7), dp(4))
        }
        val profileInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        profileInfo.addView(codText("OPERATOR", 11f, colText, true).apply { letterSpacing = 0.08f })
        profileInfo.addView(codText("LVL 01  •  DIEFORWIN", 8.5f, colGold, true))
        topLeft.addView(emblem)
        topLeft.addView(profileInfo)
        wrap.addView(topLeft, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(18); topMargin = dp(12)
        })

        val topRight = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val verPill = codText("v${BuildConfig.VERSION_NAME}", 10f, colMuted, true).apply {
            background = codBox(fill = colGlass, stroke = colStroke)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }
        menuAudioPill = codText("SFX ON", 10f, colGold, true).apply {
            background = codBox(fill = colGlass, stroke = colStroke)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener {
                sound.muted = !sound.muted
                updateAudioPill()
            }
        }
        topRight.addView(verPill, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        topRight.addView(menuAudioPill)
        wrap.addView(topRight, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            rightMargin = dp(18); topMargin = dp(12)
        })

        menuLeftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val titleText = codText("DIEFORWIN", 28f, colText, true).apply { letterSpacing = 0.16f }
        val titleRule = View(this).apply { setBackgroundColor(colGold) }
        menuLeftCol.addView(titleText)
        menuLeftCol.addView(titleRule, LinearLayout.LayoutParams(dp(48), dp(2)).apply {
            topMargin = dp(2); bottomMargin = dp(12)
        })

        fun codTile(title: String, subtitle: String, goldBar: Boolean, onClick: () -> Unit): Pair<LinearLayout, TextView> {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = codBox(
                    fill = if (goldBar) Color.parseColor("#A4141A24") else colGlass,
                    stroke = if (goldBar) Color.parseColor("#88F4C842") else colStroke,
                    radiusDp = 2
                )
                setPadding(0, dp(8), dp(12), dp(8))
                setOnClickListener {
                    animate().translationX(dp(5).toFloat()).setDuration(55).withEndAction {
                        animate().translationX(0f).setDuration(80).start()
                        onClick()
                    }.start()
                }
            }
            val bar = View(this).apply {
                setBackgroundColor(if (goldBar) colGold else Color.parseColor("#70F0F4F8"))
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(11), 0, 0, 0)
            }
            val tView = codText(title, 12f, colText, true).apply { letterSpacing = 0.10f }
            val sView = codText(subtitle, 9f, if (goldBar) colGold else colMuted, false).apply {
                setPadding(0, dp(1), 0, 0)
            }
            textCol.addView(tView)
            textCol.addView(sView)
            row.addView(bar, LinearLayout.LayoutParams(dp(3), dp(28)))
            row.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(codText("▸", 11.5f, if (goldBar) colGold else colMuted, true))
            return Pair(row, sView)
        }

        val (lanRow, _) = codTile("MULTIPLAYER  •  LAN", "LOCAL WI-FI & HOTSPOT", true) {
            lanMenuOpen = true
            lanIpLabel.text = "YOUR WI-FI IP: ${lan.getLocalIpAddress()}"
            lan.startDiscoveryListener()
            syncOverlays()
            uiHandler.post(lanRefreshRunnable)
        }
        val (mapRow, mapSub) = codTile("ARENA MAP", "${selectedArena.displayName}  •  ${selectedArena.subtitle}", false) {
            val maps = ArenaType.values()
            selectedArena = maps[(maps.indexOf(selectedArena) + 1) % maps.size]
            world.map.loadArena(selectedArena)
            refreshMenuDynamicText()
        }
        menuMapSub = mapSub

        val (loadoutRow, loadoutSub) = codTile("LOADOUT", "${selectedPrimary.displayName} + PISTOL", false) {
            loadoutMenuOpen = true
            syncOverlays()
        }
        menuLoadoutSub = loadoutSub

        val (rulesRow, rulesSub) = codTile("MATCH RULES", "${selectedDifficulty.label}  •  $selectedKills KILLS", false) {
            val diffs = Difficulty.values()
            selectedDifficulty = diffs[(diffs.indexOf(selectedDifficulty) + 1) % diffs.size]
            selectedKills = when (selectedDifficulty) {
                Difficulty.RECRUIT -> 10
                Difficulty.VETERAN -> 15
                Difficulty.COMMANDO -> 25
            }
            refreshMenuDynamicText()
        }
        menuRulesSub = rulesSub

        menuLeftCol.addView(lanRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        menuLeftCol.addView(mapRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        menuLeftCol.addView(loadoutRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        menuLeftCol.addView(rulesRow, LinearLayout.LayoutParams(-1, -2))

        wrap.addView(menuLeftCol, FrameLayout.LayoutParams(dp(268), -2, Gravity.CENTER_VERTICAL or Gravity.START).apply {
            leftMargin = dp(18)
            topMargin = dp(20)
        })

        menuDeployBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        menuDeployMeta = codText(
            "${selectedArena.displayName}  •  ${selectedDifficulty.label}  •  ${selectedPrimary.shortName}",
            9f, colText, true
        ).apply {
            letterSpacing = 0.08f
            background = codBox(fill = colGlass, stroke = colStroke)
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        val deployBtn = codText("START  MATCH", 14.5f, Color.parseColor("#0B0E12"), true).apply {
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            background = codBox(fill = colGold, stroke = Color.parseColor("#FFF4C2"), radiusDp = 2)
            setPadding(dp(30), dp(13), dp(30), dp(13))
            setOnClickListener {
                animate().scaleX(0.95f).scaleY(0.95f).setDuration(60).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                    lan.stop()
                    world.map.loadArena(selectedArena)
                    world.startNewMatch(selectedDifficulty, selectedKills)
                    world.player.slots[0] = WeaponSlot(selectedPrimary)
                    world.player.activeSlot = 0
                    lastObservedPhase = MatchPhase.PLAYING
                    syncOverlays()
                }.start()
            }
        }
        menuDeployBox.addView(menuDeployMeta, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(6) })
        menuDeployBox.addView(deployBtn, LinearLayout.LayoutParams(dp(212), -2))

        wrap.addView(menuDeployBox, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(18); bottomMargin = dp(16)
        })

        return wrap
    }

    private fun buildLoadoutOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colBg) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCard, stroke = colStroke, radiusDp = 3)
            setPadding(dp(22), dp(18), dp(22), dp(18))
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(codText("OPERATOR LOADOUT", 17f, colText, true).apply { letterSpacing = 0.10f }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(codButton("EQUIP", true) {
            loadoutMenuOpen = false
            refreshMenuDynamicText()
            syncOverlays()
        })
        card.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val primaries = listOf(WeaponType.RIFLE, WeaponType.SHOTGUN, WeaponType.SNIPER)
        val weaponCards = mutableListOf<LinearLayout>()

        fun refreshWeaponSelection() {
            primaries.forEachIndexed { idx, wt ->
                val active = wt == selectedPrimary
                weaponCards[idx].background = codBox(
                    fill = if (active) Color.parseColor("#2A2516") else colCardDark,
                    stroke = if (active) colGold else colStroke,
                    radiusDp = 2
                )
            }
        }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (wt in primaries) {
            val wCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener {
                    selectedPrimary = wt
                    refreshWeaponSelection()
                    refreshMenuDynamicText()
                }
            }
            wCard.addView(codText(wt.displayName, 11.5f, colText, true))
            val roleDesc = when (wt) {
                WeaponType.RIFLE -> "AUTO • VERSATILE"
                WeaponType.SHOTGUN -> "CQC • 7 PELLETS"
                WeaponType.SNIPER -> "OPTIC • HIGH DMG"
                else -> "SIDEARM"
            }
            wCard.addView(codText(roleDesc, 9f, colGold, true).apply { setPadding(0, dp(2), 0, dp(10)) })

            fun addStat(name: String, frac: Float) {
                wCard.addView(codText(name, 8.5f, colMuted, true))
                val track = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#242B34")) }
                val bar = View(this).apply { setBackgroundColor(colGold) }
                track.addView(bar, FrameLayout.LayoutParams((dp(110) * frac.coerceIn(0.15f, 1f)).toInt(), dp(4)))
                wCard.addView(track, LinearLayout.LayoutParams(-1, dp(4)).apply {
                    topMargin = dp(2); bottomMargin = dp(6)
                })
            }

            addStat("DAMAGE", (wt.damage * wt.pellets) / 115f)
            addStat("FIRE RATE", (0.14f / wt.fireInterval).coerceIn(0.15f, 1f))
            addStat("RANGE", wt.range / 95f)
            addStat("MAGAZINE  (${wt.magSize})", wt.magSize / 30f)

            weaponCards.add(wCard)
            row.addView(wCard, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        }
        refreshWeaponSelection()
        card.addView(row)

        card.addView(codText("SECONDARY: TACTICAL PISTOL (12 RD)  •  LETHAL: 3× FRAG GRENADE", 9.5f, colMuted, false).apply {
            setPadding(0, dp(10), 0, 0)
        })

        wrap.addView(card, FrameLayout.LayoutParams(dp(540), -2, Gravity.CENTER))
        return wrap
    }

    private fun buildLanOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colBg) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCard, stroke = colStroke, radiusDp = 3)
            setPadding(dp(22), dp(18), dp(22), dp(18))
        }

        val headerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        headerRow.addView(codText("LOCAL WI-FI / LAN", 18f, colText, true).apply { letterSpacing = 0.08f }, LinearLayout.LayoutParams(0, -2, 1f))
        headerRow.addView(codButton("BACK", false) {
            lanMenuOpen = false
            lan.stop()
            syncOverlays()
        })
        card.addView(headerRow)

        lanIpLabel = codText("YOUR WI-FI IP: ...", 11f, colGold, true).apply {
            setPadding(0, dp(4), 0, dp(10))
        }
        card.addView(lanIpLabel)

        val topInputs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        callsignInput = EditText(this).apply {
            setText("SOLDIER")
            hint = "CALLSIGN"
            setTextColor(colText)
            setHintTextColor(colMuted)
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            background = codBox(fill = colCardDark, stroke = colStroke)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isSingleLine = true
        }
        val botOptions = listOf(0, 2, 4)
        val botBtn = codButton("BOTS: $lanBotCount", false) {}
        botBtn.setOnClickListener {
            val nextIdx = (botOptions.indexOf(lanBotCount) + 1) % botOptions.size
            lanBotCount = botOptions[nextIdx]
            botBtn.text = "BOTS: $lanBotCount"
        }
        val hostBtn = codButton("HOST MATCH", true) {
            lanMenuOpen = false
            world.map.loadArena(selectedArena)
            lan.startHost(callsignInput.text.toString(), lanBotCount, selectedDifficulty, selectedKills)
            world.player.slots[0] = WeaponSlot(selectedPrimary)
            world.player.activeSlot = 0
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }
        topInputs.addView(callsignInput, LinearLayout.LayoutParams(0, -2, 1.1f).apply { rightMargin = dp(8) })
        topInputs.addView(botBtn, LinearLayout.LayoutParams(0, -2, 0.8f).apply { rightMargin = dp(8) })
        topInputs.addView(hostBtn, LinearLayout.LayoutParams(0, -2, 1.1f))
        card.addView(topInputs, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val joinRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        manualIpInput = EditText(this).apply {
            hint = "HOST IP (e.g. 192.168.43.1)"
            setTextColor(colText)
            setHintTextColor(colMuted)
            textSize = 12f
            inputType = InputType.TYPE_CLASS_TEXT
            background = codBox(fill = colCardDark, stroke = colStroke)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isSingleLine = true
        }
        val joinIpBtn = codButton("JOIN IP", false) {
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
        joinRow.addView(manualIpInput, LinearLayout.LayoutParams(0, -2, 1.8f).apply { rightMargin = dp(8) })
        joinRow.addView(joinIpBtn, LinearLayout.LayoutParams(0, -2, 0.9f))
        card.addView(joinRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        card.addView(codText("DISCOVERED LAN GAMES (SAME WI-FI / HOTSPOT)", 10f, colMuted, true).apply {
            setPadding(0, 0, 0, dp(6))
        })
        val scroll = ScrollView(this)
        lanRoomsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(lanRoomsContainer)
        card.addView(scroll, LinearLayout.LayoutParams(-1, dp(96)))

        wrap.addView(card, FrameLayout.LayoutParams(dp(520), -2, Gravity.CENTER))
        return wrap
    }

    private fun refreshLanRoomsUi() {
        lanRoomsContainer.removeAllViews()
        val rooms = lan.discoveredRooms
        if (rooms.isEmpty()) {
            lanRoomsContainer.addView(codText("Scanning local Wi-Fi for Dieforwin hosts...", 11f, colMuted, false))
            return
        }
        for (r in rooms) {
            val row = codButton("${r.hostName}  •  ${r.hostIp}  (${r.playerCount}/${r.maxPlayers})", false) {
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
        val wrap = FrameLayout(this).apply { setBackgroundColor(colBg) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCard, stroke = colStroke, radiusDp = 3)
            setPadding(dp(26), dp(22), dp(26), dp(22))
        }
        card.addView(codText("MATCH PAUSED", 19f, colText, true).apply {
            letterSpacing = 0.10f; setPadding(0, 0, 0, dp(16))
        })
        card.addView(codButton("RESUME", true) {
            world.phase = MatchPhase.PLAYING
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        card.addView(codButton("RESTART ARENA", false) {
            if (lan.role == NetRole.OFFLINE) {
                world.map.loadArena(selectedArena)
                world.startNewMatch(selectedDifficulty, selectedKills)
                world.player.slots[0] = WeaponSlot(selectedPrimary)
                world.player.activeSlot = 0
            } else {
                world.phase = MatchPhase.PLAYING
            }
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        card.addView(codButton("LEAVE TO LOBBY", false) {
            lan.stop()
            world.lanBannerText = ""
            world.phase = MatchPhase.MENU
            lastObservedPhase = MatchPhase.MENU
            syncOverlays()
        }, LinearLayout.LayoutParams(-1, -2))

        wrap.addView(card, FrameLayout.LayoutParams(dp(300), -2, Gravity.CENTER))
        return wrap
    }

    private fun buildMatchOverOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colBg) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCard, stroke = colGold, radiusDp = 3)
            setPadding(dp(26), dp(22), dp(26), dp(22))
        }
        matchOverTitle = codText("MATCH COMPLETE", 21f, colGold, true)
        matchOverStats = codText("", 12f, colText, false).apply {
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(10), 0, dp(18))
        }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(codButton("PLAY AGAIN", true) {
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
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10) })
        row.addView(codButton("LOBBY", false) {
            lan.stop()
            world.lanBannerText = ""
            world.phase = MatchPhase.MENU
            lastObservedPhase = MatchPhase.MENU
            syncOverlays()
        }, LinearLayout.LayoutParams(0, -2, 1f))

        card.addView(matchOverTitle)
        card.addView(matchOverStats)
        card.addView(row)
        wrap.addView(card, FrameLayout.LayoutParams(dp(400), -2, Gravity.CENTER))
        return wrap
    }

    private fun showForceUpdateOverlay(info: ReleaseUpdateInfo) {
        val wrap = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#F00A0D12"))
            isClickable = true
            isFocusable = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCard, stroke = colGold, radiusDp = 3)
            setPadding(dp(26), dp(22), dp(26), dp(22))
        }
        card.addView(codText("UPDATE REQUIRED  •  v${info.latestVersion}", 16.5f, colGold, true))
        card.addView(codText(info.title, 13f, colText, true).apply { setPadding(0, dp(4), 0, dp(12)) })

        val notesBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = codBox(fill = colCardDark, stroke = colStroke)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        notesBox.addView(codText("WHAT'S NEW", 10.5f, colGold, true).apply { setPadding(0, 0, 0, dp(6)) })
        val scroll = ScrollView(this)
        scroll.addView(codText(info.changelog, 11.5f, colText, false))
        notesBox.addView(scroll, LinearLayout.LayoutParams(-1, dp(110)))

        card.addView(notesBox, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
        card.addView(codButton("DOWNLOAD UPDATE APK", true) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl)))
        }, LinearLayout.LayoutParams(-1, -2))

        wrap.addView(card, FrameLayout.LayoutParams(dp(430), -2, Gravity.CENTER))
        wrap.alpha = 0f
        rootLayout.addView(wrap, FrameLayout.LayoutParams(-1, -1))
        wrap.animate().alpha(1f).setDuration(240).start()
    }

    private fun syncOverlays() {
        val showMain = world.phase == MatchPhase.MENU && !lanMenuOpen && !loadoutMenuOpen
        animateVisibility(menuOverlay, showMain)
        if (showMain) {
            menuLeftCol.translationX = -dp(18).toFloat()
            menuLeftCol.alpha = 0f
            menuLeftCol.animate().translationX(0f).alpha(1f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()

            menuDeployBox.translationY = dp(14).toFloat()
            menuDeployBox.alpha = 0f
            menuDeployBox.animate().translationY(0f).alpha(1f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
        }
        animateVisibility(loadoutOverlay, world.phase == MatchPhase.MENU && loadoutMenuOpen)
        animateVisibility(lanOverlay, world.phase == MatchPhase.MENU && lanMenuOpen)
        animateVisibility(pauseOverlay, world.phase == MatchPhase.PAUSED)
        val over = world.phase == MatchPhase.MATCH_OVER
        if (over) {
            val ranked = world.soldiers.sortedByDescending { it.kills }
            matchOverTitle.text = if (world.winnerName == world.player.name) "VICTORY — ${selectedArena.displayName} SECURED" else "DEFEAT — ${world.winnerName} WINS"
            matchOverStats.text = ranked.joinToString("\n") { s ->
                String.format("%-10s  K:%-2d  D:%-2d", s.name, s.kills, s.deaths)
            }
        }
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
