package com.xcluice.dieforwin.game

enum class InsigniaKind {
    CHEVRON_1, CHEVRON_1_ROCKER_1, CHEVRON_2, CHEVRON_3,
    CHEVRON_3_ROCKER_1, CHEVRON_3_ROCKER_2, CHEVRON_3_ROCKER_3,
    FIRST_SERGEANT, SERGEANT_MAJOR,
    WARRANT_1, WARRANT_2,
    LT_2ND, LT_1ST, CAPTAIN,
    MAJOR_LEAF, LTC_LEAF, COLONEL_EAGLE,
    STAR_1, STAR_2, STAR_3, STAR_4, STAR_5_RING, COMMANDER_CROWN
}

data class MilitaryRank(
    val level: Int,
    val title: String,
    val abbr: String,
    val minExp: Int,
    val insignia: InsigniaKind
)

data class MatchExpResult(
    val killExp: Int,
    val completionExp: Int,
    val winBonusExp: Int,
    val totalGained: Int,
    val previousRank: MilitaryRank,
    val newRank: MilitaryRank,
    val totalExpAfter: Int
) {
    val promoted: Boolean get() = newRank.level > previousRank.level
}

/**
 * Mini Militia: Doodle Army 2 (DA2) military rank progression system.
 * 23 authentic ranks from Private (Lvl 1) to Commander in Chief (Lvl 23),
 * using DA2 EXP rules: +1 EXP per kill, +10 EXP per completed match, +5 EXP win bonus.
 */
object RankSystem {
    const val EXP_PER_KILL = 1
    const val EXP_MATCH_COMPLETE = 10
    const val EXP_WIN_BONUS = 5

    val RANKS: List<MilitaryRank> = listOf(
        MilitaryRank(1, "PRIVATE", "PVT", 0, InsigniaKind.CHEVRON_1),
        MilitaryRank(2, "PRIVATE FIRST CLASS", "PFC", 20, InsigniaKind.CHEVRON_1_ROCKER_1),
        MilitaryRank(3, "CORPORAL", "CPL", 50, InsigniaKind.CHEVRON_2),
        MilitaryRank(4, "SERGEANT", "SGT", 95, InsigniaKind.CHEVRON_3),
        MilitaryRank(5, "STAFF SERGEANT", "SSG", 155, InsigniaKind.CHEVRON_3_ROCKER_1),
        MilitaryRank(6, "SERGEANT FIRST CLASS", "SFC", 230, InsigniaKind.CHEVRON_3_ROCKER_2),
        MilitaryRank(7, "MASTER SERGEANT", "MSG", 320, InsigniaKind.CHEVRON_3_ROCKER_3),
        MilitaryRank(8, "FIRST SERGEANT", "1SG", 430, InsigniaKind.FIRST_SERGEANT),
        MilitaryRank(9, "SERGEANT MAJOR", "SGM", 560, InsigniaKind.SERGEANT_MAJOR),
        MilitaryRank(10, "WARRANT OFFICER", "WO", 710, InsigniaKind.WARRANT_1),
        MilitaryRank(11, "CHIEF WARRANT OFFICER", "CWO", 890, InsigniaKind.WARRANT_2),
        MilitaryRank(12, "2ND LIEUTENANT", "2LT", 1100, InsigniaKind.LT_2ND),
        MilitaryRank(13, "1ST LIEUTENANT", "1LT", 1350, InsigniaKind.LT_1ST),
        MilitaryRank(14, "CAPTAIN", "CPT", 1650, InsigniaKind.CAPTAIN),
        MilitaryRank(15, "MAJOR", "MAJ", 2000, InsigniaKind.MAJOR_LEAF),
        MilitaryRank(16, "LIEUTENANT COLONEL", "LTC", 2420, InsigniaKind.LTC_LEAF),
        MilitaryRank(17, "COLONEL", "COL", 2920, InsigniaKind.COLONEL_EAGLE),
        MilitaryRank(18, "BRIGADIER GENERAL", "BG", 3520, InsigniaKind.STAR_1),
        MilitaryRank(19, "MAJOR GENERAL", "MG", 4220, InsigniaKind.STAR_2),
        MilitaryRank(20, "LIEUTENANT GENERAL", "LTG", 5050, InsigniaKind.STAR_3),
        MilitaryRank(21, "GENERAL", "GEN", 6050, InsigniaKind.STAR_4),
        MilitaryRank(22, "GENERAL OF THE ARMY", "GA", 7250, InsigniaKind.STAR_5_RING),
        MilitaryRank(23, "COMMANDER IN CHIEF", "CIC", 8750, InsigniaKind.COMMANDER_CROWN)
    )

    fun rankForExp(exp: Int): MilitaryRank {
        val safe = exp.coerceAtLeast(0)
        var current = RANKS.first()
        for (r in RANKS) {
            if (safe >= r.minExp) current = r else break
        }
        return current
    }

    fun nextRank(current: MilitaryRank): MilitaryRank? =
        RANKS.firstOrNull { it.level == current.level + 1 }

    /** Progress fraction [0f..1f] within the current rank tier. */
    fun progressFraction(exp: Int): Float {
        val cur = rankForExp(exp)
        val nxt = nextRank(cur) ?: return 1f
        val span = (nxt.minExp - cur.minExp).coerceAtLeast(1)
        return ((exp - cur.minExp).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    fun calculateMatchExp(prevExp: Int, kills: Int, won: Boolean): MatchExpResult {
        val kExp = kills.coerceAtLeast(0) * EXP_PER_KILL
        val cExp = EXP_MATCH_COMPLETE
        val wExp = if (won) EXP_WIN_BONUS else 0
        val gained = kExp + cExp + wExp
        val before = rankForExp(prevExp)
        val afterTotal = prevExp.coerceAtLeast(0) + gained
        val after = rankForExp(afterTotal)
        return MatchExpResult(kExp, cExp, wExp, gained, before, after, afterTotal)
    }
}
