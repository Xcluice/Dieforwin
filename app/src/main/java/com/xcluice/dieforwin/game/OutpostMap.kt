package com.xcluice.dieforwin.game

import com.xcluice.dieforwin.engine.AABB
import com.xcluice.dieforwin.engine.GpuMesh
import com.xcluice.dieforwin.engine.Ramp
import com.xcluice.dieforwin.engine.StaticBatchBuilder
import com.xcluice.dieforwin.engine.Surface
import com.xcluice.dieforwin.engine.Vec3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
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
    SHIPMENT(
        "SHIPMENT", "CQC CONTAINER CHAOS",
        0.88f, 0.52f, 0.38f,
        -0.70f, 0.30f, 0.64f,
        1.85f, 1.02f, 0.60f,
        0.12f, 0.16f, 0.36f,
        0.98f, 0.48f, 0.30f,
        0.22f, 0.16f, 0.14f,
        0.0040f
    ),
    NUKETOWN(
        "NUKETOWN", "SUBURBAN HOUSES • BUS • YARD",
        0.70f, 0.76f, 0.84f,
        0.55f, 0.62f, 0.50f,
        1.70f, 1.45f, 1.05f,
        0.12f, 0.30f, 0.62f,
        0.74f, 0.80f, 0.86f,
        0.30f, 0.27f, 0.21f,
        0.0026f
    ),
    CATACOMBS(
        "CATACOMBS", "MULTI-LEVEL PIT & CATWALKS",
        0.28f, 0.36f, 0.46f,
        0.48f, 0.52f, -0.70f,
        1.08f, 1.22f, 1.48f,
        0.05f, 0.09f, 0.18f,
        0.28f, 0.40f, 0.54f,
        0.13f, 0.15f, 0.19f,
        0.0052f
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
            ArenaType.OUTPOST -> buildOutpostArena()
            ArenaType.SHIPMENT -> buildShipmentArena()
            ArenaType.CATACOMBS -> buildCatacombsArena()
            ArenaType.NUKETOWN -> buildNuketownArena()
        }
        scatterDebris(type)
        mapVersion++
    }

    @Synchronized
    fun buildGpuMesh(): GpuMesh = batch.build()

    private fun addSolidBox(
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float,
        r: Float, g: Float, b: Float,
        tag: String = "wall"
    ) {
        colliders.add(AABB(minX, minY, minZ, maxX, maxY, maxZ, tag))
        drawSolid(minX, minY, minZ, maxX, maxY, maxZ, r, g, b, tag)
    }

    /** Visuals only. Everything stays inside (or a few centimetres around) the collider. */
    private fun drawSolid(
        x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
        r: Float, g: Float, b: Float, tag: String
    ) {
        val stone = arenaType == ArenaType.CATACOMBS
        val sx = x1 - x0; val sy = y1 - y0; val sz = z1 - z0
        val thin = min(sx, sz)
        val long = max(sx, sz)
        when {
            tag == "floor" || tag == "pit_floor" || tag == "tunnel_floor" -> {
                batch.surface = when (arenaType) {
                    ArenaType.OUTPOST -> Surface.DIRT
                    ArenaType.SHIPMENT -> Surface.CONCRETE_SLAB
                    ArenaType.CATACOMBS -> Surface.STONE
                    ArenaType.NUKETOWN -> Surface.DIRT
                }
                if (arenaType == ArenaType.OUTPOST || arenaType == ArenaType.NUKETOWN) batch.addBox(x0, y0, z0, x1, y1, z1, r * 1.22f, g * 1.10f, b * 0.92f)
                else batch.addBox(x0, y0, z0, x1, y1, z1, r * 1.15f, g * 1.15f, b * 1.15f)
            }
            tag == "container" -> drawContainer(x0, y0, z0, x1, y1, z1, r, g, b)
            tag == "catwalk" || tag == "bridge" || tag == "tower_deck" -> {
                batch.surface = Surface.STEEL_DECK
                batch.addBox(x0, y0, z0, x1, y1, z1, r, g, b)
            }
            // Low, thin cover is built from sandbags.
            tag == "wall" && sy in 0.9f..1.5f && thin <= 0.9f && long >= 2f -> drawSandbags(x0, y0, z0, x1, y1, z1)
            else -> {
                batch.surface = if (stone) Surface.STONE else Surface.CONCRETE_WALL
                batch.addBox(x0, y0, z0, x1, y1, z1, r * 1.30f, g * 1.28f, b * 1.22f)
                if (sy >= 1.4f) {
                    // Capstone and plinth break up the flat silhouette.
                    val e = 0.05f
                    batch.addBox(x0 - e, y1 - 0.14f, z0 - e, x1 + e, y1 + 0.02f, z1 + e, r * 1.05f, g * 1.03f, b * 0.98f)
                    if (y0 >= -0.05f && y0 <= 0.05f) {
                        batch.addBox(x0 - e, y0, z0 - e, x1 + e, y0 + 0.22f, z1 + e, r * 0.90f, g * 0.88f, b * 0.84f)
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
        // Corner posts, top and bottom rails.
        for (x in floatArrayOf(x0, x1 - t)) for (z in floatArrayOf(z0, z1 - t)) batch.addBox(x, y0, z, x + t, y1, z + t, fr, fg, fb)
        for (y in floatArrayOf(y0, y1 - t)) {
            for (z in floatArrayOf(z0, z1 - t)) batch.addBox(x0 + t, y, z, x1 - t, y + t, z + t, fr, fg, fb)
            for (x in floatArrayOf(x0, x1 - t)) batch.addBox(x, y, z0 + t, x + t, y + t, z1 - t, fr, fg, fb)
        }
        // Door locking bars on one end.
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

    private fun addWalkableRamp(ramp: Ramp, baseY: Float, r: Float, g: Float, b: Float) {
        ramps.add(ramp)
        batch.surface = if (arenaType == ArenaType.CATACOMBS) Surface.STONE else Surface.STEEL_DECK
        batch.addRamp(ramp, baseY, r * 0.66f, g * 0.66f, b * 0.65f)
        batch.surface = Surface.PLAIN
    }

    private fun addCrate(x: Float, y: Float, z: Float, yawDeg: Float, scale: Float = 1.25f) {
        val c = CratePlacement(x, y, z, yawDeg, scale)
        crates.add(c)
        val half = 0.72f * c.scale
        val h = 0.84f * c.scale
        colliders.add(AABB(c.x - half, c.y, c.z - half, c.x + half, c.y + h, c.z + half, "crate"))
    }

    private fun buildOutpostArena() {
        halfSize = 30f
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

        addWalkableRamp(Ramp(-2.0f, 2.0f, -13.5f, -6.0f, 0f, 3.4f, 1), 0f, 0.42f, 0.43f, 0.42f)
        addWalkableRamp(Ramp(-2.0f, 2.0f, 6.0f, 10.0f, 3.4f, 0f, 1), 0f, 0.42f, 0.43f, 0.42f)

        addSolidBox(-15.5f, -2.9f, 9.8f, 15.5f, -2.1f, 15.2f, 0.26f, 0.28f, 0.29f, "tunnel_floor")
        addSolidBox(-15.5f, -2.1f, 9.6f, 15.5f, 0f, 10.1f, 0.30f, 0.31f, 0.33f)
        addSolidBox(-15.5f, -2.1f, 14.9f, 15.5f, 0f, 15.4f, 0.30f, 0.31f, 0.33f)
        addSolidBox(-5f, -0.05f, 9.8f, 5f, 0.35f, 15.2f, 0.41f, 0.42f, 0.40f, "tunnel_bridge")
        addWalkableRamp(Ramp(-15.0f, -9.5f, 10.2f, 14.8f, 0f, -2.1f, 0), -2.1f, 0.35f, 0.36f, 0.37f)
        addWalkableRamp(Ramp(9.5f, 15.0f, 10.2f, 14.8f, -2.1f, 0f, 0), -2.1f, 0.35f, 0.36f, 0.37f)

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
        addWalkableRamp(Ramp(-14.8f, -11.2f, -18.5f, -11.5f, 2.5f, 0f, 1), 0f, 0.40f, 0.41f, 0.42f)
        addWalkableRamp(Ramp(-15.0f, -11.0f, -22.8f, -19.0f, 5.0f, 2.5f, 0), 2.2f, 0.40f, 0.41f, 0.42f)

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
        addCrate(18.5f, 0.85f, -11.2f, 5f, 1.15f)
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

    private fun buildShipmentArena() {
        halfSize = 22f
        addSolidBox(-22f, -1f, -22f, 22f, 0f, 22f, 0.17f, 0.175f, 0.185f, "floor")
        batch.surface = Surface.CONCRETE_SLAB
        batch.addBox(-3f, -0.01f, -20f, 3f, 0.02f, 20f, 0.20f, 0.205f, 0.21f)
        batch.addBox(-20f, -0.01f, -3f, 20f, 0.021f, 3f, 0.20f, 0.205f, 0.21f)
        batch.surface = Surface.PLAIN
        // Worn yellow lane markings.
        for (i in -9..9) {
            if (i in -1..1) continue
            batch.addBox(-0.09f, 0f, i * 2f - 0.6f, 0.09f, 0.032f, i * 2f + 0.6f, 0.66f, 0.54f, 0.18f)
            batch.addBox(i * 2f - 0.6f, 0f, -0.09f, i * 2f + 0.6f, 0.033f, 0.09f, 0.66f, 0.54f, 0.18f)
        }

        val wr = 0.24f; val wg = 0.26f; val wb = 0.28f
        addSolidBox(-23.2f, -1f, -23.2f, 23.2f, 5.8f, -22f, wr, wg, wb)
        addSolidBox(-23.2f, -1f, 22f, 23.2f, 5.8f, 23.2f, wr, wg, wb)
        addSolidBox(-23.2f, -1f, -22f, -22f, 5.8f, 22f, wr, wg, wb)
        addSolidBox(22f, -1f, -22f, 23.2f, 5.8f, 22f, wr, wg, wb)

        fun container(x0: Float, z0: Float, x1: Float, z1: Float, y0: Float, r: Float, g: Float, b: Float) {
            addSolidBox(x0, y0, z0, x1, y0 + 2.8f, z1, r, g, b, "container")
        }

        container(-17f, -17f, -10f, -13.8f, 0f, 0.25f, 0.34f, 0.44f)
        container(10f, -17f, 17f, -13.8f, 0f, 0.50f, 0.29f, 0.22f)
        container(-17f, 13.8f, -10f, 17f, 0f, 0.33f, 0.40f, 0.30f)
        container(10f, 13.8f, 17f, 17f, 0f, 0.30f, 0.33f, 0.37f)

        container(-11.5f, -6.5f, -8.3f, 1.5f, 0f, 0.48f, 0.28f, 0.22f)
        container(8.3f, -1.5f, 11.5f, 6.5f, 0f, 0.24f, 0.34f, 0.44f)
        container(-1.5f, -11.5f, 6.5f, -8.3f, 0f, 0.34f, 0.41f, 0.31f)
        container(-6.5f, 8.3f, 1.5f, 11.5f, 0f, 0.52f, 0.42f, 0.24f)

        container(-17f, -17f, -10f, -13.8f, 2.8f, 0.32f, 0.35f, 0.39f)
        container(10f, 13.8f, 17f, 17f, 2.8f, 0.48f, 0.29f, 0.22f)
        addWalkableRamp(Ramp(-11.4f, -8.4f, 1.5f, 7.0f, 2.8f, 0f, 1), 0f, 0.28f, 0.29f, 0.31f)
        addWalkableRamp(Ramp(8.4f, 11.4f, -7.0f, -1.5f, 0f, 2.8f, 1), 0f, 0.28f, 0.29f, 0.31f)

        addCrate(-1.4f, 0f, -1.2f, 20f, 1.25f)
        addCrate(1.4f, 0f, 1.2f, -15f, 1.25f)
        addCrate(-16f, 0f, 0f, 10f, 1.2f)
        addCrate(16f, 0f, 0f, -20f, 1.2f)
        addCrate(0f, 0f, -16f, 35f, 1.2f)
        addCrate(0f, 0f, 16f, -30f, 1.2f)

        spawnPoints.addAll(listOf(
            Vec3(-19f, 0.1f, -19f), Vec3(19f, 0.1f, -19f), Vec3(-19f, 0.1f, 19f), Vec3(19f, 0.1f, 19f),
            Vec3(-19f, 0.1f, 0f), Vec3(19f, 0.1f, 0f), Vec3(0f, 0.1f, -19f), Vec3(0f, 0.1f, 19f)
        ))
        waypoints.addAll(listOf(
            Vec3(0f, 0.1f, 0f), Vec3(-14f, 0.1f, -8f), Vec3(14f, 0.1f, 8f), Vec3(-14f, 0.1f, 8f),
            Vec3(14f, 0.1f, -8f), Vec3(-10f, 2.9f, -2f), Vec3(10f, 2.9f, 2f),
            Vec3(0f, 0.1f, -15f), Vec3(0f, 0.1f, 15f), Vec3(-15f, 0.1f, 0f), Vec3(15f, 0.1f, 0f)
        ))
        pickups.addAll(listOf(
            PickupSpawn(0f, 0.65f, 0f, WeaponType.SHOTGUN),
            PickupSpawn(-10f, 3.35f, -2.5f, WeaponType.SNIPER),
            PickupSpawn(10f, 3.35f, 2.5f, WeaponType.RIFLE),
            PickupSpawn(-18.5f, 0.65f, -8f, null),
            PickupSpawn(18.5f, 0.65f, 8f, null)
        ))
    }

    /** Compact suburban yard: a house at each end, a bus and cars between them, fences along the sides. */
    private fun buildNuketownArena() {
        halfSize = 24f
        addSolidBox(-24f, -1f, -24f, 24f, 0f, 24f, 0.33f, 0.31f, 0.24f, "floor")
        // Street down the middle and paved driveways.
        batch.surface = Surface.CONCRETE_SLAB
        batch.addBox(-24f, -0.01f, -3.2f, 24f, 0.02f, 3.2f, 0.19f, 0.195f, 0.20f)
        batch.addBox(-5f, -0.01f, -9f, 5f, 0.02f, -3.2f, 0.22f, 0.22f, 0.22f)
        batch.addBox(-5f, -0.01f, 3.2f, 5f, 0.02f, 9f, 0.22f, 0.22f, 0.22f)
        for (i in -11..11) batch.addBox(i * 2f - 0.5f, 0f, -0.07f, i * 2f + 0.5f, 0.03f, 0.07f, 0.70f, 0.60f, 0.20f)
        batch.surface = Surface.PLAIN

        val wr = 0.40f; val wg = 0.38f; val wb = 0.34f
        addSolidBox(-25.2f, -1f, -25.2f, 25.2f, 4.5f, -24f, wr, wg, wb)
        addSolidBox(-25.2f, -1f, 24f, 25.2f, 4.5f, 25.2f, wr, wg, wb)
        addSolidBox(-25.2f, -1f, -24f, -24f, 4.5f, 24f, wr, wg, wb)
        addSolidBox(24f, -1f, -24f, 25.2f, 4.5f, 24f, wr, wg, wb)

        // A wall along X at [z] with openings: (from, to, sill height, top of opening).
        fun wallX(x0: Float, x1: Float, z: Float, h: Float, r: Float, g: Float, b: Float, vararg gaps: FloatArray) {
            var cur = x0
            for (gap in gaps.sortedBy { it[0] }) {
                if (gap[0] > cur) addSolidBox(cur, 0f, z - 0.15f, gap[0], h, z + 0.15f, r, g, b)
                if (gap[2] > 0f) addSolidBox(gap[0], 0f, z - 0.15f, gap[1], gap[2], z + 0.15f, r, g, b)
                addSolidBox(gap[0], gap[3], z - 0.15f, gap[1], h, z + 0.15f, r, g, b)
                cur = gap[1]
            }
            if (cur < x1) addSolidBox(cur, 0f, z - 0.15f, x1, h, z + 0.15f, r, g, b)
        }
        fun wallZ(z0: Float, z1: Float, x: Float, h: Float, r: Float, g: Float, b: Float, vararg gaps: FloatArray) {
            var cur = z0
            for (gap in gaps.sortedBy { it[0] }) {
                if (gap[0] > cur) addSolidBox(x - 0.15f, 0f, cur, x + 0.15f, h, gap[0], r, g, b)
                if (gap[2] > 0f) addSolidBox(x - 0.15f, 0f, gap[0], x + 0.15f, gap[2], gap[1], r, g, b)
                addSolidBox(x - 0.15f, gap[3], gap[0], x + 0.15f, h, gap[1], r, g, b)
                cur = gap[1]
            }
            if (cur < z1) addSolidBox(x - 0.15f, 0f, cur, x + 0.15f, h, z1, r, g, b)
        }
        fun door(a: Float, b: Float) = floatArrayOf(a, b, 0f, 2.4f)
        fun window(a: Float, b: Float) = floatArrayOf(a, b, 1.0f, 2.2f)

        // [front] is the wall facing the street (+1 = house in the north, front wall at larger z).
        fun house(frontZ: Float, backZ: Float, r: Float, g: Float, b: Float) {
            val h = 3.2f
            val mid = (frontZ + backZ) * 0.5f
            wallX(-7f, 7f, frontZ, h, r, g, b, door(-4.2f, -3.0f), window(-1.8f, -0.4f), door(2.2f, 3.4f), window(4.6f, 6.0f))
            wallX(-7f, 7f, backZ, h, r, g, b, door(-0.6f, 0.6f), window(-5.5f, -4.1f), window(4.1f, 5.5f))
            val z0 = minOf(frontZ, backZ); val z1 = maxOf(frontZ, backZ)
            wallZ(z0, z1, -7f, h, r, g, b, floatArrayOf(mid - 0.7f, mid + 0.7f, 1.0f, 2.2f))
            wallZ(z0, z1, 7f, h, r, g, b, floatArrayOf(mid - 0.7f, mid + 0.7f, 1.0f, 2.2f))
            // Interior partition with a doorway splits the house into two rooms.
            wallX(-7f, 7f, mid, h, r * 0.95f, g * 0.95f, b * 0.95f, door(-1.0f, 0.2f), door(4.0f, 5.2f))
            addSolidBox(-7.4f, h, minOf(frontZ, backZ) - 0.4f, 7.4f, h + 0.3f, maxOf(frontZ, backZ) + 0.4f, r * 0.55f, g * 0.45f, b * 0.40f, "wall")
        }
        house(-6.5f, -13.5f, 0.52f, 0.60f, 0.44f)   // north house, green
        house(6.5f, 13.5f, 0.62f, 0.50f, 0.34f)     // south house, tan

        // Bus parked across the street and cars either side.
        addSolidBox(-3.4f, 0f, -1.1f, 3.4f, 2.6f, 1.1f, 0.62f, 0.52f, 0.20f, "container")
        addSolidBox(-9.5f, 0f, -2.2f, -6.0f, 1.3f, -0.3f, 0.30f, 0.34f, 0.42f, "container")
        addSolidBox(7.0f, 0f, 0.4f, 10.5f, 1.3f, 2.3f, 0.48f, 0.26f, 0.22f, "container")

        // Low fences and sandbag cover on the lawns.
        addSolidBox(-22f, 0f, -9f, -11f, 1.2f, -8.5f, 0.50f, 0.44f, 0.30f)
        addSolidBox(11f, 0f, 8.5f, 22f, 1.2f, 9f, 0.50f, 0.44f, 0.30f)
        addSolidBox(-22f, 0f, 8.5f, -11f, 1.2f, 9f, 0.50f, 0.44f, 0.30f)
        addSolidBox(11f, 0f, -9f, 22f, 1.2f, -8.5f, 0.50f, 0.44f, 0.30f)
        addSolidBox(-15f, 0f, -0.3f, -12f, 1.2f, 0.3f, 0.50f, 0.44f, 0.30f)
        addSolidBox(12f, 0f, -0.3f, 15f, 1.2f, 0.3f, 0.50f, 0.44f, 0.30f)

        addCrate(-14f, 0f, -17f, 15f, 1.2f)
        addCrate(14f, 0f, 17f, -25f, 1.2f)
        addCrate(-18f, 0f, 4.5f, 40f, 1.2f)
        addCrate(18f, 0f, -4.5f, -10f, 1.2f)
        addCrate(0f, 0f, -20.5f, 0f, 1.2f)
        addCrate(0f, 0f, 20.5f, 20f, 1.2f)

        spawnPoints.addAll(listOf(
            Vec3(-4f, 0.1f, -21f), Vec3(4f, 0.1f, -21f), Vec3(-17f, 0.1f, -18f), Vec3(17f, 0.1f, -18f),
            Vec3(-4f, 0.1f, 21f), Vec3(4f, 0.1f, 21f), Vec3(-17f, 0.1f, 18f), Vec3(17f, 0.1f, 18f),
            Vec3(-20f, 0.1f, -5f), Vec3(20f, 0.1f, 5f)
        ))
        waypoints.addAll(listOf(
            Vec3(0f, 0.1f, 0f), Vec3(-12f, 0.1f, -2f), Vec3(12f, 0.1f, 2f), Vec3(-12f, 0.1f, 5f), Vec3(12f, 0.1f, -5f),
            Vec3(-3.6f, 0.1f, -5f), Vec3(2.8f, 0.1f, -5f), Vec3(-3.6f, 0.1f, 5f), Vec3(2.8f, 0.1f, 5f),
            Vec3(0f, 0.1f, -10f), Vec3(0f, 0.1f, 10f), Vec3(-5f, 0.1f, -10f), Vec3(5f, 0.1f, 10f),
            Vec3(-16f, 0.1f, -14f), Vec3(16f, 0.1f, 14f), Vec3(-16f, 0.1f, 14f), Vec3(16f, 0.1f, -14f),
            Vec3(0f, 0.1f, -18f), Vec3(0f, 0.1f, 18f)
        ))
        pickups.addAll(listOf(
            PickupSpawn(0f, 2.9f, 0f, WeaponType.SNIPER),
            PickupSpawn(0f, 0.65f, -9.5f, WeaponType.SHOTGUN),
            PickupSpawn(0f, 0.65f, 9.5f, WeaponType.RIFLE),
            PickupSpawn(-19f, 0.65f, 0f, null),
            PickupSpawn(19f, 0.65f, 0f, null)
        ))
    }

    private fun buildCatacombsArena() {
        halfSize = 26f
        addSolidBox(-10f, -2.6f, -10f, 10f, -1.6f, 10f, 0.15f, 0.17f, 0.19f, "pit_floor")
        addSolidBox(-26f, -2.6f, -26f, 26f, 0f, -10f, 0.145f, 0.16f, 0.17f, "floor")
        addSolidBox(-26f, -2.6f, 10f, 26f, 0f, 26f, 0.145f, 0.16f, 0.17f, "floor")
        addSolidBox(-26f, -2.6f, -10f, -10f, 0f, 10f, 0.145f, 0.16f, 0.17f, "floor")
        addSolidBox(10f, -2.6f, -10f, 26f, 0f, 10f, 0.145f, 0.16f, 0.17f, "floor")

        addWalkableRamp(Ramp(-2.4f, 2.4f, -10f, -6f, 0f, -1.6f, 1), -1.6f, 0.36f, 0.39f, 0.42f)
        addWalkableRamp(Ramp(-2.4f, 2.4f, 6f, 10f, -1.6f, 0f, 1), -1.6f, 0.36f, 0.39f, 0.42f)
        addWalkableRamp(Ramp(-10f, -6f, -2.4f, 2.4f, 0f, -1.6f, 0), -1.6f, 0.36f, 0.39f, 0.42f)
        addWalkableRamp(Ramp(6f, 10f, -2.4f, 2.4f, -1.6f, 0f, 0), -1.6f, 0.36f, 0.39f, 0.42f)

        val wr = 0.22f; val wg = 0.25f; val wb = 0.28f
        addSolidBox(-27.2f, -2f, -27.2f, 27.2f, 7.0f, -26f, wr, wg, wb)
        addSolidBox(-27.2f, -2f, 26f, 27.2f, 7.0f, 27.2f, wr, wg, wb)
        addSolidBox(-27.2f, -2f, -26f, -26f, 7.0f, 26f, wr, wg, wb)
        addSolidBox(26f, -2f, -26f, 27.2f, 7.0f, 26f, wr, wg, wb)

        val cr = 0.38f; val cg = 0.41f; val cb = 0.44f
        addSolidBox(-22f, 2.85f, -25.5f, 22f, 3.2f, -19.5f, cr, cg, cb, "catwalk")
        addSolidBox(-22f, 2.85f, 19.5f, 22f, 3.2f, 25.5f, cr, cg, cb, "catwalk")
        addSolidBox(-2.2f, 2.85f, -19.5f, 2.2f, 3.2f, 19.5f, 0.42f, 0.45f, 0.47f, "bridge")

        addWalkableRamp(Ramp(-22f, -15f, -19.5f, -16.2f, 3.2f, 0f, 0), 0f, 0.37f, 0.40f, 0.43f)
        addWalkableRamp(Ramp(15f, 22f, 16.2f, 19.5f, 0f, 3.2f, 0), 0f, 0.37f, 0.40f, 0.43f)

        val pr = 0.30f; val pg = 0.33f; val pb = 0.36f
        addSolidBox(-14f, 0f, -14f, -11f, 5.2f, -11f, pr, pg, pb)
        addSolidBox(11f, 0f, -14f, 14f, 5.2f, -11f, pr, pg, pb)
        addSolidBox(-14f, 0f, 11f, -11f, 5.2f, 14f, pr, pg, pb)
        addSolidBox(11f, 0f, 11f, 14f, 5.2f, 14f, pr, pg, pb)

        addSolidBox(-5.5f, -1.6f, -5.5f, -3.5f, -0.2f, -3.5f, 0.35f, 0.38f, 0.40f)
        addSolidBox(3.5f, -1.6f, 3.5f, 5.5f, -0.2f, 5.5f, 0.35f, 0.38f, 0.40f)

        addCrate(-18f, 0f, 0f, 15f, 1.25f)
        addCrate(18f, 0f, 0f, -15f, 1.25f)
        addCrate(0f, -1.6f, 0f, 45f, 1.3f)
        addCrate(0f, 3.2f, -22.5f, 0f, 1.1f)
        addCrate(0f, 3.2f, 22.5f, 0f, 1.1f)

        spawnPoints.addAll(listOf(
            Vec3(-21f, 0.1f, -5f), Vec3(21f, 0.1f, 5f), Vec3(-21f, 0.1f, 12f), Vec3(21f, 0.1f, -12f),
            Vec3(-10f, 3.3f, -22.5f), Vec3(10f, 3.3f, 22.5f), Vec3(0f, -1.5f, -7f), Vec3(0f, -1.5f, 7f)
        ))
        waypoints.addAll(listOf(
            Vec3(0f, -1.5f, 0f), Vec3(0f, 3.3f, 0f), Vec3(-14f, 3.3f, -22.5f), Vec3(14f, 3.3f, 22.5f),
            Vec3(-18f, 0.1f, -12f), Vec3(18f, 0.1f, 12f), Vec3(-18f, 0.1f, 10f), Vec3(18f, 0.1f, -10f),
            Vec3(-12f, 0.1f, 0f), Vec3(12f, 0.1f, 0f)
        ))
        pickups.addAll(listOf(
            PickupSpawn(0f, 3.75f, 0f, WeaponType.SNIPER),
            PickupSpawn(0f, -1.0f, 3.5f, WeaponType.SHOTGUN),
            PickupSpawn(-18f, 0.65f, 5f, WeaponType.RIFLE),
            PickupSpawn(18f, 0.65f, -5f, null),
            PickupSpawn(-18f, 0.65f, -5f, null)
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
