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

    private lateinit var menuLoadoutSub: TextView
    private lateinit var menuRulesSub: TextView
    private lateinit var menuDeployMeta: TextView
    private lateinit var menuAudioPill: TextView
    private lateinit var menuLeftCol: LinearLayout
    private lateinit var menuDeployBox: LinearLayout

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

    private val colBg = Color.parseColor("#DC0E1115")
    private val colCard = Color.parseColor("#EB15191F")
    private val colCardDark = Color.parseColor("#CC101318")
    private val colStroke = Color.parseColor("#448E96A2")
    private val colText = Color.parseColor("#EAECEF")
    private val colMuted = Color.parseColor("#9AA3B0")
    private val colAccent = Color.parseColor("#C87A3B")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUi()

        sound = SoundEngine(this)
        val map = OutpostMap()
        world = GameWorld(map, sound)
        lan = LanMultiplayer(world)

        rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0E1115"))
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
        camTogglePill = monoText("VIEW: 1P FPS", 9.5f, colAccent, true).apply {
            background = cardBg(fill = Color.parseColor("#C411151B"), stroke = colStroke, radiusDp = 4)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener {
                renderer.firstPerson = !renderer.firstPerson
                text = if (renderer.firstPerson) "VIEW: 1P FPS" else "VIEW: 3P OTS"
                setTextColor(if (renderer.firstPerson) colAccent else colText)
            }
        }
        rootLayout.addView(camTogglePill, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(16); topMargin = dp(114)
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

    private fun cardBg(fill: Int = colCard, stroke: Int = colStroke, radiusDp: Int = 6): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), stroke)
        }

    private fun monoText(text: String, sizeSp: Float, color: Int = colText, bold: Boolean = true): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            typeface = Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun actionButton(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        monoText(label, 12.5f, if (primary) Color.parseColor("#111418") else colText, true).apply {
            gravity = Gravity.CENTER
            background = cardBg(
                fill = if (primary) colAccent else Color.parseColor("#232931"),
                stroke = if (primary) colAccent else colStroke,
                radiusDp = 6
            )
            setPadding(dp(18), dp(11), dp(18), dp(11))
            setOnClickListener {
                animate().scaleX(0.95f).scaleY(0.95f).setDuration(70).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                    onClick()
                }.start()
            }
        }

    private fun updateAudioPill() {
        if (::menuAudioPill.isInitialized) {
            menuAudioPill.text = if (sound.muted) "AUDIO: OFF" else "AUDIO: ON"
            menuAudioPill.setTextColor(if (sound.muted) colMuted else colAccent)
        }
    }

    private fun refreshMenuDynamicText() {
        if (::menuLoadoutSub.isInitialized) {
            menuLoadoutSub.text = "${selectedPrimary.displayName} + PISTOL"
        }
        if (::menuRulesSub.isInitialized) {
            menuRulesSub.text = "${selectedDifficulty.label}  •  $selectedKills KILLS"
        }
        if (::menuDeployMeta.isInitialized) {
            menuDeployMeta.text = "OUTPOST 3D  •  ${selectedDifficulty.label}  •  ${selectedPrimary.shortName}"
        }
    }

    private fun buildCodMenuOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0D1014"))
        }

        val bgImage = ImageView(this).apply {
            setImageResource(R.drawable.menu_bg_cod)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        wrap.addView(bgImage, FrameLayout.LayoutParams(-1, -1))

        val leftScrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    Color.parseColor("#E80B0E12"),
                    Color.parseColor("#B50B0E12"),
                    Color.parseColor("#350B0E12"),
                    Color.parseColor("#180B0E12")
                )
            )
        }
        wrap.addView(leftScrim, FrameLayout.LayoutParams(-1, -1))

        val bottomScrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(
                    Color.parseColor("#CC0B0E12"),
                    Color.parseColor("#300B0E12"),
                    Color.TRANSPARENT
                )
            )
        }
        wrap.addView(bottomScrim, FrameLayout.LayoutParams(-1, dp(130), Gravity.BOTTOM))

        val topLeft = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = cardBg(fill = Color.parseColor("#B811151B"), stroke = colStroke, radiusDp = 4)
            setPadding(dp(10), dp(7), dp(14), dp(7))
        }
        val emblem = monoText("DFW", 11f, Color.parseColor("#111418"), true).apply {
            gravity = Gravity.CENTER
            background = cardBg(fill = colAccent, stroke = colAccent, radiusDp = 3)
            setPadding(dp(7), dp(5), dp(7), dp(5))
        }
        val profileInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        profileInfo.addView(monoText("OPERATOR // OUTPOST", 11f, colText, true))
        profileInfo.addView(monoText("RANK 01  •  NATIVE 3D DIVISION", 8.5f, colMuted, false))
        topLeft.addView(emblem)
        topLeft.addView(profileInfo)
        wrap.addView(topLeft, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(20); topMargin = dp(14)
        })

        val topRight = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val verPill = monoText("v${BuildConfig.VERSION_NAME}", 10f, colMuted, true).apply {
            background = cardBg(fill = Color.parseColor("#B811151B"), stroke = colStroke, radiusDp = 4)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        menuAudioPill = monoText("AUDIO: ON", 10f, colAccent, true).apply {
            background = cardBg(fill = Color.parseColor("#B811151B"), stroke = colStroke, radiusDp = 4)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                sound.muted = !sound.muted
                updateAudioPill()
            }
        }
        topRight.addView(verPill, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        topRight.addView(menuAudioPill)
        wrap.addView(topRight, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            rightMargin = dp(20); topMargin = dp(14)
        })

        menuLeftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val titleText = monoText("DIEFORWIN", 30f, colText, true).apply {
            letterSpacing = 0.14f
        }
        val titleRule = View(this).apply { setBackgroundColor(colAccent) }
        val subtitleText = monoText("TACTICAL 3D COMBAT  •  OUTPOST", 9.5f, colMuted, true).apply {
            letterSpacing = 0.10f
            setPadding(0, dp(5), 0, dp(14))
        }
        menuLeftCol.addView(titleText)
        menuLeftCol.addView(titleRule, LinearLayout.LayoutParams(dp(56), dp(2)))
        menuLeftCol.addView(subtitleText)

        fun codNavRow(title: String, subtitle: String, highlight: Boolean, onClick: () -> Unit): Pair<LinearLayout, TextView> {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = cardBg(
                    fill = if (highlight) Color.parseColor("#D91A1F27") else Color.parseColor("#B812161C"),
                    stroke = if (highlight) colAccent else colStroke,
                    radiusDp = 4
                )
                setPadding(0, dp(9), dp(14), dp(9))
                setOnClickListener {
                    animate().translationX(dp(6).toFloat()).setDuration(65).withEndAction {
                        animate().translationX(0f).setDuration(90).start()
                        onClick()
                    }.start()
                }
            }
            val bar = View(this).apply {
                setBackgroundColor(if (highlight) colAccent else Color.parseColor("#55606E"))
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
            }
            val tView = monoText(title, 12.5f, colText, true).apply { letterSpacing = 0.08f }
            val sView = monoText(subtitle, 9.5f, if (highlight) colAccent else colMuted, false).apply {
                setPadding(0, dp(2), 0, 0)
            }
            textCol.addView(tView)
            textCol.addView(sView)
            row.addView(bar, LinearLayout.LayoutParams(dp(4), dp(30)))
            row.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(monoText("▸", 12f, if (highlight) colAccent else colMuted, true))
            return Pair(row, sView)
        }

        val (lanRow, _) = codNavRow("MULTIPLAYER  //  LAN", "LOCAL WI-FI & HOTSPOT  •  0–4 BOTS", true) {
            lanMenuOpen = true
            lanIpLabel.text = "YOUR WI-FI IP: ${lan.getLocalIpAddress()}"
            lan.startDiscoveryListener()
            syncOverlays()
            uiHandler.post(lanRefreshRunnable)
        }
        val (loadoutRow, loadoutSub) = codNavRow("LOADOUT", "${selectedPrimary.displayName} + PISTOL", false) {
            loadoutMenuOpen = true
            syncOverlays()
        }
        menuLoadoutSub = loadoutSub

        val (rulesRow, rulesSub) = codNavRow("MATCH RULES", "${selectedDifficulty.label}  •  $selectedKills KILLS", false) {
            val diffs = Difficulty.values()
            val nextIdx = (diffs.indexOf(selectedDifficulty) + 1) % diffs.size
            selectedDifficulty = diffs[nextIdx]
            selectedKills = when (selectedDifficulty) {
                Difficulty.RECRUIT -> 10
                Difficulty.VETERAN -> 15
                Difficulty.COMMANDO -> 25
            }
            refreshMenuDynamicText()
        }
        menuRulesSub = rulesSub

        menuLeftCol.addView(lanRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        menuLeftCol.addView(loadoutRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        menuLeftCol.addView(rulesRow, LinearLayout.LayoutParams(-1, -2))

        wrap.addView(menuLeftCol, FrameLayout.LayoutParams(dp(278), -2, Gravity.CENTER_VERTICAL or Gravity.START).apply {
            leftMargin = dp(22)
            topMargin = dp(18)
        })

        menuDeployBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        menuDeployMeta = monoText(
            "OUTPOST 3D  •  ${selectedDifficulty.label}  •  ${selectedPrimary.shortName}",
            9.5f, colText, true
        ).apply {
            background = cardBg(fill = Color.parseColor("#C411151B"), stroke = colStroke, radiusDp = 4)
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        val deployBtn = monoText("DEPLOY   ▸", 15f, Color.parseColor("#111418"), true).apply {
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            background = cardBg(fill = colAccent, stroke = colText, radiusDp = 4)
            setPadding(dp(34), dp(13), dp(34), dp(13))
            setOnClickListener {
                animate().scaleX(0.95f).scaleY(0.95f).setDuration(70).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                    lan.stop()
                    world.startNewMatch(selectedDifficulty, selectedKills)
                    world.player.slots[0] = WeaponSlot(selectedPrimary)
                    world.player.activeSlot = 0
                    lastObservedPhase = MatchPhase.PLAYING
                    syncOverlays()
                }.start()
            }
        }
        menuDeployBox.addView(menuDeployMeta, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(7) })
        menuDeployBox.addView(deployBtn, LinearLayout.LayoutParams(dp(216), -2))

        wrap.addView(menuDeployBox, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(22); bottomMargin = dp(18)
        })

        return wrap
    }

    private fun buildLoadoutOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colBg) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(fill = colCard, stroke = colStroke, radiusDp = 8)
            setPadding(dp(22), dp(18), dp(22), dp(18))
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(monoText("OPERATOR LOADOUT", 18f, colText, true), LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(actionButton("DONE", true) {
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
                weaponCards[idx].background = cardBg(
                    fill = if (active) Color.parseColor("#26201A") else colCardDark,
                    stroke = if (active) colAccent else colStroke,
                    radiusDp = 6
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
            wCard.addView(monoText(wt.displayName, 11.5f, colText, true))
            val roleDesc = when (wt) {
                WeaponType.RIFLE -> "AUTO • VERSATILE"
                WeaponType.SHOTGUN -> "CQC • 7 PELLETS"
                WeaponType.SNIPER -> "OPTIC • HIGH DMG"
                else -> "SIDEARM"
            }
            wCard.addView(monoText(roleDesc, 9f, colAccent, true).apply { setPadding(0, dp(2), 0, dp(10)) })

            fun addStat(name: String, frac: Float) {
                wCard.addView(monoText(name, 8.5f, colMuted, true))
                val track = FrameLayout(this).apply {
                    setBackgroundColor(Color.parseColor("#2A3038"))
                }
                val bar = View(this).apply { setBackgroundColor(colText) }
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

        card.addView(monoText("SECONDARY: TACTICAL PISTOL (12 RD)  •  LETHAL: 3× FRAG GRENADE", 9.5f, colMuted, false).apply {
            setPadding(0, dp(10), 0, 0)
        })

        wrap.addView(card, FrameLayout.LayoutParams(dp(540), -2, Gravity.CENTER))
        return wrap
    }

    private fun buildLanOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(colBg) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg()
            setPadding(dp(22), dp(18), dp(22), dp(18))
        }

        val headerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        headerRow.addView(monoText("LOCAL WI-FI / LAN", 19f, colText, true), LinearLayout.LayoutParams(0, -2, 1f))
        headerRow.addView(actionButton("BACK", false) {
            lanMenuOpen = false
            lan.stop()
            syncOverlays()
        })
        card.addView(headerRow)

        lanIpLabel = monoText("YOUR WI-FI IP: ...", 11f, colAccent, true).apply {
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
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            background = cardBg(fill = Color.parseColor("#13161B"), stroke = colStroke, radiusDp = 6)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isSingleLine = true
        }
        val botOptions = listOf(0, 2, 4)
        val botBtn = actionButton("BOTS: $lanBotCount", false) {}
        botBtn.setOnClickListener {
            val nextIdx = (botOptions.indexOf(lanBotCount) + 1) % botOptions.size
            lanBotCount = botOptions[nextIdx]
            botBtn.text = "BOTS: $lanBotCount"
        }
        val hostBtn = actionButton("HOST OUTPOST", true) {
            lanMenuOpen = false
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
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            inputType = InputType.TYPE_CLASS_TEXT
            background = cardBg(fill = Color.parseColor("#13161B"), stroke = colStroke, radiusDp = 6)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isSingleLine = true
        }
        val joinIpBtn = actionButton("JOIN IP", false) {
            val ip = manualIpInput.text.toString().trim()
            if (ip.isNotEmpty()) {
                lanMenuOpen = false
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

        card.addView(monoText("DISCOVERED LAN GAMES (SAME WI-FI / HOTSPOT)", 10f, colMuted, true).apply {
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
            lanRoomsContainer.addView(monoText("Scanning local Wi-Fi for Dieforwin hosts...", 11f, colMuted, false))
            return
        }
        for (r in rooms) {
            val row = actionButton("${r.hostName}  •  ${r.hostIp}  (${r.playerCount}/${r.maxPlayers})", false) {
                lanMenuOpen = false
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
            background = cardBg()
            setPadding(dp(26), dp(22), dp(26), dp(22))
        }
        card.addView(monoText("MATCH PAUSED", 20f, colText, true).apply { setPadding(0, 0, 0, dp(16)) })
        card.addView(actionButton("RESUME", true) {
            world.phase = MatchPhase.PLAYING
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        card.addView(actionButton("RESTART OUTPOST", false) {
            if (lan.role == NetRole.OFFLINE) {
                world.startNewMatch(selectedDifficulty, selectedKills)
                world.player.slots[0] = WeaponSlot(selectedPrimary)
                world.player.activeSlot = 0
            } else {
                world.phase = MatchPhase.PLAYING
            }
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        card.addView(actionButton("LEAVE TO MENU", false) {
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
            background = cardBg()
            setPadding(dp(26), dp(22), dp(26), dp(22))
        }
        matchOverTitle = monoText("MATCH COMPLETE", 22f, colAccent, true)
        matchOverStats = monoText("", 12f, colText, false).apply { setPadding(0, dp(10), 0, dp(18)) }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(actionButton("PLAY AGAIN", true) {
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
        row.addView(actionButton("MENU", false) {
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
            setBackgroundColor(Color.parseColor("#F0121417"))
            isClickable = true
            isFocusable = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(stroke = colAccent)
            setPadding(dp(26), dp(22), dp(26), dp(22))
        }
        card.addView(monoText("UPDATE REQUIRED  •  v${info.latestVersion}", 17f, colAccent, true))
        card.addView(monoText(info.title, 13f, colText, true).apply { setPadding(0, dp(4), 0, dp(12)) })

        val notesBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg(fill = Color.parseColor("#13161B"), stroke = colStroke, radiusDp = 6)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        notesBox.addView(monoText("WHAT'S NEW", 10.5f, colAccent, true).apply { setPadding(0, 0, 0, dp(6)) })
        val scroll = ScrollView(this)
        scroll.addView(monoText(info.changelog, 11.5f, colText, false))
        notesBox.addView(scroll, LinearLayout.LayoutParams(-1, dp(110)))

        card.addView(notesBox, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
        card.addView(actionButton("DOWNLOAD UPDATE APK", true) {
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
            menuLeftCol.translationX = -dp(20).toFloat()
            menuLeftCol.alpha = 0f
            menuLeftCol.animate().translationX(0f).alpha(1f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()

            menuDeployBox.translationY = dp(16).toFloat()
            menuDeployBox.alpha = 0f
            menuDeployBox.animate().translationY(0f).alpha(1f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
        }
        animateVisibility(loadoutOverlay, world.phase == MatchPhase.MENU && loadoutMenuOpen)
        animateVisibility(lanOverlay, world.phase == MatchPhase.MENU && lanMenuOpen)
        animateVisibility(pauseOverlay, world.phase == MatchPhase.PAUSED)
        val over = world.phase == MatchPhase.MATCH_OVER
        if (over) {
            val ranked = world.soldiers.sortedByDescending { it.kills }
            matchOverTitle.text = if (world.winnerName == world.player.name) "VICTORY — OUTPOST SECURED" else "DEFEAT — ${world.winnerName} WINS"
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
