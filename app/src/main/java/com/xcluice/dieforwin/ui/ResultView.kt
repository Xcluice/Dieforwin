package com.xcluice.dieforwin.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import com.xcluice.dieforwin.game.ArenaType
import com.xcluice.dieforwin.game.MatchCoinReward
import com.xcluice.dieforwin.game.MatchExpResult
import com.xcluice.dieforwin.game.RankSystem
import kotlin.math.abs
import kotlin.math.sin

enum class Outcome { WIN, LOSS, DRAW }

data class MatchAward(
    val badge: String,
    val winnerName: String,
    val detail: String
)

data class ResultRow(
    val name: String,
    val kills: Int,
    val deaths: Int,
    val isYou: Boolean,
    /** True for the local player's side (always true for yourself in free for all). */
    val ally: Boolean,
    val titleTag: String = ""
)

data class ResultData(
    val outcome: Outcome,
    val teamMode: Boolean,
    val caption: String,
    val allyScore: Int,
    val enemyScore: Int,
    /** Sorted best first. */
    val rows: List<ResultRow>,
    val mvp: ResultRow,
    val mvpWeaponId: Int,
    val mvpWeaponName: String,
    val exp: MatchExpResult,
    val bestStreak: Int,
    /** LAN clients wait for the host to restart. */
    val canReplay: Boolean,
    val coins: MatchCoinReward,
    val coinsClaimed: Boolean,
    val awards: List<MatchAward> = emptyList(),
    val selectedNextMap: ArenaType = ArenaType.OUTPOST
)

/**
 * End-of-match screen: emblem and slamming banner, score blocks, MVP and experience cards on the
 * left, scoreboard on the right. The middle stays clear so the 3D MVP showcase is visible.
 */
class ResultView(
    context: Context,
    private val onLobby: () -> Unit,
    private val onPlayAgain: () -> Unit,
    private val onClaimCoins: () -> Unit,
    private val onSelectNextMap: (ArenaType) -> Unit = {}
) : ArtScreen(context) {

    private var data: ResultData? = null

    fun bind(next: ResultData) {
        data = next
        invalidate()
    }

    override fun drawScreen(c: Canvas, w: Float, h: Float) {
        val d = data ?: return
        val accent = when (d.outcome) {
            Outcome.WIN -> GOLD
            Outcome.LOSS -> CRIMSON
            Outcome.DRAW -> SILVER
        }
        // Darken the top, bottom and sides; keep the MVP in the middle clear.
        c.drawRect(0f, 0f, w, 150f, gradient(0f, 0f, 0f, 150f, alpha(INK, 0.94f), alpha(INK, 0f)))
        c.drawRect(0f, h - 90f, w, h, gradient(0f, h - 90f, 0f, h, alpha(INK, 0f), alpha(INK, 0.92f)))
        c.drawRect(0f, 0f, 300f, h, gradient(0f, 0f, 300f, 0f, alpha(INK, 0.62f), alpha(INK, 0f)))
        c.drawRect(w - 300f, 0f, w, h, gradient(w - 300f, 0f, w, 0f, alpha(INK, 0f), alpha(INK, 0.62f)))

        drawRays(c, w * 0.5f, 52f, accent, d.outcome)
        drawParticles(c, w, h, d.outcome)
        drawScores(c, w, d)
        drawEmblem(c, w * 0.5f, 40f, accent, d.outcome)
        drawBanner(c, w, accent, d)

        val side = minOf(250f, (w - 220f) * 0.5f)
        drawMvpCard(c, 14f, 118f, 14f + side, h - 98f, d)
        drawExpCard(c, 14f, h - 90f, 14f + side, h - 10f, d)
        drawScoreboard(c, w - 14f - side, 118f, w - 14f, h - 10f, d, accent)
        drawAwardsStrip(c, w, h, side, d)
        drawCoinClaimBar(c, w, h, side, d)
        drawNextMapBar(c, w, h, side, d)
        drawButtons(c, w, h, side, d)
    }

    private fun drawRays(c: Canvas, cx: Float, cy: Float, accent: Int, outcome: Outcome) {
        val grow = easeOut(progress(0.1f, 0.8f))
        if (grow <= 0f) return
        c.save()
        c.rotate(if (outcome == Outcome.WIN) (age * 11f) % 360f else (age * 2f) % 360f, cx, cy)
        for (i in 0 until 14) {
            path.reset()
            path.moveTo(cx, cy)
            path.lineTo(cx - 16f, cy - 190f * grow)
            path.lineTo(cx + 16f, cy - 190f * grow)
            path.close()
            c.drawPath(path, gradient(cx, cy, cx, cy - 190f, alpha(accent, 0.24f), alpha(accent, 0f)))
            c.rotate(360f / 14f, cx, cy)
        }
        c.restore()
    }

    private fun drawEmblem(c: Canvas, cx: Float, cy: Float, accent: Int, outcome: Outcome) {
        val t = progress(0f, 0.45f)
        val s = easeBack(t)
        c.save()
        c.translate(0f, (1f - easeOut(t)) * -80f)
        c.scale(s, s, cx, cy)
        // Wings
        for (side in intArrayOf(-1, 1)) {
            for (i in 0 until 4) {
                val y = cy - 18f + i * 9f
                val inner = cx + side * 24f
                val outer = cx + side * (72f - i * 11f)
                path.reset()
                path.moveTo(inner, y)
                path.lineTo(outer, y - 8f)
                path.lineTo(outer - side * 8f, y + 1f)
                path.lineTo(inner, y + 6f)
                path.close()
                c.drawPath(path, fill(alpha(accent, 0.95f - i * 0.14f)))
            }
        }
        shield(cx, cy, 32f)
        c.drawPath(path, gradient(cx, cy - 32f, cx, cy + 36f, Color.rgb(44, 52, 66), INK))
        shield(cx, cy, 32f)
        c.drawPath(path, line(accent, 4f))
        when (outcome) {
            Outcome.WIN -> {
                star(c, cx, cy, 18f * (1f + 0.07f * sin(age * 4f)), accent)
            }
            Outcome.LOSS -> {
                skull(c, cx, cy, 17f, accent, INK)
                val crack = progress(0.5f, 0.25f)
                if (crack > 0f) {
                    c.drawLine(cx + 8f, cy - 31f, cx - 4f, cy - 31f + 26f * crack, line(TEXT, 2f))
                    c.drawLine(cx - 4f, cy - 5f, cx + 5f, cy - 5f + 20f * crack, line(TEXT, 2f))
                }
            }
            Outcome.DRAW -> {
                c.drawRect(cx - 13f, cy - 9f, cx + 13f, cy - 3f, fill(accent))
                c.drawRect(cx - 13f, cy + 4f, cx + 13f, cy + 10f, fill(accent))
            }
        }
        c.restore()
    }

    private fun shield(cx: Float, cy: Float, r: Float) {
        path.reset()
        path.moveTo(cx - r, cy - r)
        path.lineTo(cx + r, cy - r)
        path.lineTo(cx + r, cy + r * 0.2f)
        path.lineTo(cx, cy + r * 1.15f)
        path.lineTo(cx - r, cy + r * 0.2f)
        path.close()
    }

    private fun drawBanner(c: Canvas, w: Float, accent: Int, d: ResultData) {
        val t = progress(0.28f, 0.28f)
        if (t <= 0f) return
        val cx = w * 0.5f
        val y = 94f
        val half = 116f * easeOut(t)
        path.reset()
        path.moveTo(cx - half - 14f, y - 18f)
        path.lineTo(cx + half + 14f, y - 18f)
        path.lineTo(cx + half, y)
        path.lineTo(cx + half + 14f, y + 18f)
        path.lineTo(cx - half - 14f, y + 18f)
        path.lineTo(cx - half, y)
        path.close()
        c.drawPath(path, gradient(cx, y - 18f, cx, y + 18f, accent, alpha(accent, 0.72f)))
        // Slams in oversized, then a ring bursts out on impact.
        val slam = 1f + (1f - easeOut(t)) * 2.2f
        c.save()
        c.scale(slam, slam, cx, y)
        val word = when (d.outcome) {
            Outcome.WIN -> "VICTORY"
            Outcome.LOSS -> "DEFEAT"
            Outcome.DRAW -> "DRAW"
        }
        text(c, word, cx, y + 10f, 29f, alpha(INK, t), CENTER, 220f)
        c.restore()
        val ring = progress(0.55f, 0.45f)
        if (ring > 0f && ring < 1f) c.drawOval(
            cx - 120f - ring * 120f, y - 20f - ring * 30f, cx + 120f + ring * 120f, y + 20f + ring * 30f,
            line(alpha(TEXT, 1f - ring), 3f)
        )
        text(c, d.caption, cx, y + 31f, 9.5f, alpha(TEXT, progress(0.6f, 0.3f)), CENTER, 320f)
    }

    private fun drawScores(c: Canvas, w: Float, d: ResultData) {
        val t = easeOut(progress(0.35f, 0.4f))
        val count = easeOut(progress(0.55f, 0.9f))
        val place = d.rows.indexOfFirst { it.isYou } + 1
        val you = d.rows.getOrNull(place - 1)
        val leftValue = if (d.teamMode) "${Math.round(d.allyScore * count)}" else "#$place"
        val rightValue = if (d.teamMode) "${Math.round(d.enemyScore * count)}" else "${Math.round((you?.kills ?: 0) * count)}"
        val leftLabel = if (d.teamMode) "YOUR TEAM" else "PLACE OF ${d.rows.size}"
        val rightLabel = if (d.teamMode) "ENEMY" else "YOUR KILLS"
        val leftColor = if (d.teamMode) ALLY else GOLD
        val rightColor = if (d.teamMode) CRIMSON else ALLY
        val gap = 138f
        val bw = 104f
        scoreBlock(c, w * 0.5f - gap - bw - (1f - t) * 220f, 16f, bw, leftValue, leftLabel, leftColor, d.teamMode && d.allyScore > d.enemyScore)
        scoreBlock(c, w * 0.5f + gap + (1f - t) * 220f, 16f, bw, rightValue, rightLabel, rightColor, d.teamMode && d.enemyScore > d.allyScore)
    }

    private fun scoreBlock(c: Canvas, x: Float, y: Float, bw: Float, value: String, label: String, color: Int, leading: Boolean) {
        c.drawPath(plate(x, y, x + bw, y + 70f, 14f), gradient(x, y, x, y + 70f, alpha(color, 0.92f), alpha(color, 0.45f)))
        if (leading) c.drawPath(plate(x, y, x + bw, y + 70f, 14f), line(alpha(TEXT, 0.6f + 0.4f * sin(age * 5f)), 2.4f))
        text(c, value, x + bw * 0.5f, y + 45f, 40f, TEXT, CENTER, bw - 12f)
        text(c, label, x + bw * 0.5f, y + 62f, 9.5f, TEXT, CENTER, bw - 10f)
    }

    private fun drawMvpCard(c: Canvas, l: Float, t: Float, r: Float, b: Float, d: ResultData) {
        val inT = easeOut(progress(0.5f, 0.4f))
        c.save()
        c.translate((1f - inT) * -(r + 20f), 0f)
        card(c, l, t, r, b, GOLD)
        // Spinning medal
        val mx = l + 28f
        val my = t + 30f
        c.drawLine(mx - 9f, t + 4f, mx - 3f, my, line(ALLY, 7f))
        c.drawLine(mx + 9f, t + 4f, mx + 3f, my, line(CRIMSON, 7f))
        val spin = abs(sin(age * 1.7f)).coerceAtLeast(0.2f)
        c.save()
        c.scale(spin, 1f, mx, my)
        c.drawCircle(mx, my, 17f, fill(GOLD))
        c.drawCircle(mx, my, 12.5f, fill(GOLD_DEEP))
        star(c, mx, my, 10f, TEXT)
        c.restore()

        text(c, "MATCH MVP", l + 54f, t + 22f, 10f, GOLD)
        val name = if (d.mvp.isYou) "${d.mvp.name} (YOU)" else d.mvp.name
        text(c, name, l + 54f, t + 41f, 18f, TEXT, LEFT, r - l - 64f)

        // Stat tiles
        val kd = if (d.mvp.deaths == 0) d.mvp.kills.toFloat() else d.mvp.kills.toFloat() / d.mvp.deaths
        val stats = listOf("KILLS" to "${d.mvp.kills}", "DEATHS" to "${d.mvp.deaths}", "K/D" to String.format("%.1f", kd))
        val tw = (r - l - 28f) / 3f
        val ty = t + 54f
        stats.forEachIndexed { i, s ->
            val x = l + 10f + i * (tw + 4f)
            val pop = easeBack(progress(0.8f + i * 0.12f, 0.3f))
            c.save()
            c.scale(pop, pop, x + tw * 0.5f, ty + 22f)
            c.drawRect(x, ty, x + tw, ty + 44f, fill(alpha(INK, 0.8f)))
            c.drawRect(x, ty + 41f, x + tw, ty + 44f, fill(if (i == 0) GOLD else if (i == 1) CRIMSON else ALLY))
            text(c, s.second, x + tw * 0.5f, ty + 23f, 19f, TEXT, CENTER, tw - 6f)
            text(c, s.first, x + tw * 0.5f, ty + 36f, 7.5f, MUTED, CENTER, tw - 4f)
            c.restore()
        }

        val room = b - (ty + 44f)
        if (room > 28f) {
            val wy = ty + 44f + room * 0.45f
            weaponSilhouette(c, (l + r) * 0.5f, wy, minOf(96f, room * 2.2f), d.mvpWeaponId, SILVER)
            text(c, d.mvpWeaponName, r - 10f, b - 7f, 8.5f, MUTED, RIGHT)
            if (d.bestStreak >= 2) text(c, "BEST STREAK ${d.bestStreak}", l + 10f, b - 7f, 8.5f, GOLD)
        }
        c.restore()
    }

    private fun drawExpCard(c: Canvas, l: Float, t: Float, r: Float, b: Float, d: ResultData) {
        val inT = easeOut(progress(0.65f, 0.4f))
        c.save()
        c.translate(0f, (1f - inT) * 110f)
        card(c, l, t, r, b, ALLY)

        // The bar fills from where the player started to where they ended, crossing rank-ups.
        val fillT = easeOut(progress(1.1f, 1.3f))
        val from = d.exp.totalExpAfter - d.exp.totalGained
        val now = from + Math.round(d.exp.totalGained * fillT)
        val rank = RankSystem.rankForExp(now)
        val next = RankSystem.nextRank(rank)
        val promotedNow = d.exp.promoted && rank.level > d.exp.previousRank.level
        val bx = l + 32f
        val by = t + 36f
        if (promotedNow) {
            val pulse = (age * 1.5f) % 1f
            c.drawCircle(bx, by, 20f + pulse * 14f, line(alpha(GOLD, 1f - pulse), 2.5f))
        }
        badge.render(c, bx, by, 44f, rank.insignia)
        text(c, if (promotedNow) "PROMOTED!" else rank.title, l + 60f, t + 22f, 11f, if (promotedNow) GOLD else TEXT, LEFT, r - l - 112f)
        text(c, "+${d.exp.totalGained} XP", r - 10f, t + 22f, 12f, GOLD, RIGHT)

        val x0 = l + 60f
        val x1 = r - 12f
        c.drawRect(x0, t + 31f, x1, t + 41f, fill(alpha(Color.WHITE, 0.12f)))
        val frac = RankSystem.progressFraction(now).coerceIn(0.02f, 1f)
        c.drawRect(x0, t + 31f, x0 + (x1 - x0) * frac, t + 41f, gradient(x0, t, x1, t, GOLD_DEEP, GOLD))
        val progressLabel = if (next != null) "LVL ${rank.level} · $now / ${next.minExp}" else "LVL ${rank.level} · MAX RANK"
        text(c, progressLabel, x0, t + 53f, 8.5f, MUTED)

        val chips = listOfNotNull(
            "KILLS +${d.exp.killExp}",
            "MATCH +${d.exp.completionExp}",
            if (d.exp.winBonusExp > 0) "WIN +${d.exp.winBonusExp}" else null
        )
        val cw = (r - l - 20f - (chips.size - 1) * 4f) / chips.size
        chips.forEachIndexed { i, label ->
            val pop = easeBack(progress(1.2f + i * 0.2f, 0.3f))
            val x = l + 10f + i * (cw + 4f)
            c.save()
            c.scale(pop, pop, x + cw * 0.5f, b - 13f)
            c.drawRect(x, b - 21f, x + cw, b - 6f, fill(alpha(INK, 0.85f)))
            text(c, label, x + cw * 0.5f, b - 10f, 8.5f, TEXT, CENTER, cw - 4f)
            c.restore()
        }
        c.restore()
    }

    private fun drawScoreboard(c: Canvas, l: Float, t: Float, r: Float, b: Float, d: ResultData, accent: Int) {
        val inT = easeOut(progress(0.5f, 0.4f))
        c.save()
        c.translate((1f - inT) * (r - l + 30f), 0f)
        // Buttons sit under the middle column, so the board can use the full height.
        card(c, l, t, r, b, accent)
        text(c, "SCOREBOARD", l + 10f, t + 19f, 11f, TEXT)
        text(c, "K", r - 44f, t + 19f, 9f, MUTED, RIGHT)
        text(c, "D", r - 12f, t + 19f, 9f, MUTED, RIGHT)

        val count = d.rows.size.coerceAtLeast(1)
        val rowH = minOf((b - t - 32f) / count, 30f)
        val top = d.rows.maxOfOrNull { it.kills }?.coerceAtLeast(1) ?: 1
        val size = minOf(12f, rowH * 0.58f)
        d.rows.forEachIndexed { i, row ->
            val slide = easeOut(progress(0.75f + i * 0.07f, 0.3f))
            if (slide <= 0f) return@forEachIndexed
            val y = t + 27f + i * rowH
            val x = (1f - slide) * 60f
            val team = if (row.ally) ALLY else CRIMSON
            c.drawRect(l + 6f + x, y + 1f, r - 6f, y + rowH - 1f, fill(alpha(if (row.isYou) GOLD else INK, if (row.isYou) 0.26f else 0.70f * slide)))
            // Kill bar: length shows how this player compares with the best.
            val barW = (r - l - 12f) * row.kills / top * easeOut(progress(1.0f + i * 0.07f, 0.6f))
            c.drawRect(l + 6f, y + rowH - 3.5f, l + 6f + barW, y + rowH - 1f, fill(team))
            c.drawRect(l + 6f + x, y + 1f, l + 9f + x, y + rowH - 1f, fill(team))

            val mx = l + 21f + x
            val my = y + rowH * 0.5f - 0.5f
            if (i < 3) {
                val medal = if (i == 0) GOLD else if (i == 1) SILVER else BRONZE
                c.drawCircle(mx, my, minOf(8.5f, rowH * 0.40f), fill(medal))
                text(c, "${i + 1}", mx, my + size * 0.33f, size * 0.85f, INK, CENTER)
            } else {
                text(c, "${i + 1}", mx, my + size * 0.35f, size * 0.85f, MUTED, CENTER)
            }
            val base = my + size * 0.36f
            val displayName = when {
                row.isYou && row.titleTag.isNotEmpty() -> "${row.name} [${row.titleTag}]"
                row.isYou -> "${row.name} (YOU)"
                else -> row.name
            }
            text(c, displayName, l + 36f + x, base, size, if (row.isYou) GOLD else TEXT, LEFT, r - l - 106f)
            text(c, "${row.kills}", r - 44f, base, size, TEXT, RIGHT)
            text(c, "${row.deaths}", r - 12f, base, size, MUTED, RIGHT)
        }
        c.restore()
    }

    private fun drawAwardsStrip(c: Canvas, w: Float, h: Float, side: Float, d: ResultData) {
        if (d.awards.isEmpty()) return
        val t = easeOut(progress(0.75f, 0.35f))
        val l = 14f + side + 10f
        val r = w - l
        val bot = h - (if (d.canReplay) 128f else 100f)
        val top = bot - 38f
        val gap = 5f
        val count = d.awards.size.coerceAtMost(3)
        val cw = (r - l - gap * (count - 1)) / count
        for (i in 0 until count) {
            val aw = d.awards[i]
            val x = l + i * (cw + gap)
            c.save()
            c.scale(t, t, x + cw * 0.5f, (top + bot) * 0.5f)
            c.drawRect(x, top, x + cw, bot, fill(alpha(PANEL, 0.88f)))
            c.drawRect(x, top, x + cw, top + 2.5f, fill(if (i == 0) GOLD else if (i == 1) CRIMSON else ALLY))
            text(c, aw.badge, x + cw * 0.5f, top + 13f, 8f, if (i == 0) GOLD else if (i == 1) CRIMSON else ALLY, CENTER, cw - 6f)
            text(c, aw.winnerName, x + cw * 0.5f, top + 24f, 8.5f, TEXT, CENTER, cw - 6f)
            text(c, aw.detail, x + cw * 0.5f, top + 34f, 7f, MUTED, CENTER, cw - 6f)
            c.restore()
        }
    }

    private fun drawNextMapBar(c: Canvas, w: Float, h: Float, side: Float, d: ResultData) {
        if (!d.canReplay) return
        val t = easeOut(progress(0.86f, 0.35f))
        val dy = (1f - t) * 70f
        val l = 14f + side + 10f
        val r = w - l
        val top = h - 82f + dy
        val bot = h - 56f + dy
        val maps = ArenaType.values()
        val labelW = 54f
        text(c, "NEXT MAP", l + 2f, (top + bot) * 0.5f + 3.5f, 8f, MUTED, LEFT, labelW)
        val areaL = l + labelW + 4f
        val gap = 6f
        val bw = (r - areaL - gap * (maps.size - 1)) / maps.size
        maps.forEachIndexed { i, arena ->
            val x = areaL + i * (bw + gap)
            val sel = arena == d.selectedNextMap
            c.drawRect(x, top, x + bw, bot, fill(alpha(if (sel) GOLD else PANEL, if (sel) 0.28f else 0.85f)))
            c.drawRect(x, top, x + bw, bot, line(alpha(if (sel) GOLD else TEXT, if (sel) 0.90f else 0.25f), if (sel) 1.5f else 1f))
            text(c, arena.displayName, x + bw * 0.5f, (top + bot) * 0.5f + 3.5f, 9f, if (sel) GOLD else TEXT, CENTER, bw - 8f)
            tappable(x, top, x + bw, bot, "next_map_${arena.name}") { onSelectNextMap(arena) }
        }
    }

    private fun drawCoinClaimBar(c: Canvas, w: Float, h: Float, side: Float, d: ResultData) {
        val t = easeOut(progress(0.82f, 0.35f))
        val dy = (1f - t) * 70f
        val l = 14f + side + 10f
        val r = w - l
        val top = h - (if (d.canReplay) 122f else 94f) + dy
        val bot = h - (if (d.canReplay) 86f else 58f) + dy
        val claimed = d.coinsClaimed
        val total = d.coins.total

        if (!claimed) {
            val pulse = 0.5f + 0.5f * sin(age * 6f)
            c.drawPath(plate(l, top, r, bot, 9f), gradient(l, top, r, bot, GOLD, GOLD_DEEP))
            c.drawPath(plate(l, top, r, bot, 9f), line(alpha(TEXT, 0.45f + 0.45f * pulse), 1.8f))
            val coinX = l + 20f
            val coinY = (top + bot) * 0.5f
            c.drawCircle(coinX, coinY, 8.5f, fill(INK))
            c.drawCircle(coinX, coinY, 6f, fill(GOLD))
            text(c, "C", coinX, coinY + 3f, 8.5f, INK, CENTER)
            text(c, "CLAIM +$total COINS", (l + r) * 0.5f + 6f, top + 16f, 12.5f, INK, CENTER, r - l - 44f)
            val sub = buildString {
                append("KILLS +${d.coins.killCoins}")
                if (d.coins.headshotCoins > 0) append(" · HS +${d.coins.headshotCoins}")
                if (d.coins.winBonusCoins > 0) append(" · WIN +${d.coins.winBonusCoins}")
                if (d.coins.mvpBonusCoins > 0) append(" · MVP +${d.coins.mvpBonusCoins}")
                if (d.coins.contractBonusCoins > 0) append(" · CONTRACTS +${d.coins.contractBonusCoins}")
            }
            text(c, sub, (l + r) * 0.5f + 6f, bot - 6f, 7.5f, alpha(INK, 0.85f), CENTER, r - l - 36f)
            tappable(l, top, r, bot, "claim_coins") { onClaimCoins() }
        } else {
            c.drawPath(plate(l, top, r, bot, 9f), fill(alpha(PANEL, 0.92f)))
            c.drawPath(plate(l, top, r, bot, 9f), line(alpha(GOLD, 0.55f), 1.4f))
            text(c, "✓  +$total COINS CLAIMED", (l + r) * 0.5f, (top + bot) * 0.5f + 4.5f, 12f, GOLD, CENTER, r - l - 20f)
        }
    }

    private fun drawButtons(c: Canvas, w: Float, h: Float, side: Float, d: ResultData) {
        val t = easeOut(progress(0.9f, 0.35f))
        val dy = (1f - t) * 70f
        val l = 14f + side + 10f
        val r = w - l
        val split = l + (r - l) * 0.34f
        button(c, l, h - 52f + dy, split, h - 12f + dy, "LOBBY", false, "lobby") { onLobby() }
        button(c, split + 8f, h - 52f + dy, r, h - 12f + dy, if (d.canReplay) "PLAY AGAIN" else "WAITING FOR HOST", true, "again", d.canReplay) { onPlayAgain() }
    }

    private fun drawParticles(c: Canvas, w: Float, h: Float, outcome: Outcome) {
        if (outcome == Outcome.DRAW || age < 0.5f) return
        val win = outcome == Outcome.WIN
        val colors = if (win) intArrayOf(GOLD, TEXT, ALLY, CRIMSON, Color.rgb(120, 170, 96)) else intArrayOf(CRIMSON, Color.rgb(232, 130, 60), GOLD_DEEP)
        val count = if (win) 70 else 34
        for (i in 0 until count) {
            // Cheap deterministic scatter: every piece has its own lane, speed and phase.
            val seed = (i * 0.618034f) % 1f
            val speed = 0.10f + ((i * 37) % 23) / 160f
            val fall = ((age - 0.5f) * speed + (i * 0.2929f) % 1f) % 1f
            val x = seed * w + sin(age * 2f + i) * 9f
            val y = if (win) fall * (h + 20f) - 10f else h + 10f - fall * (h * 0.8f)
            val fade = ((age - 0.5f) / 0.4f).coerceIn(0f, 1f) * (if (win) 0.9f else 1f - fall)
            val color = alpha(colors[i % colors.size], fade)
            if (win) {
                c.save()
                c.rotate(age * 160f + i * 47f, x, y)
                c.drawRect(x - 3f, y - 1.6f, x + 3f, y + 1.6f, fill(color))
                c.restore()
            } else {
                c.drawCircle(x, y, 1.2f + (i % 3) * 0.6f, fill(color))
            }
        }
    }
}
