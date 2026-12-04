package com.xcluice.dieforwin.game

import com.xcluice.dieforwin.engine.MathUtil
import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.engine.Vec3
import com.xcluice.dieforwin.net.RemoteSoldierSnapshot
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.*
import kotlin.random.Random

enum class Difficulty(val label: String, val botAccuracy: Float, val botReaction: Float, val botFireRateScale: Float) {
    RECRUIT("RECRUIT", 0.085f, 0.55f, 1.45f),
    VETERAN("VETERAN", 0.040f, 0.30f, 1.15f),
    COMMANDO("COMMANDO", 0.021f, 0.16f, 0.92f)
}

enum class MatchPhase {
    MENU, PLAYING, PAUSED, MATCH_OVER
}

data class SoldierEntity(
    val id: Int,
    var name: String,
    val isPlayer: Boolean,
    val isRemoteHuman: Boolean = false,
    val tintR: Float, val tintG: Float, val tintB: Float,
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
    var netPosInit: Boolean = false,
    var spawnProtectTimer: Float = 0f,
    var aiStuckTimer: Float = 0f,
    var aiLastX: Float = 0f,
    var aiLastZ: Float = 0f,
    var hitSeq: Int = 0,
    var killSeq: Int = 0,
    var loadout: WeaponType = WeaponType.RIFLE,
    var sprinting: Boolean = false,
    var slideTimer: Float = 0f,
    var adsAmount: Float = 0f,
    var bloom: Float = 0f,
    var recoilDebt: Float = 0f,
    /** While above zero the soldier shows on enemy minimaps (they fired recently). */
    var revealTimer: Float = 0f
) {
    val activeWeapon: WeaponSlot get() = slots[activeSlot]
    val eyeHeight: Float get() = if (crouching) 1.12f else 1.56f
    val hitboxHeight: Float get() = if (crouching) 1.25f else 1.80f
}

/** Reusable tracer slot. Pooled so firing never allocates or copies lists. */
class BulletTracer {
    val start = Vec3()
    val end = Vec3()
    var life = 0f
    var maxLife = 0.085f
    var isPlayer = false
}

/** Fixed-size ring of tracers; a slot with life <= 0 is inactive. */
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

/** Latest-wins state from a remote human, with one-shot event flags merged. */
private class PendingRemote(
    val x: Float, val y: Float, val z: Float,
    val yaw: Float, val pitch: Float,
    val crouching: Boolean, val aiming: Boolean,
    val weaponId: Int,
    val firing: Boolean, val melee: Boolean, val grenade: Boolean,
    val reload: Boolean, val pickup: Boolean, val slot: Int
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

data class KillFeedEntry(val text: String, var timer: Float = 4.5f, val highlight: Boolean = false)

/** Fixed-capacity synchronized kill-feed buffer (avoids CopyOnWriteArrayList array copies on every kill). */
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
                txt == "$playerName JOINED OUTPOST" ||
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

    fun clearAll() {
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
    // Network threads never touch the world directly; they queue work that update() runs on the game thread.
    private val pendingOps = ConcurrentLinkedQueue<() -> Unit>()
    private val pendingRemote = HashMap<Int, PendingRemote>()
    private val pendingSnapshot = AtomicReference<(() -> Unit)?>(null)
    private val remoteLastNs = HashMap<Int, Long>()
    val grenades = CopyOnWriteArrayList<LiveGrenade>()
    val explosions = CopyOnWriteArrayList<ExplosionFx>()
    val killFeed = KillFeedBuffer(6)

    @Volatile var phase: MatchPhase = MatchPhase.MENU
    @Volatile var difficulty: Difficulty = Difficulty.VETERAN
    @Volatile var matchDurationSec: Float = 180f
    @Volatile var matchTimeRemaining: Float = 180f
    @Volatile var winnerName: String = ""
    @Volatile var isLanClientMode: Boolean = false
    @Volatile var isLanHostMode: Boolean = false
    @Volatile var lanBannerText: String = ""
    @Volatile var nearbyWeaponPickup: PickupSpawn? = null

    // Addictive combat momentum & callout state
    @Volatile var currentStreak: Int = 0
    @Volatile var bestStreak: Int = 0
    @Volatile var multiKillCount: Int = 0
    private var multiKillWindow: Float = 0f
    // Scorestreaks: UAV at 3 kills in one life, airstrike at 5.
    @Volatile var uavReady: Boolean = false
    @Volatile var airstrikeReady: Boolean = false
    @Volatile var uavTimer: Float = 0f
    /** Direction of the last hit relative to where the player looks (0 = ahead, positive = right). */
    @Volatile var damageDirAngle: Float = 0f
    @Volatile var damageDirTimer: Float = 0f
    /** Counts up after each kill, for the HUD medal animation. */
    @Volatile var killMedalAge: Float = 10f
    @Volatile var calloutTitle: String = ""
    @Volatile var calloutSub: String = ""
    @Volatile var calloutTimer: Float = 0f
    @Volatile var calloutAccent: Int = 0 // 0=gold, 1=crimson, 2=cyan
    @Volatile var hitPopupText: String = ""
    @Volatile var hitPopupTimer: Float = 0f
    @Volatile var hitPopupIsHeadshot: Boolean = false
    @Volatile var hitMarkerHeadshot: Boolean = false
    private var wasPlayerLeading: Boolean = false
    private var announcedFinal30: Boolean = false
    private var lastCountdownSec: Int = -1

    @Volatile private var netFireFlag = false
    @Volatile private var netMeleeFlag = false
    @Volatile private var netGrenadeFlag = false
    @Volatile private var netReloadFlag = false
    @Volatile private var netPickupFlag = false
    /** Primary weapon chosen on the Loadout screen; used on every (re)spawn of the local player. */
    @Volatile var playerLoadout: WeaponType = WeaponType.RIFLE
    /** LAN client: adopt the host's spawn position and weapon on the next snapshot that includes us. */
    private var needsHostSync = false
    private var lastClientExplosionCount = 0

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

    private fun buildBaseRoster(playerName: String, botCount: Int): ArrayList<SoldierEntity> {
        val next = ArrayList<SoldierEntity>(1 + botCount)
        next.add(SoldierEntity(0, playerName, true, false, 0.44f, 0.46f, 0.34f))
        val botSpecs = listOf(
            Triple("GHOST", 0.30f, 0.30f to 0.31f),  // black ops charcoal
            Triple("VIPER", 0.30f, 0.38f to 0.24f),  // woodland
            Triple("ROOK", 0.62f, 0.50f to 0.33f),   // desert tan
            Triple("KILO", 0.50f, 0.26f to 0.20f),   // brick red
            Triple("NOMAD", 0.28f, 0.37f to 0.48f)   // navy
        )
        for (idx in 0 until botCount.coerceIn(0, botSpecs.size)) {
            val spec = botSpecs[idx]
            next.add(
                SoldierEntity(
                    id = idx + 1,
                    name = spec.first,
                    isPlayer = false,
                    isRemoteHuman = false,
                    tintR = spec.second,
                    tintG = spec.third.first,
                    tintB = spec.third.second
                )
            )
        }
        return next
    }

    private fun swapRoster(next: List<SoldierEntity>) {
        // Add new entries before removing old so soldiers is never empty while another thread reads it.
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
        setupRoster("YOU", 5)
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

    /** Restarts a LAN match on the host while preserving all connected remote human players. */
    fun restartLanHostMatch(hostName: String, botCount: Int, diff: Difficulty, durationSec: Int = 180) {
        isLanClientMode = false
        isLanHostMode = true
        difficulty = diff
        matchDurationSec = durationSec.coerceAtLeast(60).toFloat()
        input.clearAll()
        val existingHumans = soldiers.filter { it.isRemoteHuman }
        val next = buildBaseRoster(hostName, botCount)
        next.addAll(existingHumans)
        swapRoster(next)
        phase = MatchPhase.PLAYING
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
        netFireFlag = false
        netMeleeFlag = false
        netGrenadeFlag = false
        netReloadFlag = false
        netPickupFlag = false
    }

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
        firing: Boolean, melee: Boolean, grenade: Boolean,
        reload: Boolean = false, pickup: Boolean = false, slot: Int = -1
    ) {
        synchronized(pendingRemote) {
            val prev = pendingRemote[remoteId]
            pendingRemote[remoteId] = PendingRemote(
                x, y, z, yaw, pitch, crouching, aiming, weaponId,
                firing || (prev?.firing == true),
                melee || (prev?.melee == true),
                grenade || (prev?.grenade == true),
                reload || (prev?.reload == true),
                pickup || (prev?.pickup == true),
                slot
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
        remoteExplosions: List<ExplosionFx> = emptyList()
    ) {
        pendingSnapshot.set {
            doApplyHostSnapshot(localId, arenaOrd, timeRem, phaseOrd, winner, remoteStates, feedTexts, remoteGrenades, remoteExplosions)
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
                allowCombat && st.firing,
                allowCombat && st.melee,
                allowCombat && st.grenade,
                allowCombat && st.reload,
                allowCombat && st.pickup,
                st.slot
            )
        }
        pendingSnapshot.getAndSet(null)?.invoke()
    }

    private fun doAddRemotePlayer(remoteId: Int, name: String, loadout: WeaponType) {
        if (soldiers.any { it.id == remoteId }) return
        val s = SoldierEntity(
            id = remoteId,
            name = name,
            isPlayer = false,
            isRemoteHuman = true,
            tintR = 0.60f,
            tintG = 0.52f,
            tintB = 0.24f,
            loadout = loadout
        )
        respawnSoldier(s)
        soldiers.add(s)
        killFeed.push("$name JOINED OUTPOST", 4.0f, true)
    }

    private fun doRemoveRemotePlayer(remoteId: Int) {
        remoteLastNs.remove(remoteId)
        val target = soldiers.firstOrNull { it.id == remoteId } ?: return
        soldiers.remove(target)
        killFeed.push("${target.name} LEFT", 3.5f, false)
    }

    private fun doApplyRemoteClientState(
        remoteId: Int,
        x: Float, y: Float, z: Float,
        yaw: Float, pitch: Float,
        crouching: Boolean, aiming: Boolean,
        weaponId: Int,
        firing: Boolean, melee: Boolean, grenade: Boolean,
        reload: Boolean, pickup: Boolean, slot: Int
    ) {
        val s = soldiers.firstOrNull { it.id == remoteId } ?: return
        if (!s.alive) {
            remoteLastNs[remoteId] = System.nanoTime()
            return
        }
        if (!(x.isFinite() && y.isFinite() && z.isFinite() && yaw.isFinite() && pitch.isFinite())) return

        val now = System.nanoTime()
        val dt = ((now - (remoteLastNs[remoteId] ?: (now - 33_000_000L))) / 1_000_000_000f).coerceIn(0.016f, 0.25f)
        remoteLastNs[remoteId] = now

        // Anti-teleport / speed-hack: a client may only move as fast as the game allows (plus slack for knockback).
        var tx = x.coerceIn(-29.5f, 29.5f)
        var ty = y.coerceIn(-3f, 10f)
        var tz = z.coerceIn(-29.5f, 29.5f)
        var dx = tx - s.pos.x
        var dz = tz - s.pos.z
        val maxHoriz = 13f * dt + 0.6f
        val horiz = sqrt(dx * dx + dz * dz)
        if (horiz > maxHoriz) {
            val k = maxHoriz / horiz
            dx *= k; dz *= k
            tx = s.pos.x + dx
            tz = s.pos.z + dz
        }
        val maxVert = 26f * dt + 0.6f
        ty = ty.coerceIn(s.pos.y - maxVert, s.pos.y + maxVert)

        val step = sqrt(dx * dx + dz * dz)
        if (step > 0.002f) s.walkCycle += step * 1.4f
        s.vel.x = dx / dt
        s.vel.z = dz / dt
        s.pos.set(tx, ty, tz)
        s.yaw = yaw
        s.pitch = pitch.coerceIn(-1.18f, 1.18f)
        s.crouching = crouching
        s.aiming = aiming

        // Weapon switching only between what the soldier actually carries (no free refills / free snipers).
        val slotIdx = if (slot in s.slots.indices) slot else s.slots.indexOfFirst { it.type.id == weaponId }
        if (slotIdx >= 0 && slotIdx != s.activeSlot) {
            s.activeSlot = slotIdx
            s.reloadTimer = 0f
        }

        if (pickup) {
            // Wider radius than the local player: the client's position leads the host's by a few frames.
            nearestWeaponPickup(s, 12.25f)?.let { takeWeapon(s, it) }
        }
        if (reload) startReload(s)
        if (firing) tryFireWeapon(s)
        if (melee) performMelee(s)
        if (grenade) throwGrenade(s)
    }

    fun consumeNetFireFlag(): Boolean {
        val v = netFireFlag; netFireFlag = false; return v
    }

    fun consumeNetMeleeFlag(): Boolean {
        val v = netMeleeFlag; netMeleeFlag = false; return v
    }

    fun consumeNetGrenadeFlag(): Boolean {
        val v = netGrenadeFlag; netGrenadeFlag = false; return v
    }

    fun consumeNetReloadFlag(): Boolean {
        val v = netReloadFlag; netReloadFlag = false; return v
    }

    fun consumeNetPickupFlag(): Boolean {
        val v = netPickupFlag; netPickupFlag = false; return v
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
        remoteExplosions: List<ExplosionFx>
    ) {
        // A snapshot that arrives after the player left must not revive the match.
        if (!isLanClientMode || phase == MatchPhase.MENU) return
        val arenas = ArenaType.values()
        if (arenaOrd in arenas.indices && map.arenaType.ordinal != arenaOrd) {
            map.loadArena(arenas[arenaOrd])
        }
        // The clock only jumps upwards when the host started a new round.
        val newRound = phaseOrd == MatchPhase.PLAYING.ordinal &&
            (phase == MatchPhase.MATCH_OVER || timeRem > matchTimeRemaining + 5f)
        if (newRound) {
            needsHostSync = true
            resetMomentum()
        }
        matchTimeRemaining = timeRem
        winnerName = winner
        if (phaseOrd == MatchPhase.MATCH_OVER.ordinal) {
            phase = MatchPhase.MATCH_OVER
        } else if (phaseOrd == MatchPhase.PLAYING.ordinal && phase == MatchPhase.MATCH_OVER) {
            phase = MatchPhase.PLAYING
            input.clearAll()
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
                p.hp = rs.hp
                p.alive = rs.alive
                p.kills = rs.kills
                p.deaths = rs.deaths
                p.hitFlash = rs.hitFlash
                p.grenades = rs.grenades
                if (rs.ammoInMag >= 0 && rs.weaponId == p.activeWeapon.type.id) {
                    p.activeWeapon.ammoInMag = rs.ammoInMag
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
                    p.pos.set(rs.pos)
                    p.vel.set(0f, 0f, 0f)
                    p.reloadTimer = 0f
                    p.aiming = false
                    p.crouching = false
                    input.aiming = false
                    input.crouching = false
                    input.clearOneShots()
                    val wt = WeaponType.values().firstOrNull { it.id == rs.weaponId } ?: WeaponType.RIFLE
                    p.activeSlot = 0
                    p.slots[0] = WeaponSlot(wt)
                    p.slots[1] = WeaponSlot(WeaponType.PISTOL)
                    p.grenades = 3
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
            if (!entity.netPosInit || !entity.alive && rs.alive) {
                entity.pos.set(rs.pos)
                entity.netPosInit = true
            }
            entity.yaw = rs.yaw
            entity.pitch = rs.pitch
            entity.hp = rs.hp
            entity.alive = rs.alive
            entity.crouching = rs.crouching
            entity.kills = rs.kills
            entity.deaths = rs.deaths
            entity.hitFlash = rs.hitFlash
            entity.muzzleFlash = rs.muzzleFlash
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
        }
        lastClientExplosionCount = remoteExplosions.size
        explosions.clear()
        explosions.addAll(remoteExplosions)

        killFeed.replaceAll(feedTexts, player.name)
    }

    private fun resetMatchState() {
        matchTimeRemaining = matchDurationSec
        winnerName = ""
        nearbyWeaponPickup = null
        tracers.clear()
        grenades.clear()
        explosions.clear()
        killFeed.clear()
        hitMarkerTimer = 0f
        hitMarkerKill = false
        hitMarkerHeadshot = false
        damageVignette = 0f
        camShake = 0f
        resetMomentum()
        for (p in map.pickups) p.cooldown = 0f
        for ((i, s) in soldiers.withIndex()) {
            s.kills = 0
            s.deaths = 0
            respawnSoldier(s, i % map.spawnPoints.size)
        }
    }

    private fun resetMomentum() {
        currentStreak = 0
        bestStreak = 0
        multiKillCount = 0
        multiKillWindow = 0f
        uavReady = false
        airstrikeReady = false
        uavTimer = 0f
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
    }

    private fun respawnSoldier(s: SoldierEntity, forcedIndex: Int = -1) {
        val sp = if (forcedIndex >= 0) {
            map.spawnPoints[forcedIndex % map.spawnPoints.size]
        } else {
            map.spawnPoints.maxByOrNull { pt ->
                soldiers.filter { it.id != s.id && it.alive }.minOfOrNull { it.pos.distSq(pt) } ?: 999f
            } ?: map.spawnPoints[0]
        }
        s.pos.set(sp.x, sp.y, sp.z)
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
        s.grenades = if (s.isPlayer || s.isRemoteHuman) 3 else 0
        s.activeSlot = 0
        s.slots[0] = WeaponSlot(
            if (s.isPlayer) playerLoadout
            else if (s.isRemoteHuman) s.loadout
            else listOf(WeaponType.RIFLE, WeaponType.SHOTGUN, WeaponType.SNIPER)[rng.nextInt(3)]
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
        drainNetwork()

        if (phase == MatchPhase.MENU) {
            menuOrbitAngle += dt * 0.22f
            camPos.set(cos(menuOrbitAngle) * 26f, 13.5f, sin(menuOrbitAngle) * 26f)
            camLookAt.set(0f, 2.2f, 0f)
            currentFov = 58f
            return
        }
        val hostPausedLan = (phase == MatchPhase.PAUSED && isLanHostMode)
        if (phase != MatchPhase.PLAYING && !hostPausedLan) return

        if (!isLanClientMode) {
            matchTimeRemaining = max(0f, matchTimeRemaining - dt)
            if (matchTimeRemaining <= 0f) {
                finishMatch()
                return
            }
        }

        hitMarkerTimer = max(0f, hitMarkerTimer - dt)
        damageVignette = max(0f, damageVignette - dt * 1.9f)
        camShake = max(0f, camShake - dt * 2.8f)
        if (multiKillWindow > 0f) {
            multiKillWindow = max(0f, multiKillWindow - dt)
            if (multiKillWindow <= 0f) multiKillCount = 0
        }
        if (calloutTimer > 0f) calloutTimer = max(0f, calloutTimer - dt)
        if (hitPopupTimer > 0f) hitPopupTimer = max(0f, hitPopupTimer - dt)
        if (uavTimer > 0f) uavTimer = max(0f, uavTimer - dt)
        if (damageDirTimer > 0f) damageDirTimer = max(0f, damageDirTimer - dt)
        killMedalAge += dt

        if (matchTimeRemaining <= 30f && matchTimeRemaining > 0f && !announcedFinal30) {
            announcedFinal30 = true
            triggerCallout("FINAL 30 SECONDS", "MOST KILLS WINS", 2.4f, 1)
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
            updatePlayer(dt)
        } else {
            val host = player
            if (host.alive) {
                stepSoldierTimersOnly(host, dt)
            } else {
                host.respawnTimer -= dt
                if (host.respawnTimer <= 0f) respawnSoldier(host)
            }
        }

        if (isLanClientMode) smoothRemoteSoldiers(dt)

        if (!isLanClientMode) {
            for (i in 1 until soldiers.size) {
                val s = soldiers[i]
                if (s.isRemoteHuman) {
                    if (!s.alive) {
                        s.respawnTimer -= dt
                        if (s.respawnTimer <= 0f) respawnSoldier(s)
                    } else {
                        stepSoldierTimersOnly(s, dt)
                        s.sprinting = s.vel.horizLength() > 8f
                        collectSupplies(s)
                    }
                } else {
                    updateBot(s, dt)
                }
            }
            updateGrenades(dt)
        }

        tracers.update(dt)
        explosions.removeIf { it.life -= dt; it.life <= 0f }
        if (!isLanClientMode) {
            killFeed.update(dt)
        }

        updateCamera(dt)
    }

    /** Client side: glide remote soldiers toward the last host snapshot every frame instead of stepping per packet. */
    private fun smoothRemoteSoldiers(dt: Float) {
        val k = (dt * 16f).coerceAtMost(1f)
        for (s in soldiers) {
            if (s.isPlayer || !s.netPosInit) continue
            s.revealTimer = if (s.muzzleFlash > 0.2f) 1.6f else max(0f, s.revealTimer - dt)
            s.sprinting = s.vel.horizLength() > 8f
            val dx = s.netPos.x - s.pos.x
            val dy = s.netPos.y - s.pos.y
            val dz = s.netPos.z - s.pos.z
            if (dx * dx + dy * dy + dz * dz > 36f) {
                s.pos.set(s.netPos)
                s.vel.set(0f, 0f, 0f)
                continue
            }
            val sx = dx * k
            val sz = dz * k
            s.pos.x += sx
            s.pos.y += dy * k
            s.pos.z += sz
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

        // Crouching out of a sprint is a slide.
        if (p.sprinting && input.crouching && p.onGround && p.slideTimer <= 0f) {
            p.slideTimer = SLIDE_SEC
        }
        p.crouching = input.crouching
        p.aiming = input.aiming && p.slideTimer <= 0f

        // Push the stick fully forward to sprint (COD Mobile style).
        val wantsSprint = input.moveY > 0.92f && !p.aiming && !input.firing && !p.crouching && p.slideTimer <= 0f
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
            val speed = when {
                p.sprinting -> 9.6f
                p.crouching -> 3.6f
                p.aiming -> 4.0f
                else -> 6.6f
            }
            val wishX = (rightX * input.moveX + fwdX * input.moveY) * speed
            val wishZ = (rightZ * input.moveX + fwdZ * input.moveY) * speed
            p.vel.x = MathUtil.lerp(p.vel.x, wishX, (dt * 14f).coerceAtMost(1f))
            p.vel.z = MathUtil.lerp(p.vel.z, wishZ, (dt * 14f).coerceAtMost(1f))
        }

        // Recoil settles back down once the trigger is released.
        if (p.recoilDebt > 0f && (!input.firing || p.activeWeapon.ammoInMag <= 0 || !p.activeWeapon.type.automatic)) {
            val back = min(p.recoilDebt, dt * 0.30f)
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
            sound.playSwap()
        }

        if (input.reloadRequested) {
            input.reloadRequested = false
            if (isLanClientMode) netReloadFlag = true
            startReload(p)
        }

        if (input.grenadeRequested) {
            input.grenadeRequested = false
            if (isLanClientMode) {
                if (p.grenades > 0) {
                    p.grenades--
                    netGrenadeFlag = true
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
                    netMeleeFlag = true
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
                    netFireFlag = true
                    pRecoil(p, w.recoilPitch)
                    sound.playWeaponShot(w.id)
                    val eye = Vec3(p.pos.x, p.pos.y + p.eyeHeight, p.pos.z)
                    val dir = MathUtil.forwardFromYawPitch(p.yaw, p.pitch)
                    val dist = map.raycast(eye, dir, w.range)
                    tracers.spawn(eye + dir * 0.6f, eye + dir * dist, 0.08f, true)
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

        var bestEnemy: SoldierEntity? = null
        var bestDist = 42f
        val eye = Vec3(b.pos.x, b.pos.y + b.eyeHeight, b.pos.z)
        for (other in soldiers) {
            if (other.id == b.id || !other.alive) continue
            val d = b.pos.dist(other.pos)
            if (d < bestDist) {
                val targetCenter = Vec3(other.pos.x, other.pos.y + 1.15f, other.pos.z)
                val dir = (targetCenter - eye).normalized()
                val hitWall = map.raycast(eye, dir, d)
                if (hitWall >= d - 0.6f) {
                    bestDist = d
                    bestEnemy = other
                }
            }
        }

        b.sprinting = false
        val speed = if (bestEnemy != null) 5.4f else 6.4f
        if (bestEnemy != null) {
            val dx = bestEnemy.pos.x - b.pos.x
            val dz = bestEnemy.pos.z - b.pos.z
            val dy = (bestEnemy.pos.y + 1.15f) - (b.pos.y + b.eyeHeight)
            val horiz = max(0.1f, sqrt(dx * dx + dz * dz))
            val desiredYaw = atan2(-dx, -dz)
            val desiredPitch = atan2(dy, horiz).coerceIn(-0.9f, 0.9f)

            b.yaw = MathUtil.lerpAngle(b.yaw, desiredYaw, dt * 7.5f)
            b.pitch = MathUtil.lerp(b.pitch, desiredPitch, dt * 7.5f)

            b.aiStrafeTimer -= dt
            if (b.aiStrafeTimer <= 0f) {
                b.aiStrafeDir = if (rng.nextBoolean()) 1f else -1f
                b.aiStrafeTimer = 0.9f + rng.nextFloat() * 1.4f
            }
            val rightX = cos(b.yaw); val rightZ = -sin(b.yaw)
            val fwdX = -sin(b.yaw); val fwdZ = -cos(b.yaw)
            val approach = when {
                b.hp < 32f -> -0.65f
                bestDist > 18f -> 0.55f
                bestDist < 5.5f -> -0.45f
                else -> 0f
            }

            // Hurt bots break line of sight: pick a nearby waypoint the enemy cannot see and run to it.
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
            if (b.aiReactTimer >= difficulty.botReaction && b.aiBurstPause <= 0f) {
                // Bots use firearms only (melee and grenades disabled for bots).
                val situational = bestDist * 0.0003f +
                    b.vel.horizLength() * 0.0015f +
                    bestEnemy.vel.horizLength() * 0.0020f
                val before = b.activeWeapon.ammoInMag
                tryFireWeapon(b, extraSpread = difficulty.botAccuracy + situational, fireScale = difficulty.botFireRateScale)
                if (b.activeWeapon.ammoInMag < before) {
                    b.aiBurstLeft--
                    if (b.aiBurstLeft <= 0) {
                        b.aiBurstLeft = 3 + rng.nextInt(4)
                        b.aiBurstPause = 0.25f + rng.nextFloat() * 0.55f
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

    /** Picks a waypoint mostly on the same vertical level as [b] so bots don't get stuck under roofs or towers. */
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
        return if (sameLevel.isNotEmpty()) sameLevel[rng.nextInt(sameLevel.size)] else rng.nextInt(count)
    }

    /** Closest nearby waypoint with no line of sight to [enemy], or -1. */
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
        s.bloom = max(0f, s.bloom - dt * 0.035f)
        s.revealTimer = max(0f, s.revealTimer - dt)
        s.timeSinceDamaged += dt
        if (s.timeSinceDamaged > 4.0f && s.hp < s.maxHp) {
            s.hp = min(s.maxHp, s.hp + 12f * dt)
        }

        if (s.reloadTimer > 0f) {
            s.reloadTimer -= dt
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
                    if (isLanClientMode) netPickupFlag = true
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
        if (s.isPlayer) sound.playReload()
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
        if (s.isPlayer || s.isRemoteHuman) s.bloom = min(0.04f, s.bloom + 0.004f + w.recoilPitch * 0.12f)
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
                if (other.id == s.id || !other.alive) continue
                val t = rayHitSoldier(eye, dir, other, bestDist)
                if (t >= 0f && t < bestDist) {
                    bestDist = t
                    hitTarget = other
                    isHeadshot = lastHitWasHead
                }
            }

            val hitPoint = eye + dir * bestDist
            tracers.spawn(muzzle, hitPoint, 0.085f, s.isPlayer)

            if (hitTarget != null) {
                val dmg = w.damage * (if (isHeadshot) 1.75f else 1.0f) * rangeDamageScale(w, bestDist)
                applyDamage(hitTarget, s, dmg, if (isHeadshot) "${w.shortName} HS" else w.shortName)
            }
        }

        if (s.isPlayer) {
            pRecoil(s, w.recoilPitch)
            sound.playWeaponShot(w.id)
            camShake = max(camShake, if (w == WeaponType.SNIPER || w == WeaponType.SHOTGUN) 0.22f else 0.07f)
        } else if (s.pos.dist(player.pos) < 34f) {
            sound.playWeaponShot(w.id)
        }

        if (slot.ammoInMag <= 0) startReload(s)
    }

    private var lastHitWasHead = false

    /** Analytical ray vs finite vertical cylinder (XZ radius r, height [yMin, yMax]). */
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

    /**
     * Analytical vertical cylinder body hitbox + tight head sphere hitbox.
     * Eliminates sphere-gap misses on shotgun pellets and shoulder false-headshots.
     * Returns the hit distance or -1; sets [lastHitWasHead].
     */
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

    private fun pRecoil(s: SoldierEntity, amount: Float) {
        val kick = amount * (if (s.aiming) 0.60f else 1f)
        s.pitch = MathUtil.clamp(s.pitch + kick, -1.18f, 1.18f)
        s.yaw = MathUtil.normalizeAngle(s.yaw + (rng.nextFloat() * 2f - 1f) * kick * 0.35f)
        s.recoilDebt = min(0.20f, s.recoilDebt + kick * 0.6f)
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
            if (other.id == s.id || !other.alive) continue
            val d = s.pos.dist(other.pos)
            if (d < 2.7f) {
                val toTarget = (other.pos - s.pos).normalized()
                if (toTarget.dot(fwd) > 0.25f) {
                    other.vel.x += fwd.x * 7f
                    other.vel.z += fwd.z * 7f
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
        sound.playExplosion()
        val distToPlayer = g.pos.dist(player.pos)
        if (distToPlayer < 16f) {
            camShake = max(camShake, (1f - distToPlayer / 16f) * 0.85f)
        }
        val attacker = soldiers.firstOrNull { it.id == g.ownerId }
        val blastRadius = if (g.isAirstrike) 5.0f else 6.2f
        for (s in soldiers) {
            if (!s.alive || (g.isAirstrike && s.id == g.ownerId)) continue
            val d = s.pos.dist(g.pos)
            if (d < blastRadius) {
                var falloff = 1f - (d / blastRadius) * 0.78f
                if (d > 0.6f) {
                    // Concrete stops most of a frag: heavily reduce damage when a wall is between blast and soldier.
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
        victim.hp -= dmg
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
            damageVignette = min(1f, damageVignette + 0.55f)
            camShake = max(camShake, 0.25f)
        }

        val isHeadshot = via.endsWith(" HS")
        if (victim.hp <= 0f) {
            victim.hp = 0f
            victim.alive = false
            victim.respawnTimer = 2.1f
            victim.deaths++
            if (attacker.id != victim.id) {
                attacker.kills++
                attacker.killSeq++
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
            }

            if (attacker.isPlayer && attacker.id != victim.id) {
                hitMarkerTimer = 0.30f
                hitMarkerKill = true
                hitMarkerHeadshot = isHeadshot
                camShake = max(camShake, 0.14f)
                onPlayerKillFeedback(isHeadshot = isHeadshot, countsForStreak = via != "AIRSTRIKE", canStrike = true)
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

    private fun onPlayerKillFeedback(isHeadshot: Boolean, countsForStreak: Boolean, canStrike: Boolean) {
        var earned = ""
        if (countsForStreak) {
            currentStreak++
            if (currentStreak == 3) {
                uavReady = true
                earned = "UAV READY · TAP TO CALL"
            }
            // Joined LAN players have no airstrike: only the host can apply damage.
            if (currentStreak == 5 && canStrike) {
                airstrikeReady = true
                earned = "AIRSTRIKE READY · TAP TO CALL"
            }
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

        val title = multiTitle.ifEmpty { streakTitle }
        when {
            title.isNotEmpty() -> {
                val sub = earned.ifEmpty { if (isHeadshot) "HEADSHOT · $currentStreak STREAK" else "$currentStreak KILL STREAK" }
                triggerCallout(title, sub, 2.3f, 0)
                sound.playStreak()
            }
            earned.isNotEmpty() -> {
                triggerCallout("SCORESTREAK", earned, 2.2f, 0)
                sound.playStreak()
            }
            isHeadshot -> {
                triggerCallout("HEADSHOT", "CRITICAL KILL", 1.5f, 0)
                sound.playHeadshot()
            }
            else -> sound.playKill()
        }
    }

    /** Calls in the best streak that is ready. */
    private fun useScorestreak(p: SoldierEntity) {
        if (airstrikeReady) {
            airstrikeReady = false
            val targets = soldiers.filter { it.id != p.id && it.alive }.sortedBy { it.pos.distSq(p.pos) }.take(4)
            targets.forEachIndexed { i, t ->
                grenades.add(
                    LiveGrenade(
                        ownerId = p.id,
                        pos = Vec3(t.pos.x, t.pos.y + 0.3f, t.pos.z),
                        vel = Vec3(),
                        fuse = 1.1f + i * 0.28f,
                        isAirstrike = true
                    )
                )
            }
            triggerCallout("AIRSTRIKE INBOUND", "TAKE COVER", 2.0f, 1)
            sound.playStreak()
        } else if (uavReady) {
            uavReady = false
            uavTimer = UAV_SEC
            triggerCallout("UAV ONLINE", "ENEMIES ON MINIMAP", 2.0f, 0)
            sound.playStreak()
        }
    }

    private fun checkLeadChange() {
        val p = playerOrNull ?: return
        if (soldiers.size < 2) return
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

    /** Returns Pair(1-based rank, kill gap vs rival: positive if leading #2, negative if trailing #1). */
    fun playerRankAndGap(): Pair<Int, Int> {
        val p = playerOrNull ?: return Pair(1, 0)
        val sorted = soldiers.sortedByDescending { it.kills }
        val rank = (sorted.indexOfFirst { it.id == p.id }.takeIf { it >= 0 } ?: 0) + 1
        val topOther = soldiers.filter { it.id != p.id }.maxOfOrNull { it.kills } ?: 0
        return Pair(rank, p.kills - topOther)
    }

    private fun finishMatch() {
        val topKills = soldiers.maxOfOrNull { it.kills } ?: 0
        val leaders = soldiers.filter { it.kills == topKills }
        winnerName = if (leaders.size == 1) leaders[0].name else "DRAW"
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
