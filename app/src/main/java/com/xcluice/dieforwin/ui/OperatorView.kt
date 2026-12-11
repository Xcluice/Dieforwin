package com.xcluice.dieforwin.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import com.xcluice.dieforwin.game.MilitaryRank
import com.xcluice.dieforwin.game.OperatorSkin
import com.xcluice.dieforwin.game.PlayerTitle
import com.xcluice.dieforwin.game.WeaponCamo
import kotlin.math.sin

/**
 * Dedicated Operator Customization screen (single place for Callsign & Character Skin).
 * Leaves the center clear so the live 3D rotating operator stands right in the arena.
 */
class OperatorView(context: Context, private val host: Host) : ArtScreen(context) {

    interface Host {
        val callsign: String
        val coins: Int
        val rank: MilitaryRank
        val equippedSkin: OperatorSkin
        val equippedCamo: WeaponCamo
        val equippedTitle: PlayerTitle
        val careerKills: Int
        fun isSkinUnlocked(skin: OperatorSkin): Boolean
        fun onEditCallsign()
        fun onSelectOrBuySkin(skin: OperatorSkin)
        fun onCycleCamo()
        fun onCycleTitle()
        fun onDone()
    }

    override fun drawScreen(c: Canvas, w: Float, h: Float) {
        // Frame the live 3D operator in the center with subtle edge vignettes
        c.drawRect(0f, 0f, w, 74f, gradient(0f, 0f, 0f, 74f, alpha(INK, 0.92f), alpha(INK, 0f)))
        c.drawRect(0f, h - 54f, w, h, gradient(0f, h - 54f, 0f, h, alpha(INK, 0f), alpha(INK, 0.88f)))
        c.drawRect(0f, 0f, 270f, h, gradient(0f, 0f, 270f, 0f, alpha(INK, 0.72f), alpha(INK, 0f)))
        c.drawRect(w - 290f, 0f, w, h, gradient(w - 290f, 0f, w, 0f, alpha(INK, 0f), alpha(INK, 0.78f)))

        drawHeader(c, w)

        val sideL = minOf(225f, w * 0.29f)
        val sideR = minOf(255f, w * 0.33f)
        drawLeftIdentity(c, 16f, 64f, 16f + sideL, h - 16f)
        drawCenterPedestalLabel(c, 16f + sideL, w - 16f - sideR, h)
        drawRightSkins(c, w - 16f - sideR, 64f, w - 16f, h - 16f)
    }

    private fun drawHeader(c: Canvas, w: Float) {
        text(c, "OPERATOR", 18f, 36f, 22f, TEXT)
        text(c, "CALLSIGN & CHARACTER", 18f, 50f, 9f, MUTED)

        // Coin balance pill
        val coinR = w - 116f
        val coinL = coinR - 118f
        c.drawPath(plate(coinL, 14f, coinR, 44f, 8f), fill(alpha(PANEL, 0.92f)))
        c.drawPath(plate(coinL, 14f, coinR, 44f, 8f), line(alpha(GOLD, 0.55f), 1.2f))
        drawCoinGlyph(c, coinL + 18f, 29f, 9f)
        text(c, "${host.coins}", coinR - 10f, 34f, 14f, GOLD, RIGHT, 76f)

        button(c, w - 104f, 14f, w - 16f, 44f, "DONE", true, "op_done") { host.onDone() }
    }

    private fun drawLeftIdentity(c: Canvas, l: Float, t: Float, r: Float, b: Float) {
        val inT = easeOut(progress(0.05f, 0.32f))
        c.save()
        c.translate(-(1f - inT) * 50f, 0f)

        // Callsign & Rank card
        val topCardB = t + (b - t) * 0.62f
        card(c, l, t, r, topCardB, GOLD)
        text(c, "IDENTITY", l + 12f, t + 20f, 10f, GOLD)

        val bx = l + 32f
        val by = t + 54f
        badge.render(c, bx, by, 40f, host.rank.insignia)
        text(c, "LVL ${host.rank.level}", l + 58f, t + 46f, 10f, MUTED)
        text(c, host.rank.title, l + 58f, t + 62f, 12.5f, TEXT, LEFT, r - l - 68f)

        val nameTop = t + 76f
        val nameBot = nameTop + 30f
        c.drawRect(l + 12f, nameTop, r - 12f, nameBot, fill(alpha(INK, 0.85f)))
        c.drawRect(l + 12f, nameBot - 2f, r - 12f, nameBot, fill(GOLD))
        text(c, host.callsign, (l + r) * 0.5f, nameTop + 21f, 14.5f, TEXT, CENTER, r - l - 32f)

        // Unlockable Calling-Card Title pill (tap to cycle)
        val titleTop = nameBot + 6f
        val titleBot = titleTop + 24f
        c.drawRect(l + 12f, titleTop, r - 12f, titleBot, fill(alpha(PANEL, 0.90f)))
        c.drawRect(l + 12f, titleTop, r - 12f, titleBot, line(alpha(ALLY, 0.55f), 1.1f))
        text(c, "TITLE: ${host.equippedTitle.label} ▸", (l + r) * 0.5f, titleTop + 16f, 9f, ALLY, CENTER, r - l - 28f)
        tappable(l + 12f, titleTop, r - 12f, titleBot, "op_title") { host.onCycleTitle() }

        button(c, l + 12f, topCardB - 38f, r - 12f, topCardB - 10f, "CHANGE NAME", true, "op_name") {
            host.onEditCallsign()
        }

        // Weapon Mastery Camo card (tap to cycle unlocked camos)
        val botCardT = topCardB + 8f
        card(c, l, botCardT, r, b, ALLY)
        val camo = host.equippedCamo
        val nextCamo = WeaponCamo.values().firstOrNull { !it.isUnlocked(host.careerKills) }
        text(c, "WEAPON CAMO · TAP TO CYCLE", l + 12f, botCardT + 18f, 8.5f, ALLY, LEFT, r - l - 24f)
        val swL = l + 12f
        val swT = botCardT + 26f
        c.drawRect(swL, swT, swL + 22f, swT + 22f, fill(camo.swatchColor))
        c.drawRect(swL, swT, swL + 22f, swT + 22f, line(alpha(Color.WHITE, 0.55f), 1.2f))
        text(c, camo.displayName, swL + 30f, swT + 11f, 12f, GOLD, LEFT, r - l - 54f)
        val unlockedCount = WeaponCamo.values().count { it.isUnlocked(host.careerKills) }
        val nextLine = if (nextCamo != null) {
            "NEXT: ${nextCamo.displayName} (${host.careerKills}/${nextCamo.unlockKills} KILLS)"
        } else {
            "ALL $unlockedCount/${WeaponCamo.values().size} MASTERY CAMOS UNLOCKED"
        }
        text(c, nextLine, swL + 30f, swT + 23f, 7.5f, MUTED, LEFT, r - l - 54f)
        tappable(l, botCardT, r, b, "op_camo") { host.onCycleCamo() }
        c.restore()
    }

    private fun drawCenterPedestalLabel(c: Canvas, l: Float, r: Float, h: Float) {
        val cx = (l + r) * 0.5f
        val skin = host.equippedSkin
        val pulse = 0.75f + 0.25f * sin(age * 2.6f)
        c.drawRect(cx - 56f, h - 42f, cx + 56f, h - 40f, fill(alpha(GOLD, pulse)))
        text(c, skin.displayName, cx, h - 22f, 15f, TEXT, CENTER, r - l - 16f)
        text(c, "${skin.roleTag} · LIVE 3D", cx, h - 10f, 8.5f, GOLD, CENTER, r - l - 16f)
    }

    private fun drawRightSkins(c: Canvas, l: Float, t: Float, r: Float, b: Float) {
        val inT = easeOut(progress(0.08f, 0.35f))
        c.save()
        c.translate((1f - inT) * 50f, 0f)
        card(c, l, t, r, b, GOLD)
        text(c, "CHARACTER SKINS", l + 12f, t + 20f, 10.5f, TEXT)
        text(c, "${OperatorSkin.values().count { host.isSkinUnlocked(it) }}/${OperatorSkin.values().size}", r - 12f, t + 20f, 10f, GOLD, RIGHT)

        val skins = OperatorSkin.values()
        val listT = t + 28f
        val rowH = ((b - listT - 8f) / skins.size).coerceAtMost(44f)
        skins.forEachIndexed { i, skin ->
            val y = listT + i * rowH
            val unlocked = host.isSkinUnlocked(skin)
            val equipped = host.equippedSkin == skin
            val canBuy = !unlocked && host.coins >= skin.cost
            val rowBg = when {
                equipped -> alpha(GOLD, 0.22f)
                isPressed("skin_${skin.id}") -> alpha(Color.WHITE, 0.14f)
                else -> alpha(INK, 0.72f)
            }
            c.drawRect(l + 8f, y + 2f, r - 8f, y + rowH - 2f, fill(rowBg))
            if (equipped) {
                c.drawRect(l + 8f, y + 2f, l + 11.5f, y + rowH - 2f, fill(GOLD))
            }

            // Armor color swatch
            val swL = l + 16f
            val swT = y + rowH * 0.5f - 10f
            c.drawRect(swL, swT, swL + 20f, swT + 20f, fill(skin.swatchColor))
            c.drawRect(swL, swT, swL + 20f, swT + 20f, line(alpha(Color.WHITE, 0.45f), 1.2f))

            text(c, skin.displayName, swL + 28f, y + rowH * 0.5f - 1f, 11.5f, if (equipped) GOLD else TEXT, LEFT, r - l - 126f)
            text(c, skin.roleTag, swL + 28f, y + rowH * 0.5f + 11f, 8f, MUTED, LEFT, r - l - 126f)

            val pillText = when {
                equipped -> "EQUIPPED"
                unlocked -> "EQUIP"
                else -> "${skin.cost} C"
            }
            val pillCol = when {
                equipped -> GOLD
                unlocked -> TEXT
                canBuy -> GOLD
                else -> MUTED
            }
            val pL = r - 76f
            val pR = r - 12f
            val pT = y + rowH * 0.5f - 11f
            val pB = y + rowH * 0.5f + 11f
            c.drawRect(pL, pT, pR, pB, fill(alpha(if (equipped) GOLD_DEEP else PANEL, 0.85f)))
            c.drawRect(pL, pT, pR, pB, line(alpha(pillCol, if (equipped || canBuy || unlocked) 0.75f else 0.25f), 1f))
            text(c, pillText, (pL + pR) * 0.5f, y + rowH * 0.5f + 3.5f, 9f, if (equipped) TEXT else pillCol, CENTER, pR - pL - 6f)

            tappable(l + 8f, y + 2f, r - 8f, y + rowH - 2f, "skin_${skin.id}") {
                host.onSelectOrBuySkin(skin)
            }
        }
        c.restore()
    }

    private fun drawCoinGlyph(c: Canvas, cx: Float, cy: Float, r: Float) {
        c.drawCircle(cx, cy, r, fill(GOLD))
        c.drawCircle(cx, cy, r * 0.68f, fill(GOLD_DEEP))
        text(c, "C", cx, cy + r * 0.38f, r * 1.05f, TEXT, CENTER)
    }
}
