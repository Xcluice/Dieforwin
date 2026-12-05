package com.xcluice.dieforwin.game

enum class OperatorSkin(
    val id: String,
    val displayName: String,
    val roleTag: String,
    val cost: Int,
    val tintR: Float,
    val tintG: Float,
    val tintB: Float,
    val swatchColor: Int
) {
    RANGER(
        "ranger", "RANGER", "TACTICAL OLIVE", 0,
        0.44f, 0.46f, 0.34f, 0xFF707657.toInt()
    ),
    SHADOW(
        "shadow", "SHADOW", "OBSIDIAN STEALTH", 150,
        0.20f, 0.22f, 0.27f, 0xFF363C4A.toInt()
    ),
    DESERT_FOX(
        "desert_fox", "DESERT FOX", "COYOTE RECON", 200,
        0.68f, 0.56f, 0.36f, 0xFFB2915C.toInt()
    ),
    FROST(
        "frost", "FROST", "ARCTIC SPEC-OPS", 300,
        0.78f, 0.85f, 0.92f, 0xFFB8D2E8.toInt()
    ),
    CRIMSON(
        "crimson", "CRIMSON", "RED VANGUARD", 400,
        0.76f, 0.23f, 0.21f, 0xFFC63E38.toInt()
    ),
    GOLD_VIPER(
        "gold_viper", "GOLD VIPER", "PRESTIGE GOLD", 600,
        0.88f, 0.72f, 0.24f, 0xFFECBE38.toInt()
    );

    companion object {
        fun byId(id: String?): OperatorSkin = values().firstOrNull { it.id == id } ?: RANGER
    }
}

enum class TacticalAbility(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val summary: String,
    val cost: Int,
    val chargeSec: Float,
    val killBoostSec: Float,
    val durationSec: Float,
    val accentColor: Int
) {
    UAV_RECON(
        "uav", "UAV RECON", "UAV",
        "20s radar sweep revealing all enemies on minimap",
        0, 28f, 7f, 20f, 0xFFF0C034.toInt()
    ),
    OVERDRIVE(
        "overdrive", "OVERDRIVE", "STIM",
        "+45 HP burst, 1.45x sprint speed & 2x reload speed",
        120, 22f, 5f, 7f, 0xFF38BDF8.toInt()
    ),
    THERMAL_PULSE(
        "thermal", "THERMAL PULSE", "PULSE",
        "Pinpoints every enemy through walls for 8 seconds",
        200, 26f, 5.5f, 8f, 0xFFEB5248.toInt()
    ),
    AEGIS_SHIELD(
        "aegis", "AEGIS SHIELD", "SHIELD",
        "Energy armor cuts incoming damage by 65% for 8s",
        260, 28f, 6f, 8f, 0xFFF5C836.toInt()
    ),
    BLINK_DASH(
        "blink", "BLINK DASH", "DASH",
        "Instant phase-dash burst, 0.5s dodge & full reload",
        320, 14f, 4f, 0.5f, 0xFFA855F7.toInt()
    ),
    ORBITAL_STRIKE(
        "strike", "ORBITAL STRIKE", "STRIKE",
        "Calls precision airstrike bombs on nearest 4 foes",
        450, 45f, 9f, 1.5f, 0xFFF97316.toInt()
    );

    companion object {
        fun byId(id: String?): TacticalAbility = values().firstOrNull { it.id == id } ?: UAV_RECON
    }
}

data class MatchCoinReward(
    val killCoins: Int,
    val headshotCoins: Int,
    val completionCoins: Int,
    val winBonusCoins: Int,
    val mvpBonusCoins: Int
) {
    val total: Int get() = killCoins + headshotCoins + completionCoins + winBonusCoins + mvpBonusCoins
}

object CoinEconomy {
    const val COINS_PER_KILL = 10
    const val COINS_PER_HEADSHOT = 5
    const val COINS_MATCH_COMPLETE = 25
    const val COINS_WIN_BONUS = 50
    const val COINS_MVP_BONUS = 30

    fun calculateMatchReward(
        kills: Int,
        headshots: Int,
        won: Boolean,
        isMvp: Boolean
    ): MatchCoinReward = MatchCoinReward(
        killCoins = kills.coerceAtLeast(0) * COINS_PER_KILL,
        headshotCoins = headshots.coerceAtLeast(0) * COINS_PER_HEADSHOT,
        completionCoins = COINS_MATCH_COMPLETE,
        winBonusCoins = if (won) COINS_WIN_BONUS else 0,
        mvpBonusCoins = if (isMvp) COINS_MVP_BONUS else 0
    )
}
