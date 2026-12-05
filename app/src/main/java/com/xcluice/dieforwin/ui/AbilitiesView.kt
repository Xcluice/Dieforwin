package com.xcluice.dieforwin.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import com.xcluice.dieforwin.game.TacticalAbility
import kotlin.math.cos
import kotlin.math.sin

/**
 * Dedicated Tactical Abilities Armory screen.
 * Players spend match coins to unlock and equip out-of-the-box active abilities
 * that charge over time AND accelerate on every kill (not limited to killstreaks).
 */
class AbilitiesView(context: Context, private val host: Host) : ArtScreen(context) {

    interface Host {
        val coins: Int
        val equippedAbility: TacticalAbility
        fun isAbilityUnlocked(ability: TacticalAbility): Boolean
        fun onSelectOrBuyAbility(ability: TacticalAbility)
        fun onDone()
    }

    override fun drawScreen(c: Canvas, w: Float, h: Float) {
        c.drawRect(0f, 0f, w, h, gradient(0f, 0f, 0f, h, Color.rgb(16, 21, 30), INK))
        val drift = (age * 11f) % 48f
        var sx = -h + drift
        while (sx < w) {
            c.drawLine(sx, h, sx + h, 0f, line(alpha(Color.WHITE, 0.025f), 14f))
            sx += 48f
        }

        // Header
        text(c, "TACTICAL ABILITIES", 18f, 35f, 21f, TEXT)
        text(c, "CHARGES OVER TIME + BOOSTS ON EVERY KILL", 18f, 49f, 9f, MUTED)

        val coinR = w - 116f
        val coinL = coinR - 118f
        c.drawPath(plate(coinL, 13f, coinR, 43f, 8f), fill(alpha(PANEL, 0.94f)))
        c.drawPath(plate(coinL, 13f, coinR, 43f, 8f), line(alpha(GOLD, 0.6f), 1.2f))
        c.drawCircle(coinL + 18f, 28f, 9f, fill(GOLD))
        c.drawCircle(coinL + 18f, 28f, 6f, fill(GOLD_DEEP))
        text(c, "C", coinL + 18f, 31.5f, 9.5f, TEXT, CENTER)
        text(c, "${host.coins}", coinR - 10f, 33f, 14f, GOLD, RIGHT, 76f)

        button(c, w - 104f, 13f, w - 16f, 43f, "DONE", true, "ab_done") { host.onDone() }

        // 2 rows x 3 columns grid
        val abilities = TacticalAbility.values()
        val padX = 18f
        val top = 60f
        val bot = h - 14f
        val gapX = 10f
        val gapY = 10f
        val cardW = (w - padX * 2f - gapX * 2f) / 3f
        val cardH = (bot - top - gapY) / 2f

        abilities.forEachIndexed { idx, ab ->
            val col = idx % 3
            val row = idx / 3
            val l = padX + col * (cardW + gapX)
            val t = top + row * (cardH + gapY)
            val r = l + cardW
            val b = t + cardH

            val anim = easeOut(progress(0.04f + idx * 0.05f, 0.30f))
            c.save()
            c.translate(0f, (1f - anim) * 28f)
            drawAbilityCard(c, l, t, r, b, ab, anim)
            c.restore()
        }
    }

    private fun drawAbilityCard(c: Canvas, l: Float, t: Float, r: Float, b: Float, ab: TacticalAbility, a: Float) {
        val unlocked = host.isAbilityUnlocked(ab)
        val equipped = host.equippedAbility == ab
        val canBuy = !unlocked && host.coins >= ab.cost
        val accent = if (equipped) GOLD else ab.accentColor

        card(c, l, t, r, b, accent, a)
        if (equipped) {
            c.drawPath(plate(l, t, r, b, 12f), line(alpha(GOLD, 0.72f), 1.8f))
        }

        // Vector emblem on top-left
        val ix = l + 26f
        val iy = t + 28f
        c.drawCircle(ix, iy, 15f, fill(alpha(accent, 0.16f)))
        c.drawCircle(ix, iy, 15f, line(alpha(accent, 0.75f), 1.4f))
        drawAbilityGlyph(c, ix, iy, ab, accent)

        text(c, ab.displayName, l + 48f, t + 25f, 12.5f, if (equipped) GOLD else TEXT, LEFT, r - l - 58f)
        val chargeInfo = "${ab.chargeSec.toInt()}s CHARGE · -${ab.killBoostSec.toInt()}s/KILL"
        text(c, chargeInfo, l + 48f, t + 38f, 8.2f, accent, LEFT, r - l - 58f)

        // Description (wrapped to 2 lines cleanly)
        val words = ab.summary.split(" ")
        val mid = (words.size + 1) / 2
        val line1 = words.take(mid).joinToString(" ")
        val line2 = words.drop(mid).joinToString(" ")
        text(c, line1, l + 12f, t + 64f, 9.5f, TEXT, LEFT, r - l - 24f)
        if (line2.isNotEmpty()) {
            text(c, line2, l + 12f, t + 77f, 9.5f, MUTED, LEFT, r - l - 24f)
        }

        // Action button
        val btnLabel = when {
            equipped -> "EQUIPPED"
            unlocked -> "EQUIP"
            else -> "BUY · ${ab.cost} C"
        }
        val solid = equipped || canBuy
        val enabled = !equipped && (unlocked || canBuy)
        if (equipped) {
            val bl = l + 12f; val bt = b - 34f; val br = r - 12f; val bb = b - 10f
            c.drawPath(plate(bl, bt, br, bb, 7f), fill(alpha(GOLD_DEEP, 0.85f)))
            c.drawPath(plate(bl, bt, br, bb, 7f), line(GOLD, 1.2f))
            text(c, "EQUIPPED", (bl + br) * 0.5f, bt + 16f, 11f, TEXT, CENTER)
        } else {
            button(c, l + 12f, b - 34f, r - 12f, b - 10f, btnLabel, solid, "ab_${ab.id}", enabled) {
                host.onSelectOrBuyAbility(ab)
            }
        }
    }

    private fun drawAbilityGlyph(c: Canvas, cx: Float, cy: Float, ab: TacticalAbility, col: Int) {
        when (ab) {
            TacticalAbility.UAV_RECON -> {
                c.drawCircle(cx, cy, 8f, line(col, 1.3f))
                c.drawCircle(cx, cy, 3.5f, line(col, 1.1f))
                val a = age * 2.2f
                c.drawLine(cx, cy, cx + cos(a) * 8f, cy + sin(a) * 8f, line(TEXT, 1.5f))
            }
            TacticalAbility.OVERDRIVE -> {
                path.reset()
                path.moveTo(cx + 2f, cy - 9f)
                path.lineTo(cx - 5f, cy + 1f)
                path.lineTo(cx + 0.5f, cy + 1f)
                path.lineTo(cx - 2f, cy + 9f)
                path.lineTo(cx + 5f, cy - 1f)
                path.lineTo(cx - 0.5f, cy - 1f)
                path.close()
                c.drawPath(path, fill(col))
            }
            TacticalAbility.THERMAL_PULSE -> {
                path.reset()
                path.moveTo(cx, cy - 8f); path.lineTo(cx + 8f, cy); path.lineTo(cx, cy + 8f); path.lineTo(cx - 8f, cy); path.close()
                c.drawPath(path, line(col, 1.6f))
                c.drawCircle(cx, cy, 3f, fill(TEXT))
            }
            TacticalAbility.AEGIS_SHIELD -> {
                path.reset()
                path.moveTo(cx, cy - 9f); path.lineTo(cx + 7.5f, cy - 4.5f); path.lineTo(cx + 6.5f, cy + 3.5f)
                path.lineTo(cx, cy + 9f); path.lineTo(cx - 6.5f, cy + 3.5f); path.lineTo(cx - 7.5f, cy - 4.5f); path.close()
                c.drawPath(path, line(col, 1.6f))
                c.drawLine(cx, cy - 5f, cx, cy + 5f, line(TEXT, 1.2f))
            }
            TacticalAbility.BLINK_DASH -> {
                for (i in -1..1) {
                    val ox = i * 4.5f
                    c.drawLine(cx + ox - 3f, cy - 5f, cx + ox + 2f, cy, line(col, 1.7f))
                    c.drawLine(cx + ox + 2f, cy, cx + ox - 3f, cy + 5f, line(col, 1.7f))
                }
            }
            TacticalAbility.ORBITAL_STRIKE -> {
                c.drawCircle(cx, cy, 7f, line(col, 1.4f))
                c.drawLine(cx - 10f, cy, cx + 10f, cy, line(col, 1.3f))
                c.drawLine(cx, cy - 10f, cx, cy + 10f, line(col, 1.3f))
                c.drawCircle(cx, cy, 2.5f, fill(TEXT))
            }
        }
    }
}
