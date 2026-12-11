package com.xcluice.dieforwin.game

import kotlin.random.Random

enum class ChallengeKind(val label: String) {
    KILLS("GET %d KILLS"),
    HEADSHOTS("LAND %d HEADSHOTS"),
    WINS("WIN %d MATCH"),
    MATCHES("FINISH %d MATCHES"),
    STREAK("REACH A %d KILL STREAK")
}

data class DailyChallenge(val kind: ChallengeKind, val target: Int, val reward: Int) {
    val title: String get() = kind.label.format(target)
}

/** Three challenges a day, the same for everyone on a given day. */
object DailyChallenges {
    private val pool = listOf(
        DailyChallenge(ChallengeKind.KILLS, 10, 40),
        DailyChallenge(ChallengeKind.KILLS, 25, 90),
        DailyChallenge(ChallengeKind.HEADSHOTS, 3, 45),
        DailyChallenge(ChallengeKind.HEADSHOTS, 8, 100),
        DailyChallenge(ChallengeKind.WINS, 1, 60),
        DailyChallenge(ChallengeKind.MATCHES, 2, 35),
        DailyChallenge(ChallengeKind.STREAK, 3, 55),
        DailyChallenge(ChallengeKind.STREAK, 5, 110)
    )

    fun forDay(day: Long): List<DailyChallenge> {
        val rng = Random(day * 7919L + 13)
        val picked = ArrayList<DailyChallenge>()
        for (c in pool.shuffled(rng)) {
            if (picked.none { it.kind == c.kind }) picked.add(c)
            if (picked.size == 3) break
        }
        return picked
    }

    /** New total after a finished match. Streaks keep the best value; the rest add up. */
    fun advance(c: DailyChallenge, before: Int, kills: Int, headshots: Int, won: Boolean, bestStreak: Int): Int = when (c.kind) {
        ChallengeKind.KILLS -> before + kills
        ChallengeKind.HEADSHOTS -> before + headshots
        ChallengeKind.WINS -> before + if (won) 1 else 0
        ChallengeKind.MATCHES -> before + 1
        ChallengeKind.STREAK -> maxOf(before, bestStreak)
    }.coerceAtMost(c.target)
}

/** Live mid-match mini-contracts that pop instant reward banners as soon as they complete. */
enum class LiveContractKind(val label: String) {
    KILLS("GET %d KILLS"),
    HEADSHOTS("LAND %d HEADSHOTS"),
    STREAK("REACH A %d STREAK"),
    PISTOL_KILLS("GET %d PISTOL KILLS"),
    CLOSE_KILLS("GET %d CLOSE-RANGE KILLS")
}

data class LiveContract(
    val kind: LiveContractKind,
    val target: Int,
    val coinReward: Int,
    val xpReward: Int
) {
    val title: String get() = kind.label.format(target)
}

data class LiveContractState(
    val contract: LiveContract,
    var progress: Int = 0,
    var completed: Boolean = false
)

object LiveContracts {
    private val pool = listOf(
        LiveContract(LiveContractKind.KILLS, 5, 25, 40),
        LiveContract(LiveContractKind.HEADSHOTS, 2, 35, 55),
        LiveContract(LiveContractKind.STREAK, 3, 40, 65),
        LiveContract(LiveContractKind.PISTOL_KILLS, 2, 35, 50),
        LiveContract(LiveContractKind.CLOSE_KILLS, 3, 30, 45)
    )

    fun rollForMatch(seed: Long): List<LiveContractState> {
        val rng = Random(seed)
        return pool.shuffled(rng).take(3).map { LiveContractState(it) }
    }
}

/** Rifle from the start; the other primaries come with rank. */
object WeaponUnlocks {
    fun requiredLevel(w: WeaponType): Int = when (w) {
        WeaponType.SHOTGUN -> 2
        WeaponType.SNIPER -> 3
        else -> 1
    }

    fun isUnlocked(w: WeaponType, rankLevel: Int) = rankLevel >= requiredLevel(w)
}
