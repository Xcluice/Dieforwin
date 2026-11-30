package com.xcluice.dieforwin

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.xcluice.dieforwin.engine.GameRenderer
import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.game.Difficulty
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.MatchPhase
import com.xcluice.dieforwin.game.OutpostMap
import com.xcluice.dieforwin.ui.HudView
import com.xcluice.dieforwin.ui.ReleaseUpdateInfo
import com.xcluice.dieforwin.ui.UpdateChecker

class MainActivity : Activity() {
    private lateinit var glView: GLSurfaceView
    private lateinit var hudView: HudView
    private lateinit var sound: SoundEngine
    private lateinit var world: GameWorld
    private lateinit var rootLayout: FrameLayout

    private lateinit var menuOverlay: FrameLayout
    private lateinit var pauseOverlay: FrameLayout
    private lateinit var matchOverOverlay: FrameLayout
    private lateinit var matchOverTitle: TextView
    private lateinit var matchOverStats: TextView

    private var selectedDifficulty = Difficulty.VETERAN
    private var selectedKills = 15
    private var lastObservedPhase = MatchPhase.MENU

    private val colBg = Color.parseColor("#D8121417")
    private val colCard = Color.parseColor("#F21A1E24")
    private val colStroke = Color.parseColor("#448E96A2")
    private val colText = Color.parseColor("#EAECEF")
    private val colMuted = Color.parseColor("#9AA3B0")
    private val colAccent = Color.parseColor("#C87A3B")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUi()

        sound = SoundEngine()
        val map = OutpostMap()
        world = GameWorld(map, sound)

        rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#121417"))
        }

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            setRenderer(GameRenderer(this@MainActivity, world) {
                runOnUiThread {
                    hudView.invalidate()
                    if (world.phase != lastObservedPhase) {
                        lastObservedPhase = world.phase
                        syncOverlays()
                    }
                }
            })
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
                sound.muted
            }
        )

        menuOverlay = buildMenuOverlay()
        pauseOverlay = buildPauseOverlay()
        matchOverOverlay = buildMatchOverOverlay()

        rootLayout.addView(glView, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(hudView, FrameLayout.LayoutParams(-1, -1))
        rootLayout.addView(menuOverlay, FrameLayout.LayoutParams(-1, -1))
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

    private fun cardBg(fill: Int = colCard, stroke: Int = colStroke, radiusDp: Int = 14): GradientDrawable =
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
        monoText(label, 13f, if (primary) Color.parseColor("#121417") else colText, true).apply {
            gravity = Gravity.CENTER
            background = cardBg(
                fill = if (primary) colAccent else Color.parseColor("#242A32"),
                stroke = if (primary) colAccent else colStroke,
                radiusDp = 10
            )
            setPadding(dp(20), dp(12), dp(20), dp(12))
            setOnClickListener {
                animate().scaleX(0.95f).scaleY(0.95f).setDuration(70).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                    onClick()
                }.start()
            }
        }

    private fun buildMenuOverlay(): FrameLayout {
        val wrap = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#78121417")) }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg()
            setPadding(dp(28), dp(22), dp(28), dp(22))
        }

        val title = monoText("DIEFORWIN", 28f, colText, true)
        val sub = monoText("OUTPOST 3D  •  NATIVE OPENGL ES  •  v${BuildConfig.VERSION_NAME}", 11f, colAccent, true).apply {
            setPadding(0, dp(2), 0, dp(16))
        }

        val diffLabel = monoText("BOT DIFFICULTY", 10.5f, colMuted, true)
        val diffRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(14))
        }
        val diffBtns = mutableListOf<TextView>()
        fun refreshDiff() {
            Difficulty.values().forEachIndexed { idx, d ->
                val active = d == selectedDifficulty
                diffBtns[idx].background = cardBg(
                    fill = if (active) colText else Color.parseColor("#22272F"),
                    stroke = if (active) colText else colStroke,
                    radiusDp = 8
                )
                diffBtns[idx].setTextColor(if (active) Color.parseColor("#121417") else colMuted)
            }
        }
        for (d in Difficulty.values()) {
            val b = monoText(d.label, 11.5f, colMuted, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener { selectedDifficulty = d; refreshDiff() }
            }
            diffBtns.add(b)
            diffRow.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        }
        refreshDiff()

        val info = monoText(
            "FULL 3D OUTPOST: CENTRAL BUNKER • UNDERGROUND TUNNEL • SNIPER TOWER\nCONTROLS: LEFT STICK MOVE • RIGHT DRAG AIM • ADS / JUMP / CRCH / MELEE / FRAG",
            9.5f, colMuted, false
        ).apply { setPadding(0, 0, 0, dp(16)) }

        val deployBtn = actionButton("DEPLOY TO OUTPOST", true) {
            world.startNewMatch(selectedDifficulty, selectedKills)
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }

        card.addView(title)
        card.addView(sub)
        card.addView(diffLabel)
        card.addView(diffRow)
        card.addView(info)
        card.addView(deployBtn, LinearLayout.LayoutParams(-1, -2))

        wrap.addView(card, FrameLayout.LayoutParams(dp(440), -2, Gravity.CENTER))
        return wrap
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
            world.startNewMatch(selectedDifficulty, selectedKills)
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        card.addView(actionButton("MAIN MENU", false) {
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
            world.startNewMatch(selectedDifficulty, selectedKills)
            lastObservedPhase = MatchPhase.PLAYING
            syncOverlays()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10) })
        row.addView(actionButton("MENU", false) {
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
            background = cardBg(fill = Color.parseColor("#13161B"), stroke = colStroke, radiusDp = 10)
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
        animateVisibility(menuOverlay, world.phase == MatchPhase.MENU)
        animateVisibility(pauseOverlay, world.phase == MatchPhase.PAUSED)
        val over = world.phase == MatchPhase.MATCH_OVER
        if (over) {
            val ranked = world.soldiers.sortedByDescending { it.kills }
            matchOverTitle.text = if (world.winnerName == "YOU") "VICTORY — OUTPOST SECURED" else "DEFEAT — ${world.winnerName} WINS"
            matchOverStats.text = ranked.joinToString("\n") { s ->
                String.format("%-8s  K:%-2d  D:%-2d", s.name, s.kills, s.deaths)
            }
        }
        animateVisibility(matchOverOverlay, over)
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
        sound.release()
    }
}
