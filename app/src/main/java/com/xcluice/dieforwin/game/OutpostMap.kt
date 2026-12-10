package com.xcluice.dieforwin.game

import com.xcluice.dieforwin.engine.AABB
import com.xcluice.dieforwin.engine.GpuMesh
import com.xcluice.dieforwin.engine.Ramp
import com.xcluice.dieforwin.engine.StaticBatchBuilder
import com.xcluice.dieforwin.engine.Surface
import com.xcluice.dieforwin.engine.Vec3
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class ArenaType(
    val displayName: String,
    val subtitle: String,
    val skyR: Float, val skyG: Float, val skyB: Float,
    val sunDirX: Float, val sunDirY: Float, val sunDirZ: Float,
    val sunR: Float, val sunG: Float, val sunB: Float,
    val zenithR: Float, val zenithG: Float, val zenithB: Float,
    val horizonR: Float, val horizonG: Float, val horizonB: Float,
    val groundR: Float, val groundG: Float, val groundB: Float,
    val fogDensity: Float
) {
    OUTPOST(
        "OUTPOST", "BUNKER • TUNNEL • TOWER",
        0.86f, 0.62f, 0.46f,
        0.64f, 0.38f, 0.66f,
        1.75f, 1.24f, 0.80f,
        0.09f, 0.22f, 0.50f,
        0.96f, 0.62f, 0.40f,
        0.24f, 0.19f, 0.16f,
        0.0034f
    ),
    NUKETOWN(
        "NUKETOWN", "2-STORY HOUSES • BUS • TRUCK",
        0.70f, 0.72f, 0.68f,
        0.50f, 0.60f, 0.45f,
        1.75f, 1.50f, 1.15f,
        0.16f, 0.32f, 0.60f,
        0.78f, 0.77f, 0.68f,
        0.40f, 0.33f, 0.25f,
        0.0020f
    )
}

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

    private var batch = StaticBatchBuilder()
    @Volatile var arenaType: ArenaType = ArenaType.OUTPOST
    @Volatile var mapVersion: Int = 1
    var halfSize = 30f
    var halfSizeZ = 30f

    init {
        loadArena(ArenaType.OUTPOST)
    }

    @Synchronized
    fun loadArena(type: ArenaType) {
        arenaType = type
        colliders.clear()
        ramps.clear()
        crates.clear()
        spawnPoints.clear()
        waypoints.clear()
        pickups.clear()
        batch = StaticBatchBuilder()

        when (type) {
            ArenaType.OUTPOST -> {
                buildOutpostArena()
                scatterDebris(type)
            }
            ArenaType.NUKETOWN -> {
                buildNuketownArena()
            }
        }
        mapVersion++
    }

    @Synchronized
    fun buildGpuMesh(): GpuMesh = batch.build()

    private fun addCollider(minX: Float, minY: Float, minZ: Float, maxX: Float, maxY: Float, maxZ: Float, tag: String = "wall") {
        val x0 = min(minX, maxX); val x1 = max(minX, maxX)
        val y0 = min(minY, maxY); val y1 = max(minY, maxY)
        val z0 = min(minZ, maxZ); val z1 = max(minZ, maxZ)
        if (x1 - x0 > 1e-4f && y1 - y0 > 1e-4f && z1 - z0 > 1e-4f) {
            colliders.add(AABB(x0, y0, z0, x1, y1, z1, tag))
        }
    }

    private fun addSolidBox(
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float,
        r: Float, g: Float, b: Float,
        tag: String = "wall"
    ) {
        addCollider(minX, minY, minZ, maxX, maxY, maxZ, tag)
        drawSolid(minX, minY, minZ, maxX, maxY, maxZ, r, g, b, tag)
    }

    /** Direct surface-styled box (normalizes min/max so colliders are never inverted). */
    private fun nk(
        x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
        surf: Int, r: Float, g: Float, b: Float, collide: Boolean = true, tag: String = "wall"
    ) {
        val ax0 = min(x0, x1); val ax1 = max(x0, x1)
        val ay0 = min(y0, y1); val ay1 = max(y0, y1)
        val az0 = min(z0, z1); val az1 = max(z0, z1)
        if (ax1 - ax0 <= 1e-4f || ay1 - ay0 <= 1e-4f || az1 - az0 <= 1e-4f) return
        if (collide) colliders.add(AABB(ax0, ay0, az0, ax1, ay1, az1, tag))
        batch.surface = surf
        batch.addBox(ax0, ay0, az0, ax1, ay1, az1, r, g, b)
        batch.surface = Surface.PLAIN
    }

    private fun trimBox(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, collide: Boolean = false) =
        nk(x0, y0, z0, x1, y1, z1, Surface.PLAIN, 0.88f, 0.87f, 0.83f, collide)

    /** Visuals only. Everything stays inside (or a few centimetres around) the collider. */
    private fun drawSolid(
        x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
        r: Float, g: Float, b: Float, tag: String
    ) {
        val sx = x1 - x0; val sy = y1 - y0; val sz = z1 - z0
        val thin = min(sx, sz)
        val long = max(sx, sz)
        when {
            tag == "floor" || tag == "pit_floor" || tag == "tunnel_floor" -> {
                batch.surface = Surface.DIRT
                batch.addBox(x0, y0, z0, x1, y1, z1, r * 1.22f, g * 1.10f, b * 0.92f)
            }
            tag == "container" -> drawContainer(x0, y0, z0, x1, y1, z1, r, g, b)
            tag == "catwalk" || tag == "bridge" || tag == "tower_deck" -> {
                batch.surface = Surface.STEEL_DECK
                batch.addBox(x0, y0, z0, x1, y1, z1, r, g, b)
            }
            tag == "wall" && sy in 0.9f..1.5f && thin <= 0.9f && long >= 2f -> drawSandbags(x0, y0, z0, x1, y1, z1)
            else -> {
                batch.surface = Surface.CONCRETE_WALL
                batch.addBox(x0, y0, z0, x1, y1, z1, r * 1.30f, g * 1.28f, b * 1.22f)
                if (sy >= 1.4f) {
                    val e = 0.04f
                    batch.addBox(x0 - e, y1 - 0.14f, z0 - e, x1 + e, y1 + 0.01f, z1 + e, r * 1.05f, g * 1.03f, b * 0.98f)
                    if (y0 >= -0.05f && y0 <= 0.05f) {
                        batch.addBox(x0 - e, y0, z0 - e, x1 + e, y0 + 0.20f, z1 + e, r * 0.90f, g * 0.88f, b * 0.84f)
                    }
                }
            }
        }
        batch.surface = Surface.PLAIN
    }

    private fun drawSandbags(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
        batch.surface = Surface.SANDBAG
        val alongX = (x1 - x0) >= (z1 - z0)
        val length = if (alongX) x1 - x0 else z1 - z0
        val depth = if (alongX) z1 - z0 else x1 - x0
        val rows = max(1, ((y1 - y0) / 0.26f).toInt())
        val rowH = (y1 - y0) / rows
        val rng = Random((x0 * 31 + z0 * 17 + y0 * 7).toInt())
        for (row in 0 until rows) {
            val count = max(1, (length / 0.72f).toInt())
            val bag = length / count
            val shift = if (row % 2 == 1) bag * 0.5f else 0f
            var start = -shift
            while (start < length - 0.05f) {
                val a = max(0f, start)
                val b = min(length, start + bag)
                if (b - a > 0.12f) {
                    val mid = (a + b) * 0.5f
                    val half = (b - a) * 0.52f
                    val tone = 0.92f + rng.nextFloat() * 0.16f
                    val cy = y0 + rowH * (row + 0.5f)
                    if (alongX) batch.addSandbag(x0 + mid, cy, (z0 + z1) * 0.5f, half, rowH * 0.60f, depth * 0.52f, 0.52f * tone, 0.45f * tone, 0.30f * tone)
                    else batch.addSandbag((x0 + x1) * 0.5f, cy, z0 + mid, depth * 0.52f, rowH * 0.60f, half, 0.52f * tone, 0.45f * tone, 0.30f * tone)
                }
                start += bag
            }
        }
        batch.surface = Surface.PLAIN
    }

    private fun drawContainer(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, r: Float, g: Float, b: Float) {
        batch.surface = Surface.CONTAINER
        batch.addBox(x0 + 0.04f, y0 + 0.04f, z0 + 0.04f, x1 - 0.04f, y1 - 0.04f, z1 - 0.04f, r * 1.12f, g * 1.12f, b * 1.12f)
        batch.surface = Surface.PLAIN
        val fr = r * 0.55f; val fg = g * 0.55f; val fb = b * 0.55f
        val t = 0.16f
        for (x in floatArrayOf(x0, x1 - t)) for (z in floatArrayOf(z0, z1 - t)) batch.addBox(x, y0, z, x + t, y1, z + t, fr, fg, fb)
        for (y in floatArrayOf(y0, y1 - t)) {
            for (z in floatArrayOf(z0, z1 - t)) batch.addBox(x0 + t, y, z, x1 - t, y + t, z + t, fr, fg, fb)
            for (x in floatArrayOf(x0, x1 - t)) batch.addBox(x, y, z0 + t, x + t, y + t, z1 - t, fr, fg, fb)
        }
        val endAlongX = (x1 - x0) >= (z1 - z0)
        val width = if (endAlongX) z1 - z0 else x1 - x0
        for (k in 1..4) {
            val at = width * k / 5f
            if (endAlongX) batch.addBox(x1 - 0.045f, y0 + t, z0 + at - 0.025f, x1 + 0.015f, y1 - t, z0 + at + 0.025f, 0.55f, 0.55f, 0.52f)
            else batch.addBox(x0 + at - 0.025f, y0 + t, z1 - 0.045f, x0 + at + 0.025f, y1 - t, z1 + 0.015f, 0.55f, 0.55f, 0.52f)
        }
    }

    /** Small stones, shell casings and rubble. No collision. Seeded so every phone sees the same map. */
    private fun scatterDebris(type: ArenaType) {
        val rng = Random(911 + type.ordinal)
        val limit = halfSize - 1.5f
        repeat(170) {
            val x = (rng.nextFloat() * 2f - 1f) * limit
            val z = (rng.nextFloat() * 2f - 1f) * limit
            val s = 0.02f + rng.nextFloat() * 0.05f
            val tone = 0.14f + rng.nextFloat() * 0.14f
            val onGround = colliders.any { it.maxY == 0f && it.containsXZ(x, z, -s) }
            val buried = colliders.any { it.maxY > 0.05f && it.minY < 0.3f && it.containsXZ(x, z, s) }
            val onRamp = ramps.any { it.heightAt(x, z, s) != null }
            if (onGround && !buried && !onRamp) {
                batch.surface = Surface.CONCRETE_WALL
                batch.addBox(x - s, 0f, z - s * 0.7f, x + s, s * 0.7f, z + s * 0.7f, tone * 1.06f, tone, tone * 0.90f)
            }
        }
        batch.surface = Surface.PLAIN
    }

    private fun addWalkableRamp(ramp: Ramp, baseY: Float, r: Float, g: Float, b: Float, surface: Int = Surface.STEEL_DECK) {
        ramps.add(ramp)
        batch.surface = surface
        batch.addRamp(ramp, baseY, r, g, b)
        batch.surface = Surface.PLAIN
    }

    private fun addCrate(x: Float, y: Float, z: Float, yawDeg: Float, scale: Float = 1.25f) {
        val c = CratePlacement(x, y, z, yawDeg, scale)
        crates.add(c)
        val half = 0.72f * c.scale
        val h = 0.84f * c.scale
        addCollider(c.x - half, c.y, c.z - half, c.x + half, c.y + h, c.z + half, "crate")
    }

    private fun buildOutpostArena() {
        halfSize = 30f
        halfSizeZ = 30f
        addSolidBox(-30f, -1.0f, -30f, 30f, 0f, 10f, 0.34f, 0.36f, 0.33f, "floor")
        addSolidBox(-30f, -1.0f, 15f, 30f, 0f, 30f, 0.33f, 0.35f, 0.32f, "floor")
        addSolidBox(-30f, -1.0f, 10f, -15f, 0f, 15f, 0.34f, 0.36f, 0.33f, "floor")
        addSolidBox(15f, -1.0f, 10f, 30f, 0f, 15f, 0.34f, 0.36f, 0.33f, "floor")

        batch.surface = Surface.CONCRETE_SLAB
        batch.addBox(-11f, -0.02f, -10f, 11f, 0.02f, 8.5f, 0.36f, 0.355f, 0.335f)
        batch.addBox(-24f, -0.02f, -24f, -12f, 0.02f, -12f, 0.33f, 0.325f, 0.30f)
        batch.surface = Surface.PLAIN

        val wr = 0.27f; val wg = 0.29f; val wb = 0.31f
        addSolidBox(-31.5f, -1f, -31.5f, 31.5f, 6.5f, -30f, wr, wg, wb)
        addSolidBox(-31.5f, -1f, 30f, 31.5f, 6.5f, 31.5f, wr, wg, wb)
        addSolidBox(-31.5f, -1f, -30f, -30f, 6.5f, 30f, wr, wg, wb)
        addSolidBox(30f, -1f, -30f, 31.5f, 6.5f, 30f, wr, wg, wb)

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

        addWalkableRamp(Ramp(-2.0f, 2.0f, -13.5f, -6.0f, 0f, 3.4f, 1), 0f, 0.28f, 0.28f, 0.27f)
        // Lands flush on the tunnel bridge (z = 9.8, y = 0.35) with no lip snag.
        addWalkableRamp(Ramp(-2.0f, 2.0f, 6.0f, 9.8f, 3.4f, 0.35f, 1), 0f, 0.28f, 0.28f, 0.27f)

        addSolidBox(-15.5f, -2.9f, 9.8f, 15.5f, -2.1f, 15.2f, 0.26f, 0.28f, 0.29f, "tunnel_floor")
        addSolidBox(-15.5f, -2.1f, 9.6f, 15.5f, 0f, 10.1f, 0.30f, 0.31f, 0.33f)
        addSolidBox(-15.5f, -2.1f, 14.9f, 15.5f, 0f, 15.4f, 0.30f, 0.31f, 0.33f)
        addSolidBox(-5f, -0.05f, 9.8f, 5f, 0.35f, 15.2f, 0.41f, 0.42f, 0.40f, "tunnel_bridge")
        addWalkableRamp(Ramp(-15.0f, -9.5f, 10.2f, 14.8f, 0f, -2.1f, 0), -2.1f, 0.23f, 0.24f, 0.24f)
        addWalkableRamp(Ramp(9.5f, 15.0f, 10.2f, 14.8f, -2.1f, 0f, 0), -2.1f, 0.23f, 0.24f, 0.24f)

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
        addWalkableRamp(Ramp(-14.8f, -11.2f, -18.5f, -11.5f, 2.5f, 0f, 1), 0f, 0.26f, 0.27f, 0.28f)
        // Upper tower ramp clears the north parapet and joins deck cleanly at x = -15.0, y = 5.0.
        addWalkableRamp(Ramp(-15.0f, -11.0f, -22.5f, -18.8f, 5.0f, 2.5f, 0), 2.2f, 0.26f, 0.27f, 0.28f)

        val br = 0.42f; val bg = 0.41f; val bb = 0.38f
        addSolidBox(14f, 0f, -16f, 24f, 2.6f, -15.2f, br, bg, bb)
        addSolidBox(23.2f, 0f, -16f, 24f, 2.6f, -7f, br, bg, bb)
        addSolidBox(-15f, 0f, 0f, -14.2f, 1.35f, 5.5f, 0.46f, 0.46f, 0.45f)
        addSolidBox(13.5f, 0f, -3.5f, 14.3f, 1.35f, 3.0f, 0.46f, 0.46f, 0.45f)
        addSolidBox(-4f, 0f, -21f, 4f, 1.4f, -20.2f, 0.46f, 0.46f, 0.45f)
        addSolidBox(-4f, 0f, 22f, 4f, 1.4f, 22.8f, 0.46f, 0.46f, 0.45f)
        addSolidBox(-23f, 0f, 18f, -17f, 2.2f, 18.8f, br, bg, bb)
        addSolidBox(17f, 0f, 19f, 23f, 2.2f, 19.8f, br, bg, bb)

        addCrate(17.5f, 0f, -11.5f, 15f, 1.25f)
        addCrate(19.6f, 0f, -10.8f, -10f, 1.25f)
        // Flush on top of the 1.05m bottom crates (0.84 * 1.25 = 1.05).
        addCrate(18.5f, 1.05f, -11.2f, 5f, 1.15f)
        addCrate(-18.5f, 0f, 4.5f, 30f, 1.25f)
        addCrate(19.0f, 0f, 4.5f, -25f, 1.25f)
        addCrate(0.0f, 3.4f, 0.0f, 45f, 1.20f)
        addCrate(-19.0f, 5.0f, -19.0f, 20f, 1.0f)

        spawnPoints.addAll(listOf(
            Vec3(-23f, 0.1f, -4f), Vec3(23f, 0.1f, -3f), Vec3(0f, 0.1f, -25f), Vec3(0f, 0.1f, 25f),
            Vec3(-21f, 0.1f, 23f), Vec3(21f, 0.1f, 23f), Vec3(19f, 0.1f, -22f), Vec3(-11f, 0.1f, -6f)
        ))
        waypoints.addAll(listOf(
            Vec3(0f, 3.5f, 0f), Vec3(0f, 0.1f, -14.5f), Vec3(0f, 0.1f, 8.5f), Vec3(0f, -2.0f, 12.5f),
            Vec3(-16f, 0.1f, 12.5f), Vec3(16f, 0.1f, 12.5f), Vec3(-19f, 5.1f, -19f), Vec3(-13f, 0.1f, -10f),
            Vec3(18f, 0.1f, -13f), Vec3(18f, 0.1f, 2f), Vec3(-18f, 0.1f, 2f), Vec3(0f, 0.1f, -23f), Vec3(0f, 0.1f, 24f)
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

    /** 1950s sedan with accurate split colliders (lower chassis + upper cabin) so bullets fly cleanly over hood & trunk. */
    private fun nkCar(cx: Float, cz: Float, alongX: Boolean, r: Float, g: Float, b: Float) {
        fun box(u0: Float, u1: Float, y0: Float, y1: Float, v0: Float, v1: Float, cr: Float, cg: Float, cb: Float, surf: Int = Surface.VEHICLE_PAINT) {
            if (alongX) nk(cx + u0, y0, cz + v0, cx + u1, y1, cz + v1, surf, cr, cg, cb, false)
            else nk(cx + v0, y0, cz + u0, cx + v1, y1, cz + u1, surf, cr, cg, cb, false)
        }
        if (alongX) {
            addCollider(cx - 2.2f, 0f, cz - 0.95f, cx + 2.2f, 0.94f, cz + 0.95f, "car")
            addCollider(cx - 1.35f, 0.94f, cz - 0.82f, cx + 1.05f, 1.44f, cz + 0.82f, "car")
        } else {
            addCollider(cx - 0.95f, 0f, cz - 2.2f, cx + 0.95f, 0.94f, cz + 2.2f, "car")
            addCollider(cx - 0.82f, 0.94f, cz - 1.35f, cx + 0.82f, 1.44f, cz + 1.05f, "car")
        }
        val glass = Surface.GLASS
        box(-2.1f, 2.1f, 0.30f, 0.88f, -0.9f, 0.9f, r, g, b)
        box(-2.15f, 2.15f, 0.40f, 0.72f, -0.92f, 0.92f, r * 0.92f, g * 0.92f, b * 0.92f)
        box(1.15f, 2.1f, 0.86f, 0.96f, -0.84f, 0.84f, r * 1.04f, g * 1.04f, b * 1.04f)
        box(-2.1f, -1.35f, 0.86f, 0.95f, -0.84f, 0.84f, r * 1.04f, g * 1.04f, b * 1.04f)
        box(-1.3f, 1.0f, 0.88f, 1.32f, -0.8f, 0.8f, 0.24f, 0.30f, 0.35f, glass)
        box(-1.15f, 0.85f, 1.32f, 1.44f, -0.78f, 0.78f, 0.86f, 0.83f, 0.76f)
        box(0.95f, 1.3f, 0.88f, 1.14f, -0.8f, 0.8f, 0.24f, 0.30f, 0.35f, glass)
        box(-1.55f, -1.3f, 0.88f, 1.14f, -0.8f, 0.8f, 0.24f, 0.30f, 0.35f, glass)
        for (u in floatArrayOf(-1.3f, -0.15f, 1.0f)) for (v in floatArrayOf(-0.82f, 0.74f))
            box(u, u + 0.09f, 0.88f, 1.32f, v, v + 0.1f, r * 0.9f, g * 0.9f, b * 0.9f)
        for (u in floatArrayOf(-1.4f, 1.35f)) for (side in floatArrayOf(-1f, 1f)) {
            val v0 = if (side < 0) -0.99f else 0.74f
            box(u - 0.42f, u + 0.42f, 0.66f, 0.92f, v0 - 0.02f, v0 + 0.27f, r * 0.95f, g * 0.95f, b * 0.95f)
            box(u - 0.36f, u + 0.36f, 0.1f, 0.6f, v0 + 0.02f, v0 + 0.23f, 0.04f, 0.04f, 0.045f, Surface.PLAIN)
            box(u - 0.26f, u + 0.26f, 0f, 0.7f, v0 + 0.02f, v0 + 0.23f, 0.04f, 0.04f, 0.045f, Surface.PLAIN)
            box(u - 0.2f, u + 0.2f, 0.16f, 0.54f, if (side < 0) -1.0f else 0.99f, if (side < 0) -0.97f else 1.02f, 0.72f, 0.73f, 0.74f, Surface.STEEL_DECK)
        }
        box(2.1f, 2.28f, 0.36f, 0.62f, -0.92f, 0.92f, 0.72f, 0.73f, 0.74f, Surface.STEEL_DECK)
        box(-2.28f, -2.1f, 0.36f, 0.62f, -0.92f, 0.92f, 0.72f, 0.73f, 0.74f, Surface.STEEL_DECK)
        box(-2.1f, 2.1f, 0.58f, 0.64f, -0.93f, 0.93f, 0.74f, 0.74f, 0.72f, Surface.STEEL_DECK)
        for (v in floatArrayOf(-0.78f, 0.52f)) {
            box(2.12f, 2.18f, 0.66f, 0.80f, v, v + 0.26f, 0.95f, 0.92f, 0.78f, Surface.PLAIN)
            box(-2.18f, -2.12f, 0.66f, 0.80f, v, v + 0.26f, 0.65f, 0.05f, 0.05f, Surface.PLAIN)
        }
    }

    /**
     * Iconic COD Nuketown Yellow School Bus — WALKABLE INSIDE along the Z-axis!
     * Open front & rear doorways, shootable side windows, and solid roof/lower hull.
     */
    private fun nkWalkableBus(cx: Float, cz: Float) {
        val hw = 1.35f // X half-width (2.7m wide -> 2.3m interior aisle)
        val hl = 4.6f  // Z half-length (9.2m long)
        val yr = 0.86f; val yg = 0.62f; val yb = 0.07f
        val wt = 0.16f

        // Chassis / walkable floor (step height 0.32m so players walk right in)
        nk(cx - hw, 0.0f, cz - hl, cx + hw, 0.32f, cz + hl, Surface.STEEL_DECK, 0.20f, 0.20f, 0.21f, true, "floor")
        // Lower side walls below windows (0.32..1.28)
        nk(cx - hw, 0.32f, cz - hl, cx - hw + wt, 1.28f, cz + hl, Surface.VEHICLE_PAINT, yr, yg, yb)
        nk(cx + hw - wt, 0.32f, cz - hl, cx + hw, 1.28f, cz + hl, Surface.VEHICLE_PAINT, yr, yg, yb)
        // Black rub-rails along both flanks
        nk(cx - hw - 0.02f, 0.96f, cz - hl, cx - hw, 1.08f, cz + hl, Surface.PLAIN, 0.06f, 0.06f, 0.06f, false)
        nk(cx + hw, 0.96f, cz - hl, cx + hw + 0.02f, 1.08f, cz + hl, Surface.PLAIN, 0.06f, 0.06f, 0.06f, false)
        // Upper roof slab (2.42..2.70) — full headroom (2.10m inside)
        nk(cx - hw, 2.42f, cz - hl, cx + hw, 2.70f, cz + hl, Surface.VEHICLE_PAINT, yr * 0.96f, yg * 0.96f, yb, true, "roof")
        nk(cx - hw + 0.12f, 2.70f, cz - hl + 0.2f, cx + hw - 0.12f, 2.80f, cz + hl - 0.2f, Surface.VEHICLE_PAINT, yr * 0.92f, yg * 0.92f, yb, false)
        // Side window pillars (shoot cleanly between them!)
        for (pz in floatArrayOf(-4.5f, -2.7f, -0.9f, 0.9f, 2.7f, 4.4f)) {
            nk(cx - hw, 1.28f, cz + pz - 0.08f, cx - hw + wt, 2.42f, cz + pz + 0.08f, Surface.VEHICLE_PAINT, yr, yg, yb)
            nk(cx + hw - wt, 1.28f, cz + pz - 0.08f, cx + hw, 2.42f, cz + pz + 0.08f, Surface.VEHICLE_PAINT, yr, yg, yb)
        }
        // Front (-Z) and Rear (+Z) end walls with wide walkable center doors (1.46m wide: -0.73..+0.73)
        for (ez in floatArrayOf(cz - hl, cz + hl - wt)) {
            nk(cx - hw, 0.32f, ez, cx - 0.73f, 2.42f, ez + wt, Surface.VEHICLE_PAINT, yr, yg, yb)
            nk(cx + 0.73f, 0.32f, ez, cx + hw, 2.42f, ez + wt, Surface.VEHICLE_PAINT, yr, yg, yb)
        }
        // Engine nose hood sticking out at North (-Z) side corner (offset so door stays wide open)
        nk(cx - hw, 0.32f, cz - hl - 0.95f, cx - 0.65f, 1.32f, cz - hl, Surface.VEHICLE_PAINT, yr * 0.95f, yg * 0.95f, yb)
        // Wheels (visual, flush with outer hull)
        for (side in floatArrayOf(-1f, 1f)) {
            val wx0 = if (side < 0f) cx - hw - 0.12f else cx + hw - 0.10f
            for (wz in floatArrayOf(cz - 3.0f, cz + 3.0f)) {
                nk(wx0, 0f, wz - 0.44f, wx0 + 0.22f, 0.88f, wz + 0.44f, Surface.PLAIN, 0.05f, 0.05f, 0.055f, false)
            }
        }
        // Low interior bench seats along one side (low cover, aisle remains wide)
        for (sz in floatArrayOf(-2.5f, 0.0f, 2.5f)) {
            nk(cx - hw + wt, 0.32f, cz + sz - 0.35f, cx - hw + wt + 0.50f, 0.95f, cz + sz + 0.35f, Surface.PLAIN, 0.28f, 0.24f, 0.20f)
        }
    }

    /**
     * Iconic COD Nuketown Moving Truck / Semi-Trailer opposite the School Bus.
     * Open rear cargo bay (+Z) with walkable ramp, solid steel trailer walls, and front cab (-Z).
     */
    private fun nkMovingTruck(cx: Float, cz: Float) {
        val hw = 1.35f
        val hl = 4.2f
        val wt = 0.16f
        // Trailer floor (y = 0..0.40) — steppable from the open rear
        nk(cx - hw, 0.0f, cz - hl + 1.8f, cx + hw, 0.40f, cz + hl, Surface.WOOD, 0.36f, 0.26f, 0.18f, true, "floor")
        // Rear loading ramp at +Z
        addWalkableRamp(Ramp(cx - hw + 0.2f, cx + hw - 0.2f, cz + hl, cz + hl + 1.2f, 0.40f, 0f, 1), 0f, 0.42f, 0.43f, 0.44f, Surface.STEEL_DECK)
        // Left & right trailer walls (white/red livery) with side mid-opening on the bus-facing side (-X)
        nk(cx - hw, 0.40f, cz - hl + 1.8f, cx - hw + wt, 2.75f, cz - 0.4f, Surface.CONTAINER, 0.84f, 0.84f, 0.82f)
        nk(cx - hw, 0.40f, cz + 1.4f, cx - hw + wt, 2.75f, cz + hl, Surface.CONTAINER, 0.84f, 0.84f, 0.82f)
        nk(cx - hw, 2.35f, cz - 0.4f, cx - hw + wt, 2.75f, cz + 1.4f, Surface.CONTAINER, 0.84f, 0.84f, 0.82f)
        // East (+X) solid trailer wall
        nk(cx + hw - wt, 0.40f, cz - hl + 1.8f, cx + hw, 2.75f, cz + hl, Surface.CONTAINER, 0.84f, 0.84f, 0.82f)
        // Red horizontal stripe along trailer flanks
        nk(cx - hw - 0.02f, 1.35f, cz - hl + 1.8f, cx - hw, 1.72f, cz - 0.4f, Surface.VEHICLE_PAINT, 0.68f, 0.12f, 0.10f, false)
        nk(cx - hw - 0.02f, 1.35f, cz + 1.4f, cx - hw, 1.72f, cz + hl, Surface.VEHICLE_PAINT, 0.68f, 0.12f, 0.10f, false)
        nk(cx + hw, 1.35f, cz - hl + 1.8f, cx + hw + 0.02f, 1.72f, cz + hl, Surface.VEHICLE_PAINT, 0.68f, 0.12f, 0.10f, false)
        // Front bulkhead of trailer + roof
        nk(cx - hw, 0.40f, cz - hl + 1.8f, cx + hw, 2.75f, cz - hl + 1.98f, Surface.CONTAINER, 0.80f, 0.80f, 0.78f)
        nk(cx - hw, 2.75f, cz - hl + 1.8f, cx + hw, 2.95f, cz + hl, Surface.STEEL_DECK, 0.76f, 0.76f, 0.75f, true, "roof")
        // Front red truck cab (-Z)
        nk(cx - 1.15f, 0.35f, cz - hl, cx + 1.15f, 2.25f, cz - hl + 1.65f, Surface.VEHICLE_PAINT, 0.66f, 0.14f, 0.11f)
        nk(cx - 1.05f, 1.40f, cz - hl - 0.03f, cx + 1.05f, 2.05f, cz - hl + 0.02f, Surface.GLASS, 0.18f, 0.24f, 0.28f, false)
        nk(cx - 1.10f, 0.35f, cz - hl - 0.85f, cx + 1.10f, 1.25f, cz - hl, Surface.VEHICLE_PAINT, 0.62f, 0.13f, 0.10f)
        // Wheels
        for (side in floatArrayOf(-1f, 1f)) {
            val wx0 = if (side < 0f) cx - hw - 0.10f else cx + hw - 0.12f
            for (wz in floatArrayOf(cz - hl + 0.4f, cz + hl - 1.2f)) {
                nk(wx0, 0f, wz - 0.46f, wx0 + 0.22f, 0.92f, wz + 0.46f, Surface.PLAIN, 0.05f, 0.05f, 0.055f, false)
            }
        }
    }

    private fun nkTree(x: Float, z: Float) {
        val rnd = java.util.Random((x * 131 + z * 17).toLong())
        val h = 3.4f + rnd.nextFloat() * 1.1f
        nk(x - 0.24f, 0f, z - 0.24f, x + 0.24f, h * 0.60f, z + 0.24f, Surface.WOOD, 0.26f, 0.19f, 0.13f)
        nk(x - 0.17f, h * 0.60f, z - 0.17f, x + 0.17f, h, z + 0.17f, Surface.WOOD, 0.26f, 0.19f, 0.13f, false)
        for (i in 0 until 55) {
            val a = rnd.nextFloat() * 6.2832f
            val rr = sqrt(rnd.nextFloat()) * 2.1f
            val cx = x + cos(a) * rr
            val cz = z + sin(a) * rr
            val cy = h + 0.55f + (rnd.nextFloat() - 0.35f) * 1.8f * (1f - rr / 2.8f)
            val sz = 0.28f + rnd.nextFloat() * 0.30f
            val t = 0.85f + rnd.nextFloat() * 0.3f
            nk(cx - sz, cy - sz * 0.7f, cz - sz, cx + sz, cy + sz * 0.7f, cz + sz, Surface.FOLIAGE, 0.20f * t, 0.27f * t, 0.12f * t, false)
        }
    }

    private fun nkHedge(x0: Float, z0: Float, x1: Float, z1: Float) {
        nk(x0, 0f, z0, x1, 1.05f, z1, Surface.FOLIAGE, 0.18f, 0.27f, 0.12f)
    }

    private fun nkPicket(x0: Float, z0: Float, x1: Float, z1: Float) {
        val alongX = abs(x1 - x0) >= abs(z1 - z0)
        val lx = min(x0, x1); val hx = max(x0, x1); val lz = min(z0, z1); val hz = max(z0, z1)
        addCollider(lx - 0.08f, 0f, lz - 0.08f, hx + 0.08f, 1.08f, hz + 0.08f, "wall")
        val len = if (alongX) hx - lx else hz - lz
        var d = 0f
        while (d <= len) {
            val px = if (alongX) lx + d else lx
            val pz = if (alongX) lz else lz + d
            trimBox(px - 0.04f, 0f, pz - 0.04f, px + 0.04f, 1.05f, pz + 0.04f)
            d += 0.24f
        }
        if (alongX) {
            trimBox(lx, 0.25f, lz - 0.05f, hx, 0.35f, lz + 0.05f)
            trimBox(lx, 0.72f, lz - 0.05f, hx, 0.82f, lz + 0.05f)
        } else {
            trimBox(lx - 0.05f, 0.25f, lz, lx + 0.05f, 0.35f, hz)
            trimBox(lx - 0.05f, 0.72f, lz, lx + 0.05f, 0.82f, hz)
        }
    }

    private fun nkLamp(x: Float, z: Float) {
        nk(x - 0.09f, 0f, z - 0.09f, x + 0.09f, 4.5f, z + 0.09f, Surface.PLAIN, 0.10f, 0.11f, 0.12f)
        nk(x - 0.5f, 4.45f, z - 0.05f, x + 0.1f, 4.55f, z + 0.05f, Surface.PLAIN, 0.10f, 0.11f, 0.12f, false)
        nk(x - 0.6f, 4.35f, z - 0.12f, x - 0.3f, 4.45f, z + 0.12f, Surface.PLAIN, 0.95f, 0.88f, 0.70f, false)
    }

    private fun nkShed(x0: Float, z0: Float, x1: Float, z1: Float) {
        nk(x0, 0f, z0, x1, 2.5f, z1, Surface.SIDING, 0.46f, 0.52f, 0.55f)
        nk(x0 - 0.25f, 2.5f, z0 - 0.25f, x1 + 0.25f, 2.68f, z1 + 0.25f, Surface.ROOF_SHINGLE, 0.20f, 0.19f, 0.19f, true, "roof")
    }

    /**
     * Exact Call of Duty Nuketown layout:
     * - Two opposing 2-story suburban houses (West Mint-Green House & East Yellow House) with rotational symmetry
     * - Attached open garages, interior staircases, 2nd-floor sniper windows & front balconies overlooking mid
     * - Center cul-de-sac street with walkable Yellow School Bus + walkable Red/White Moving Truck forming Mid B-lane
     * - Side lanes with 1950s sedans (split colliders so you can shoot over the hood), Welcome sign, and fenced backyards
     */
    private fun buildNuketownArena() {
        halfSize = 26f
        halfSizeZ = 17.5f

        // Ground collider + desert surround
        addCollider(-26f, -1f, -17.5f, 26f, 0f, 17.5f, "floor")
        nk(-95f, -1f, -95f, 95f, -0.02f, 95f, Surface.DIRT, 0.42f, 0.36f, 0.28f, false)
        // Green suburban lawns across West and East yards
        nk(-25.9f, 0f, -17.4f, -6.4f, 0.015f, 17.4f, Surface.GRASS, 0.26f, 0.34f, 0.17f, false)
        nk(6.4f, 0f, -17.4f, 25.9f, 0.015f, 17.4f, Surface.GRASS, 0.26f, 0.34f, 0.17f, false)

        // Distant Nevada test-site desert mesas
        for (mm in listOf(
            listOf(-65f, -72f, 28f, 8f, 15f), listOf(38f, -76f, 36f, 8f, 20f),
            listOf(78f, 12f, 8f, 30f, 16f), listOf(-78f, 18f, 8f, 26f, 13f),
            listOf(-8f, 75f, 42f, 8f, 17f)
        )) {
            nk(mm[0] - mm[2], -1f, mm[1] - mm[3], mm[0] + mm[2], mm[4], mm[1] + mm[3], Surface.DIRT, 0.52f, 0.38f, 0.27f, false)
        }

        // Center cul-de-sac asphalt road running North-South (x in -5.2..+5.2)
        nk(-5.2f, 0f, -17.4f, 5.2f, 0.03f, 17.4f, Surface.ASPHALT, 0.17f, 0.17f, 0.18f, false)
        for (i in -7..7) {
            nk(-0.07f, 0.03f, i * 2.1f - 0.5f, 0.07f, 0.04f, i * 2.1f + 0.5f, Surface.PLAIN, 0.80f, 0.68f, 0.22f, false)
        }
        // Concrete sidewalks flanking both sides of the street (x = ±5.2..±6.5)
        for (side in floatArrayOf(-1f, 1f)) {
            val a = side * 5.2f; val b = side * 6.5f
            nk(min(a, b), 0f, -17.4f, max(a, b), 0.06f, 17.4f, Surface.CONCRETE_SLAB, 0.56f, 0.55f, 0.52f, false)
        }
        // Concrete driveways into the two garages
        nk(-8.0f, 0f, 3.8f, -5.2f, 0.05f, 9.2f, Surface.CONCRETE_SLAB, 0.52f, 0.51f, 0.48f, false)
        nk(5.2f, 0f, -9.2f, 8.0f, 0.05f, -3.8f, Surface.CONCRETE_SLAB, 0.52f, 0.51f, 0.48f, false)

        // Tall perimeter privacy fence enclosing the entire Nuketown lot (x = ±26, z = ±17.5)
        val fr = 0.48f; val fg = 0.35f; val fb = 0.22f
        nk(-26.4f, -1f, -17.9f, 26.4f, 3.6f, -17.5f, Surface.WOOD, fr, fg, fb)
        nk(-26.4f, -1f, 17.5f, 26.4f, 3.6f, 17.9f, Surface.WOOD, fr, fg, fb)
        nk(-26.4f, -1f, -17.5f, -26.0f, 3.6f, 17.5f, Surface.WOOD, fr, fg, fb)
        nk(26.0f, -1f, -17.5f, 26.4f, 3.6f, 17.5f, Surface.WOOD, fr, fg, fb)
        // Brick fence piers (flush with fence, solid colliders)
        var px = -26f
        while (px <= 26.1f) {
            nk(px - 0.26f, 0f, -17.85f, px + 0.26f, 3.85f, -17.35f, Surface.BRICK, 0.52f, 0.27f, 0.20f)
            nk(px - 0.26f, 0f, 17.35f, px + 0.26f, 3.85f, 17.85f, Surface.BRICK, 0.52f, 0.27f, 0.20f)
            px += 6.5f
        }

        // Helper to build one authentic 2-story COD Nuketown House + Attached Garage with rotational symmetry!
        // side = -1 -> West Mint-Green House (front faces +X, garage on +Z side)
        // side = +1 -> East Yellow House (front faces -X, garage on -Z side)
        fun buildCodHouse(
            side: Float,
            wallSurf: Int, r: Float, g: Float, b: Float,
            roofR: Float, roofG: Float, roofB: Float
        ) {
            // Map local coordinates (lx, lz) into world coordinates:
            // lx: 0 = front wall facing mid-street (at x = side * 8.0), +8.0 = back wall (at x = side * 16.0)
            // lz: -5.0..+5.0 = main house width (10m), +5.0..+10.2 = attached garage (5.2m wide)
            val frontX = side * 8.0f
            fun wx(lx: Float) = frontX + side * lx
            fun wz(lz: Float) = -side * lz
            fun hbox(
                lx0: Float, y0: Float, lz0: Float,
                lx1: Float, y1: Float, lz1: Float,
                surf: Int, cr: Float, cg: Float, cb: Float,
                collide: Boolean = true, tag: String = "wall"
            ) {
                nk(wx(lx0), y0, wz(lz0), wx(lx1), y1, wz(lz1), surf, cr, cg, cb, collide, tag)
            }

            val t = 0.16f
            val f1H = 3.10f
            val f2Base = 3.10f
            val f2Top = 6.00f

            // Ground floor interior (living room wood + kitchen checker tile)
            hbox(0.16f, 0f, -4.84f, 7.84f, 0.03f, 0.2f, Surface.WOOD, 0.46f, 0.31f, 0.19f, false)
            hbox(0.16f, 0f, 0.2f, 7.84f, 0.03f, 4.84f, Surface.CHECKER_TILE, 0.78f, 0.78f, 0.75f, false)

            // === GROUND FLOOR WALLS (y = 0..3.10) ===
            // Front wall (lx = 0) facing mid-street:
            //   Front door at lz in [-1.2, +0.4] (1.6m wide, 2.35m tall)
            //   Wide front bay window at lz in [-4.0, -2.0] (sill 1.0, top 2.25)
            //   Kitchen front window at lz in [+1.8, +3.6] (sill 1.0, top 2.25)
            hbox(-t, 0f, -5.0f, t, f1H, -4.0f, wallSurf, r, g, b)
            hbox(-t, 0f, -4.0f, t, 1.0f, -2.0f, wallSurf, r, g, b)
            hbox(-t, 2.25f, -4.0f, t, f1H, -2.0f, wallSurf, r, g, b)
            hbox(-t, 0f, -2.0f, t, f1H, -1.2f, wallSurf, r, g, b)
            hbox(-t, 2.35f, -1.2f, t, f1H, 0.4f, wallSurf, r, g, b)
            hbox(-t, 0f, 0.4f, t, f1H, 1.8f, wallSurf, r, g, b)
            hbox(-t, 0f, 1.8f, t, 1.0f, 3.6f, wallSurf, r, g, b)
            hbox(-t, 2.25f, 1.8f, t, f1H, 3.6f, wallSurf, r, g, b)
            hbox(-t, 0f, 3.6f, t, f1H, 5.0f, wallSurf, r, g, b)

            // Back wall (lx = 8.0) facing backyard spawn:
            //   Back door at lz in [-0.6, +1.0] (1.6m wide, 2.35m tall)
            //   Back window at lz in [-4.0, -2.2]
            hbox(8f - t, 0f, -5.0f, 8f + t, f1H, -4.0f, wallSurf, r, g, b)
            hbox(8f - t, 0f, -4.0f, 8f + t, 1.0f, -2.2f, wallSurf, r, g, b)
            hbox(8f - t, 2.25f, -4.0f, 8f + t, f1H, -2.2f, wallSurf, r, g, b)
            hbox(8f - t, 0f, -2.2f, 8f + t, f1H, -0.6f, wallSurf, r, g, b)
            hbox(8f - t, 2.35f, -0.6f, 8f + t, f1H, 1.0f, wallSurf, r, g, b)
            hbox(8f - t, 0f, 1.0f, 8f + t, f1H, 5.0f, wallSurf, r, g, b)

            // Outer side wall (lz = -5.0) facing the car side-lane:
            //   Side window at lx in [2.6, 4.8]
            hbox(0f, 0f, -5f - t, 2.6f, f1H, -5f + t, wallSurf, r, g, b)
            hbox(2.6f, 0f, -5f - t, 4.8f, 1.0f, -5f + t, wallSurf, r, g, b)
            hbox(2.6f, 2.25f, -5f - t, 4.8f, f1H, -5f + t, wallSurf, r, g, b)
            hbox(4.8f, 0f, -5f - t, 8.0f, f1H, -5f + t, wallSurf, r, g, b)

            // Shared house-to-garage wall (lz = +5.0) with interior doorway at lx in [4.2, 5.8]
            hbox(0f, 0f, 5f - t, 4.2f, f1H, 5f + t, Surface.CONCRETE_WALL, 0.80f, 0.79f, 0.75f)
            hbox(4.2f, 2.35f, 5f - t, 5.8f, f1H, 5f + t, Surface.CONCRETE_WALL, 0.80f, 0.79f, 0.75f)
            hbox(5.8f, 0f, 5f - t, 8.0f, f1H, 5f + t, Surface.CONCRETE_WALL, 0.80f, 0.79f, 0.75f)

            // Kitchen island / counter cover inside ground floor
            hbox(1.8f, 0f, 2.2f, 3.8f, 0.95f, 3.0f, Surface.WOOD, 0.60f, 0.58f, 0.52f)
            // Living room couch cover
            hbox(1.2f, 0f, -4.5f, 3.4f, 0.85f, -3.6f, Surface.PLAIN, 0.26f, 0.30f, 0.38f)

            // === ATTACHED GARAGE (lz in +5.0..+10.2, lx in 0..8.0) ===
            // Concrete garage floor
            hbox(0.1f, 0f, 5.1f, 7.9f, 0.04f, 10.1f, Surface.CONCRETE_SLAB, 0.48f, 0.48f, 0.46f, false)
            // Open front garage bay (lx = 0): side jambs + top header
            hbox(-t, 0f, 5.0f, t, f1H, 5.7f, wallSurf, r, g, b)
            hbox(-t, 0f, 9.5f, t, f1H, 10.2f, wallSurf, r, g, b)
            hbox(-t, 2.45f, 5.7f, t, f1H, 9.5f, wallSurf, r, g, b)
            // Garage outer wall (lz = +10.2)
            hbox(0f, 0f, 10.2f - t, 8.0f, f1H, 10.2f + t, wallSurf, r, g, b)
            // Garage back wall (lx = 8.0) with wide back doorway into backyard (lz in [6.8, 8.4])
            hbox(8f - t, 0f, 5.0f, 8f + t, f1H, 6.8f, wallSurf, r, g, b)
            hbox(8f - t, 2.35f, 6.8f, 8f + t, f1H, 8.4f, wallSurf, r, g, b)
            hbox(8f - t, 0f, 8.4f, 8f + t, f1H, 10.2f, wallSurf, r, g, b)
            // Garage roof slab
            hbox(-0.25f, f1H, 4.9f, 8.25f, f1H + 0.30f, 10.45f, Surface.ROOF_SHINGLE, roofR, roofG, roofB, true, "roof")
            // Garage workbench cover
            hbox(1.6f, 0f, 9.1f, 4.6f, 0.95f, 9.95f, Surface.WOOD, 0.42f, 0.30f, 0.20f)

            // === INTERIOR STAIRCASE (along back-south corner: lx in [5.4, 7.6], lz going from +4.4 to -1.4) ===
            // Smooth walkable ramp rising from y=0 at lz=+4.4 up to y=3.10 at lz=-1.4 (5.8m run, 2.2m wide)
            val rx0 = min(wx(5.4f), wx(7.6f)); val rx1 = max(wx(5.4f), wx(7.6f))
            val rzStart = wz(4.4f); val rzEnd = wz(-1.4f)
            val rampZ0 = min(rzStart, rzEnd); val rampZ1 = max(rzStart, rzEnd)
            val yAtZ0 = if (rzStart < rzEnd) 0f else f2Base
            val yAtZ1 = if (rzStart < rzEnd) f2Base else 0f
            addWalkableRamp(Ramp(rx0, rx1, rampZ0, rampZ1, yAtZ0, yAtZ1, 1), 0f, 0.46f, 0.32f, 0.20f, Surface.WOOD)

            // === SECOND FLOOR SLAB (y = 2.86..3.10) WITH STAIRWELL CUTOUT ===
            // Front portion (lx in 0..5.4, full width lz in -5.0..+5.0)
            hbox(0f, 2.86f, -5.0f, 5.4f, f2Base, 5.0f, Surface.WOOD, 0.45f, 0.31f, 0.19f, true, "floor")
            // Back-north landing at top of stairs (lx in 5.4..8.0, lz in -5.0..-1.4)
            hbox(5.4f, 2.86f, -5.0f, 8.0f, f2Base, -1.4f, Surface.WOOD, 0.45f, 0.31f, 0.19f, true, "floor")
            // Low stair safety railing along inner stairwell edge (lx = 5.25..5.4, lz in -1.2..+4.4)
            hbox(5.22f, f2Base, -1.0f, 5.42f, f2Base + 1.0f, 4.4f, Surface.WOOD, 0.38f, 0.25f, 0.16f)

            // === ICONIC FRONT BALCONY (sticking out over front porch: lx in [-2.2, 0.0], lz in [-4.8, +4.8]) ===
            hbox(-2.2f, 2.86f, -4.8f, 0.0f, f2Base, 4.8f, Surface.WOOD, 0.48f, 0.34f, 0.22f, true, "floor")
            // Balcony waist-high railing (head-glitch cover overlooking mid-street!)
            hbox(-2.2f, f2Base, -4.8f, -2.0f, f2Base + 1.05f, 4.8f, Surface.WOOD, 0.84f, 0.82f, 0.78f)
            hbox(-2.2f, f2Base, -4.8f, 0.0f, f2Base + 1.05f, -4.6f, Surface.WOOD, 0.84f, 0.82f, 0.78f)
            hbox(-2.2f, f2Base, 4.6f, 0.0f, f2Base + 1.05f, 4.8f, Surface.WOOD, 0.84f, 0.82f, 0.78f)
            // Balcony support posts down to ground (solid colliders)
            for (pz in floatArrayOf(-4.65f, -1.6f, 1.6f, 4.65f)) {
                hbox(-2.15f, 0f, pz - 0.10f, -1.95f, 2.86f, pz + 0.10f, Surface.PLAIN, 0.86f, 0.85f, 0.82f)
            }

            // === SECOND FLOOR WALLS (y = 3.10..6.00) ===
            // Front wall (lx = 0) with:
            //   - Iconic wide SNIPER WINDOW at lz in [-3.4, -0.6] (2.8m wide, sill 4.10, top 5.45)
            //   - Walkable BALCONY DOOR at lz in [+1.2, +2.8] (1.6m wide, 2.35m tall)
            hbox(-t, f2Base, -5.0f, t, f2Top, -3.4f, wallSurf, r, g, b)
            hbox(-t, f2Base, -3.4f, t, f2Base + 1.0f, -0.6f, wallSurf, r, g, b)
            hbox(-t, f2Base + 2.35f, -3.4f, t, f2Top, -0.6f, wallSurf, r, g, b)
            hbox(-t, f2Base, -0.6f, t, f2Top, 1.2f, wallSurf, r, g, b)
            hbox(-t, f2Base + 2.35f, 1.2f, t, f2Top, 2.8f, wallSurf, r, g, b)
            hbox(-t, f2Base, 2.8f, t, f2Top, 5.0f, wallSurf, r, g, b)

            // Back wall (lx = 8.0) with sniper window overlooking backyard at lz in [-3.6, -1.6]
            hbox(8f - t, f2Base, -5.0f, 8f + t, f2Top, -3.6f, wallSurf, r, g, b)
            hbox(8f - t, f2Base, -3.6f, 8f + t, f2Base + 1.0f, -1.6f, wallSurf, r, g, b)
            hbox(8f - t, f2Base + 2.35f, -3.6f, 8f + t, f2Top, -1.6f, wallSurf, r, g, b)
            hbox(8f - t, f2Base, -1.6f, 8f + t, f2Top, 5.0f, wallSurf, r, g, b)

            // Side walls (lz = -5.0 and lz = +5.0)
            hbox(0f, f2Base, -5f - t, 8.0f, f2Top, -5f + t, wallSurf, r, g, b)
            hbox(0f, f2Base, 5f - t, 8.0f, f2Top, 5f + t, wallSurf, r, g, b)

            // Bedroom low cover (bed) on 2nd floor
            hbox(2.0f, f2Base, 2.8f, 4.4f, f2Base + 0.65f, 4.7f, Surface.PLAIN, 0.56f, 0.54f, 0.50f)

            // === PITCHED ROOF ABOVE 2ND FLOOR (y = 6.00..8.20) ===
            hbox(-0.5f, f2Top, -5.4f, 8.5f, f2Top + 0.30f, 5.4f, Surface.ROOF_SHINGLE, roofR, roofG, roofB, true, "roof")
            val rMinX = min(wx(-0.6f), wx(8.6f)); val rMaxX = max(wx(-0.6f), wx(8.6f))
            val rMidX = (rMinX + rMaxX) * 0.5f
            val rMinZ = min(wz(-5.6f), wz(5.6f)); val rMaxZ = max(wz(-5.6f), wz(5.6f))
            batch.surface = Surface.ROOF_SHINGLE
            batch.addRamp(Ramp(rMinX, rMidX, rMinZ, rMaxZ, f2Top, f2Top + 2.2f, 0), f2Top, roofR, roofG, roofB)
            batch.addRamp(Ramp(rMidX, rMaxX, rMinZ, rMaxZ, f2Top + 2.2f, f2Top, 0), f2Top, roofR, roofG, roofB)
            batch.surface = Surface.PLAIN
            // Brick chimney
            hbox(3.4f, f2Top, -4.6f, 4.5f, f2Top + 3.0f, -3.5f, Surface.BRICK, 0.52f, 0.27f, 0.20f, false)
        }

        // West House: Classic Nuketown Mint-Green/Teal Siding + dark slate roof
        buildCodHouse(-1f, Surface.SIDING, 0.52f, 0.72f, 0.64f, 0.22f, 0.23f, 0.25f)
        // East House: Classic Nuketown Yellow Clapboard Siding + brown shingle roof
        buildCodHouse(+1f, Surface.SIDING, 0.86f, 0.75f, 0.36f, 0.28f, 0.22f, 0.19f)

        // === CENTER STREET: ICONIC WALKABLE YELLOW SCHOOL BUS + MOVING TRUCK ===
        nkWalkableBus(-2.1f, -0.8f)
        nkMovingTruck(2.2f, 0.8f)

        // Side-lane 1950s sedans (split colliders so bullets fly cleanly over hood & trunk!)
        nkCar(-2.0f, -11.8f, true, 0.24f, 0.52f, 0.56f)   // North turquoise sedan
        nkCar(2.0f, 11.8f, true, 0.72f, 0.22f, 0.18f)    // South red sedan
        // Backyard/driveway parked cars
        nkCar(-19.5f, 11.5f, false, 0.76f, 0.70f, 0.52f) // West backyard cream sedan
        nkCar(19.5f, -11.5f, false, 0.28f, 0.34f, 0.42f) // East backyard blue-grey sedan

        // Iconic "WELCOME TO NUKETOWN" Population Sign at North Cul-de-sac edge
        nk(-1.55f, 0f, -15.6f, -1.35f, 3.6f, -15.4f, Surface.WOOD, 0.34f, 0.24f, 0.15f)
        nk(1.35f, 0f, -15.6f, 1.55f, 3.6f, -15.4f, Surface.WOOD, 0.34f, 0.24f, 0.15f)
        nk(-1.75f, 1.85f, -15.65f, 1.75f, 3.45f, -15.35f, Surface.CONCRETE_WALL, 0.82f, 0.78f, 0.66f)
        nk(-1.60f, 2.00f, -15.35f, 1.60f, 3.30f, -15.31f, Surface.VEHICLE_PAINT, 0.18f, 0.38f, 0.54f, false)

        // Low mid-street concrete planters / sandbag cover near street ends
        nk(-1.8f, 0f, 14.5f, 1.8f, 0.95f, 15.1f, Surface.BRICK, 0.54f, 0.28f, 0.21f)

        // Side-lane picket fences & hedges (classic Nuketown flank dividers)
        nkPicket(-15.5f, -11.5f, -8.5f, -11.5f)
        nkPicket(8.5f, 11.5f, 15.5f, 11.5f)
        nkHedge(-7.5f, -7.2f, -6.7f, -5.2f)
        nkHedge(6.7f, 5.2f, 7.5f, 7.2f)

        // Backyard sheds, BBQ grills, sandboxes, and tactical crates (West & East spawns)
        nkShed(-24.8f, -15.8f, -21.4f, -12.4f)
        nkShed(21.4f, 12.4f, 24.8f, 15.8f)
        // Classic backyard brick BBQ / patio wall cover
        nk(-20.5f, 0f, -3.5f, -19.6f, 1.15f, -0.5f, Surface.BRICK, 0.54f, 0.28f, 0.21f)
        nk(19.6f, 0f, 0.5f, 20.5f, 1.15f, 3.5f, Surface.BRICK, 0.54f, 0.28f, 0.21f)
        // Backyard wooden sandboxes / low cover
        nk(-22.5f, 0f, 4.0f, -19.8f, 0.55f, 6.7f, Surface.WOOD, 0.52f, 0.38f, 0.24f)
        nk(19.8f, 0f, -6.7f, 22.5f, 0.55f, -4.0f, Surface.WOOD, 0.52f, 0.38f, 0.24f)

        // Street lamps & trees
        nkLamp(-5.6f, -8.5f); nkLamp(5.6f, 8.5f)
        nkLamp(-5.6f, 12.5f); nkLamp(5.6f, -12.5f)
        for ((tx, tz) in listOf(
            -23.5f to -6.5f, 23.5f to 6.5f,
            -23.5f to 14.5f, 23.5f to -14.5f,
            -11.5f to -15.2f, 11.5f to 15.2f
        )) {
            nkTree(tx, tz)
        }

        // Tactical crates in backyards & side lanes
        addCrate(-18.2f, 0f, -8.5f, 15f, 1.15f)
        addCrate(18.2f, 0f, 8.5f, -20f, 1.15f)

        // Spawn points (West backyard & East backyard, clear of all colliders)
        spawnPoints.addAll(listOf(
            Vec3(-22.5f, 0.1f, -2.0f), Vec3(-22.5f, 0.1f, 2.0f),
            Vec3(-18.0f, 0.1f, -14.0f), Vec3(-17.5f, 0.1f, 14.5f),
            Vec3(22.5f, 0.1f, 2.0f), Vec3(22.5f, 0.1f, -2.0f),
            Vec3(18.0f, 0.1f, 14.0f), Vec3(17.5f, 0.1f, -14.5f)
        ))

        // Waypoints covering all 3 lanes, both houses (1F + 2F + balconies), garages, bus interior, and truck alley
        waypoints.addAll(listOf(
            // Mid street, inside bus, mid B-alley, truck cargo
            Vec3(-2.1f, 0.4f, -0.8f), Vec3(-2.1f, 0.4f, -4.0f), Vec3(-2.1f, 0.4f, 3.2f),
            Vec3(0.0f, 0.1f, 0.0f), Vec3(0.0f, 0.1f, -7.2f), Vec3(0.0f, 0.1f, 7.5f),
            Vec3(2.2f, 0.5f, 2.2f),
            // North & South flank lanes
            Vec3(-5.8f, 0.1f, -13.5f), Vec3(5.8f, 0.1f, -13.5f),
            Vec3(-5.8f, 0.1f, 13.5f), Vec3(5.8f, 0.1f, 13.5f),
            // West house 1F, garage, 2F & balcony
            Vec3(-11.5f, 0.1f, 0.5f), Vec3(-11.5f, 0.1f, -2.5f), Vec3(-11.5f, 0.1f, 7.2f),
            Vec3(-11.0f, 3.2f, 1.5f), Vec3(-6.9f, 3.2f, 1.5f),
            // East house 1F, garage, 2F & balcony
            Vec3(11.5f, 0.1f, -0.5f), Vec3(11.5f, 0.1f, 2.5f), Vec3(11.5f, 0.1f, -7.2f),
            Vec3(11.0f, 3.2f, -1.5f), Vec3(6.9f, 3.2f, -1.5f),
            // Backyards
            Vec3(-18.5f, 0.1f, 0.0f), Vec3(18.5f, 0.1f, 0.0f),
            Vec3(-18.5f, 0.1f, -13.5f), Vec3(18.5f, 0.1f, 13.5f)
        ))

        // Pickups (sniper on 2nd-floor window, shotgun in school bus, rifle in mid truck, health in backyards)
        pickups.addAll(listOf(
            PickupSpawn(-10.5f, 3.75f, 2.0f, WeaponType.SNIPER),
            PickupSpawn(-2.1f, 0.95f, -0.8f, WeaponType.SHOTGUN),
            PickupSpawn(2.2f, 1.05f, 2.5f, WeaponType.RIFLE),
            PickupSpawn(10.5f, 3.75f, -2.0f, null),
            PickupSpawn(-18.5f, 0.65f, 1.5f, null),
            PickupSpawn(18.5f, 0.65f, -1.5f, null)
        ))
    }

    /** Checks whether standing at (x, targetY, z) has vertical clearance for [height] without clipping into a ceiling. */
    private fun hasHeadroom(x: Float, targetY: Float, z: Float, radius: Float, height: Float, ignore: AABB): Boolean {
        val margin = radius * 0.65f
        for (other in colliders) {
            if (other === ignore) continue
            if (!other.containsXZ(x, z, margin)) continue
            if (other.minY < targetY + height - 0.05f && other.maxY > targetY + 0.08f) {
                return false
            }
        }
        return true
    }

    /** Resolves a single XZ push-out against a box [minX..maxX, minZ..maxZ]. Returns true if pushed. */
    private fun pushOutXZ(pos: Vec3, radius: Float, minX: Float, maxX: Float, minZ: Float, maxZ: Float): Boolean {
        val closestX = pos.x.coerceIn(minX, maxX)
        val closestZ = pos.z.coerceIn(minZ, maxZ)
        val dx = pos.x - closestX
        val dz = pos.z - closestZ
        val distSq = dx * dx + dz * dz
        if (distSq >= radius * radius) return false
        if (distSq > 1e-6f) {
            val dist = sqrt(distSq)
            val push = radius - dist + 1e-4f
            pos.x += (dx / dist) * push
            pos.z += (dz / dist) * push
        } else {
            val left = abs(pos.x - minX)
            val right = abs(maxX - pos.x)
            val back = abs(pos.z - minZ)
            val front = abs(maxZ - pos.z)
            val m = min(min(left, right), min(back, front))
            when (m) {
                left -> pos.x = minX - radius - 1e-4f
                right -> pos.x = maxX + radius + 1e-4f
                back -> pos.z = minZ - radius - 1e-4f
                else -> pos.z = maxZ + radius + 1e-4f
            }
        }
        return true
    }

    fun moveAndCollide(pos: Vec3, vel: Vec3, radius: Float, height: Float, dt: Float): Boolean {
        // Sub-step large displacements (dashes, grenades, frame spikes) so entities never tunnel through thin walls.
        val horizDist = sqrt(vel.x * vel.x + vel.z * vel.z) * dt
        val vertDist = abs(vel.y * dt)
        val maxStep = max(radius * 0.5f, 0.14f)
        val steps = max(1, min(6, ceil(max(horizDist, vertDist) / maxStep).toInt()))
        val subDt = dt / steps
        var onGround = false
        for (s in 0 until steps) {
            if (moveAndCollideStep(pos, vel, radius, height, subDt)) onGround = true
        }
        return onGround
    }

    private fun moveAndCollideStep(pos: Vec3, vel: Vec3, radius: Float, height: Float, dt: Float): Boolean {
        val prevY = pos.y
        pos.x += vel.x * dt
        pos.z += vel.z * dt

        val limX = halfSize - radius
        val limZ = halfSizeZ - radius
        pos.x = pos.x.coerceIn(-limX, limX)
        pos.z = pos.z.coerceIn(-limZ, limZ)

        val stepHeight = 0.55f

        // Iterative multi-pass XZ push-out prevents inner-corner wall clipping.
        for (iter in 0 until 4) {
            var pushed = false
            for (b in colliders) {
                if (pos.y + height <= b.minY + 0.05f) continue
                if (pos.y >= b.maxY - 0.04f) continue
                if (b.maxY <= pos.y + stepHeight && hasHeadroom(pos.x, b.maxY, pos.z, radius, height, b)) {
                    continue
                }
                if (pushOutXZ(pos, radius, b.minX, b.maxX, b.minZ, b.maxZ)) pushed = true
            }
            // Block walking sideways into the tall underside/side of a ramp.
            for (r in ramps) {
                val hy = r.heightAt(pos.x, pos.z, radius * 0.4f) ?: continue
                val rampMinY = min(r.yStart, r.yEnd)
                if (hy > prevY + 0.72f && prevY + height > rampMinY + 0.05f) {
                    if (pushOutXZ(pos, radius, r.minX, r.maxX, r.minZ, r.maxZ)) pushed = true
                }
            }
            pos.x = pos.x.coerceIn(-limX, limX)
            pos.z = pos.z.coerceIn(-limZ, limZ)
            if (!pushed) break
        }

        // Compute ramp floor AFTER XZ resolution so it matches the final (x, z).
        var rampFloorY = Float.NEGATIVE_INFINITY
        for (r in ramps) {
            val hy = r.heightAt(pos.x, pos.z, radius * 0.4f)
            if (hy != null && hy <= prevY + 0.72f) {
                rampFloorY = max(rampFloorY, hy)
            }
        }

        pos.y += vel.y * dt
        var floorY = rampFloorY

        for (b in colliders) {
            if (!b.containsXZ(pos.x, pos.z, radius * 0.75f)) continue
            // Swept check against prevY prevents tunneling through thin 2nd-floor slabs & roofs.
            if (b.maxY <= prevY + stepHeight && b.maxY >= floorY) {
                floorY = b.maxY
            }
            // Ceiling check prevents jumping or stepping up into overhead slabs.
            if (prevY + height <= b.minY + 0.08f && pos.y + height > b.minY) {
                pos.y = b.minY - height
                if (vel.y > 0f) vel.y = 0f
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

    /** Exact ray intersection against a solid ramp wedge so bullets, grenades, and camera never pass through stairs. */
    private fun rayIntersectRamp(r: Ramp, orig: Vec3, dir: Vec3, maxDist: Float): Float {
        val minY = min(r.yStart, r.yEnd) - 0.35f
        val maxY = max(r.yStart, r.yEnd)
        // First clip ray against the ramp's bounding AABB
        var tMin = 0f
        var tMax = maxDist
        fun clipAxis(o: Float, d: Float, lo: Float, hi: Float): Boolean {
            if (abs(d) < 1e-6f) return o >= lo && o <= hi
            val inv = 1f / d
            var t1 = (lo - o) * inv
            var t2 = (hi - o) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            return tMin <= tMax
        }
        if (!clipAxis(orig.x, dir.x, r.minX, r.maxX)) return -1f
        if (!clipAxis(orig.y, dir.y, minY, maxY)) return -1f
        if (!clipAxis(orig.z, dir.z, r.minZ, r.maxZ)) return -1f

        // Check if entry point is already below the ramp slope (hit side/end face of ramp)
        val ex = orig.x + dir.x * tMin
        val ey = orig.y + dir.y * tMin
        val ez = orig.z + dir.z * tMin
        val hEntry = r.heightAt(ex, ez, 0.02f)
        if (hEntry != null && ey <= hEntry + 0.02f) return tMin

        // Otherwise intersect the sloped top plane: y = yStart + slope * (coord - coordMin)
        val span = if (r.axis == 0) (r.maxX - r.minX) else (r.maxZ - r.minZ)
        if (span < 1e-5f) return -1f
        val slope = (r.yEnd - r.yStart) / span
        val denom = if (r.axis == 0) dir.y - slope * dir.x else dir.y - slope * dir.z
        if (abs(denom) < 1e-6f) return -1f
        val num = if (r.axis == 0) {
            r.yStart + slope * (orig.x - r.minX) - orig.y
        } else {
            r.yStart + slope * (orig.z - r.minZ) - orig.y
        }
        val tPlane = num / denom
        if (tPlane in tMin..tMax) return tPlane
        return -1f
    }

    fun raycast(orig: Vec3, dir: Vec3, maxDist: Float): Float {
        var best = maxDist
        for (b in colliders) {
            val t = b.rayIntersect(orig, dir, best)
            if (t >= 0f && t < best) best = t
        }
        for (r in ramps) {
            val t = rayIntersectRamp(r, orig, dir, best)
            if (t >= 0f && t < best) best = t
        }
        return best
    }
}
