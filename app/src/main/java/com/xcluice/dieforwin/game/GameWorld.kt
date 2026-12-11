package com.xcluice.dieforwin.game

import com.xcluice.dieforwin.engine.MathUtil
import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.engine.Vec3
import com.xcluice.dieforwin.net.NetTracerEvent
import com.xcluice.dieforwin.net.RemoteSoldierSnapshot
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.*
import kotlin.random.Random

enum class Difficulty(val label: String, val botAccuracy: Float, val botReaction: Float, val botFireRateScale: Float) {
    RECRUIT("RECRUIT", 0.085f, 0.55f, 1.45f),
    VETERAN("VETERAN", 0.022f, 0.16f, 0.95f),
    COMMANDO("COMMANDO", 0.009f, 0.07f, 0.78f),
    /** Bots scale with the player's career rank; the numbers here are only a fallback. */
    AUTO("AUTO", 0.060f, 0.40f, 1.25f)
}

/** How well bots fight: aim spread (lower is deadlier), reaction time and fire-rate scale. */
data class BotSkill(val accuracy: Float, val reaction: Float, val fireRateScale: Float) {
    /** 0 = harmless, 1 = hardest. Drives the threat meter in Settings. */
    val threat: Float get() = ((0.100f - accuracy) / (0.100f - 0.018f)).coerceIn(0f, 1f)

    companion object {
        fun forRank(level: Int): BotSkill {
            val maxLevel = RankSystem.RANKS.size
            // Eased so the early, quickly-earned ranks already feel a step up.
            val t = ((level.coerceIn(1, maxLevel) - 1f) / (maxLevel - 1f)).pow(0.7f)
            return BotSkill(
                MathUtil.lerp(0.100f, 0.018f, t),
                MathUtil.lerp(0.65f, 0.13f, t),
                MathUtil.lerp(1.60f, 0.88f, t)
            )
        }

        fun of(difficulty: Difficulty, rankLevel: Int): BotSkill =
            if (difficulty == Difficulty.AUTO) forRank(rankLevel)
            else BotSkill(difficulty.botAccuracy, difficulty.botReaction, difficulty.botFireRateScale)
    }
}

enum class MatchPhase {
    MENU, PLAYING, PAUSED, MATCH_OVER
}

enum class GameMode(val label: String, val shortLabel: String) {
    TDM("TEAM DEATHMATCH", "TDM"),
    FFA("FREE FOR ALL", "FFA")
}

/** Team Deathmatch ends as soon as one team reaches this many kills (or when the clock runs out). */
const val TDM_SCORE_LIMIT = 30

data class SoldierEntity(
    val id: Int,
    var name: String,
    val isPlayer: Boolean,
    val isRemoteHuman: Boolean = false,
    var tintR: Float, var tintG: Float, var tintB: Float,
    val pos: Vec3 = Vec3(),
    val vel: Vec3 = Vec3(),
    var yaw: Float = 0f,
    var pitch: Float = 0f,
    var hp: Float = 100f,
    var maxHp: Float = 100f,
    var alive: Boolean = true,
    var respawnTimer: Float = 0f,
    var onGround: Boolean = true,
    var crouching: Boolean = false,
    var aiming: Boolean = false,
    var walkCycle: Float = 0f,
    var fireCooldown: Float = 0f,
    var reloadTimer: Float = 0f,
    var meleeCooldown: Float = 0f,
    var meleeAnim: Float = 0f,
    var hitFlash: Float = 0f,
    var muzzleFlash: Float = 0f,
    var timeSinceDamaged: Float = 10f,
    var grenades: Int = 3,
    var kills: Int = 0,
    var deaths: Int = 0,
    var activeSlot: Int = 0,
    val slots: Array<WeaponSlot> = arrayOf(WeaponSlot(WeaponType.RIFLE), WeaponSlot(WeaponType.PISTOL)),
    var aiTargetWaypoint: Int = 0,
    var aiStrafeDir: Float = 1f,
    var aiStrafeTimer: Float = 1.5f,
    var aiReactTimer: Float = 0f,
    var aiGrenadeCooldown: Float = 6f,
    var aiTargetId: Int = -1,
    var aiBurstLeft: Int = 4,
    var aiBurstPause: Float = 0f,
    var aiCoverWp: Int = -1,
    var aiCoverTimer: Float = 0f,
    val netPos: Vec3 = Vec3(),
    var netVelX: Float = 0f,
    var netVelZ: Float = 0f,
    var netExtrapTimer: Float = 0f,
    var netYaw: Float = 0f,
    var netPitch: Float = 0f,
    var netPosInit: Boolean = false,
    val netHist: Array<NetStateSample> = Array(8) { NetStateSample() },
    var netHistCount: Int = 0,
    var netHistHead: Int = 0,
    var lastFireSeq: Int = 0,
    var lastMeleeSeq: Int = 0,
    var lastGrenadeSeq: Int = 0,
    var lastReloadSeq: Int = 0,
    var lastPickupSeq: Int = 0,
    var lastStrikeSeq: Int = 0,
    var spawnProtectTimer: Float = 0f,
    var aiStuckTimer: Float = 0f,
    var aiLastX: Float = 0f,
    var aiLastZ: Float = 0f,
    var hitSeq: Int = 0,
    var killSeq: Int = 0,
    var chosenPrimary: WeaponType = WeaponType.RIFLE,
    var sprinting: Boolean = false,
    var slideTimer: Float = 0f,
    var adsAmount: Float = 0f,
    var bloom: Float = 0f,
    var recoilDebt: Float = 0f,
    /** While above zero the soldier shows on enemy minimaps (they fired recently). */
    var revealTimer: Float = 0f,
    var team: Int = 0,
    /** Kills since the last death, tracked by the host for joined players' airstrikes. */
    var lifeStreak: Int = 0,
    var strikeReady: Boolean = false,
    var lastAbilityStrikeMs: Long = 0L
) {
    val activeWeapon: WeaponSlot get() = slots[activeSlot]
    val eyeHeight: Float get() = if (crouching) 1.12f else 1.56f
    val hitboxHeight: Float get() = if (crouching) 1.25f else 1.80f
}

class BulletTracer {
    val start = Vec3()
    val end = Vec3()
    var life = 0f
    var maxLife = 0.085f
    var isPlayer = false
}

class TracerPool(val capacity: Int = 96) {
    val items = Array(capacity) { BulletTracer() }
    private var cursor = 0

    fun spawn(start: Vec3, end: Vec3, life: Float, isPlayer: Boolean) {
        val t = items[cursor]
        cursor = (cursor + 1) % capacity
        t.start.set(start)
        t.end.set(end)
        t.life = life
        t.maxLife = life
        t.isPlayer = isPlayer
    }

    fun update(dt: Float) {
        for (t in items) if (t.life > 0f) t.life -= dt
    }

    fun clear() {
        for (t in items) t.life = 0f
    }
}

private class PendingRemote(
    val x: Float, val y: Float, val z: Float,
    val yaw: Float, val pitch: Float,
    val crouching: Boolean, val aiming: Boolean,
    val weaponId: Int,
    val fireSeq: Int, val meleeSeq: Int, val grenadeSeq: Int,
    val reloadSeq: Int, val pickupSeq: Int, val slot: Int,
    val strikeSeq: Int
)

data class LiveGrenade(
    val ownerId: Int,
    val pos: Vec3,
    val vel: Vec3,
    var fuse: Float = 2.0f,
    val isAirstrike: Boolean = false
)

data class ExplosionFx(
    val pos: Vec3,
    var life: Float = 0.45f,
    val maxLife: Float = 0.45f,
    val radius: Float = 5.5f
)

data class NetStateSample(
    var timeNs: Long = 0L,
    var x: Float = 0f,
    var y: Float = 0f,
    var z: Float = 0f,
    var yaw: Float = 0f,
    var pitch: Float = 0f,
    var vx: Float = 0f,
    var vz: Float = 0f
)

data class BloodFx(
    val pos: Vec3,
    val vel: Vec3,
    var life: Float = 0.28f,
    val maxLife: Float = 0.28f,
    val size: Float = 0.14f
)

data class ShellCasing(
    val pos: Vec3,
    val vel: Vec3,
    var rotDeg: Float = 0f,
    var rotVel: Float = 540f,
    var life: Float = 1.4f,
    val maxLife: Float = 1.4f
)

data class ImpactSpark(
    val pos: Vec3,
    val vel: Vec3,
    var life: Float = 0.22f,
    val maxLife: Float = 0.22f
)

data class ImpactDecal(
    val pos: Vec3,
    var life: Float = 14.0f,
    val maxLife: Float = 14.0f,
    val size: Float = 0.13f
)

data class SmokePuff(
    val pos: Vec3,
    val vel: Vec3,
    var life: Float = 3.2f,
    val maxLife: Float = 3.2f,
    val startRadius: Float = 0.45f,
    val endRadius: Float = 2.35f
)

val QUICK_CHAT_MESSAGES = arrayOf(
    "ENEMY SPOTTED!",
    "NEED BACKUP!",
    "FOLLOW ME!",
    "TAKING FIRE!",
    "NICE SHOT!",
    "REGROUP!"
)

data class KillFeedEntry(val text: String, var timer: Float = 4.5f, val highlight: Boolean = false)

class KillFeedBuffer(private val maxSize: Int = 6) {
    private val entries = ArrayList<KillFeedEntry>(maxSize)

    @Synchronized
    fun push(text: String, timer: Float, highlight: Boolean) {
        entries.add(0, KillFeedEntry(text, timer, highlight))
        while (entries.size > maxSize) entries.removeAt(entries.lastIndex)
    }

    @Synchronized
    fun replaceAll(lines: List<String>, playerName: String) {
        entries.clear()
        for (txt in lines) {
            if (entries.size >= maxSize) break
            val hi = playerName.isNotEmpty() && (
                txt.startsWith("$playerName ") ||
                txt.endsWith(" $playerName") ||
                txt.startsWith("$playerName JOINED ") ||
                txt == "$playerName LEFT"
            )
            entries.add(KillFeedEntry(txt, 4.0f, hi))
        }
    }

    @Synchronized
    fun update(dt: Float) {
        var i = entries.size - 1
        while (i >= 0) {
            entries[i].timer -= dt
            if (entries[i].timer <= 0f) entries.removeAt(i)
            i--
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    @Synchronized
    fun snapshot(): List<KillFeedEntry> = ArrayList(entries)
}

class InputState {
    @Volatile var moveX = 0f
    @Volatile var moveY = 0f
    @Volatile var firing = false
    @Volatile var aiming = false
    @Volatile var crouching = false
    @Volatile var jumpRequested = false
    @Volatile var reloadRequested = false
    @Volatile var swapRequested = false
    @Volatile var grenadeRequested = false
    @Volatile var meleeRequested = false
    @Volatile var pickupRequested = false
    @Volatile var streakRequested = false
    /** CODM sprint lock: keeps sprinting forward with the thumb off the joystick. */
    @Volatile var sprintLock = false

    fun clearAll() {
        sprintLock = false
        moveX = 0f
        moveY = 0f
        firing = false
        aiming = false
        crouching = false
        jumpRequested = false
        reloadRequested = false
        swapRequested = false
        grenadeRequested = false
        meleeRequested = false
        pickupRequested = false
        streakRequested = false
    }

    fun clearOneShots() {
        jumpRequested = false
        reloadRequested = false
        swapRequested = false
        grenadeRequested = false
        meleeRequested = false
        pickupRequested = false
        streakRequested = false
    }

    private var pendingYaw = 0f
    private var pendingPitch = 0f

    @Synchronized
    fun addLookDelta(dx: Float, dy: Float) {
        pendingYaw += dx
        pendingPitch += dy
    }

    @Synchronized
    fun consumeLookDelta(): Pair<Float, Float> {
        val p = Pair(pendingYaw, pendingPitch)
        pendingYaw = 0f
        pendingPitch = 0f
        return p
    }
}

const val ALPHA_SEATS = 3

data class DamagePopup(
    val pos: Vec3,
    val amount: Int,
    val headshot: Boolean,
    val kill: Boolean,
    var life: Float = 0.72f,
    val maxLife: Float = 0.72f
)

class GameWorld(val map: OutpostMap, val sound: SoundEngine) {
    private companion object {
        const val SLIDE_SEC = 0.65f
        const val SPRINT_OUT_SEC = 0.16f
        const val ADS_SEC = 0.18f
        const val UAV_SEC = 20f
    }

    val input = InputState()
    val soldiers = CopyOnWriteArrayList<SoldierEntity>()
    val tracers = TracerPool()
    private val pendingOps = ConcurrentLinkedQueue<() -> Unit>()
    private val pendingRemote = HashMap<Int, PendingRemote>()
    private val pendingSnapshot = AtomicReference<(() -> Unit)?>(null)
    private val remoteLastNs = HashMap<Int, Long>()
    val grenades = CopyOnWriteArrayList<LiveGrenade>()
    val explosions = CopyOnWriteArrayList<ExplosionFx>()
    val bloodFx = CopyOnWriteArrayList<BloodFx>()
    val shellCasings = CopyOnWriteArrayList<ShellCasing>()
    val impactSparks = CopyOnWriteArrayList<ImpactSpark>()
    val impactDecals = CopyOnWriteArrayList<ImpactDecal>()
    val smokePuffs = CopyOnWriteArrayList<SmokePuff>()
    val killFeed = KillFeedBuffer(6)

    @Volatile var phase: MatchPhase = MatchPhase.MENU
    @Volatile var gameMode: GameMode = GameMode.FFA
    @Volatile var teamAlphaScore: Int = 0
    @Volatile var teamBravoScore: Int = 0
    @Volatile var matchIntroTimer: Float = 0f
    private var lastIntroSec: Int = -1
    private var firstBloodClaimed: Boolean = false
    private var mvpOrbitAngle: Float = 0f
    private val netTracerLog = CopyOnWriteArrayList<NetTracerEvent>()
    private var nextNetTracerSeq: Int = 1
    private var lastClientTracerSeq: Int = 0
    @Volatile var difficulty: Difficulty = Difficulty.VETERAN
    /** Career rank level of the local player (the host in LAN), used by [Difficulty.AUTO]. */
    @Volatile var playerRankLevel: Int = 1
    val botSkill: BotSkill get() = BotSkill.of(difficulty, playerRankLevel)
    @Volatile var matchDurationSec: Float = 180f
    @Volatile var matchTimeRemaining: Float = 180f
    @Volatile var winnerName: String = ""
    @Volatile var isLanClientMode: Boolean = false
    @Volatile var isLanHostMode: Boolean = false
    @Volatile var lanBannerText: String = ""
    @Volatile var lanPingMs: Int = -1
    @Volatile var lanWeakConnection: Boolean = false
    @Volatile var finalKillSlowMoTimer: Float = 0f
    @Volatile var radioPingSender: String = ""
    @Volatile var radioPingText: String = ""
    @Volatile var radioPingTimer: Float = 0f
    val netLock = Any()
    @Volatile var nearbyWeaponPickup: PickupSpawn? = null
    @Volatile var onClientNetAction: (() -> Unit)? = null
    @Volatile var onHostNetTick: ((Float) -> Unit)? = null
    @Volatile var onClientNetTick: ((Float) -> Unit)? = null

    @Volatile var currentStreak: Int = 0
    @Volatile var bestStreak: Int = 0
    @Volatile var multiKillCount: Int = 0
    private var multiKillWindow: Float = 0f
    // Scorestreaks: UAV at 3 kills in one life, airstrike at 5.
    @Volatile var uavReady: Boolean = false
    @Volatile var airstrikeReady: Boolean = false
    @Volatile var uavTimer: Float = 0f
    // Operator customization & active tactical ability (charges over time + accelerates on kills)
    @Volatile var playerCallsign: String = "YOU"
    @Volatile var selectedSkin: OperatorSkin = OperatorSkin.RANGER
    @Volatile var equippedWeaponCamo: WeaponCamo = WeaponCamo.STANDARD
    @Volatile var playerTitle: PlayerTitle = PlayerTitle.ROOKIE
    val damagePopups = ArrayList<DamagePopup>()
    val rivalryKillsAgainst = HashMap<Int, Int>()
    val rivalryDeathsTo = HashMap<Int, Int>()
    private var lastKillerId: Int = -1
    @Volatile var rivalryBannerText: String = ""
    @Volatile var rivalryBannerTimer: Float = 0f
    val liveContracts = ArrayList<LiveContractState>()
    @Volatile var contractBannerText: String = ""
    @Volatile var contractBannerSub: String = ""
    @Volatile var contractBannerTimer: Float = 0f
    @Volatile var contractCoinsEarned: Int = 0
    @Volatile var contractXpEarned: Int = 0
    val soldierHeadshots = HashMap<Int, Int>()
    val soldierDamageDealt = HashMap<Int, Int>()
    val soldierBestStreak = HashMap<Int, Int>()
    @Volatile var operatorPreviewMode: Boolean = false
    @Volatile var equippedAbility: TacticalAbility = TacticalAbility.UAV_RECON
    @Volatile var abilityCharge: Float = 0f
    @Volatile var overdriveTimer: Float = 0f
    @Volatile var thermalPulseTimer: Float = 0f
    @Volatile var aegisShieldTimer: Float = 0f
    @Volatile var blinkInvulnTimer: Float = 0f
    @Volatile var playerHeadshots: Int = 0
    /** Direction of the last hit relative to where the player looks (0 = ahead, positive = right). */
    @Volatile var damageDirAngle: Float = 0f
    @Volatile var damageDirTimer: Float = 0f
    /** Counts up after each kill, for the HUD medal animation. */
    @Volatile var killMedalAge: Float = 10f
    @Volatile var calloutTitle: String = ""
    @Volatile var calloutSub: String = ""
    @Volatile var calloutTimer: Float = 0f
    @Volatile var calloutAccent: Int = 0
    @Volatile var hitPopupText: String = ""
    @Volatile var hitPopupTimer: Float = 0f
    @Volatile var hitPopupIsHeadshot: Boolean = false
    @Volatile var hitMarkerHeadshot: Boolean = false
    private var wasPlayerLeading: Boolean = false
    private var announcedFinal30: Boolean = false
    private var lastCountdownSec: Int = -1

    @Volatile var preferredPrimary: WeaponType = WeaponType.RIFLE
    @Volatile var lanLobbyHumans: Int = 1
    @Volatile var netFireSeq = 0
    @Volatile var netFireYaw = 0f
    @Volatile var netFirePitch = 0f
    @Volatile var netMeleeSeq = 0
    @Volatile var netGrenadeSeq = 0
    @Volatile var netReloadSeq = 0
    @Volatile var netPickupSeq = 0
    @Volatile var netStrikeSeq = 0
    /** Client: ignore the host's "strike ready" briefly after asking for one. */
    private var strikeRequestHoldoff = 0f
    /** Client: prevent in-flight pre-swap snapshots from overwriting the newly selected slot. */
    private var weaponSwapHoldoff = 0f
    /** Client: prevent in-flight pre-shot snapshots from bouncing ammo back up. */
    private var ammoSyncHoldoff = 0f
    /** LAN client: adopt the host's spawn position and weapon on the next snapshot that includes us. */
    private var needsHostSync = false
    private var lastClientExplosionCount = 0

    /** The renderer's latest view-projection matrix (column major), or null before the first frame. */
    @Volatile var hudViewProjection: FloatArray? = null

    val camPos = Vec3(0f, 12f, 24f)
    val camLookAt = Vec3(0f, 2f, 0f)
    var currentFov = 64f
    var camShake = 0f
    var hitMarkerTimer = 0f
    var hitMarkerKill = false
    var damageVignette = 0f
    var menuOrbitAngle = 0f

    private val rng = Random(System.currentTimeMillis())

    val player: SoldierEntity get() = soldiers[0]
    val playerOrNull: SoldierEntity? get() = soldiers.firstOrNull()

    init {
        setupRoster("YOU", 5)
    }

    fun isTeammate(a: SoldierEntity, b: SoldierEntity): Boolean =
        gameMode == GameMode.TDM && a.team == b.team

    fun mvpSoldier(): SoldierEntity? =
        soldiers.maxWithOrNull(
            compareBy<SoldierEntity> { it.kills }
                .thenByDescending { it.deaths }
                .thenBy { if (it.isPlayer) 1 else 0 }
        )

    fun snapshotRecentTracers(): List<NetTracerEvent> = ArrayList(netTracerLog)

    fun triggerMatchIntro(duration: Float = 2.6f) {
        matchIntroTimer = duration
        lastIntroSec = -1
    }

    fun triggerRadioPing(sender: String, msgIndex: Int) {
        val txt = QUICK_CHAT_MESSAGES.getOrElse(msgIndex) { QUICK_CHAT_MESSAGES[0] }
        radioPingSender = sender
        radioPingText = txt
        radioPingTimer = 3.2f
        killFeed.push("[RADIO] $sender: $txt", 4.0f, true)
        sound.playRadioPing()
    }

    fun setSoldierTeam(soldierId: Int, newTeam: Int) {
        val tm = newTeam.coerceIn(0, 1)
        pendingOps.add {
            val s = soldiers.firstOrNull { it.id == soldierId } ?: return@add
            s.team = tm
            if (gameMode == GameMode.TDM) {
                val (r, g, b) = teamTint(tm, s.id)
                s.tintR = r; s.tintG = g; s.tintB = b
            }
        }
    }

    private fun teamTint(team: Int, variant: Int): Triple<Float, Float, Float> {
        return if (team == 0) {
            when (variant % 3) {
                0 -> Triple(0.22f, 0.52f, 0.88f) // Alpha Cobalt
                1 -> Triple(0.26f, 0.62f, 0.84f) // Alpha Cyan-Slate
                else -> Triple(0.30f, 0.46f, 0.78f) // Alpha Navy
            }
        } else {
            when (variant % 3) {
                0 -> Triple(0.80f, 0.24f, 0.20f) // Bravo Crimson
                1 -> Triple(0.68f, 0.22f, 0.22f) // Bravo Rust
                else -> Triple(0.58f, 0.18f, 0.24f) // Bravo Dark Red
            }
        }
    }

    fun applyLocalOperatorAppearance(name: String, skin: OperatorSkin) {
        val clean = name.trim().ifBlank { "YOU" }
        playerCallsign = clean
        selectedSkin = skin
        playerOrNull?.let { p ->
            p.name = clean
            p.tintR = skin.tintR
            p.tintG = skin.tintG
            p.tintB = skin.tintB
        }
    }

    private fun buildBaseRoster(playerName: String, botCount: Int): ArrayList<SoldierEntity> {
        val next = ArrayList<SoldierEntity>(1 + botCount)
        val isTdm = gameMode == GameMode.TDM
        val pTint = Triple(selectedSkin.tintR, selectedSkin.tintG, selectedSkin.tintB)
        next.add(
            SoldierEntity(
                id = 0, name = playerName, isPlayer = true, isRemoteHuman = false,
                tintR = pTint.first, tintG = pTint.second, tintB = pTint.third,
                chosenPrimary = preferredPrimary, team = 0
            )
        )
        val botSpecs = listOf(
            Triple("GHOST", 0.30f, 0.30f to 0.31f),  // black ops charcoal
            Triple("VIPER", 0.30f, 0.38f to 0.24f),  // woodland
            Triple("ROOK", 0.62f, 0.50f to 0.33f),   // desert tan
            Triple("KILO", 0.50f, 0.26f to 0.20f),   // brick red
            Triple("NOMAD", 0.28f, 0.37f to 0.48f)   // navy
        )
        val clampedBots = botCount.coerceIn(0, botSpecs.size)
        // Jetstrike-style TDM: humans team up on Alpha (0) with friendly bots filling empty seats
        // up to 3, facing 3 enemy bots on Bravo (1).
        val alphaBotSlots = if (isTdm && clampedBots >= 4) (clampedBots - 3).coerceAtMost(2) else 0
        for (idx in 0 until clampedBots) {
            val spec = botSpecs[idx]
            val tm = if (!isTdm) 0 else if (idx >= clampedBots - alphaBotSlots) 0 else 1
            val (r, g, b) = if (isTdm) teamTint(tm, idx + 1) else Triple(spec.second, spec.third.first, spec.third.second)
            next.add(
                SoldierEntity(
                    id = idx + 1,
                    name = spec.first,
                    isPlayer = false,
                    isRemoteHuman = false,
                    tintR = r,
                    tintG = g,
                    tintB = b,
                    team = tm
                )
            )
        }
        return next
    }

    private fun swapRoster(next: List<SoldierEntity>) {
        val oldCount = soldiers.size
        soldiers.addAll(next)
        if (oldCount > 0) {
            soldiers.subList(0, oldCount).clear()
        }
        resetMatchState()
    }

    private fun setupRoster(playerName: String, botCount: Int) {
        swapRoster(buildBaseRoster(playerName, botCount))
    }

    fun startNewMatch(diff: Difficulty, durationSec: Int = 180) {
        isLanClientMode = false
        isLanHostMode = false
        lanBannerText = ""
        difficulty = diff
        matchDurationSec = durationSec.coerceAtLeast(60).toFloat()
        input.clearAll()
        clearNetworkQueues()
        setupRoster(playerCallsign.ifBlank { "YOU" }, 5)
        phase = MatchPhase.PLAYING
    }

    fun startLanHostMatch(hostName: String, botCount: Int, diff: Difficulty, durationSec: Int = 180) {
        isLanClientMode = false
        isLanHostMode = true
        difficulty = diff
        matchDurationSec = durationSec.coerceAtLeast(60).toFloat()
        input.clearAll()
        clearNetworkQueues()
        lanBannerText = ""
        setupRoster(hostName, botCount)
        phase = MatchPhase.PLAYING
    }

    fun restartLanHostMatch(hostName: String, botCount: Int, diff: Difficulty, durationSec: Int = 180) {
        drainNetwork()
        isLanClientMode = false
        isLanHostMode = true
        difficulty = diff
        matchDurationSec = durationSec.coerceAtLeast(60).toFloat()
        input.clearAll()
        remoteLastNs.clear()
        val existingHumans = soldiers.filter { it.isRemoteHuman }
        for (h in existingHumans) {
            h.lastFireSeq = 0
            h.lastMeleeSeq = 0
            h.lastGrenadeSeq = 0
            h.lastReloadSeq = 0
            h.lastPickupSeq = 0
            h.lastStrikeSeq = 0
        }
        val next = buildBaseRoster(hostName, botCount)
        val hostTeam = (playerOrNull?.team ?: 0).coerceIn(0, 1)
        if (gameMode == GameMode.TDM) {
            next[0].team = hostTeam
            val (hr, hg, hb) = teamTint(hostTeam, 0)
            next[0].tintR = hr; next[0].tintG = hg; next[0].tintB = hb
            if (botCount == 0 && existingHumans.all { it.team == hostTeam }) {
                // 1v1 / PvP TDM with 0 bots and no manual team split yet: split evenly so they can fight!
                existingHumans.forEachIndexed { idx, h ->
                    val tm = if (idx % 2 == 0) (1 - hostTeam) else hostTeam
                    h.team = tm
                    val (r, g, b) = teamTint(tm, h.id)
                    h.tintR = r; h.tintG = g; h.tintB = b
                }
            } else {
                for (h in existingHumans) {
                    val tm = h.team.coerceIn(0, 1)
                    h.team = tm
                    val (r, g, b) = teamTint(tm, h.id)
                    h.tintR = r; h.tintG = g; h.tintB = b
                }
            }
        }
        next.addAll(existingHumans)
        if (gameMode == GameMode.TDM && botCount > 0) {
            // Humans already fill Alpha seats, so friendly bots give them up (Alpha holds three).
            while (next.count { it.team == 0 } > ALPHA_SEATS) {
                val extra = next.lastOrNull { !it.isPlayer && !it.isRemoteHuman && it.team == 0 } ?: break
                next.remove(extra)
            }
        }
        swapRoster(next)
        phase = MatchPhase.PLAYING
    }

    fun startLanHostLobby(hostName: String, botCount: Int, diff: Difficulty, durationSec: Int = 180) {
        isLanClientMode = false
        isLanHostMode = true
        difficulty = diff
        matchDurationSec = durationSec.coerceAtLeast(60).toFloat()
        input.clearAll()
        setupRoster(hostName, botCount)
        lanLobbyHumans = 1
        phase = MatchPhase.MENU
    }

    fun startLanClientLobby(playerName: String) {
        isLanClientMode = true
        isLanHostMode = false
        lastClientExplosionCount = 0
        lanLobbyHumans = 1
        input.clearAll()
        setupRoster(playerName, 0)
        phase = MatchPhase.MENU
    }

    fun startLanClientMatch(playerName: String) {
        isLanClientMode = true
        isLanHostMode = false
        lastClientExplosionCount = 0
        input.clearAll()
        clearNetworkQueues()
        needsHostSync = true
        setupRoster(playerName, 0)
        phase = MatchPhase.PLAYING
    }

    /** Drops anything still queued from a previous session so it cannot leak into the new one. */
    private fun clearNetworkQueues() {
        pendingOps.clear()
        pendingSnapshot.set(null)
        synchronized(pendingRemote) { pendingRemote.clear() }
        remoteLastNs.clear()
        netFireSeq = 0
        netMeleeSeq = 0
        netGrenadeSeq = 0
        netReloadSeq = 0
        netPickupSeq = 0
        netStrikeSeq = 0
        weaponSwapHoldoff = 0f
        ammoSyncHoldoff = 0f
    }

    fun actionSeqSum(): Int =
        netFireSeq + netMeleeSeq + netGrenadeSeq + netReloadSeq + netPickupSeq + netStrikeSeq

    fun addRemotePlayer(remoteId: Int, name: String, loadout: WeaponType = WeaponType.RIFLE) {
        pendingOps.add { doAddRemotePlayer(remoteId, name, loadout) }
    }

    fun removeRemotePlayer(remoteId: Int) {
        pendingOps.add { doRemoveRemotePlayer(remoteId) }
    }

    fun applyRemoteClientState(
        remoteId: Int,
        x: Float, y: Float, z: Float,
        yaw: Float, pitch: Float,
        crouching: Boolean, aiming: Boolean,
        weaponId: Int,
        fireSeq: Int, meleeSeq: Int, grenadeSeq: Int,
        reloadSeq: Int = 0, pickupSeq: Int = 0, slot: Int = -1,
        strikeSeq: Int = 0
    ) {
        synchronized(pendingRemote) {
            pendingRemote[remoteId] = PendingRemote(
                x, y, z, yaw, pitch, crouching, aiming, weaponId,
                fireSeq, meleeSeq, grenadeSeq, reloadSeq, pickupSeq, slot, strikeSeq
            )
        }
    }

    fun applyHostSnapshot(
        localId: Int,
        arenaOrd: Int,
        timeRem: Float,
        phaseOrd: Int,
        winner: String,
        remoteStates: List<RemoteSoldierSnapshot>,
        feedTexts: List<String>,
        remoteGrenades: List<Vec3> = emptyList(),
        remoteExplosions: List<ExplosionFx> = emptyList(),
        gameModeOrd: Int = gameMode.ordinal,
        alphaScore: Int = teamAlphaScore,
        bravoScore: Int = teamBravoScore,
        remoteTracers: List<NetTracerEvent> = emptyList(),
        pickupCooldowns: List<Boolean> = emptyList()
    ) {
        pendingSnapshot.set {
            doApplyHostSnapshot(
                localId, arenaOrd, timeRem, phaseOrd, winner, remoteStates, feedTexts,
                remoteGrenades, remoteExplosions, gameModeOrd, alphaScore, bravoScore, remoteTracers, pickupCooldowns
            )
        }
    }

    private fun drainNetwork() {
        while (true) {
            val op = pendingOps.poll() ?: break
            op()
        }
        val batch: List<Map.Entry<Int, PendingRemote>>
        synchronized(pendingRemote) {
            batch = pendingRemote.entries.map { java.util.AbstractMap.SimpleEntry(it.key, it.value) }
            pendingRemote.clear()
        }
        val allowCombat = phase == MatchPhase.PLAYING || (phase == MatchPhase.PAUSED && isLanHostMode)
        for ((id, st) in batch) {
            doApplyRemoteClientState(
                id, st.x, st.y, st.z, st.yaw, st.pitch, st.crouching, st.aiming,
                st.weaponId,
                st.fireSeq, st.meleeSeq, st.grenadeSeq,
                st.reloadSeq, st.pickupSeq, st.slot, st.strikeSeq,
                allowCombat
            )
        }
        pendingSnapshot.getAndSet(null)?.invoke()
    }

    private fun doAddRemotePlayer(remoteId: Int, name: String, primary: WeaponType) {
        if (soldiers.any { it.id == remoteId }) return
        val safePrimary = if (primary == WeaponType.PISTOL) WeaponType.RIFLE else primary
        val isTdm = gameMode == GameMode.TDM
        val hasBots = soldiers.any { !it.isPlayer && !it.isRemoteHuman }
        val assignedTeam = if (isTdm && !hasBots) {
            val alphaCount = soldiers.count { it.team == 0 }
            val bravoCount = soldiers.count { it.team == 1 }
            if (bravoCount < alphaCount) 1 else 0
        } else {
            if (isTdm) {
                val friendlyBot = soldiers.firstOrNull { !it.isPlayer && !it.isRemoteHuman && it.team == 0 }
                if (friendlyBot != null) soldiers.remove(friendlyBot)
            }
            0
        }
        val (r, g, b) = if (isTdm) teamTint(assignedTeam, remoteId) else Triple(0.60f, 0.52f, 0.24f)
        val s = SoldierEntity(
            id = remoteId,
            name = name,
            isPlayer = false,
            isRemoteHuman = true,
            tintR = r,
            tintG = g,
            tintB = b,
            chosenPrimary = safePrimary,
            team = assignedTeam
        )
        respawnSoldier(s)
        soldiers.add(s)
        lanLobbyHumans = soldiers.count { it.isPlayer || it.isRemoteHuman }
        killFeed.push("$name JOINED ${map.arenaType.displayName}", 4.0f, true)
    }

    private fun doRemoveRemotePlayer(remoteId: Int) {
        remoteLastNs.remove(remoteId)
        val target = soldiers.firstOrNull { it.id == remoteId } ?: return
        soldiers.remove(target)
        if (gameMode == GameMode.TDM && target.team == 0 && soldiers.count { it.team == 0 } < ALPHA_SEATS) {
            // A friend leaving hands the seat back to a bot so the teams stay even.
            val usedIds = soldiers.map { it.id }.toSet()
            val usedNames = soldiers.map { it.name }.toSet()
            val id = (1..5).firstOrNull { it !in usedIds }
            val name = listOf("GHOST", "VIPER", "ROOK", "KILO", "NOMAD").firstOrNull { it !in usedNames }
            if (id != null && name != null) {
                val (r, g, b) = teamTint(0, id)
                val bot = SoldierEntity(id = id, name = name, isPlayer = false, isRemoteHuman = false, tintR = r, tintG = g, tintB = b, team = 0)
                respawnSoldier(bot)
                soldiers.add(bot)
            }
        }
        lanLobbyHumans = soldiers.count { it.isPlayer || it.isRemoteHuman }.coerceAtLeast(1)
        killFeed.push("${target.name} LEFT", 3.5f, false)
    }

    private fun doApplyRemoteClientState(
        remoteId: Int,
        x: Float, y: Float, z: Float,
        yaw: Float, pitch: Float,
        crouching: Boolean, aiming: Boolean,
        weaponId: Int,
        fireSeq: Int, meleeSeq: Int, grenadeSeq: Int,
        reloadSeq: Int, pickupSeq: Int, slot: Int, strikeSeq: Int,
        allowCombat: Boolean
    ) {
        val s = soldiers.firstOrNull { it.id == remoteId } ?: return
        // Jetstrike-style monotonic counters: never lose an action on droppable frames and never replay stale ones.
        val fireDelta = if (fireSeq < s.lastFireSeq) 0 else (fireSeq - s.lastFireSeq)
        val meleeTriggered = meleeSeq > s.lastMeleeSeq
        val grenadeTriggered = grenadeSeq > s.lastGrenadeSeq
        val reloadTriggered = reloadSeq > s.lastReloadSeq
        val pickupTriggered = pickupSeq > s.lastPickupSeq
        val strikeTriggered = strikeSeq > s.lastStrikeSeq
        s.lastFireSeq = fireSeq
        s.lastMeleeSeq = meleeSeq
        s.lastGrenadeSeq = grenadeSeq
        s.lastReloadSeq = reloadSeq
        s.lastPickupSeq = pickupSeq
        s.lastStrikeSeq = strikeSeq

        if (!s.alive) {
            remoteLastNs[remoteId] = System.nanoTime()
            return
        }
        if (!(x.isFinite() && y.isFinite() && z.isFinite() && yaw.isFinite() && pitch.isFinite())) return

        val now = System.nanoTime()
        val dt = ((now - (remoteLastNs[remoteId] ?: (now - 33_000_000L))) / 1_000_000_000f).coerceIn(0.016f, 0.5f)
        remoteLastNs[remoteId] = now

        val limX = (map.halfSize - 0.5f).coerceAtLeast(10f)
        val limZ = (map.halfSizeZ - 0.5f).coerceAtLeast(10f)
        var tx = x.coerceIn(-limX, limX)
        var ty = y.coerceIn(-3f, 10f)
        var tz = z.coerceIn(-limZ, limZ)
        var dx = tx - s.pos.x
        var dz = tz - s.pos.z
        // Ignore stale in-flight client positions right after a host respawn so the player doesn't rubber-band back to death spot.
        if (s.spawnProtectTimer > 1.55f && (dx * dx + dz * dz) > 12.25f) {
            return
        }
        val maxHoriz = 16f * dt + 0.9f
        val horiz = sqrt(dx * dx + dz * dz)
        if (horiz > maxHoriz) {
            val k = maxHoriz / horiz
            dx *= k; dz *= k
            tx = s.pos.x + dx
            tz = s.pos.z + dz
        }
        val maxVert = 28f * dt + 1.0f
        ty = ty.coerceIn(s.pos.y - maxVert, s.pos.y + maxVert)

        val firing = allowCombat && fireDelta > 0
        val melee = allowCombat && meleeTriggered
        val grenade = allowCombat && grenadeTriggered
        val reload = allowCombat && reloadTriggered
        val pickup = allowCombat && pickupTriggered
        val strike = allowCombat && strikeTriggered

        val clampedPitch = pitch.coerceIn(-1.18f, 1.18f)
        s.netPos.set(tx, ty, tz)
        s.netYaw = yaw
        s.netPitch = clampedPitch
        if (!s.netPosInit || firing || melee || grenade || pickup) {
            s.pos.set(tx, ty, tz)
            s.yaw = yaw
            s.pitch = clampedPitch
            s.netPosInit = true
        }
        s.vel.x = dx / dt
        s.vel.z = dz / dt
        s.crouching = crouching
        s.aiming = aiming

        // Weapon switching only between what the soldier actually carries (no free refills / free snipers).
        val slotIdx = if (slot in s.slots.indices) slot else s.slots.indexOfFirst { it.type.id == weaponId }
        if (slotIdx >= 0 && slotIdx != s.activeSlot) {
            s.activeSlot = slotIdx
            s.reloadTimer = 0f
        }

        if (pickup) {
            nearestWeaponPickup(s, 12.25f)?.let { takeWeapon(s, it) }
        }
        if (reload) startReload(s)
        if (firing) {
            val shots = fireDelta.coerceAtMost(3)
            for (shotIdx in 0 until shots) {
                if (s.fireCooldown > 0f && s.fireCooldown <= 0.055f) s.fireCooldown = 0f
                tryFireWeapon(s)
            }
        }
        if (melee) performMelee(s)
        if (grenade) throwGrenade(s)
        if (strike) {
            val nowMs = System.currentTimeMillis()
            if (s.strikeReady) {
                s.strikeReady = false
                callAirstrike(s)
                killFeed.push("${s.name} CALLED AN AIRSTRIKE", 3.5f, false)
            } else if (nowMs - s.lastAbilityStrikeMs >= 25_000L) {
                s.lastAbilityStrikeMs = nowMs
                callAirstrike(s)
                killFeed.push("${s.name} CALLED ORBITAL STRIKE", 3.5f, false)
            }
        }
    }

    fun snapshotSoldiers(): List<SoldierEntity> = ArrayList(soldiers)
    fun snapshotKillFeed(): List<KillFeedEntry> = killFeed.snapshot()

    private fun doApplyHostSnapshot(
        localId: Int,
        arenaOrd: Int,
        timeRem: Float,
        phaseOrd: Int,
        winner: String,
        remoteStates: List<RemoteSoldierSnapshot>,
        feedTexts: List<String>,
        remoteGrenades: List<Vec3>,
        remoteExplosions: List<ExplosionFx>,
        gameModeOrd: Int,
        alphaScore: Int,
        bravoScore: Int,
        remoteTracers: List<NetTracerEvent>,
        pickupCooldowns: List<Boolean> = emptyList()
    ) {
        // A snapshot that arrives after the player left must not revive the match.
        // Leaving clears isLanClientMode = false, while MENU is still valid for the LAN waiting room.
        if (!isLanClientMode) return
        val arenas = ArenaType.values()
        if (arenaOrd in arenas.indices && map.arenaType.ordinal != arenaOrd) {
            map.loadArena(arenas[arenaOrd])
        }
        val modes = GameMode.values()
        if (gameModeOrd in modes.indices) {
            gameMode = modes[gameModeOrd]
        }
        teamAlphaScore = alphaScore
        teamBravoScore = bravoScore
        // Taken pickups stay hidden (and cannot be grabbed) until the host says they are back.
        for ((i, pk) in map.pickups.withIndex()) {
            if (i >= pickupCooldowns.size) break
            if (pickupCooldowns[i]) { if (pk.cooldown <= 0f) pk.cooldown = 1.5f } else pk.cooldown = 0f
        }
        // The clock only jumps upwards when the host started a new round.
        val newRound = phaseOrd == MatchPhase.PLAYING.ordinal &&
            (phase == MatchPhase.MATCH_OVER || timeRem > matchTimeRemaining + 5f)
        if (newRound) {
            needsHostSync = true
            lastClientTracerSeq = 0
            netFireSeq = 0
            netMeleeSeq = 0
            netGrenadeSeq = 0
            netReloadSeq = 0
            netPickupSeq = 0
            netStrikeSeq = 0
            resetMomentum()
        }
        matchTimeRemaining = timeRem
        winnerName = winner
        if (remoteStates.isNotEmpty()) {
            lanLobbyHumans = remoteStates.count { it.id == 0 || it.id >= 100 }.coerceAtLeast(1)
        }
        if (phaseOrd == MatchPhase.MATCH_OVER.ordinal) {
            phase = MatchPhase.MATCH_OVER
        } else if (phaseOrd == MatchPhase.PLAYING.ordinal && (phase == MatchPhase.MATCH_OVER || phase == MatchPhase.MENU)) {
            val wasMenuOrOver = (phase == MatchPhase.MENU || phase == MatchPhase.MATCH_OVER)
            phase = MatchPhase.PLAYING
            needsHostSync = true
            input.clearAll()
            if (wasMenuOrOver && timeRem > matchDurationSec - 6f) {
                triggerMatchIntro(2.4f)
            }
        }

        val activeIds = HashSet<Int>()
        for (rs in remoteStates) {
            if (rs.id == localId) {
                val p = player
                p.name = rs.name // the host may have renamed us to keep names unique
                val wasAlive = p.alive
                if (rs.hp < p.hp) damageVignette = min(1f, damageVignette + 0.45f)
                if (rs.killSeq > p.killSeq) {
                    hitMarkerTimer = 0.30f
                    hitMarkerKill = true
                    hitMarkerHeadshot = false
                    onPlayerKillFeedback(isHeadshot = false, countsForStreak = true, canStrike = false)
                } else if (rs.hitSeq > p.hitSeq) {
                    hitMarkerTimer = 0.16f
                    hitMarkerKill = false
                    hitMarkerHeadshot = false
                    sound.playHit()
                }
                p.hitSeq = rs.hitSeq
                p.killSeq = rs.killSeq
                p.team = rs.team
                if (rs.strikeReady && !airstrikeReady && strikeRequestHoldoff <= 0f) {
                    airstrikeReady = true
                    val hint = "AIRSTRIKE READY · TAP TO CALL"
                    if (calloutTimer > 0.4f) calloutSub = hint else triggerCallout("SCORESTREAK", hint, 2.2f, 0)
                    sound.playStreak()
                } else if (!rs.strikeReady) {
                    airstrikeReady = false
                }
                p.hp = rs.hp
                p.alive = rs.alive
                p.kills = rs.kills
                p.deaths = rs.deaths
                p.hitFlash = rs.hitFlash
                p.grenades = rs.grenades
                val hostWt = WeaponType.values().firstOrNull { it.id == rs.weaponId }
                if (hostWt != null && p.activeWeapon.type != hostWt && rs.alive && wasAlive && weaponSwapHoldoff <= 0f) {
                    p.slots[p.activeSlot] = WeaponSlot(hostWt)
                }
                if (rs.ammoInMag >= 0 && weaponSwapHoldoff <= 0f) {
                    if (ammoSyncHoldoff <= 0f || rs.ammoInMag < p.activeWeapon.ammoInMag) {
                        p.activeWeapon.ammoInMag = rs.ammoInMag
                    }
                    p.activeWeapon.ammoReserve = rs.ammoReserve
                }
                if (wasAlive && !rs.alive) {
                    p.aiming = false
                    p.crouching = false
                    input.aiming = false
                    input.crouching = false
                    input.firing = false
                    input.clearOneShots()
                } else if (rs.alive && (!wasAlive || needsHostSync)) {
                    needsHostSync = false
                    weaponSwapHoldoff = 0f
                    ammoSyncHoldoff = 0f
                    p.pos.set(rs.pos)
                    p.vel.set(0f, 0f, 0f)
                    p.reloadTimer = 0f
                    p.aiming = false
                    p.crouching = false
                    input.aiming = false
                    input.crouching = false
                    input.clearOneShots()
                    val wt = WeaponType.values().firstOrNull { it.id == rs.weaponId } ?: p.chosenPrimary
                    p.activeSlot = 0
                    p.slots[0] = WeaponSlot(wt)
                    p.slots[1] = WeaponSlot(WeaponType.PISTOL)
                    p.grenades = 3
                } else if (rs.alive && wasAlive && !needsHostSync) {
                    // Jetstrike-style gentle reconciliation if host and client ever drift apart.
                    val ddx = rs.pos.x - p.pos.x
                    val ddz = rs.pos.z - p.pos.z
                    val dSq = ddx * ddx + ddz * ddz
                    if (dSq > 100f) {
                        p.pos.set(rs.pos)
                    } else if (dSq > 20.25f) {
                        p.pos.x += ddx * 0.35f
                        p.pos.z += ddz * 0.35f
                    }
                }
                continue
            }
            activeIds.add(rs.id)
            var entity = soldiers.firstOrNull { !it.isPlayer && it.id == rs.id }
            if (entity == null) {
                entity = SoldierEntity(
                    id = rs.id,
                    name = rs.name,
                    isPlayer = false,
                    isRemoteHuman = true,
                    tintR = 0.60f,
                    tintG = 0.52f,
                    tintB = 0.24f
                )
                soldiers.add(entity)
            }
            entity.name = rs.name
            entity.netPos.set(rs.pos)
            entity.netVelX = rs.velX
            entity.netVelZ = rs.velZ
            entity.netExtrapTimer = 0f
            entity.netYaw = rs.yaw
            entity.netPitch = rs.pitch
            val snapNowNs = System.nanoTime()
            if (!entity.netPosInit || (!entity.alive && rs.alive)) {
                entity.pos.set(rs.pos)
                entity.yaw = rs.yaw
                entity.pitch = rs.pitch
                entity.netPosInit = true
                entity.netHistCount = 0
                entity.netHistHead = 0
            }
            val slot = entity.netHist[entity.netHistHead]
            slot.timeNs = snapNowNs
            slot.x = rs.pos.x; slot.y = rs.pos.y; slot.z = rs.pos.z
            slot.yaw = rs.yaw; slot.pitch = rs.pitch
            slot.vx = rs.velX; slot.vz = rs.velZ
            entity.netHistHead = (entity.netHistHead + 1) % entity.netHist.size
            if (entity.netHistCount < entity.netHist.size) entity.netHistCount++
            entity.hp = rs.hp
            entity.alive = rs.alive
            entity.crouching = rs.crouching
            entity.kills = rs.kills
            entity.deaths = rs.deaths
            val prevMuzzle = entity.muzzleFlash
            entity.hitFlash = rs.hitFlash
            entity.muzzleFlash = rs.muzzleFlash
            entity.team = rs.team
            if (gameMode == GameMode.TDM) {
                val (tr, tg, tb) = teamTint(rs.team, rs.id)
                entity.tintR = tr; entity.tintG = tg; entity.tintB = tb
            }
            if (prevMuzzle <= 0.25f && rs.muzzleFlash > 0.70f && remoteTracers.none { it.shooterId == rs.id && it.seq > lastClientTracerSeq }) {
                sound.playWeaponShotAtDistance(rs.weaponId, entity.pos.dist(player.pos))
            }
            val wt = WeaponType.values().firstOrNull { it.id == rs.weaponId } ?: WeaponType.RIFLE
            if (entity.activeWeapon.type != wt) {
                entity.slots[entity.activeSlot] = WeaponSlot(wt)
            }
        }
        soldiers.removeIf { !it.isPlayer && !activeIds.contains(it.id) }

        grenades.clear()
        for (gp in remoteGrenades) grenades.add(LiveGrenade(-1, gp, Vec3(), 1f))
        if (remoteExplosions.size > lastClientExplosionCount) {
            sound.playExplosion()
            for (idx in lastClientExplosionCount until remoteExplosions.size) {
                val exPos = remoteExplosions[idx].pos
                spawnGrenadeSmoke(exPos)
                val d = player.pos.dist(exPos)
                if (d < 18f) camShake = max(camShake, (1f - d / 18f) * 1.15f)
            }
        }
        lastClientExplosionCount = remoteExplosions.size
        explosions.clear()
        explosions.addAll(remoteExplosions)

        // Live LAN gunfire tracers + spatial gunshot audio from other players & bots
        val heardShooters = HashSet<Int>()
        val lp = playerOrNull
        for (ev in remoteTracers) {
            if (ev.seq <= lastClientTracerSeq) continue
            lastClientTracerSeq = ev.seq
            if (ev.shooterId == localId) continue
            tracers.spawn(Vec3(ev.sx, ev.sy, ev.sz), Vec3(ev.ex, ev.ey, ev.ez), 0.11f, false)
            if (lp != null && heardShooters.add(ev.shooterId)) {
                val d = lp.pos.dist(Vec3(ev.sx, ev.sy, ev.sz))
                sound.playWeaponShotAtDistance(ev.weaponId, d)
            }
        }

        killFeed.replaceAll(feedTexts, player.name)
    }

    private fun resetMatchState() {
        matchTimeRemaining = matchDurationSec
        winnerName = ""
        teamAlphaScore = 0
        teamBravoScore = 0
        firstBloodClaimed = false
        matchIntroTimer = 0f
        lastIntroSec = -1
        mvpOrbitAngle = 0f
        netTracerLog.clear()
        lastClientTracerSeq = 0
        nearbyWeaponPickup = null
        tracers.clear()
        grenades.clear()
        explosions.clear()
        bloodFx.clear()
        shellCasings.clear()
        impactSparks.clear()
        impactDecals.clear()
        smokePuffs.clear()
        finalKillSlowMoTimer = 0f
        radioPingTimer = 0f
        killFeed.clear()
        hitMarkerTimer = 0f
        hitMarkerKill = false
        hitMarkerHeadshot = false
        damageVignette = 0f
        camShake = 0f
        resetMomentum()
        for (p in map.pickups) p.cooldown = 0f
        // Nobody counts as an obstacle until they have been placed.
        for (s in soldiers) s.alive = false
        for ((i, s) in soldiers.withIndex()) {
            s.kills = 0
            s.deaths = 0
            s.lifeStreak = 0
            s.strikeReady = false
            s.lastAbilityStrikeMs = 0L
            respawnSoldier(s, if (gameMode == GameMode.TDM) -1 else i % map.spawnPoints.size)
        }
    }

    private fun resetMomentum() {
        currentStreak = 0
        bestStreak = 0
        multiKillCount = 0
        multiKillWindow = 0f
        uavReady = false
        airstrikeReady = false
        strikeRequestHoldoff = 0f
        weaponSwapHoldoff = 0f
        ammoSyncHoldoff = 0f
        uavTimer = 0f
        abilityCharge = 0f
        overdriveTimer = 0f
        thermalPulseTimer = 0f
        aegisShieldTimer = 0f
        blinkInvulnTimer = 0f
        playerHeadshots = 0
        damageDirTimer = 0f
        killMedalAge = 10f
        calloutTitle = ""
        calloutSub = ""
        calloutTimer = 0f
        calloutAccent = 0
        hitPopupText = ""
        hitPopupTimer = 0f
        hitPopupIsHeadshot = false
        wasPlayerLeading = false
        announcedFinal30 = false
        lastCountdownSec = -1
        damagePopups.clear()
        rivalryKillsAgainst.clear()
        rivalryDeathsTo.clear()
        lastKillerId = -1
        rivalryBannerText = ""
        rivalryBannerTimer = 0f
        liveContracts.clear()
        liveContracts.addAll(LiveContracts.rollForMatch(System.currentTimeMillis()))
        contractBannerText = ""
        contractBannerSub = ""
        contractBannerTimer = 0f
        contractCoinsEarned = 0
        contractXpEarned = 0
        soldierHeadshots.clear()
        soldierDamageDealt.clear()
        soldierBestStreak.clear()
    }

    /** How far a point lies towards a team's home end of the arena (negative = enemy half). */
    fun teamSide(point: Vec3, team: Int): Float {
        // Nuketown is laid out West (Alpha) to East (Bravo); Outpost is North to South.
        val towardsBravo = if (map.arenaType == ArenaType.NUKETOWN) point.x else -point.z
        return if (team == 0) -towardsBravo else towardsBravo
    }

    /**
     * Home end first; the rest of your own half if that is full or under attack; and only then
     * wherever is furthest from the enemy.
     */
    private fun teamSpawnPoint(s: SoldierEntity): Vec3 {
        val others = soldiers.filter { it.id != s.id && it.alive }
        val enemies = others.filter { it.team != s.team }
        val mates = others.filter { it.team == s.team }
        fun danger(p: Vec3) = min(40f, enemies.minOfOrNull { it.pos.dist(p) } ?: 40f)
        fun free(p: Vec3) = mates.none { it.pos.dist(p) < 2.5f }
        fun safe(p: Vec3) = danger(p) > 10f && free(p)
        val points = map.spawnPoints
        val choices = points.filter { teamSide(it, s.team) >= 5f && safe(it) }
            .ifEmpty { points.filter { teamSide(it, s.team) >= 0f && safe(it) } }
            .ifEmpty { points.filter { free(it) } }
            .ifEmpty { points }
        return choices.map { it to danger(it) + rng.nextFloat() * 3f }.maxByOrNull { it.second }!!.first
    }

    private fun respawnSoldier(s: SoldierEntity, forcedIndex: Int = -1) {
        val sp = if (forcedIndex >= 0) {
            map.spawnPoints[forcedIndex % map.spawnPoints.size]
        } else if (gameMode == GameMode.TDM) {
            teamSpawnPoint(s)
        } else {
            map.spawnPoints.maxByOrNull { pt ->
                soldiers.filter { it.id != s.id && it.alive }.minOfOrNull { it.pos.distSq(pt) } ?: 999f
            } ?: map.spawnPoints[0]
        }
        s.pos.set(sp.x, sp.y, sp.z)
        s.netPos.set(sp.x, sp.y, sp.z)
        s.vel.set(0f, 0f, 0f)
        s.hp = s.maxHp
        s.alive = true
        s.respawnTimer = 0f
        s.crouching = false
        s.aiming = false
        s.reloadTimer = 0f
        s.fireCooldown = 0.2f
        s.meleeCooldown = 0f
        s.meleeAnim = 0f
        s.hitFlash = 0f
        s.muzzleFlash = 0f
        s.timeSinceDamaged = 10f
        val isHighSkillBot = !s.isPlayer && !s.isRemoteHuman &&
            (difficulty == Difficulty.VETERAN || difficulty == Difficulty.COMMANDO)
        s.grenades = if (s.isPlayer || s.isRemoteHuman) 3 else 0
        s.activeSlot = 0
        s.slots[0] = WeaponSlot(
            when {
                s.isPlayer || s.isRemoteHuman -> s.chosenPrimary
                isHighSkillBot -> WeaponType.RIFLE
                else -> listOf(WeaponType.RIFLE, WeaponType.SHOTGUN, WeaponType.SNIPER)[rng.nextInt(3)]
            }
        )
        s.slots[1] = WeaponSlot(WeaponType.PISTOL)
        s.spawnProtectTimer = 2.0f
        s.sprinting = false
        s.slideTimer = 0f
        s.adsAmount = 0f
        s.bloom = 0f
        s.recoilDebt = 0f
        s.revealTimer = 0f
        s.onGround = true
        s.aiStuckTimer = 0f
        s.aiLastX = sp.x
        s.aiLastZ = sp.z
        s.yaw = atan2(-sp.x, -sp.z)
        s.pitch = 0f
        s.netYaw = s.yaw
        s.netPitch = 0f
        s.netPosInit = true
        s.aiTargetWaypoint = pickReachableWaypoint(s)
        if (s.isPlayer) {
            input.aiming = false
            input.crouching = false
            input.firing = false
            input.clearOneShots()
        }
    }

    fun update(rawDt: Float) {
        val dt = rawDt.coerceIn(0.001f, 0.05f)
        synchronized(netLock) {
            try {
                updateLocked(dt)
            } finally {
                if (isLanHostMode) onHostNetTick?.invoke(dt)
                else if (isLanClientMode) onClientNetTick?.invoke(dt)
            }
        }
    }

    private fun updateLocked(dt: Float) {
        drainNetwork()

        if (phase == MatchPhase.MENU) {
            if (operatorPreviewMode) {
                val p = playerOrNull
                if (p != null) {
                    p.alive = true
                    p.crouching = false
                    menuOrbitAngle += dt * 0.55f
                    val radius = 3.05f
                    val cx = p.pos.x + sin(p.yaw + menuOrbitAngle) * radius
                    val cz = p.pos.z + cos(p.yaw + menuOrbitAngle) * radius
                    val cy = p.pos.y + 1.48f + sin(menuOrbitAngle * 1.3f) * 0.08f
                    camPos.set(cx, cy, cz)
                    camLookAt.set(p.pos.x, p.pos.y + 1.18f, p.pos.z)
                    currentFov = MathUtil.lerp(currentFov, 45f, (dt * 6f).coerceAtMost(1f))
                }
                return
            }
            menuOrbitAngle += dt * 0.22f
            camPos.set(cos(menuOrbitAngle) * 26f, 13.5f, sin(menuOrbitAngle) * 26f)
            camLookAt.set(0f, 2.2f, 0f)
            currentFov = 58f
            return
        }
        if (phase == MatchPhase.MATCH_OVER) {
            val mvp = mvpSoldier() ?: playerOrNull
            if (mvp != null) {
                mvp.alive = true
                mvp.crouching = false
                mvpOrbitAngle += dt * 0.42f
                val radius = 3.25f
                val cx = mvp.pos.x + sin(mvp.yaw + mvpOrbitAngle) * radius
                val cz = mvp.pos.z + cos(mvp.yaw + mvpOrbitAngle) * radius
                val cy = mvp.pos.y + 1.52f + sin(mvpOrbitAngle * 1.4f) * 0.14f
                camPos.set(cx, cy, cz)
                camLookAt.set(mvp.pos.x, mvp.pos.y + 1.24f, mvp.pos.z)
                currentFov = MathUtil.lerp(currentFov, 46f, (dt * 4f).coerceAtMost(1f))
            }
            tracers.update(dt)
            explosions.removeIf { it.life -= dt; it.life <= 0f }
            return
        }
        val hostPausedLan = (phase == MatchPhase.PAUSED && isLanHostMode)
        if (phase != MatchPhase.PLAYING && !hostPausedLan) return

        if (matchIntroTimer > 0f) {
            matchIntroTimer = max(0f, matchIntroTimer - dt)
            val sec = ceil(matchIntroTimer.toDouble()).toInt().coerceIn(0, 3)
            if (sec > 0 && sec != lastIntroSec) {
                lastIntroSec = sec
                sound.playTick()
            } else if (matchIntroTimer <= 0f && lastIntroSec != 0) {
                lastIntroSec = 0
                sound.playStreak()
            }
            val p = playerOrNull
            if (p != null) {
                val t = (1f - (matchIntroTimer / 2.6f).coerceIn(0f, 1f))
                val ease = t * t * (3f - 2f * t)
                val eyeX = p.pos.x
                val eyeY = p.pos.y + p.eyeHeight + 0.10f
                val eyeZ = p.pos.z
                val fwd = MathUtil.forwardFromYawPitch(p.yaw, p.pitch)
                val orbitA = (1f - ease) * 1.35f + p.yaw
                val startX = eyeX + sin(orbitA) * 16f
                val startY = eyeY + 11.5f
                val startZ = eyeZ + cos(orbitA) * 16f
                camPos.set(
                    MathUtil.lerp(startX, eyeX, ease),
                    MathUtil.lerp(startY, eyeY, ease),
                    MathUtil.lerp(startZ, eyeZ, ease)
                )
                camLookAt.set(
                    MathUtil.lerp(p.pos.x, eyeX + fwd.x * 16f, ease),
                    MathUtil.lerp(p.pos.y + 1.2f, eyeY + fwd.y * 16f, ease),
                    MathUtil.lerp(p.pos.z, eyeZ + fwd.z * 16f, ease)
                )
                currentFov = MathUtil.lerp(56f, 64f, ease)
            }
            if (isLanClientMode) smoothRemoteSoldiers(dt)
            return
        }

        var simDt = dt
        if (finalKillSlowMoTimer > 0f) {
            finalKillSlowMoTimer = max(0f, finalKillSlowMoTimer - dt)
            simDt = dt * 0.25f
            if (finalKillSlowMoTimer <= 0f && !isLanClientMode) {
                finishMatch()
                return
            }
        } else if (!isLanClientMode) {
            matchTimeRemaining = max(0f, matchTimeRemaining - dt)
            val limitReached = gameMode == GameMode.TDM &&
                (teamAlphaScore >= TDM_SCORE_LIMIT || teamBravoScore >= TDM_SCORE_LIMIT)
            if (matchTimeRemaining <= 0f || limitReached) {
                finishMatch()
                return
            }
        }
        if (radioPingTimer > 0f) radioPingTimer = max(0f, radioPingTimer - dt)

        hitMarkerTimer = max(0f, hitMarkerTimer - dt)
        damageVignette = max(0f, damageVignette - dt * 1.9f)
        camShake = max(0f, camShake - dt * 2.8f)
        if (multiKillWindow > 0f) {
            multiKillWindow = max(0f, multiKillWindow - dt)
            if (multiKillWindow <= 0f) multiKillCount = 0
        }
        if (calloutTimer > 0f) calloutTimer = max(0f, calloutTimer - dt)
        if (strikeRequestHoldoff > 0f) strikeRequestHoldoff = max(0f, strikeRequestHoldoff - dt)
        if (weaponSwapHoldoff > 0f) weaponSwapHoldoff = max(0f, weaponSwapHoldoff - dt)
        if (ammoSyncHoldoff > 0f) ammoSyncHoldoff = max(0f, ammoSyncHoldoff - dt)
        if (hitPopupTimer > 0f) hitPopupTimer = max(0f, hitPopupTimer - dt)
        if (uavTimer > 0f) uavTimer = max(0f, uavTimer - dt)
        if (overdriveTimer > 0f) overdriveTimer = max(0f, overdriveTimer - dt)
        if (thermalPulseTimer > 0f) thermalPulseTimer = max(0f, thermalPulseTimer - dt)
        if (aegisShieldTimer > 0f) aegisShieldTimer = max(0f, aegisShieldTimer - dt)
        if (blinkInvulnTimer > 0f) blinkInvulnTimer = max(0f, blinkInvulnTimer - dt)
        if (playerOrNull?.alive == true && abilityCharge < 1f) {
            abilityCharge = min(1f, abilityCharge + dt / equippedAbility.chargeSec)
            if (abilityCharge >= 1f && calloutTimer <= 0.2f) {
                triggerCallout("${equippedAbility.displayName} READY", "TAP ABILITY TO ACTIVATE", 1.8f, 0)
                sound.playStreak()
            }
        }
        if (damageDirTimer > 0f) damageDirTimer = max(0f, damageDirTimer - dt)
        killMedalAge += dt

        if (matchTimeRemaining <= 30f && matchTimeRemaining > 0f && !announcedFinal30) {
            announcedFinal30 = true
            triggerCallout("FINAL 30 SECONDS", if (gameMode == GameMode.TDM) "MOST TEAM KILLS WINS" else "MOST KILLS WINS", 2.4f, 1)
            sound.playStreak()
        }
        val secsLeft = matchTimeRemaining.toInt()
        if (secsLeft in 1..10 && secsLeft != lastCountdownSec) {
            lastCountdownSec = secsLeft
            sound.playTick()
        }

        for (p in map.pickups) {
            if (p.cooldown > 0f) p.cooldown = max(0f, p.cooldown - dt)
        }

        if (!hostPausedLan) {
            updatePlayer(simDt)
        } else {
            val host = player
            if (host.alive) {
                stepSoldierTimersOnly(host, simDt)
            } else {
                host.respawnTimer -= simDt
                if (host.respawnTimer <= 0f) respawnSoldier(host)
            }
        }

        if (isLanClientMode) smoothRemoteSoldiers(simDt)

        if (!isLanClientMode) {
            val hostSmooth = 1f - exp(-24f * simDt)
            for (i in 1 until soldiers.size) {
                val s = soldiers[i]
                if (s.isRemoteHuman) {
                    if (!s.alive) {
                        s.respawnTimer -= simDt
                        if (s.respawnTimer <= 0f) respawnSoldier(s)
                    } else {
                        if (s.netPosInit) {
                            val dx = s.netPos.x - s.pos.x
                            val dy = s.netPos.y - s.pos.y
                            val dz = s.netPos.z - s.pos.z
                            if (dx * dx + dy * dy + dz * dz > 36f) {
                                s.pos.set(s.netPos)
                                s.yaw = s.netYaw
                                s.pitch = s.netPitch
                            } else {
                                val sx = dx * hostSmooth
                                val sz = dz * hostSmooth
                                s.pos.x += sx
                                s.pos.y += dy * hostSmooth
                                s.pos.z += sz
                                s.yaw = MathUtil.lerpAngle(s.yaw, s.netYaw, hostSmooth)
                                s.pitch = MathUtil.lerp(s.pitch, s.netPitch, hostSmooth)
                                val moved = sqrt(sx * sx + sz * sz)
                                if (moved > 0.002f) s.walkCycle += moved * 1.45f
                            }
                        }
                        stepSoldierTimersOnly(s, simDt)
                        s.sprinting = s.vel.horizLength() > 8f
                        collectSupplies(s)
                    }
                } else {
                    updateBot(s, simDt)
                }
            }
            updateGrenades(simDt)
        }

        tracers.update(simDt)
        explosions.removeIf { it.life -= simDt; it.life <= 0f }
        bloodFx.removeIf { b ->
            b.life -= simDt
            b.vel.x *= (1f - simDt * 5f).coerceAtLeast(0f)
            b.vel.y -= 2.2f * simDt
            b.vel.z *= (1f - simDt * 5f).coerceAtLeast(0f)
            b.pos.x += b.vel.x * simDt
            b.pos.y += b.vel.y * simDt
            b.pos.z += b.vel.z * simDt
            b.life <= 0f
        }
        shellCasings.removeIf { c ->
            c.life -= simDt
            c.vel.y -= 14.5f * simDt
            c.pos.x += c.vel.x * simDt
            c.pos.y += c.vel.y * simDt
            c.pos.z += c.vel.z * simDt
            c.rotDeg += c.rotVel * simDt
            if (c.pos.y < 0.04f) {
                c.pos.y = 0.04f
                c.vel.y = abs(c.vel.y) * 0.38f
                c.vel.x *= 0.65f
                c.vel.z *= 0.65f
                c.rotVel *= 0.6f
            }
            c.life <= 0f
        }
        impactSparks.removeIf { sp ->
            sp.life -= simDt
            sp.vel.y -= 11f * simDt
            sp.pos.x += sp.vel.x * simDt
            sp.pos.y += sp.vel.y * simDt
            sp.pos.z += sp.vel.z * simDt
            sp.life <= 0f
        }
        impactDecals.removeIf { d ->
            d.life -= simDt
            d.life <= 0f
        }
        smokePuffs.removeIf { sm ->
            sm.life -= simDt
            sm.vel.x *= (1f - simDt * 1.4f).coerceAtLeast(0f)
            sm.vel.z *= (1f - simDt * 1.4f).coerceAtLeast(0f)
            sm.pos.x += sm.vel.x * simDt
            sm.pos.y += sm.vel.y * simDt
            sm.pos.z += sm.vel.z * simDt
            sm.life <= 0f
        }
        if (rivalryBannerTimer > 0f) rivalryBannerTimer = max(0f, rivalryBannerTimer - dt)
        if (contractBannerTimer > 0f) contractBannerTimer = max(0f, contractBannerTimer - dt)
        damagePopups.removeIf { dp ->
            dp.life -= dt
            dp.pos.y += 0.65f * dt
            dp.life <= 0f
        }
        if (!isLanClientMode) {
            killFeed.update(dt)
        }

        updateCamera(dt)
    }

    /** 100 ms buffered interpolation for remote LAN players, with gentle velocity extrapolation on Wi-Fi jitter. */
    private fun smoothRemoteSoldiers(dt: Float) {
        val renderTimeNs = System.nanoTime() - 100_000_000L
        val k = 1f - exp(-22f * dt)
        for (s in soldiers) {
            if (s.isPlayer || !s.netPosInit) continue
            s.revealTimer = if (s.muzzleFlash > 0.2f) 1.6f else max(0f, s.revealTimer - dt)
            s.sprinting = s.vel.horizLength() > 8f

            val prevX = s.pos.x
            val prevZ = s.pos.z
            var interpolated = false
            val count = s.netHistCount
            if (count >= 2 && s.alive) {
                val cap = s.netHist.size
                val oldestIdx = (s.netHistHead - count + cap) % cap
                var a: NetStateSample? = null
                var b: NetStateSample? = null
                for (i in 0 until count - 1) {
                    val s0 = s.netHist[(oldestIdx + i) % cap]
                    val s1 = s.netHist[(oldestIdx + i + 1) % cap]
                    if (s0.timeNs <= renderTimeNs && renderTimeNs <= s1.timeNs) {
                        a = s0; b = s1; break
                    }
                }
                if (a != null && b != null) {
                    val span = (b.timeNs - a.timeNs).coerceAtLeast(1L).toFloat()
                    val t = ((renderTimeNs - a.timeNs).toFloat() / span).coerceIn(0f, 1f)
                    val dxAB = b.x - a.x; val dzAB = b.z - a.z
                    if (dxAB * dxAB + dzAB * dzAB > 36f) {
                        s.pos.set(b.x, b.y, b.z)
                        s.yaw = b.yaw; s.pitch = b.pitch
                    } else {
                        s.pos.set(
                            MathUtil.lerp(a.x, b.x, t),
                            MathUtil.lerp(a.y, b.y, t),
                            MathUtil.lerp(a.z, b.z, t)
                        )
                        s.yaw = MathUtil.lerpAngle(a.yaw, b.yaw, t)
                        s.pitch = MathUtil.lerp(a.pitch, b.pitch, t)
                    }
                    interpolated = true
                }
            }

            if (!interpolated) {
                if (s.alive && s.netExtrapTimer < 0.08f) {
                    val step = min(dt, 0.08f - s.netExtrapTimer)
                    s.netPos.x += s.netVelX * step
                    s.netPos.z += s.netVelZ * step
                    s.netExtrapTimer += step
                }
                val dx = s.netPos.x - s.pos.x
                val dy = s.netPos.y - s.pos.y
                val dz = s.netPos.z - s.pos.z
                if (dx * dx + dy * dy + dz * dz > 36f) {
                    s.pos.set(s.netPos)
                    s.yaw = s.netYaw
                    s.pitch = s.netPitch
                    s.vel.set(0f, 0f, 0f)
                    continue
                }
                s.pos.x += dx * k
                s.pos.y += dy * k
                s.pos.z += dz * k
                s.yaw = MathUtil.lerpAngle(s.yaw, s.netYaw, k)
                s.pitch = MathUtil.lerp(s.pitch, s.netPitch, k)
            }

            val sx = s.pos.x - prevX
            val sz = s.pos.z - prevZ
            s.vel.x = sx / dt
            s.vel.z = sz / dt
            val moved = sqrt(sx * sx + sz * sz)
            if (s.alive && moved > 0.002f) s.walkCycle += moved * 1.45f
            s.hitFlash = max(0f, s.hitFlash - dt * 5f)
        }
    }

    private fun updatePlayer(dt: Float) {
        val p = player
        if (!p.alive) {
            nearbyWeaponPickup = null
            input.aiming = false
            input.crouching = false
            input.firing = false
            input.sprintLock = false
            input.clearOneShots()
            if (!isLanClientMode) {
                p.respawnTimer -= dt
                if (p.respawnTimer <= 0f) respawnSoldier(p)
            }
            return
        }

        val (dyaw, dpitch) = input.consumeLookDelta()
        val sensScale = if (p.aiming && p.activeWeapon.type.isSniperScope) 0.36f else if (p.aiming) 0.62f else 1.0f
        p.yaw = MathUtil.normalizeAngle(p.yaw - dyaw * sensScale)
        p.pitch = MathUtil.clamp(p.pitch - dpitch * sensScale, -1.18f, 1.18f)
        applyCodmAimAssist(p, dt)

        // Crouching out of a sprint is a slide.
        if (p.sprinting && input.crouching && p.onGround && p.slideTimer <= 0f) {
            p.slideTimer = SLIDE_SEC
            sound.playSlide()
        }
        p.crouching = input.crouching
        p.aiming = input.aiming && p.slideTimer <= 0f
        // As in CODM, firing, aiming or crouching (which slides first) drops the sprint lock.
        if (input.firing || input.aiming || input.crouching) input.sprintLock = false
        val moveX = if (input.sprintLock) 0f else input.moveX
        val moveY = if (input.sprintLock) 1f else input.moveY

        // Push the stick fully forward to sprint (COD Mobile style).
        val wantsSprint = moveY > 0.92f && !p.aiming && !input.firing && !p.crouching && p.slideTimer <= 0f
        if (p.sprinting && input.firing) p.fireCooldown = max(p.fireCooldown, SPRINT_OUT_SEC)
        p.sprinting = wantsSprint

        val fwdX = -sin(p.yaw); val fwdZ = -cos(p.yaw)
        val rightX = cos(p.yaw); val rightZ = -sin(p.yaw)
        if (p.slideTimer > 0f) {
            p.slideTimer -= dt
            val speed = MathUtil.lerp(5f, 12f, (p.slideTimer / SLIDE_SEC).coerceIn(0f, 1f))
            val len = p.vel.horizLength()
            val dirX = if (len > 0.1f) p.vel.x / len else fwdX
            val dirZ = if (len > 0.1f) p.vel.z / len else fwdZ
            p.vel.x = dirX * speed
            p.vel.z = dirZ * speed
            p.crouching = true
            if (p.slideTimer <= 0f) {
                input.crouching = false
                p.crouching = false
            }
        } else {
            val baseSpeed = when {
                p.sprinting -> 9.6f
                p.crouching -> 3.6f
                p.aiming -> 4.0f
                else -> 6.6f
            }
            val speed = if (overdriveTimer > 0f) baseSpeed * 1.45f else baseSpeed
            val wishX = (rightX * moveX + fwdX * moveY) * speed
            val wishZ = (rightZ * moveX + fwdZ * moveY) * speed
            p.vel.x = MathUtil.lerp(p.vel.x, wishX, (dt * 14f).coerceAtMost(1f))
            p.vel.z = MathUtil.lerp(p.vel.z, wishZ, (dt * 14f).coerceAtMost(1f))
        }

        // Recoil settles back down quickly once the trigger is released (CODM feel).
        if (p.recoilDebt > 0f && (!input.firing || p.activeWeapon.ammoInMag <= 0 || !p.activeWeapon.type.automatic)) {
            val back = min(p.recoilDebt, dt * 0.58f)
            p.recoilDebt -= back
            p.pitch = MathUtil.clamp(p.pitch - back, -1.18f, 1.18f)
        }

        if (input.jumpRequested) {
            input.jumpRequested = false
            if (p.onGround) {
                p.vel.y = 7.0f
                p.onGround = false
                p.slideTimer = 0f
                p.crouching = false
                input.crouching = false
            }
        }

        if (input.streakRequested) {
            input.streakRequested = false
            useScorestreak(p)
        }

        if (input.swapRequested) {
            input.swapRequested = false
            p.activeSlot = 1 - p.activeSlot
            p.reloadTimer = 0f
            p.fireCooldown = 0.22f
            if (isLanClientMode) {
                weaponSwapHoldoff = 0.40f
                onClientNetAction?.invoke()
            }
            sound.playSwap()
        }

        if (input.reloadRequested) {
            input.reloadRequested = false
            if (isLanClientMode) {
                netReloadSeq++
                onClientNetAction?.invoke()
            }
            startReload(p)
        }

        if (input.grenadeRequested) {
            input.grenadeRequested = false
            if (isLanClientMode) {
                if (p.grenades > 0) {
                    p.grenades--
                    netGrenadeSeq++
                    onClientNetAction?.invoke()
                    sound.playMelee()
                }
            } else {
                throwGrenade(p)
            }
        }

        if (input.meleeRequested) {
            input.meleeRequested = false
            if (isLanClientMode) {
                if (p.meleeCooldown <= 0f) {
                    p.meleeCooldown = 0.65f
                    p.meleeAnim = 1.0f
                    netMeleeSeq++
                    onClientNetAction?.invoke()
                    sound.playMelee()
                }
            } else {
                performMelee(p)
            }
        }

        stepSoldierPhysicsAndTimers(p, dt)

        if (input.firing) {
            if (isLanClientMode) {
                if (p.fireCooldown <= 0f && p.reloadTimer <= 0f && p.activeWeapon.ammoInMag > 0) {
                    val w = p.activeWeapon.type
                    p.activeWeapon.ammoInMag--
                    p.fireCooldown = w.fireInterval
                    p.muzzleFlash = 1.0f
                    p.revealTimer = 1.6f
                    ammoSyncHoldoff = 0.22f
                    netFireYaw = p.yaw
                    netFirePitch = p.pitch
                    netFireSeq++
                    onClientNetAction?.invoke()
                    pRecoil(p, w.recoilPitch)
                    sound.playWeaponShot(w.id)
                    camShake = max(camShake, when (w) {
                        WeaponType.SNIPER -> 0.18f
                        WeaponType.SHOTGUN -> 0.16f
                        WeaponType.RIFLE -> 0.045f
                        else -> 0.04f
                    })
                    val eye = Vec3(p.pos.x, p.pos.y + p.eyeHeight, p.pos.z)
                    val dir = MathUtil.forwardFromYawPitch(p.yaw, p.pitch)
                    val dist = map.raycast(eye, dir, w.range)
                    val hitPt = eye + dir * dist
                    tracers.spawn(eye + dir * 0.6f, hitPt, 0.08f, true)
                    spawnShellCasing(p)
                    if (dist < w.range - 0.1f) spawnWallImpact(hitPt, dir)
                    if (p.activeWeapon.ammoInMag <= 0) startReload(p)
                }
            } else {
                tryFireWeapon(p)
            }
        }
    }

    private fun updateBot(b: SoldierEntity, dt: Float) {
        if (!b.alive) {
            b.respawnTimer -= dt
            if (b.respawnTimer <= 0f) respawnSoldier(b)
            return
        }

        val threat = botSkill.threat
        var bestEnemy: SoldierEntity? = null
        var bestDist = 42f + threat * 20f
        val eye = Vec3(b.pos.x, b.pos.y + b.eyeHeight, b.pos.z)
        for (other in soldiers) {
            if (other.id == b.id || !other.alive || isTeammate(b, other)) continue
            val d = b.pos.dist(other.pos)
            if (d < bestDist) {
                val targetCenter = Vec3(other.pos.x, other.pos.y + 1.18f, other.pos.z)
                val dir = (targetCenter - eye).normalized()
                val hitWall = map.raycast(eye, dir, d)
                if (hitWall >= d - 0.6f) {
                    bestDist = d
                    bestEnemy = other
                }
            }
        }

        b.sprinting = false
        val speed = if (bestEnemy != null) (5.4f + threat * 0.9f) else (6.4f + threat * 0.6f)
        if (bestEnemy != null) {
            val leadSec = (bestDist / 55f).coerceAtMost(0.28f) * threat
            val targetX = bestEnemy.pos.x + bestEnemy.vel.x * leadSec
            val targetZ = bestEnemy.pos.z + bestEnemy.vel.z * leadSec
            val isCommando = botSkill.accuracy <= 0.012f
            val aimHeight = when {
                isCommando -> if (b.aiBurstLeft % 2 == 0) 1.56f else 1.44f
                threat >= 0.70f -> 1.34f
                else -> 1.15f
            }
            val dx = targetX - b.pos.x
            val dz = targetZ - b.pos.z
            val dy = (bestEnemy.pos.y + aimHeight) - (b.pos.y + b.eyeHeight)
            val horiz = max(0.1f, sqrt(dx * dx + dz * dz))
            val desiredYaw = atan2(-dx, -dz)
            val desiredPitch = atan2(dy, horiz).coerceIn(-0.9f, 0.9f)

            val trackSpeed = 7.5f + threat * 11.0f
            b.yaw = MathUtil.lerpAngle(b.yaw, desiredYaw, (dt * trackSpeed).coerceAtMost(1f))
            b.pitch = MathUtil.lerp(b.pitch, desiredPitch, (dt * trackSpeed).coerceAtMost(1f))

            b.aiStrafeTimer -= dt
            if (b.aiStrafeTimer <= 0f) {
                b.aiStrafeDir = if (rng.nextBoolean()) 1f else -1f
                b.aiStrafeTimer = (0.9f - threat * 0.42f) + rng.nextFloat() * (1.4f - threat * 0.65f)
            }
            val rightX = cos(b.yaw); val rightZ = -sin(b.yaw)
            val fwdX = -sin(b.yaw); val fwdZ = -cos(b.yaw)
            val approach = when {
                b.hp < 32f -> -0.65f
                bestDist > 18f -> 0.55f
                bestDist < 5.5f -> -0.45f
                else -> 0f
            }

            b.aiCoverTimer -= dt
            if (b.hp >= 55f) {
                b.aiCoverWp = -1
            } else if (b.aiCoverTimer <= 0f) {
                b.aiCoverTimer = 0.8f
                b.aiCoverWp = findCoverWaypoint(b, bestEnemy)
            }
            val coverWp = if (b.aiCoverWp >= 0) map.waypoints[b.aiCoverWp] else null
            if (coverWp != null && abs(coverWp.x - b.pos.x) + abs(coverWp.z - b.pos.z) > 1.5f) {
                val cx = coverWp.x - b.pos.x
                val cz = coverWp.z - b.pos.z
                val cl = max(0.1f, sqrt(cx * cx + cz * cz))
                b.vel.x = MathUtil.lerp(b.vel.x, (cx / cl) * speed, dt * 7f)
                b.vel.z = MathUtil.lerp(b.vel.z, (cz / cl) * speed, dt * 7f)
            } else {
                b.vel.x = MathUtil.lerp(b.vel.x, (rightX * b.aiStrafeDir * 0.72f + fwdX * approach) * speed, dt * 7f)
                b.vel.z = MathUtil.lerp(b.vel.z, (rightZ * b.aiStrafeDir * 0.72f + fwdZ * approach) * speed, dt * 7f)
            }

            b.aiReactTimer += dt
            if (b.aiBurstPause > 0f) b.aiBurstPause -= dt
            if (b.aiReactTimer >= botSkill.reaction && b.aiBurstPause <= 0f) {
                val sitScale = (1f - threat * 0.68f).coerceAtLeast(0.25f)
                val situational = (bestDist * 0.0003f +
                    b.vel.horizLength() * 0.0015f +
                    bestEnemy.vel.horizLength() * 0.0020f) * sitScale
                val before = b.activeWeapon.ammoInMag
                tryFireWeapon(b, extraSpread = botSkill.accuracy + situational, fireScale = botSkill.fireRateScale)
                if (b.activeWeapon.ammoInMag < before) {
                    b.aiBurstLeft--
                    if (b.aiBurstLeft <= 0) {
                        val minBurst = 3 + (threat * 3.5f).toInt()
                        b.aiBurstLeft = minBurst + rng.nextInt(4)
                        val pauseBase = (0.25f - threat * 0.17f).coerceAtLeast(0.07f)
                        val pauseJitter = (0.55f - threat * 0.44f).coerceAtLeast(0.09f)
                        b.aiBurstPause = pauseBase + rng.nextFloat() * pauseJitter
                    }
                }
            }
        } else {
            b.aiReactTimer = 0f
            val wp = map.waypoints[b.aiTargetWaypoint % map.waypoints.size]
            val dx = wp.x - b.pos.x
            val dz = wp.z - b.pos.z
            val d = sqrt(dx * dx + dz * dz)
            b.aiStuckTimer += dt
            if (b.aiStuckTimer >= 0.85f) {
                val moved = hypot((b.pos.x - b.aiLastX).toDouble(), (b.pos.z - b.aiLastZ).toDouble()).toFloat()
                b.aiLastX = b.pos.x
                b.aiLastZ = b.pos.z
                b.aiStuckTimer = 0f
                if (moved < 0.45f) {
                    if (b.onGround) {
                        b.vel.y = 7.4f
                        b.onGround = false
                    }
                    b.aiTargetWaypoint = pickReachableWaypoint(b)
                }
            }
            if (d < 2.5f) {
                b.aiTargetWaypoint = pickReachableWaypoint(b)
                b.aiStuckTimer = 0f
            } else {
                val desiredYaw = atan2(-dx, -dz)
                b.yaw = MathUtil.lerpAngle(b.yaw, desiredYaw, dt * 5.5f)
                b.pitch = MathUtil.lerp(b.pitch, 0f, dt * 4f)
                b.sprinting = d > 10f
                val run = if (b.sprinting) 8.4f else speed
                b.vel.x = MathUtil.lerp(b.vel.x, (dx / d) * run, dt * 6f)
                b.vel.z = MathUtil.lerp(b.vel.z, (dz / d) * run, dt * 6f)
            }
        }

        stepSoldierPhysicsAndTimers(b, dt)
    }

    private fun pickReachableWaypoint(b: SoldierEntity): Int {
        val count = map.waypoints.size
        if (count == 0) return 0
        val sameLevel = ArrayList<Int>(count)
        for (i in 0 until count) {
            val wp = map.waypoints[i]
            if (i != b.aiTargetWaypoint && abs(wp.y - b.pos.y) < 1.8f && wp.distSq(b.pos) > 9f) {
                sameLevel.add(i)
            }
        }
        if (sameLevel.isEmpty()) return rng.nextInt(count)
        // Hunt instead of camp: most of the time head for the spots nearest the closest enemy.
        var foe: SoldierEntity? = null
        var foeD = Float.MAX_VALUE
        for (o in soldiers) {
            if (o.id == b.id || !o.alive || isTeammate(b, o)) continue
            val d = b.pos.distSq(o.pos)
            if (d < foeD) { foeD = d; foe = o }
        }
        if (foe != null && rng.nextFloat() < 0.75f) {
            val near = sameLevel.sortedBy { map.waypoints[it].distSq(foe.pos) }.take(4)
            return near[rng.nextInt(near.size)]
        }
        return sameLevel[rng.nextInt(sameLevel.size)]
    }

    private fun findCoverWaypoint(b: SoldierEntity, enemy: SoldierEntity): Int {
        val target = Vec3(enemy.pos.x, enemy.pos.y + 1.15f, enemy.pos.z)
        var best = -1
        var bestD = 18f * 18f
        for ((i, wp) in map.waypoints.withIndex()) {
            val d2 = wp.distSq(b.pos)
            if (d2 >= bestD) continue
            val eye = Vec3(wp.x, wp.y + 1.2f, wp.z)
            val dist = eye.dist(target)
            if (dist < 1f) continue
            if (map.raycast(eye, (target - eye).normalized(), dist) < dist - 0.6f) {
                best = i
                bestD = d2
            }
        }
        return best
    }

    private fun stepSoldierTimersOnly(s: SoldierEntity, dt: Float) {
        s.fireCooldown = max(0f, s.fireCooldown - dt)
        s.meleeCooldown = max(0f, s.meleeCooldown - dt)
        s.meleeAnim = max(0f, s.meleeAnim - dt * 4.5f)
        s.hitFlash = max(0f, s.hitFlash - dt * 5.0f)
        s.muzzleFlash = max(0f, s.muzzleFlash - dt * 14.0f)
        if (s.spawnProtectTimer > 0f) s.spawnProtectTimer = max(0f, s.spawnProtectTimer - dt)
        s.adsAmount = MathUtil.clamp(s.adsAmount + (if (s.aiming) dt else -dt) / ADS_SEC, 0f, 1f)
        s.bloom = max(0f, s.bloom - dt * 0.075f)
        s.revealTimer = max(0f, s.revealTimer - dt)
        s.timeSinceDamaged += dt
        if (s.timeSinceDamaged > 4.0f && s.hp < s.maxHp) {
            s.hp = min(s.maxHp, s.hp + 12f * dt)
        }

        if (s.reloadTimer > 0f) {
            val reloadScale = if (s.isPlayer && overdriveTimer > 0f) 2.0f else 1.0f
            s.reloadTimer -= dt * reloadScale
            if (s.reloadTimer <= 0f) {
                val w = s.activeWeapon
                val need = w.type.magSize - w.ammoInMag
                val take = min(need, w.ammoReserve)
                w.ammoInMag += take
                w.ammoReserve -= take
            }
        }
    }

    private fun stepSoldierPhysicsAndTimers(s: SoldierEntity, dt: Float) {
        s.vel.y -= 20.5f * dt
        s.onGround = map.moveAndCollide(s.pos, s.vel, 0.42f, s.hitboxHeight, dt)

        val horizSpeed = s.vel.horizLength()
        if (s.onGround && horizSpeed > 0.35f) {
            s.walkCycle += dt * horizSpeed * 1.45f
        }

        stepSoldierTimersOnly(s, dt)

        collectSupplies(s)

        if (s.isPlayer) {
            val closest = nearestWeaponPickup(s, 6.76f) // 2.6m manual pickup radius
            nearbyWeaponPickup = closest
            if (input.pickupRequested) {
                input.pickupRequested = false
                if (closest != null) {
                    takeWeapon(s, closest)
                    if (isLanClientMode) {
                        weaponSwapHoldoff = 0.45f
                        netPickupSeq++
                        onClientNetAction?.invoke()
                    }
                    nearbyWeaponPickup = null
                    sound.playPickup()
                    killFeed.push("PICKED UP ${closest.weaponType!!.shortName}", 2.6f, true)
                }
            }
        } else if (!s.isRemoteHuman) {
            // Bots still pick up weapons when walking over them
            nearestWeaponPickup(s, 2.2f)?.let { takeWeapon(s, it) }
        }
    }

    private fun distSqToPickup(s: SoldierEntity, pk: PickupSpawn): Float {
        val dx = s.pos.x - pk.x
        val dy = (s.pos.y + 0.9f) - pk.y
        val dz = s.pos.z - pk.z
        return dx * dx + dy * dy + dz * dz
    }

    private fun nearestWeaponPickup(s: SoldierEntity, maxDistSq: Float): PickupSpawn? =
        map.pickups
            .filter { it.weaponType != null && it.cooldown <= 0f && distSqToPickup(s, it) < maxDistSq }
            .minByOrNull { distSqToPickup(s, it) }

    private fun takeWeapon(s: SoldierEntity, pk: PickupSpawn) {
        val type = pk.weaponType ?: return
        s.slots[s.activeSlot] = WeaponSlot(type)
        s.reloadTimer = 0f
        pk.cooldown = 18f
    }

    /** Health / ammo / grenade crates are collected just by walking over them. */
    private fun collectSupplies(s: SoldierEntity) {
        for (pk in map.pickups) {
            if (pk.cooldown > 0f || pk.weaponType != null || distSqToPickup(s, pk) >= 2.4f) continue
            val needsGrenade = (s.isPlayer || s.isRemoteHuman) && s.grenades < 3
            if (s.hp < s.maxHp || needsGrenade || s.activeWeapon.ammoReserve < s.activeWeapon.type.reserveMax) {
                if (!isLanClientMode) s.hp = min(s.maxHp, s.hp + 55f)
                if (s.isPlayer || s.isRemoteHuman) s.grenades = min(3, s.grenades + 1)
                s.activeWeapon.ammoReserve = s.activeWeapon.type.reserveMax
                pk.cooldown = 14f
                if (s.isPlayer) sound.playPickup()
            }
        }
    }

    private fun startReload(s: SoldierEntity) {
        if (s.reloadTimer > 0f) return
        val w = s.activeWeapon
        if (w.ammoInMag >= w.type.magSize || w.ammoReserve <= 0) return
        s.reloadTimer = w.type.reloadTime
        if (s.isPlayer) sound.playReload(w.type.id)
    }

    private fun tryFireWeapon(s: SoldierEntity, extraSpread: Float = 0f, fireScale: Float = 1f) {
        if (s.fireCooldown > 0f || s.reloadTimer > 0f) return
        val slot = s.activeWeapon
        if (slot.ammoInMag <= 0) {
            startReload(s)
            return
        }

        val w = slot.type
        slot.ammoInMag--
        s.fireCooldown = w.fireInterval * fireScale
        s.muzzleFlash = 1.0f
        s.spawnProtectTimer = 0f

        val eye = Vec3(s.pos.x, s.pos.y + s.eyeHeight, s.pos.z)
        val baseDir = MathUtil.forwardFromYawPitch(s.yaw, s.pitch)
        // Accuracy tightens as the sights come up, and blooms under sustained fire.
        val sightSpread = MathUtil.lerp(w.spreadRad, w.adsSpreadRad, s.adsAmount)
        val baseSpread = sightSpread * (if (s.crouching) 0.65f else 1f) + s.bloom * (1f - s.adsAmount * 0.6f) + extraSpread
        if (s.isPlayer || s.isRemoteHuman) s.bloom = min(0.016f, s.bloom + 0.0016f + w.recoilPitch * 0.05f)
        s.revealTimer = 1.6f

        val right = Vec3(cos(s.yaw), 0f, -sin(s.yaw))
        val muzzle = eye + right * 0.28f + baseDir * 0.55f + Vec3(0f, -0.15f, 0f)

        for (pellet in 0 until w.pellets) {
            val sx = (rng.nextFloat() * 2f - 1f) * baseSpread
            val sy = (rng.nextFloat() * 2f - 1f) * baseSpread
            val sz = (rng.nextFloat() * 2f - 1f) * baseSpread
            val dir = Vec3(baseDir.x + sx, baseDir.y + sy, baseDir.z + sz).normalized()

            val wallDist = map.raycast(eye, dir, w.range)
            var bestDist = wallDist
            var hitTarget: SoldierEntity? = null
            var isHeadshot = false

            for (other in soldiers) {
                if (other.id == s.id || !other.alive || isTeammate(s, other)) continue
                val t = rayHitSoldier(eye, dir, other, bestDist)
                if (t >= 0f && t < bestDist) {
                    bestDist = t
                    hitTarget = other
                    isHeadshot = lastHitWasHead
                }
            }

            val hitPoint = eye + dir * bestDist
            tracers.spawn(muzzle, hitPoint, 0.095f, s.isPlayer)
            if (isLanHostMode && (pellet == 0 || (w == WeaponType.SHOTGUN && pellet == 3))) {
                netTracerLog.add(
                    NetTracerEvent(
                        seq = nextNetTracerSeq++,
                        shooterId = s.id,
                        weaponId = w.id,
                        sx = muzzle.x, sy = muzzle.y, sz = muzzle.z,
                        ex = hitPoint.x, ey = hitPoint.y, ez = hitPoint.z
                    )
                )
                while (netTracerLog.size > 14) netTracerLog.removeAt(0)
            }

            if (hitTarget != null) {
                spawnBloodBurst(hitPoint, dir, if (isHeadshot) 5 else 3)
                val dmg = w.damage * (if (isHeadshot) 1.75f else 1.0f) * rangeDamageScale(w, bestDist)
                applyDamage(hitTarget, s, dmg, if (isHeadshot) "${w.shortName} HS" else w.shortName)
            } else if (wallDist < w.range - 0.1f && (pellet == 0 || (w == WeaponType.SHOTGUN && pellet % 2 == 0))) {
                spawnWallImpact(hitPoint, dir)
            }
        }

        spawnShellCasing(s)

        if (s.isPlayer) {
            pRecoil(s, w.recoilPitch)
            sound.playWeaponShot(w.id)
            camShake = max(camShake, when (w) {
                WeaponType.SNIPER -> 0.18f
                WeaponType.SHOTGUN -> 0.16f
                WeaponType.RIFLE -> 0.045f
                else -> 0.04f
            })
        } else {
            sound.playWeaponShotAtDistance(w.id, s.pos.dist(player.pos))
        }

        if (slot.ammoInMag <= 0) startReload(s)
    }

    private var lastHitWasHead = false

    private fun rayCylinderHit(
        eye: Vec3, dir: Vec3,
        cx: Float, cz: Float, yMin: Float, yMax: Float, r: Float, maxDist: Float
    ): Float {
        val ox = eye.x - cx
        val oz = eye.z - cz
        val a = dir.x * dir.x + dir.z * dir.z
        val b = 2f * (ox * dir.x + oz * dir.z)
        val c = ox * ox + oz * oz - r * r
        var best = -1f

        if (a > 1e-6f) {
            val disc = b * b - 4f * a * c
            if (disc >= 0f) {
                val sd = sqrt(disc)
                val t0 = (-b - sd) / (2f * a)
                val t1 = (-b + sd) / (2f * a)
                if (t0 in 0f..maxDist) {
                    val y0 = eye.y + dir.y * t0
                    if (y0 in yMin..yMax) best = t0
                }
                if (best < 0f && t1 in 0f..maxDist) {
                    val y1 = eye.y + dir.y * t1
                    if (y1 in yMin..yMax) best = t1
                }
            }
        }
        if (abs(dir.y) > 1e-5f) {
            for (capY in floatArrayOf(yMin, yMax)) {
                val t = (capY - eye.y) / dir.y
                if (t in 0f..maxDist && (best < 0f || t < best)) {
                    val hx = eye.x + dir.x * t - cx
                    val hz = eye.z + dir.z * t - cz
                    if (hx * hx + hz * hz <= r * r) best = t
                }
            }
        }
        return best
    }

    internal fun testRayHitSoldier(eye: Vec3, dir: Vec3, o: SoldierEntity, maxDist: Float): Pair<Float, Boolean> {
        val d = rayHitSoldier(eye, dir, o, maxDist)
        return Pair(d, lastHitWasHead)
    }

    private fun rayHitSoldier(eye: Vec3, dir: Vec3, o: SoldierEntity, maxDist: Float): Float {
        val h = o.hitboxHeight
        val headY = o.pos.y + h - 0.18f
        val head = MathUtil.raySphereHit(eye, dir, Vec3(o.pos.x, headY, o.pos.z), 0.23f, maxDist)
        val body = rayCylinderHit(eye, dir, o.pos.x, o.pos.z, o.pos.y, o.pos.y + h - 0.34f, 0.36f, maxDist)

        if (head >= 0f && (body < 0f || head <= body + 0.04f)) {
            lastHitWasHead = true
            return head
        }
        lastHitWasHead = false
        return body
    }

    /** CODM-style soft sticky aim assist when aiming or firing near a visible enemy. */
    private fun applyCodmAimAssist(p: SoldierEntity, dt: Float) {
        if (!p.aiming && !input.firing) return
        val eye = Vec3(p.pos.x, p.pos.y + p.eyeHeight, p.pos.z)
        val fwd = MathUtil.forwardFromYawPitch(p.yaw, p.pitch)
        val maxRange = p.activeWeapon.type.range
        val minDot = if (p.aiming) 0.986f else 0.990f // ~9.5 deg ADS / ~8 deg hip
        var bestTarget: SoldierEntity? = null
        var bestDot = minDot
        for (other in soldiers) {
            if (other.id == p.id || !other.alive || isTeammate(p, other)) continue
            val aimPt = Vec3(other.pos.x, other.pos.y + other.hitboxHeight * 0.68f, other.pos.z)
            val dist = eye.dist(aimPt)
            if (dist < 1.2f || dist > maxRange) continue
            val toTarget = (aimPt - eye) * (1f / dist)
            val dot = fwd.dot(toTarget)
            if (dot > bestDot) {
                val wall = map.raycast(eye, toTarget, dist)
                if (wall >= dist - 0.55f) {
                    bestDot = dot
                    bestTarget = other
                }
            }
        }
        val t = bestTarget ?: return
        val dx = t.pos.x - eye.x
        val dz = t.pos.z - eye.z
        val dy = (t.pos.y + t.hitboxHeight * 0.68f) - eye.y
        val horiz = max(0.1f, sqrt(dx * dx + dz * dz))
        val desiredYaw = atan2(-dx, -dz)
        val desiredPitch = atan2(dy, horiz).coerceIn(-1.12f, 1.12f)
        val pull = (dt * (if (input.firing || p.aiming) 5.2f else 2.2f)).coerceAtMost(0.28f)
        p.yaw = MathUtil.lerpAngle(p.yaw, desiredYaw, pull)
        p.pitch = MathUtil.lerp(p.pitch, desiredPitch, pull)
    }

    private fun spawnBloodBurst(hitPos: Vec3, shotDir: Vec3, count: Int) {
        for (i in 0 until count) {
            val sx = (rng.nextFloat() * 2f - 1f) * 0.9f
            val sy = (rng.nextFloat() - 0.25f) * 0.8f
            val sz = (rng.nextFloat() * 2f - 1f) * 0.9f
            val vel = Vec3(shotDir.x * 0.9f + sx, sy, shotDir.z * 0.9f + sz)
            val life = 0.20f + rng.nextFloat() * 0.12f
            val size = 0.11f + rng.nextFloat() * 0.08f
            bloodFx.add(BloodFx(hitPos.copyVec(), vel, life, life, size))
        }
        while (bloodFx.size > 40) bloodFx.removeAt(0)
    }

    private fun spawnShellCasing(s: SoldierEntity) {
        val rightX = cos(s.yaw)
        val rightZ = -sin(s.yaw)
        val fwdX = -sin(s.yaw)
        val fwdZ = -cos(s.yaw)
        val origin = Vec3(
            s.pos.x + rightX * 0.24f + fwdX * 0.30f,
            s.pos.y + s.eyeHeight - 0.14f,
            s.pos.z + rightZ * 0.24f + fwdZ * 0.30f
        )
        val spd = 2.0f + rng.nextFloat() * 1.1f
        val vel = Vec3(
            s.vel.x * 0.3f + rightX * spd + (rng.nextFloat() - 0.5f) * 0.5f,
            2.4f + rng.nextFloat() * 1.0f,
            s.vel.z * 0.3f + rightZ * spd + (rng.nextFloat() - 0.5f) * 0.5f
        )
        shellCasings.add(ShellCasing(origin, vel, rng.nextFloat() * 360f, 480f + rng.nextFloat() * 420f))
        while (shellCasings.size > 36) shellCasings.removeAt(0)
    }

    private fun spawnWallImpact(hitPos: Vec3, shotDir: Vec3) {
        val backPos = Vec3(hitPos.x - shotDir.x * 0.04f, hitPos.y - shotDir.y * 0.04f, hitPos.z - shotDir.z * 0.04f)
        impactDecals.add(ImpactDecal(backPos, 14.0f, 14.0f, 0.11f + rng.nextFloat() * 0.04f))
        while (impactDecals.size > 48) impactDecals.removeAt(0)
        for (i in 0 until 4) {
            val sv = Vec3(
                -shotDir.x * (2.2f + rng.nextFloat() * 2.5f) + (rng.nextFloat() * 2f - 1f) * 2.2f,
                1.4f + rng.nextFloat() * 2.4f,
                -shotDir.z * (2.2f + rng.nextFloat() * 2.5f) + (rng.nextFloat() * 2f - 1f) * 2.2f
            )
            val life = 0.15f + rng.nextFloat() * 0.12f
            impactSparks.add(ImpactSpark(backPos.copyVec(), sv, life, life))
        }
        while (impactSparks.size > 48) impactSparks.removeAt(0)
    }

    private fun spawnGrenadeSmoke(center: Vec3) {
        for (i in 0 until 12) {
            val ang = (i / 12f) * 6.28318f + rng.nextFloat() * 0.4f
            val rad = 0.4f + rng.nextFloat() * 1.4f
            val pos = Vec3(center.x + cos(ang) * rad, center.y + 0.35f + rng.nextFloat() * 0.6f, center.z + sin(ang) * rad)
            val vel = Vec3(cos(ang) * (0.4f + rng.nextFloat() * 0.7f), 0.75f + rng.nextFloat() * 0.9f, sin(ang) * (0.4f + rng.nextFloat() * 0.7f))
            val life = 2.6f + rng.nextFloat() * 1.2f
            smokePuffs.add(SmokePuff(pos, vel, life, life, 0.50f + rng.nextFloat() * 0.25f, 2.0f + rng.nextFloat() * 0.85f))
        }
        while (smokePuffs.size > 36) smokePuffs.removeAt(0)
    }

    private fun pRecoil(s: SoldierEntity, amount: Float) {
        val kick = amount * (if (s.aiming) 0.45f else 0.78f)
        s.pitch = MathUtil.clamp(s.pitch + kick, -1.18f, 1.18f)
        s.yaw = MathUtil.normalizeAngle(s.yaw + (rng.nextFloat() * 2f - 1f) * kick * 0.12f)
        s.recoilDebt = min(0.08f, s.recoilDebt + kick * 0.55f)
    }

    /** Full damage up close, falling to 65% at maximum range. Snipers do not fall off. */
    internal fun rangeDamageScale(w: WeaponType, dist: Float): Float {
        if (w.isSniperScope) return 1f
        val start = w.range * 0.40f
        if (dist <= start) return 1f
        val t = ((dist - start) / (w.range - start)).coerceIn(0f, 1f)
        return 1f - 0.35f * t
    }

    private fun performMelee(s: SoldierEntity) {
        if (s.meleeCooldown > 0f) return
        s.meleeCooldown = 0.65f
        s.meleeAnim = 1.0f
        s.spawnProtectTimer = 0f
        if (s.isPlayer) sound.playMelee()

        val fwd = MathUtil.forwardFromYawPitch(s.yaw, 0f)
        for (other in soldiers) {
            if (other.id == s.id || !other.alive || isTeammate(s, other)) continue
            val d = s.pos.dist(other.pos)
            if (d < 2.7f) {
                val toTarget = (other.pos - s.pos).normalized()
                if (toTarget.dot(fwd) > 0.25f) {
                    other.vel.x += fwd.x * 7f
                    other.vel.z += fwd.z * 7f
                    spawnBloodBurst(Vec3(other.pos.x, other.pos.y + 1.15f, other.pos.z), fwd, 4)
                    applyDamage(other, s, 65f, "MELEE")
                }
            }
        }
    }

    private fun throwGrenade(s: SoldierEntity) {
        if (s.grenades <= 0) return
        s.grenades--
        s.spawnProtectTimer = 0f
        val eye = Vec3(s.pos.x, s.pos.y + s.eyeHeight, s.pos.z)
        val dir = MathUtil.forwardFromYawPitch(s.yaw, (s.pitch + 0.22f).coerceAtMost(1.1f))
        grenades.add(
            LiveGrenade(
                ownerId = s.id,
                pos = eye + dir * 0.7f,
                vel = dir * 16.5f + Vec3(0f, 3.5f, 0f),
                fuse = 1.85f
            )
        )
        if (s.isPlayer) sound.playMelee()
    }

    private fun updateGrenades(dt: Float) {
        val toDetonate = mutableListOf<LiveGrenade>()
        for (g in grenades) {
            g.fuse -= dt
            g.vel.y -= 18.5f * dt
            val prevY = g.pos.y
            val onFloor = map.moveAndCollide(g.pos, g.vel, 0.16f, 0.32f, dt)
            if (onFloor) {
                g.vel.x *= 0.80f
                g.vel.z *= 0.80f
                if (abs(prevY - g.pos.y) > 0.02f) g.vel.y = 2.4f
            }
            if (g.fuse <= 0f) toDetonate.add(g)
        }
        for (g in toDetonate) {
            detonateGrenade(g)
            grenades.remove(g)
        }
    }

    private fun detonateGrenade(g: LiveGrenade) {
        explosions.add(ExplosionFx(g.pos.copyVec()))
        spawnGrenadeSmoke(g.pos)
        sound.playExplosion()
        val distToPlayer = g.pos.dist(player.pos)
        if (distToPlayer < 18f) {
            camShake = max(camShake, (1f - distToPlayer / 18f) * 1.15f)
        }
        val attacker = soldiers.firstOrNull { it.id == g.ownerId }
        val blastRadius = if (g.isAirstrike) 5.0f else 6.2f
        for (s in soldiers) {
            if (!s.alive || (g.isAirstrike && s.id == g.ownerId)) continue
            val d = s.pos.dist(g.pos)
            if (d < blastRadius) {
                var falloff = 1f - (d / blastRadius) * 0.78f
                if (d > 0.6f) {
                    val from = Vec3(g.pos.x, g.pos.y + 0.2f, g.pos.z)
                    val to = Vec3(s.pos.x, s.pos.y + 1.0f, s.pos.z)
                    val dist = from.dist(to)
                    if (dist > 0.1f && map.raycast(from, (to - from).normalized(), dist) < dist - 0.5f) falloff *= 0.2f
                }
                val dmg = (if (g.isAirstrike) 170f else 115f) * falloff * (if (s.id == g.ownerId) 0.5f else 1f)
                applyDamage(s, attacker ?: s, dmg, if (g.isAirstrike) "AIRSTRIKE" else "FRAG")
            }
        }
    }

    private fun applyDamage(victim: SoldierEntity, attacker: SoldierEntity, dmg: Float, via: String) {
        if (!victim.alive || victim.spawnProtectTimer > 0f) return
        if (victim.isPlayer && blinkInvulnTimer > 0f) return
        if (attacker.id != victim.id && isTeammate(attacker, victim)) return
        val shielded = victim.isPlayer && aegisShieldTimer > 0f
        val effectiveDmg = if (shielded) dmg * 0.35f else dmg
        victim.hp -= effectiveDmg
        victim.hitFlash = 1.0f
        victim.timeSinceDamaged = 0f

        if (victim.isPlayer && attacker.id != victim.id) {
            // Yaw grows to the left, so the sign is flipped to make positive mean "from the right".
            val toX = attacker.pos.x - victim.pos.x
            val toZ = attacker.pos.z - victim.pos.z
            damageDirAngle = MathUtil.normalizeAngle(victim.yaw - atan2(-toX, -toZ))
            damageDirTimer = 1.2f
        }
        if (victim.isPlayer) {
            damageVignette = min(1f, damageVignette + if (shielded) 0.22f else 0.55f)
            camShake = max(camShake, if (shielded) 0.16f else 0.42f)
        }

        val isHeadshot = via.endsWith(" HS")
        if (attacker.id != victim.id) {
            soldierDamageDealt[attacker.id] = (soldierDamageDealt[attacker.id] ?: 0) + effectiveDmg.toInt().coerceAtLeast(1)
        }
        if (attacker.isPlayer && attacker.id != victim.id) {
            if (damagePopups.size >= 16) damagePopups.removeAt(0)
            val jitterX = (rng.nextFloat() - 0.5f) * 0.35f
            damagePopups.add(
                DamagePopup(
                    pos = Vec3(victim.pos.x + jitterX, victim.pos.y + victim.hitboxHeight + 0.15f, victim.pos.z),
                    amount = effectiveDmg.toInt().coerceAtLeast(1),
                    headshot = isHeadshot,
                    kill = victim.hp <= 0f
                )
            )
        }
        if (victim.hp <= 0f) {
            victim.hp = 0f
            victim.alive = false
            victim.respawnTimer = 2.1f
            victim.deaths++
            victim.lifeStreak = 0
            if (attacker.id != victim.id) {
                attacker.kills++
                attacker.killSeq++
                if (isHeadshot) {
                    soldierHeadshots[attacker.id] = (soldierHeadshots[attacker.id] ?: 0) + 1
                }
                if (via != "AIRSTRIKE") {
                    attacker.lifeStreak++
                    val prevBest = soldierBestStreak[attacker.id] ?: 0
                    if (attacker.lifeStreak > prevBest) soldierBestStreak[attacker.id] = attacker.lifeStreak
                    if (attacker.isRemoteHuman && attacker.lifeStreak == 5) attacker.strikeReady = true
                }
                if (gameMode == GameMode.TDM) {
                    if (attacker.team == 0) teamAlphaScore = min(TDM_SCORE_LIMIT, teamAlphaScore + 1)
                    else teamBravoScore = min(TDM_SCORE_LIMIT, teamBravoScore + 1)
                    if ((teamAlphaScore >= TDM_SCORE_LIMIT || teamBravoScore >= TDM_SCORE_LIMIT) && finalKillSlowMoTimer <= 0f) {
                        finalKillSlowMoTimer = 1.85f
                        triggerCallout("FINAL KILL", "${attacker.name} [$via] ${victim.name}", 2.2f, 0)
                        sound.playSlowMoBoom()
                    }
                }
                if (!firstBloodClaimed) {
                    firstBloodClaimed = true
                    if (calloutTimer <= 0.2f) {
                        triggerCallout("FIRST BLOOD", "${attacker.name} DRAWS FIRST BLOOD", 2.2f, if (attacker.team == 0) 0 else 1)
                    }
                }
            }
            if (victim.isPlayer) {
                victim.aiming = false
                victim.crouching = false
                input.aiming = false
                input.crouching = false
                input.firing = false
                input.clearOneShots()
                currentStreak = 0
                multiKillCount = 0
                multiKillWindow = 0f
                if (attacker.id != victim.id) {
                    lastKillerId = attacker.id
                    val theirs = (rivalryDeathsTo[attacker.id] ?: 0) + 1
                    rivalryDeathsTo[attacker.id] = theirs
                    val yours = rivalryKillsAgainst[attacker.id] ?: 0
                    rivalryBannerText = "YOU $yours – $theirs ${attacker.name}"
                    rivalryBannerTimer = 2.8f
                    if (theirs >= 3 && theirs - yours >= 3) {
                        triggerCallout("NEMESIS", "${attacker.name} LEADS $theirs–$yours", 2.2f, 1)
                    }
                }
            }

            if (attacker.isPlayer && attacker.id != victim.id) {
                if (isHeadshot) playerHeadshots++
                hitMarkerTimer = 0.30f
                hitMarkerKill = true
                hitMarkerHeadshot = isHeadshot
                camShake = max(camShake, 0.22f)
                val yours = (rivalryKillsAgainst[victim.id] ?: 0) + 1
                rivalryKillsAgainst[victim.id] = yours
                val theirs = rivalryDeathsTo[victim.id] ?: 0
                rivalryBannerText = "YOU $yours – $theirs ${victim.name}"
                rivalryBannerTimer = 2.8f
                val isPayback = (victim.id == lastKillerId)
                if (isPayback) lastKillerId = -1
                val isDominating = (yours >= 3 && yours - theirs >= 3)
                onPlayerKillFeedback(
                    isHeadshot = isHeadshot,
                    countsForStreak = via != "AIRSTRIKE",
                    canStrike = true,
                    paybackTarget = if (isPayback) victim.name else null,
                    dominatingTarget = if (!isPayback && isDominating) "${victim.name} · $yours–$theirs" else null
                )
                advanceLiveContracts(
                    isHeadshot = isHeadshot,
                    isPistol = attacker.activeWeapon.type == WeaponType.PISTOL,
                    isCloseRange = attacker.pos.dist(victim.pos) <= 10.5f,
                    streakNow = currentStreak
                )
            }
            val msg = "${attacker.name} [$via] ${victim.name}"
            killFeed.push(msg, 4.5f, attacker.isPlayer || victim.isPlayer)
            checkLeadChange()
        } else {
            if (attacker.id != victim.id) attacker.hitSeq++
            if (attacker.isPlayer) {
                hitMarkerTimer = 0.16f
                hitMarkerKill = false
                hitMarkerHeadshot = isHeadshot
                if (isHeadshot) sound.playHeadshot() else sound.playHit()
            }
        }
    }

    private fun triggerCallout(title: String, sub: String, duration: Float = 2.1f, accent: Int = 0) {
        calloutTitle = title
        calloutSub = sub
        calloutTimer = duration
        calloutAccent = accent
    }

    private fun advanceLiveContracts(isHeadshot: Boolean, isPistol: Boolean, isCloseRange: Boolean, streakNow: Int) {
        for (st in liveContracts) {
            if (st.completed) continue
            val next = when (st.contract.kind) {
                LiveContractKind.KILLS -> st.progress + 1
                LiveContractKind.HEADSHOTS -> st.progress + if (isHeadshot) 1 else 0
                LiveContractKind.STREAK -> max(st.progress, streakNow)
                LiveContractKind.PISTOL_KILLS -> st.progress + if (isPistol) 1 else 0
                LiveContractKind.CLOSE_KILLS -> st.progress + if (isCloseRange) 1 else 0
            }.coerceAtMost(st.contract.target)
            st.progress = next
            if (st.progress >= st.contract.target) {
                st.completed = true
                contractCoinsEarned += st.contract.coinReward
                contractXpEarned += st.contract.xpReward
                contractBannerText = "CONTRACT COMPLETE · ${st.contract.title}"
                contractBannerSub = "+${st.contract.coinReward} COINS  ·  +${st.contract.xpReward} XP"
                contractBannerTimer = 3.2f
                sound.playContractComplete()
            }
        }
    }

    private fun onPlayerKillFeedback(
        isHeadshot: Boolean,
        countsForStreak: Boolean,
        canStrike: Boolean,
        paybackTarget: String? = null,
        dominatingTarget: String? = null
    ) {
        var earned = ""
        if (countsForStreak) {
            currentStreak++
            if (currentStreak == 3) {
                uavReady = true
                earned = "UAV READY · TAP TO CALL"
            }
            // Joined LAN players learn about their airstrike from the host instead.
            if (currentStreak == 5 && canStrike) {
                airstrikeReady = true
                earned = "AIRSTRIKE READY · TAP TO CALL"
            }
        }
        val wasAbilityReady = abilityCharge >= 1f
        abilityCharge = min(1f, abilityCharge + equippedAbility.killBoostSec / equippedAbility.chargeSec)
        if (!wasAbilityReady && abilityCharge >= 1f && earned.isEmpty()) {
            earned = "${equippedAbility.displayName} READY · TAP TO USE"
        }
        if (currentStreak > bestStreak) bestStreak = currentStreak
        multiKillCount = if (multiKillWindow > 0f) multiKillCount + 1 else 1
        multiKillWindow = 4.5f
        killMedalAge = 0f

        hitPopupText = if (isHeadshot) "HEADSHOT +150" else "ELIMINATION +100"
        hitPopupIsHeadshot = isHeadshot
        hitPopupTimer = 0.90f

        val multiTitle = when {
            multiKillCount >= 5 -> "MEGA KILL!"
            multiKillCount == 4 -> "QUAD KILL!"
            multiKillCount == 3 -> "TRIPLE KILL!"
            multiKillCount == 2 -> "DOUBLE KILL!"
            else -> ""
        }
        val streakTitle = when {
            currentStreak >= 10 -> "GODLIKE · ${currentStreak} STREAK"
            currentStreak == 7 -> "UNSTOPPABLE · 7 STREAK"
            currentStreak == 5 -> "RAMPAGE · 5 STREAK"
            currentStreak == 3 -> "KILLING SPREE · 3 STREAK"
            else -> ""
        }

        val audioStep = max(multiKillCount, currentStreak)
        val title = multiTitle.ifEmpty { streakTitle }
        when {
            title.isNotEmpty() -> {
                val sub = earned.ifEmpty {
                    when {
                        paybackTarget != null -> "PAYBACK ON $paybackTarget · $currentStreak STREAK"
                        isHeadshot -> "HEADSHOT · $currentStreak STREAK"
                        else -> "$currentStreak KILL STREAK"
                    }
                }
                triggerCallout(title, sub, 2.3f, 0)
                if (isHeadshot) sound.playHeadshot(audioStep) else sound.playStreak(audioStep)
            }
            earned.isNotEmpty() -> {
                triggerCallout("SCORESTREAK", earned, 2.2f, 0)
                sound.playStreak(audioStep)
            }
            paybackTarget != null -> {
                triggerCallout("PAYBACK!", "REVENGE ON $paybackTarget", 1.9f, 0)
                if (isHeadshot) sound.playHeadshot(audioStep) else sound.playKill(audioStep)
            }
            dominatingTarget != null -> {
                triggerCallout("DOMINATING!", dominatingTarget, 1.9f, 0)
                if (isHeadshot) sound.playHeadshot(audioStep) else sound.playKill(audioStep)
            }
            isHeadshot -> {
                triggerCallout("HEADSHOT", "CRITICAL KILL", 1.5f, 0)
                sound.playHeadshot(audioStep)
            }
            else -> sound.playKill(audioStep)
        }
    }

    private fun callAirstrike(caller: SoldierEntity) {
        val targets = soldiers.filter { it.id != caller.id && it.alive && !isTeammate(caller, it) }
            .sortedBy { it.pos.distSq(caller.pos) }.take(4)
        targets.forEachIndexed { i, t ->
            grenades.add(
                LiveGrenade(
                    ownerId = caller.id,
                    pos = Vec3(t.pos.x, t.pos.y + 0.3f, t.pos.z),
                    vel = Vec3(),
                    fuse = 1.1f + i * 0.28f,
                    isAirstrike = true
                )
            )
        }
    }

    /** Calls in the best streak that is ready. */
    private fun useScorestreak(p: SoldierEntity) {
        if (airstrikeReady) {
            airstrikeReady = false
            if (isLanClientMode) {
                // Only the host can apply damage, so ask it to drop the bombs.
                netStrikeSeq++
                strikeRequestHoldoff = 1.5f
                onClientNetAction?.invoke()
            } else {
                callAirstrike(p)
            }
            triggerCallout("AIRSTRIKE INBOUND", "TAKE COVER", 2.0f, 1)
            sound.playStreak()
        } else if (uavReady) {
            uavReady = false
            uavTimer = UAV_SEC
            triggerCallout("UAV ONLINE", "ENEMIES ON MINIMAP", 2.0f, 0)
            sound.playStreak()
        } else if (abilityCharge >= 1f) {
            abilityCharge = 0f
            activateEquippedAbility(p)
        }
    }

    private fun activateEquippedAbility(p: SoldierEntity) {
        when (equippedAbility) {
            TacticalAbility.UAV_RECON -> {
                uavTimer = max(uavTimer, equippedAbility.durationSec)
                triggerCallout("UAV RECON ONLINE", "ENEMIES REVEALED ON MINIMAP", 2.0f, 0)
                sound.playStreak()
            }
            TacticalAbility.OVERDRIVE -> {
                overdriveTimer = equippedAbility.durationSec
                p.hp = min(p.maxHp, p.hp + 45f)
                triggerCallout("OVERDRIVE ACTIVE", "+45 HP · 1.45X SPEED · 2X RELOAD", 2.0f, 0)
                sound.playPickup()
            }
            TacticalAbility.THERMAL_PULSE -> {
                thermalPulseTimer = equippedAbility.durationSec
                triggerCallout("THERMAL PULSE", "ENEMIES TRACKED THROUGH WALLS", 2.0f, 0)
                sound.playStreak()
            }
            TacticalAbility.AEGIS_SHIELD -> {
                aegisShieldTimer = equippedAbility.durationSec
                triggerCallout("AEGIS SHIELD", "-65% INCOMING DAMAGE", 2.0f, 0)
                sound.playStreak()
            }
            TacticalAbility.BLINK_DASH -> {
                blinkInvulnTimer = equippedAbility.durationSec
                val fwdX = -sin(p.yaw)
                val fwdZ = -cos(p.yaw)
                val dashVel = Vec3(fwdX * 26f, 0f, fwdZ * 26f)
                for (step in 0 until 5) {
                    map.moveAndCollide(p.pos, dashVel, 0.42f, p.hitboxHeight, 0.055f)
                }
                p.reloadTimer = 0f
                p.activeWeapon.ammoInMag = p.activeWeapon.type.magSize
                camShake = max(camShake, 0.24f)
                triggerCallout("BLINK DASH", "PHASE DODGE · INSTANT RELOAD", 1.6f, 0)
                sound.playSwap()
            }
            TacticalAbility.ORBITAL_STRIKE -> {
                if (isLanClientMode) {
                    netStrikeSeq++
                    strikeRequestHoldoff = 1.5f
                    onClientNetAction?.invoke()
                } else {
                    callAirstrike(p)
                }
                triggerCallout("ORBITAL STRIKE", "PRECISION BOMBS INBOUND", 2.0f, 1)
                sound.playStreak()
            }
        }
    }

    private fun checkLeadChange() {
        val p = playerOrNull ?: return
        if (soldiers.size < 2) return
        if (gameMode == GameMode.TDM) {
            val alphaLeading = teamAlphaScore > teamBravoScore && teamAlphaScore > 0
            if (alphaLeading && !wasPlayerLeading) {
                if (calloutTimer <= 0.2f) triggerCallout("ALPHA TAKES THE LEAD", "ALPHA $teamAlphaScore · BRAVO $teamBravoScore", 2.0f, 0)
                wasPlayerLeading = true
            } else if (!alphaLeading && wasPlayerLeading && teamBravoScore > teamAlphaScore) {
                if (calloutTimer <= 0.2f) triggerCallout("BRAVO TAKES THE LEAD", "ALPHA $teamAlphaScore · BRAVO $teamBravoScore", 2.0f, 1)
                wasPlayerLeading = false
            }
            return
        }
        val topOther = soldiers.filter { it.id != p.id }.maxOfOrNull { it.kills } ?: 0
        val leadingNow = p.kills > topOther && p.kills > 0
        if (leadingNow && !wasPlayerLeading) {
            if (calloutTimer <= 0.2f) {
                triggerCallout("NEW LEADER!", "HOLD #1 UNTIL TIME EXPIRES", 1.9f, 0)
            }
            wasPlayerLeading = true
        } else if (!leadingNow && wasPlayerLeading && topOther > p.kills) {
            if (calloutTimer <= 0.2f) {
                triggerCallout("LEAD LOST!", "${topOther - p.kills} KILL BEHIND #1", 1.8f, 1)
            }
            wasPlayerLeading = false
        }
    }

    fun playerRankAndGap(): Pair<Int, Int> {
        val p = playerOrNull ?: return Pair(1, 0)
        val sorted = soldiers.sortedByDescending { it.kills }
        val rank = (sorted.indexOfFirst { it.id == p.id }.takeIf { it >= 0 } ?: 0) + 1
        val topOther = soldiers.filter { it.id != p.id }.maxOfOrNull { it.kills } ?: 0
        return Pair(rank, p.kills - topOther)
    }

    private fun finishMatch() {
        winnerName = if (gameMode == GameMode.TDM) {
            when {
                teamAlphaScore > teamBravoScore -> "ALPHA"
                teamBravoScore > teamAlphaScore -> "BRAVO"
                else -> "DRAW"
            }
        } else {
            val topKills = soldiers.maxOfOrNull { it.kills } ?: 0
            val leaders = soldiers.filter { it.kills == topKills }
            if (leaders.size == 1) leaders[0].name else "DRAW"
        }
        mvpOrbitAngle = 0f
        input.clearAll()
        playerOrNull?.let { it.aiming = false; it.crouching = false }
        phase = MatchPhase.MATCH_OVER
    }

    private fun updateCamera(dt: Float) {
        val p = player
        val targetFov = if (p.aiming) p.activeWeapon.type.adsFov else 64f
        currentFov = MathUtil.lerp(currentFov, targetFov, (dt * 12f).coerceAtMost(1f))

        val eye = Vec3(p.pos.x, p.pos.y + p.eyeHeight + 0.14f, p.pos.z)
        val fwd = MathUtil.forwardFromYawPitch(p.yaw, p.pitch)
        val right = Vec3(cos(p.yaw), 0f, -sin(p.yaw))

        val isScoped = p.aiming && p.activeWeapon.type.isSniperScope
        val desiredDist = when {
            isScoped -> 0.15f
            p.aiming -> 2.1f
            else -> 3.85f
        }
        val shoulderOffset = if (isScoped) 0f else if (p.aiming) 0.52f else 0.65f

        val camDir = (fwd * -1f).normalized()
        val anchor = eye + right * shoulderOffset
        val hitDist = map.raycast(anchor, camDir, desiredDist)
        val finalDist = max(0.15f, hitDist - 0.28f)

        var cx = anchor.x + camDir.x * finalDist
        var cy = anchor.y + camDir.y * finalDist + (if (isScoped) 0f else 0.18f)
        var cz = anchor.z + camDir.z * finalDist

        if (camShake > 0.01f) {
            cx += (rng.nextFloat() * 2f - 1f) * camShake * 0.14f
            cy += (rng.nextFloat() * 2f - 1f) * camShake * 0.14f
        }

        camPos.set(cx, cy, cz)
        val aimDist = map.raycast(eye, fwd, 60f)
        val aimPoint = eye + fwd * min(aimDist, 45f)
        camLookAt.set(aimPoint)
    }
}
