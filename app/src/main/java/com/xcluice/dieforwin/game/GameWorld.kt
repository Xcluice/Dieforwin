package com.xcluice.dieforwin.game

import com.xcluice.dieforwin.engine.MathUtil
import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.engine.Vec3
import kotlin.math.*
import kotlin.random.Random

enum class Difficulty(val label: String, val botAccuracy: Float, val botReaction: Float, val botFireRateScale: Float) {
    RECRUIT("RECRUIT", 0.085f, 0.55f, 1.45f),
    VETERAN("VETERAN", 0.048f, 0.30f, 1.15f),
    COMMANDO("COMMANDO", 0.025f, 0.16f, 0.92f)
}

enum class MatchPhase {
    MENU, PLAYING, PAUSED, MATCH_OVER
}

data class SoldierEntity(
    val id: Int,
    val name: String,
    val isPlayer: Boolean,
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
    var aiTargetId: Int = -1
) {
    val activeWeapon: WeaponSlot get() = slots[activeSlot]
    val eyeHeight: Float get() = if (crouching) 1.12f else 1.56f
    val hitboxHeight: Float get() = if (crouching) 1.25f else 1.80f
}

data class BulletTracer(
    val start: Vec3,
    val end: Vec3,
    var life: Float,
    val maxLife: Float,
    val isPlayer: Boolean
)

data class LiveGrenade(
    val ownerId: Int,
    val pos: Vec3,
    val vel: Vec3,
    var fuse: Float = 2.0f
)

data class ExplosionFx(
    val pos: Vec3,
    var life: Float = 0.45f,
    val maxLife: Float = 0.45f,
    val radius: Float = 5.5f
)

data class KillFeedEntry(val text: String, var timer: Float = 4.5f, val highlight: Boolean = false)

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
    val input = InputState()
    val soldiers = mutableListOf<SoldierEntity>()
    val tracers = mutableListOf<BulletTracer>()
    val grenades = mutableListOf<LiveGrenade>()
    val explosions = mutableListOf<ExplosionFx>()
    val killFeed = mutableListOf<KillFeedEntry>()

    @Volatile var phase: MatchPhase = MatchPhase.MENU
    @Volatile var difficulty: Difficulty = Difficulty.VETERAN
    @Volatile var killTarget: Int = 15
    @Volatile var matchTimeRemaining: Float = 180f
    @Volatile var winnerName: String = ""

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

    init {
        initEntities()
    }

    private fun initEntities() {
        soldiers.clear()
        soldiers.add(SoldierEntity(0, "YOU", true, 0.86f, 0.89f, 0.92f))
        val botSpecs = listOf(
            Triple("GHOST", 0.56f, 0.62f to 0.54f),
            Triple("VIPER", 0.68f, 0.56f to 0.46f),
            Triple("ROOK", 0.52f, 0.56f to 0.64f),
            Triple("KILO", 0.64f, 0.62f to 0.50f),
            Triple("NOMAD", 0.58f, 0.50f to 0.50f)
        )
        botSpecs.forEachIndexed { idx, spec ->
            soldiers.add(
                SoldierEntity(
                    id = idx + 1,
                    name = spec.first,
                    isPlayer = false,
                    tintR = spec.second,
                    tintG = spec.third.first,
                    tintB = spec.third.second
                )
            )
        }
        resetMatchState()
    }

    fun startNewMatch(diff: Difficulty, targetKills: Int) {
        difficulty = diff
        killTarget = targetKills
        resetMatchState()
        phase = MatchPhase.PLAYING
    }

    private fun resetMatchState() {
        matchTimeRemaining = 180f
        winnerName = ""
        tracers.clear()
        grenades.clear()
        explosions.clear()
        killFeed.clear()
        hitMarkerTimer = 0f
        damageVignette = 0f
        camShake = 0f
        for (p in map.pickups) p.cooldown = 0f
        for ((i, s) in soldiers.withIndex()) {
            s.kills = 0
            s.deaths = 0
            respawnSoldier(s, i % map.spawnPoints.size)
        }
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
        s.grenades = 3
        s.activeSlot = 0
        s.slots[0] = WeaponSlot(if (s.isPlayer) WeaponType.RIFLE else listOf(WeaponType.RIFLE, WeaponType.SHOTGUN, WeaponType.SNIPER)[rng.nextInt(3)])
        s.slots[1] = WeaponSlot(WeaponType.PISTOL)
        s.yaw = atan2(-sp.x, -sp.z)
        s.pitch = 0f
        s.aiTargetWaypoint = rng.nextInt(map.waypoints.size)
    }

    fun update(rawDt: Float) {
        val dt = rawDt.coerceIn(0.001f, 0.05f)

        if (phase == MatchPhase.MENU) {
            menuOrbitAngle += dt * 0.22f
            camPos.set(cos(menuOrbitAngle) * 26f, 13.5f, sin(menuOrbitAngle) * 26f)
            camLookAt.set(0f, 2.2f, 0f)
            currentFov = 58f
            return
        }
        if (phase != MatchPhase.PLAYING) return

        matchTimeRemaining = max(0f, matchTimeRemaining - dt)
        if (matchTimeRemaining <= 0f) {
            finishMatch()
            return
        }

        hitMarkerTimer = max(0f, hitMarkerTimer - dt)
        damageVignette = max(0f, damageVignette - dt * 1.9f)
        camShake = max(0f, camShake - dt * 2.8f)

        for (p in map.pickups) {
            if (p.cooldown > 0f) p.cooldown = max(0f, p.cooldown - dt)
        }

        updatePlayer(dt)
        for (i in 1 until soldiers.size) {
            updateBot(soldiers[i], dt)
        }

        updateGrenades(dt)

        tracers.removeAll { it.life -= dt; it.life <= 0f }
        explosions.removeAll { it.life -= dt; it.life <= 0f }
        killFeed.removeAll { it.timer -= dt; it.timer <= 0f }

        updateCamera(dt)
    }

    private fun updatePlayer(dt: Float) {
        val p = player
        if (!p.alive) {
            p.respawnTimer -= dt
            if (p.respawnTimer <= 0f) respawnSoldier(p)
            return
        }

        val (dyaw, dpitch) = input.consumeLookDelta()
        val sensScale = if (p.aiming && p.activeWeapon.type.isSniperScope) 0.36f else if (p.aiming) 0.62f else 1.0f
        p.yaw = MathUtil.normalizeAngle(p.yaw - dyaw * sensScale)
        p.pitch = MathUtil.clamp(p.pitch - dpitch * sensScale, -1.18f, 1.18f)

        p.crouching = input.crouching
        p.aiming = input.aiming

        val fwdX = -sin(p.yaw); val fwdZ = -cos(p.yaw)
        val rightX = cos(p.yaw); val rightZ = -sin(p.yaw)
        val speed = when {
            p.crouching -> 4.2f
            p.aiming -> 5.0f
            else -> 7.8f
        }
        val wishX = (rightX * input.moveX + fwdX * input.moveY) * speed
        val wishZ = (rightZ * input.moveX + fwdZ * input.moveY) * speed
        p.vel.x = MathUtil.lerp(p.vel.x, wishX, (dt * 14f).coerceAtMost(1f))
        p.vel.z = MathUtil.lerp(p.vel.z, wishZ, (dt * 14f).coerceAtMost(1f))

        if (input.jumpRequested) {
            input.jumpRequested = false
            if (p.onGround) {
                p.vel.y = 7.4f
                p.onGround = false
                p.crouching = false
                input.crouching = false
            }
        }

        if (input.swapRequested) {
            input.swapRequested = false
            p.activeSlot = 1 - p.activeSlot
            p.reloadTimer = 0f
            p.fireCooldown = 0.22f
        }

        if (input.reloadRequested) {
            input.reloadRequested = false
            startReload(p)
        }

        if (input.grenadeRequested) {
            input.grenadeRequested = false
            throwGrenade(p)
        }

        if (input.meleeRequested) {
            input.meleeRequested = false
            performMelee(p)
        }

        stepSoldierPhysicsAndTimers(p, dt)

        if (input.firing) {
            tryFireWeapon(p)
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

        val speed = 6.1f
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
            b.vel.x = MathUtil.lerp(b.vel.x, (rightX * b.aiStrafeDir * 0.72f + fwdX * approach) * speed, dt * 7f)
            b.vel.z = MathUtil.lerp(b.vel.z, (rightZ * b.aiStrafeDir * 0.72f + fwdZ * approach) * speed, dt * 7f)

            b.aiReactTimer += dt
            if (b.aiReactTimer >= difficulty.botReaction) {
                if (bestDist < 2.6f && b.meleeCooldown <= 0f) {
                    performMelee(b)
                } else {
                    tryFireWeapon(b, extraSpread = difficulty.botAccuracy, fireScale = difficulty.botFireRateScale)
                }
            }

            b.aiGrenadeCooldown -= dt
            if (b.aiGrenadeCooldown <= 0f && b.grenades > 0 && bestDist in 8f..20f) {
                b.aiGrenadeCooldown = 8f + rng.nextFloat() * 6f
                throwGrenade(b)
            }
        } else {
            b.aiReactTimer = 0f
            val wp = map.waypoints[b.aiTargetWaypoint % map.waypoints.size]
            val dx = wp.x - b.pos.x
            val dz = wp.z - b.pos.z
            val d = sqrt(dx * dx + dz * dz)
            if (d < 2.2f) {
                b.aiTargetWaypoint = rng.nextInt(map.waypoints.size)
            } else {
                val desiredYaw = atan2(-dx, -dz)
                b.yaw = MathUtil.lerpAngle(b.yaw, desiredYaw, dt * 5.5f)
                b.pitch = MathUtil.lerp(b.pitch, 0f, dt * 4f)
                b.vel.x = MathUtil.lerp(b.vel.x, (dx / d) * speed, dt * 6f)
                b.vel.z = MathUtil.lerp(b.vel.z, (dz / d) * speed, dt * 6f)
            }
        }

        stepSoldierPhysicsAndTimers(b, dt)
    }

    private fun stepSoldierPhysicsAndTimers(s: SoldierEntity, dt: Float) {
        s.vel.y -= 20.5f * dt
        s.onGround = map.moveAndCollide(s.pos, s.vel, 0.42f, s.hitboxHeight, dt)

        val horizSpeed = s.vel.horizLength()
        if (s.onGround && horizSpeed > 0.35f) {
            s.walkCycle += dt * horizSpeed * 1.45f
        }

        s.fireCooldown = max(0f, s.fireCooldown - dt)
        s.meleeCooldown = max(0f, s.meleeCooldown - dt)
        s.meleeAnim = max(0f, s.meleeAnim - dt * 4.5f)
        s.hitFlash = max(0f, s.hitFlash - dt * 5.0f)
        s.muzzleFlash = max(0f, s.muzzleFlash - dt * 14.0f)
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

        for (pk in map.pickups) {
            if (pk.cooldown > 0f) continue
            val dx = s.pos.x - pk.x
            val dy = (s.pos.y + 0.9f) - pk.y
            val dz = s.pos.z - pk.z
            if (dx * dx + dy * dy + dz * dz < 2.2f) {
                if (pk.weaponType == null) {
                    if (s.hp < s.maxHp || s.grenades < 3 || s.activeWeapon.ammoReserve < s.activeWeapon.type.reserveMax) {
                        s.hp = min(s.maxHp, s.hp + 55f)
                        s.grenades = min(3, s.grenades + 1)
                        s.activeWeapon.ammoReserve = s.activeWeapon.type.reserveMax
                        pk.cooldown = 14f
                        if (s.isPlayer) sound.playReload()
                    }
                } else {
                    s.slots[s.activeSlot] = WeaponSlot(pk.weaponType)
                    s.reloadTimer = 0f
                    pk.cooldown = 18f
                    if (s.isPlayer) {
                        sound.playReload()
                        killFeed.add(0, KillFeedEntry("PICKED UP ${pk.weaponType.shortName}", 2.6f, false))
                    }
                }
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

        val eye = Vec3(s.pos.x, s.pos.y + s.eyeHeight, s.pos.z)
        val baseDir = MathUtil.forwardFromYawPitch(s.yaw, s.pitch)
        val baseSpread = (if (s.aiming) w.adsSpreadRad else w.spreadRad) * (if (s.crouching) 0.65f else 1f) + extraSpread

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
                val headCenter = Vec3(other.pos.x, other.pos.y + other.hitboxHeight - 0.20f, other.pos.z)
                val tHead = MathUtil.raySphereHit(eye, dir, headCenter, 0.28f, bestDist)
                if (tHead >= 0f && tHead < bestDist) {
                    bestDist = tHead
                    hitTarget = other
                    isHeadshot = true
                    continue
                }
                val bodyCenter = Vec3(other.pos.x, other.pos.y + other.hitboxHeight * 0.52f, other.pos.z)
                val tBody = MathUtil.raySphereHit(eye, dir, bodyCenter, 0.48f, bestDist)
                if (tBody >= 0f && tBody < bestDist) {
                    bestDist = tBody
                    hitTarget = other
                    isHeadshot = false
                }
            }

            val hitPoint = eye + dir * bestDist
            tracers.add(BulletTracer(muzzle, hitPoint, 0.085f, 0.085f, s.isPlayer))

            if (hitTarget != null) {
                val dmg = w.damage * (if (isHeadshot) 1.75f else 1.0f)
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

    private fun pRecoil(s: SoldierEntity, amount: Float) {
        s.pitch = MathUtil.clamp(s.pitch + amount * (if (s.aiming) 0.55f else 1f), -1.18f, 1.18f)
    }

    private fun performMelee(s: SoldierEntity) {
        if (s.meleeCooldown > 0f) return
        s.meleeCooldown = 0.65f
        s.meleeAnim = 1.0f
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
        val iter = grenades.iterator()
        while (iter.hasNext()) {
            val g = iter.next()
            g.fuse -= dt
            g.vel.y -= 18.5f * dt
            val prevY = g.pos.y
            val onFloor = map.moveAndCollide(g.pos, g.vel, 0.16f, 0.32f, dt)
            if (onFloor) {
                g.vel.x *= 0.80f
                g.vel.z *= 0.80f
                if (abs(prevY - g.pos.y) > 0.02f) g.vel.y = 2.4f
            }
            if (g.fuse <= 0f) {
                detonateGrenade(g)
                iter.remove()
            }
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
        val blastRadius = 6.2f
        for (s in soldiers) {
            if (!s.alive) continue
            val d = s.pos.dist(g.pos)
            if (d < blastRadius) {
                val falloff = 1f - (d / blastRadius) * 0.78f
                val dmg = 115f * falloff * (if (s.id == g.ownerId) 0.5f else 1f)
                applyDamage(s, attacker ?: s, dmg, "FRAG")
            }
        }
    }

    private fun applyDamage(victim: SoldierEntity, attacker: SoldierEntity, dmg: Float, via: String) {
        if (!victim.alive) return
        victim.hp -= dmg
        victim.hitFlash = 1.0f
        victim.timeSinceDamaged = 0f

        if (victim.isPlayer) {
            damageVignette = min(1f, damageVignette + 0.55f)
            camShake = max(camShake, 0.25f)
        }

        if (victim.hp <= 0f) {
            victim.hp = 0f
            victim.alive = false
            victim.respawnTimer = 2.6f
            victim.deaths++
            if (attacker.id != victim.id) attacker.kills++

            if (attacker.isPlayer) {
                hitMarkerTimer = 0.28f
                hitMarkerKill = true
                sound.playKill()
            }
            val msg = "${attacker.name} [$via] ${victim.name}"
            killFeed.add(0, KillFeedEntry(msg, 4.5f, attacker.isPlayer || victim.isPlayer))
            if (killFeed.size > 4) killFeed.removeAt(killFeed.lastIndex)

            if (attacker.kills >= killTarget) {
                finishMatch()
            }
        } else if (attacker.isPlayer) {
            hitMarkerTimer = 0.16f
            hitMarkerKill = false
            sound.playHit()
        }
    }

    private fun finishMatch() {
        val leader = soldiers.maxByOrNull { it.kills }
        winnerName = leader?.name ?: "YOU"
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
