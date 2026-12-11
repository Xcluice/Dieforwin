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

/**
 * Procedural weapon mastery camos unlocked by career kills (0 KB extra asset cost — pure shader uniforms).
 */
enum class WeaponCamo(
    val id: String,
    val displayName: String,
    val unlockKills: Int,
    val tintR: Float,
    val tintG: Float,
    val tintB: Float,
    val metallic: Float,
    val roughness: Float,
    val swatchColor: Int
) {
    STANDARD(
        "standard", "STANDARD", 0,
        1.15f, 1.14f, 1.12f, 0.86f, 0.25f, 0xFF6B7280.toInt()
    ),
    URBAN(
        "urban", "URBAN SLATE", 10,
        0.88f, 0.96f, 1.12f, 0.78f, 0.34f, 0xFF64748B.toInt()
    ),
    ARCTIC(
        "arctic", "ARCTIC FROST", 25,
        1.32f, 1.40f, 1.48f, 0.70f, 0.26f, 0xFFCBD5E1.toInt()
    ),
    CRIMSON(
        "crimson", "CRIMSON RED", 50,
        1.55f, 0.56f, 0.50f, 0.86f, 0.22f, 0xFFDC2626.toInt()
    ),
    CARBON(
        "carbon", "CARBON STEALTH", 80,
        0.46f, 0.48f, 0.54f, 0.90f, 0.20f, 0xFF27272A.toInt()
    ),
    GOLD(
        "gold", "PRESTIGE GOLD", 120,
        1.68f, 1.32f, 0.44f, 0.96f, 0.16f, 0xFFEAB308.toInt()
    ),
    OBSIDIAN(
        "obsidian", "OBSIDIAN", 200,
        0.58f, 0.42f, 0.86f, 0.95f, 0.14f, 0xFF6D28D9.toInt()
    );

    fun isUnlocked(careerKills: Int): Boolean = careerKills >= unlockKills

    companion object {
        fun byId(id: String?): WeaponCamo = values().firstOrNull { it.id == id } ?: STANDARD
    }
}

/**
 * Unlockable calling-card titles displayed in Operator, LAN Lobby, and Match Results.
 */
enum class PlayerTitle(
    val id: String,
    val label: String,
    val requirement: String
) {
    ROOKIE("rookie", "ROOKIE", "DEFAULT TITLE"),
    ONE_TAP("one_tap", "ONE-TAP", "10 CAREER HEADSHOTS"),
    NUKETOWN_DEMON("nuketown_demon", "NUKETOWN DEMON", "3 MATCH WINS"),
    UNSTOPPABLE("unstoppable", "UNSTOPPABLE", "5+ KILL STREAK"),
    VETERAN("veteran", "VETERAN", "75 CAREER KILLS"),
    GOLD_MASTER("gold_master", "GOLD MASTER", "200 CAREER KILLS");

    fun isUnlocked(careerKills: Int, careerHeadshots: Int, careerWins: Int, bestStreak: Int): Boolean = when (this) {
        ROOKIE -> true
        ONE_TAP -> careerHeadshots >= 10
        NUKETOWN_DEMON -> careerWins >= 3
        UNSTOPPABLE -> bestStreak >= 5
        VETERAN -> careerKills >= 75
        GOLD_MASTER -> careerKills >= 200
    }

    companion object {
        fun byId(id: String?): PlayerTitle = values().firstOrNull { it.id == id } ?: ROOKIE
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
    val mvpBonusCoins: Int,
    val contractBonusCoins: Int = 0
) {
    val total: Int get() = killCoins + headshotCoins + completionCoins + winBonusCoins + mvpBonusCoins + contractBonusCoins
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
        isMvp: Boolean,
        contractBonusCoins: Int = 0
    ): MatchCoinReward = MatchCoinReward(
        killCoins = kills.coerceAtLeast(0) * COINS_PER_KILL,
        headshotCoins = headshots.coerceAtLeast(0) * COINS_PER_HEADSHOT,
        completionCoins = COINS_MATCH_COMPLETE,
        winBonusCoins = if (won) COINS_WIN_BONUS else 0,
        mvpBonusCoins = if (isMvp) COINS_MVP_BONUS else 0,
        contractBonusCoins = contractBonusCoins.coerceAtLeast(0)
    )
}
