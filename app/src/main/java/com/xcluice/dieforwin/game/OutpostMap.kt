package com.xcluice.dieforwin.game

import com.xcluice.dieforwin.engine.AABB
import com.xcluice.dieforwin.engine.GpuMesh
import com.xcluice.dieforwin.engine.Ramp
import com.xcluice.dieforwin.engine.StaticBatchBuilder
import com.xcluice.dieforwin.engine.Vec3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class CratePlacement(val x: Float, val y: Float, val z: Float, val yawDeg: Float, val scale: Float = 1f)

data class PickupSpawn(
    val x: Float, val y: Float, val z: Float,
    val weaponType: WeaponType?,
    var cooldown: Float = 0f
)

class OutpostMap {
    val colliders = mutableListOf<AABB>()
    val ramps = mutableListOf<Ramp>()
    val crates = mutableListOf<CratePlacement>()
    val spawnPoints = mutableListOf<Vec3>()
    val waypoints = mutableListOf<Vec3>()
    val pickups = mutableListOf<PickupSpawn>()

    private val batch = StaticBatchBuilder()
    val halfSize = 30f

    init {
        buildTerrainAndPerimeter()
        buildCentralBunker()
        buildUndergroundTunnel()
        buildSniperWatchtower()
        buildSupplyYardAndCover()
        populateSpawnsAndWaypoints()
    }

    fun buildGpuMesh(): GpuMesh = batch.build()

    private fun addSolidBox(
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float,
        r: Float, g: Float, b: Float,
        tag: String = "wall"
    ) {
        colliders.add(AABB(minX, minY, minZ, maxX, maxY, maxZ, tag))
        batch.addBox(minX, minY, minZ, maxX, maxY, maxZ, r, g, b)
    }

    private fun addWalkableRamp(ramp: Ramp, baseY: Float, r: Float, g: Float, b: Float) {
        ramps.add(ramp)
        batch.addRamp(ramp, baseY, r, g, b)
    }

    private fun buildTerrainAndPerimeter() {
        addSolidBox(-30f, -1.0f, -30f, 30f, 0f, 10f, 0.34f, 0.36f, 0.33f, "floor")
        addSolidBox(-30f, -1.0f, 15f, 30f, 0f, 30f, 0.33f, 0.35f, 0.32f, "floor")
        addSolidBox(-30f, -1.0f, 10f, -15f, 0f, 15f, 0.34f, 0.36f, 0.33f, "floor")
        addSolidBox(15f, -1.0f, 10f, 30f, 0f, 15f, 0.34f, 0.36f, 0.33f, "floor")

        batch.addBox(-11f, -0.02f, -10f, 11f, 0.02f, 8.5f, 0.40f, 0.41f, 0.40f)
        batch.addBox(-24f, -0.02f, -24f, -12f, 0.02f, -12f, 0.38f, 0.39f, 0.38f)

        val wr = 0.27f; val wg = 0.29f; val wb = 0.31f
        addSolidBox(-31.5f, -1f, -31.5f, 31.5f, 6.5f, -30f, wr, wg, wb)
        addSolidBox(-31.5f, -1f, 30f, 31.5f, 6.5f, 31.5f, wr, wg, wb)
        addSolidBox(-31.5f, -1f, -30f, -30f, 6.5f, 30f, wr, wg, wb)
        addSolidBox(30f, -1f, -30f, 31.5f, 6.5f, 30f, wr, wg, wb)

        batch.addBox(-30.1f, 4.6f, -30.1f, 30.1f, 5.0f, -29.9f, 0.18f, 0.20f, 0.22f)
        batch.addBox(-30.1f, 4.6f, 29.9f, 30.1f, 5.0f, 30.1f, 0.18f, 0.20f, 0.22f)
        batch.addBox(-30.1f, 4.6f, -30.1f, -29.9f, 5.0f, 30.1f, 0.18f, 0.20f, 0.22f)
        batch.addBox(29.9f, 4.6f, -30.1f, 30.1f, 5.0f, 30.1f, 0.18f, 0.20f, 0.22f)
    }

    private fun buildCentralBunker() {
        val cr = 0.44f; val cg = 0.45f; val cb = 0.44f
        val dr = 0.32f; val dg = 0.34f; val db = 0.35f

        addSolidBox(-7f, 3.0f, -6f, 7f, 3.4f, 6f, cr, cg, cb, "bunker_roof")

        addSolidBox(-7f, 0f, -6f, -3.2f, 3.0f, -5.2f, dr, dg, db)
        addSolidBox(3.2f, 0f, -6f, 7f, 3.0f, -5.2f, dr, dg, db)
        addSolidBox(-7f, 0f, 5.2f, -3.2f, 3.0f, 6f, dr, dg, db)
        addSolidBox(3.2f, 0f, 5.2f, 7f, 3.0f, 6f, dr, dg, db)

        addSolidBox(-7f, 0f, -5.2f, -6.2f, 3.0f, -2.2f, dr, dg, db)
        addSolidBox(-7f, 0f, 2.2f, -6.2f, 3.0f, 5.2f, dr, dg, db)
        addSolidBox(6.2f, 0f, -5.2f, 7f, 3.0f, -2.2f, dr, dg, db)
        addSolidBox(6.2f, 0f, 2.2f, 7f, 3.0f, 5.2f, dr, dg, db)

        addSolidBox(-1.2f, 0f, -1.2f, 1.2f, 3.0f, 1.2f, 0.36f, 0.37f, 0.38f)

        val pr = 0.36f; val pg = 0.37f; val pb = 0.38f
        addSolidBox(-7f, 3.4f, -6f, -2.2f, 4.45f, -5.5f, pr, pg, pb)
        addSolidBox(2.2f, 3.4f, -6f, 7f, 4.45f, -5.5f, pr, pg, pb)
        addSolidBox(-7f, 3.4f, 5.5f, -2.2f, 4.45f, 6f, pr, pg, pb)
        addSolidBox(2.2f, 3.4f, 5.5f, 7f, 4.45f, 6f, pr, pg, pb)
        addSolidBox(-7f, 3.4f, -5.5f, -6.5f, 4.45f, 5.5f, pr, pg, pb)
        addSolidBox(6.5f, 3.4f, -5.5f, 7f, 4.45f, 5.5f, pr, pg, pb)

        addWalkableRamp(
            Ramp(minX = -2.0f, maxX = 2.0f, minZ = -13.5f, maxZ = -6.0f, yStart = 0f, yEnd = 3.4f, axis = 1),
            0f, 0.42f, 0.43f, 0.42f
        )
        addWalkableRamp(
            Ramp(minX = -2.0f, maxX = 2.0f, minZ = 6.0f, maxZ = 10.0f, yStart = 3.4f, yEnd = 0f, axis = 1),
            0f, 0.42f, 0.43f, 0.42f
        )
    }

    private fun buildUndergroundTunnel() {
        addSolidBox(-15.5f, -2.9f, 9.8f, 15.5f, -2.1f, 15.2f, 0.26f, 0.28f, 0.29f, "tunnel_floor")

        addSolidBox(-15.5f, -2.1f, 9.6f, 15.5f, 0f, 10.1f, 0.30f, 0.31f, 0.33f)
        addSolidBox(-15.5f, -2.1f, 14.9f, 15.5f, 0f, 15.4f, 0.30f, 0.31f, 0.33f)

        addSolidBox(-5f, -0.05f, 9.8f, 5f, 0.35f, 15.2f, 0.41f, 0.42f, 0.40f, "tunnel_bridge")

        addWalkableRamp(
            Ramp(minX = -15.0f, maxX = -9.5f, minZ = 10.2f, maxZ = 14.8f, yStart = 0f, yEnd = -2.1f, axis = 0),
            -2.1f, 0.35f, 0.36f, 0.37f
        )
        addWalkableRamp(
            Ramp(minX = 9.5f, maxX = 15.0f, minZ = 10.2f, maxZ = 14.8f, yStart = -2.1f, yEnd = 0f, axis = 0),
            -2.1f, 0.35f, 0.36f, 0.37f
        )
    }

    private fun buildSniperWatchtower() {
        val sr = 0.30f; val sg = 0.32f; val sb = 0.35f

        addSolidBox(-23f, 0f, -23f, -22.2f, 5.0f, -22.2f, sr, sg, sb)
        addSolidBox(-15.8f, 0f, -23f, -15f, 5.0f, -22.2f, sr, sg, sb)
        addSolidBox(-23f, 0f, -15.8f, -22.2f, 5.0f, -15f, sr, sg, sb)
        addSolidBox(-15.8f, 0f, -15.8f, -15f, 5.0f, -15f, sr, sg, sb)

        addSolidBox(-23f, 4.65f, -23f, -15f, 5.0f, -15f, 0.39f, 0.40f, 0.41f, "tower_deck")

        addSolidBox(-23f, 5.0f, -23f, -15f, 6.1f, -22.6f, 0.33f, 0.35f, 0.37f)
        addSolidBox(-23f, 5.0f, -23f, -22.6f, 6.1f, -15f, 0.33f, 0.35f, 0.37f)
        addSolidBox(-23f, 5.0f, -15.4f, -15f, 6.1f, -15f, 0.33f, 0.35f, 0.37f)

        addSolidBox(-15f, 2.2f, -23f, -11f, 2.5f, -18.5f, 0.38f, 0.39f, 0.40f)
        addWalkableRamp(
            Ramp(minX = -14.8f, maxX = -11.2f, minZ = -18.5f, maxZ = -11.5f, yStart = 2.5f, yEnd = 0f, axis = 1),
            0f, 0.40f, 0.41f, 0.42f
        )
        addWalkableRamp(
            Ramp(minX = -15.0f, maxX = -11.0f, minZ = -22.8f, maxZ = -19.0f, yStart = 5.0f, yEnd = 2.5f, axis = 0),
            2.2f, 0.40f, 0.41f, 0.42f
        )
    }

    private fun buildSupplyYardAndCover() {
        val br = 0.42f; val bg = 0.41f; val bb = 0.38f
        addSolidBox(14f, 0f, -16f, 24f, 2.6f, -15.2f, br, bg, bb)
        addSolidBox(23.2f, 0f, -16f, 24f, 2.6f, -7f, br, bg, bb)
        addSolidBox(-15f, 0f, 0f, -14.2f, 1.35f, 5.5f, 0.46f, 0.46f, 0.45f)
        addSolidBox(13.5f, 0f, -3.5f, 14.3f, 1.35f, 3.0f, 0.46f, 0.46f, 0.45f)
        addSolidBox(-4f, 0f, -21f, 4f, 1.4f, -20.2f, 0.46f, 0.46f, 0.45f)
        addSolidBox(-4f, 0f, 22f, 4f, 1.4f, 22.8f, 0.46f, 0.46f, 0.45f)
        addSolidBox(-23f, 0f, 18f, -17f, 2.2f, 18.8f, br, bg, bb)
        addSolidBox(17f, 0f, 19f, 23f, 2.2f, 19.8f, br, bg, bb)

        val crateCoords = listOf(
            CratePlacement(17.5f, 0f, -11.5f, 15f, 1.25f),
            CratePlacement(19.6f, 0f, -10.8f, -10f, 1.25f),
            CratePlacement(18.5f, 0.85f, -11.2f, 5f, 1.15f),
            CratePlacement(-18.5f, 0f, 4.5f, 30f, 1.25f),
            CratePlacement(-19.8f, 0f, 6.4f, 5f, 1.25f),
            CratePlacement(19.0f, 0f, 4.5f, -25f, 1.25f),
            CratePlacement(0.0f, 3.4f, 0.0f, 45f, 1.20f),
            CratePlacement(-19.0f, 5.0f, -19.0f, 20f, 1.0f),
            CratePlacement(-10.0f, 0f, -24.0f, 0f, 1.25f),
            CratePlacement(10.0f, 0f, 24.0f, 18f, 1.25f)
        )
        for (c in crateCoords) {
            crates.add(c)
            val half = 0.72f * c.scale
            val h = 0.84f * c.scale
            colliders.add(AABB(c.x - half, c.y, c.z - half, c.x + half, c.y + h, c.z + half, "crate"))
        }
    }

    private fun populateSpawnsAndWaypoints() {
        spawnPoints.addAll(listOf(
            Vec3(-23f, 0.1f, -4f),
            Vec3(23f, 0.1f, -3f),
            Vec3(0f, 0.1f, -25f),
            Vec3(0f, 0.1f, 25f),
            Vec3(-21f, 0.1f, 23f),
            Vec3(21f, 0.1f, 23f),
            Vec3(19f, 0.1f, -22f),
            Vec3(-11f, 0.1f, -6f)
        ))

        waypoints.addAll(listOf(
            Vec3(0f, 3.5f, 0f),
            Vec3(0f, 0.1f, -14.5f),
            Vec3(0f, 0.1f, 8.5f),
            Vec3(0f, -2.0f, 12.5f),
            Vec3(-16f, 0.1f, 12.5f),
            Vec3(16f, 0.1f, 12.5f),
            Vec3(-19f, 5.1f, -19f),
            Vec3(-13f, 0.1f, -10f),
            Vec3(18f, 0.1f, -13f),
            Vec3(18f, 0.1f, 2f),
            Vec3(-18f, 0.1f, 2f),
            Vec3(0f, 0.1f, -23f),
            Vec3(0f, 0.1f, 24f),
            Vec3(-4f, 0.1f, 0f),
            Vec3(4f, 0.1f, 0f)
        ))

        pickups.addAll(listOf(
            PickupSpawn(-17.5f, 5.5f, -17.5f, WeaponType.SNIPER),
            PickupSpawn(0f, -1.55f, 12.5f, WeaponType.SHOTGUN),
            PickupSpawn(3.8f, 3.9f, -2.2f, WeaponType.RIFLE),
            PickupSpawn(19.5f, 0.65f, -13.5f, null),
            PickupSpawn(-19.5f, 0.65f, 19.5f, null),
            PickupSpawn(0f, 0.65f, -24.5f, null)
        ))
    }

    fun moveAndCollide(pos: Vec3, vel: Vec3, radius: Float, height: Float, dt: Float): Boolean {
        pos.x += vel.x * dt
        pos.z += vel.z * dt

        pos.x = pos.x.coerceIn(-halfSize + radius, halfSize - radius)
        pos.z = pos.z.coerceIn(-halfSize + radius, halfSize - radius)

        var rampFloorY = Float.NEGATIVE_INFINITY
        for (r in ramps) {
            val hy = r.heightAt(pos.x, pos.z, radius * 0.4f)
            if (hy != null && hy <= pos.y + 0.75f) {
                rampFloorY = max(rampFloorY, hy)
            }
        }

        val stepHeight = 0.55f
        for (b in colliders) {
            if (pos.y + height <= b.minY + 0.05f || pos.y + stepHeight >= b.maxY) continue
            val closestX = pos.x.coerceIn(b.minX, b.maxX)
            val closestZ = pos.z.coerceIn(b.minZ, b.maxZ)
            val dx = pos.x - closestX
            val dz = pos.z - closestZ
            val distSq = dx * dx + dz * dz
            if (distSq < radius * radius) {
                if (distSq > 1e-6f) {
                    val dist = kotlin.math.sqrt(distSq)
                    val push = radius - dist
                    pos.x += (dx / dist) * push
                    pos.z += (dz / dist) * push
                } else {
                    val left = abs(pos.x - b.minX)
                    val right = abs(b.maxX - pos.x)
                    val back = abs(pos.z - b.minZ)
                    val front = abs(b.maxZ - pos.z)
                    val m = min(min(left, right), min(back, front))
                    when (m) {
                        left -> pos.x = b.minX - radius
                        right -> pos.x = b.maxX + radius
                        back -> pos.z = b.minZ - radius
                        else -> pos.z = b.maxZ + radius
                    }
                }
            }
        }

        pos.y += vel.y * dt
        var floorY = rampFloorY

        for (b in colliders) {
            if (!b.containsXZ(pos.x, pos.z, radius * 0.75f)) continue
            if (b.maxY <= pos.y + stepHeight && b.maxY >= floorY) {
                floorY = b.maxY
            }
            if (vel.y > 0f && pos.y + height > b.minY && pos.y < b.minY) {
                pos.y = b.minY - height
                vel.y = 0f
            }
        }

        var onGround = false
        if (floorY > Float.NEGATIVE_INFINITY && pos.y <= floorY + 0.08f && vel.y <= 0.1f) {
            pos.y = floorY
            vel.y = 0f
            onGround = true
        }
        if (pos.y < -3.0f) {
            pos.y = 0.2f
            vel.y = 0f
            onGround = true
        }
        return onGround
    }

    fun raycast(orig: Vec3, dir: Vec3, maxDist: Float): Float {
        var best = maxDist
        for (b in colliders) {
            val t = b.rayIntersect(orig, dir, best)
            if (t >= 0f && t < best) best = t
        }
        return best
    }
}
