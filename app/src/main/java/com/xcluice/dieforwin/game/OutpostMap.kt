package com.xcluice.dieforwin.game

import com.xcluice.dieforwin.engine.AABB
import com.xcluice.dieforwin.engine.GpuMesh
import com.xcluice.dieforwin.engine.Ramp
import com.xcluice.dieforwin.engine.StaticBatchBuilder
import com.xcluice.dieforwin.engine.Surface
import com.xcluice.dieforwin.engine.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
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
    NUKETOWN(
        "NUKETOWN", "SUBURBAN HOUSES • BUS • YARD",
        0.70f, 0.72f, 0.68f,
        0.50f, 0.60f, 0.45f,
        1.75f, 1.50f, 1.15f,
        0.16f, 0.32f, 0.60f,
        0.78f, 0.77f, 0.68f,
        0.40f, 0.33f, 0.25f,
        0.0021f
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

    private fun addSolidBox(
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float,
        r: Float, g: Float, b: Float,
        tag: String = "wall"
    ) {
        colliders.add(AABB(minX, minY, minZ, maxX, maxY, maxZ, tag))
        drawSolid(minX, minY, minZ, maxX, maxY, maxZ, r, g, b, tag)
    }

    /** Direct surface-styled box for Nuketown (no Outpost concrete plinths or sandbags). */
    private fun addSurfBox(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        surface: Int,
        r: Float, g: Float, b: Float,
        collide: Boolean = true,
        tag: String = "wall"
    ) {
        if (collide) colliders.add(AABB(x0, y0, z0, x1, y1, z1, tag))
        batch.surface = surface
        batch.addBox(x0, y0, z0, x1, y1, z1, r, g, b)
        batch.surface = Surface.PLAIN
    }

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
            // Low, thin cover is built from sandbags.
            tag == "wall" && sy in 0.9f..1.5f && thin <= 0.9f && long >= 2f -> drawSandbags(x0, y0, z0, x1, y1, z1)
            else -> {
                batch.surface = Surface.CONCRETE_WALL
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

        addWalkableRamp(Ramp(-2.0f, 2.0f, -13.5f, -6.0f, 0f, 3.4f, 1), 0f, 0.28f, 0.28f, 0.27f)
        addWalkableRamp(Ramp(-2.0f, 2.0f, 6.0f, 10.0f, 3.4f, 0f, 1), 0f, 0.28f, 0.28f, 0.27f)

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
        addWalkableRamp(Ramp(-15.0f, -11.0f, -22.8f, -19.0f, 5.0f, 2.5f, 0), 2.2f, 0.26f, 0.27f, 0.28f)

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

    /** One box of the suburb. Visual-only boxes (collide = false) add detail without touching gameplay. */
    private fun nk(
        x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
        surf: Int, r: Float, g: Float, b: Float, collide: Boolean = true, tag: String = "wall"
    ) {
        if (collide) colliders.add(AABB(x0, y0, z0, x1, y1, z1, tag))
        batch.surface = surf
        batch.addBox(x0, y0, z0, x1, y1, z1, r, g, b)
        batch.surface = Surface.PLAIN
    }

    private fun trimBox(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) =
        nk(x0, y0, z0, x1, y1, z1, Surface.PLAIN, 0.84f, 0.83f, 0.80f, false)

    /** A car that can be walked around and shot over: dark glass, wheels, lights, a painted body. */
    private fun nkCar(cx: Float, cz: Float, alongX: Boolean, r: Float, g: Float, b: Float) {
        fun box(u0: Float, u1: Float, y0: Float, y1: Float, v0: Float, v1: Float, cr: Float, cg: Float, cb: Float, surf: Int = Surface.VEHICLE_PAINT) {
            if (alongX) nk(cx + u0, y0, cz + v0, cx + u1, y1, cz + v1, surf, cr, cg, cb, false)
            else nk(cx + v0, y0, cz + u0, cx + v1, y1, cz + u1, surf, cr, cg, cb, false)
        }
        if (alongX) colliders.add(AABB(cx - 2.2f, 0f, cz - 0.95f, cx + 2.2f, 1.5f, cz + 0.95f, "wall"))
        else colliders.add(AABB(cx - 0.95f, 0f, cz - 2.2f, cx + 0.95f, 1.5f, cz + 2.2f, "wall"))
        val glass = Surface.GLASS
        box(-2.1f, 2.1f, 0.32f, 0.88f, -0.9f, 0.9f, r, g, b)                      // lower body
        box(-2.15f, 2.15f, 0.40f, 0.72f, -0.92f, 0.92f, r * 0.92f, g * 0.92f, b * 0.92f) // belt line swell
        box(1.2f, 2.1f, 0.86f, 0.98f, -0.84f, 0.84f, r * 1.04f, g * 1.04f, b * 1.04f)    // bonnet
        box(-2.1f, -1.35f, 0.86f, 0.96f, -0.84f, 0.84f, r * 1.04f, g * 1.04f, b * 1.04f) // boot lid
        box(-1.3f, 1.0f, 0.88f, 1.30f, -0.8f, 0.8f, 0.30f, 0.36f, 0.40f, glass)           // glasshouse
        box(-1.1f, 0.8f, 1.30f, 1.42f, -0.78f, 0.78f, 0.80f, 0.77f, 0.68f)                // two-tone roof
        box(0.95f, 1.3f, 0.88f, 1.12f, -0.8f, 0.8f, 0.30f, 0.36f, 0.40f, glass)           // windscreen slope
        box(-1.55f, -1.3f, 0.88f, 1.12f, -0.8f, 0.8f, 0.30f, 0.36f, 0.40f, glass)         // rear screen slope
        for (u in floatArrayOf(-1.3f, -0.15f, 1.0f)) for (v in floatArrayOf(-0.82f, 0.74f))
            box(u, u + 0.09f, 0.88f, 1.3f, v, v + 0.1f, r * 0.9f, g * 0.9f, b * 0.9f)    // pillars
        for (u in floatArrayOf(-1.4f, 1.35f)) for (side in floatArrayOf(-1f, 1f)) {
            val v0 = if (side < 0) -0.99f else 0.74f
            box(u - 0.42f, u + 0.42f, 0.66f, 0.92f, v0 - 0.02f, v0 + 0.27f, r * 0.95f, g * 0.95f, b * 0.95f) // fender
            box(u - 0.36f, u + 0.36f, 0.1f, 0.6f, v0 + 0.02f, v0 + 0.23f, 0.04f, 0.04f, 0.045f, Surface.PLAIN)  // tyre
            box(u - 0.26f, u + 0.26f, 0f, 0.7f, v0 + 0.02f, v0 + 0.23f, 0.04f, 0.04f, 0.045f, Surface.PLAIN)
            box(u - 0.2f, u + 0.2f, 0.16f, 0.54f, if (side < 0) -1.0f else 0.99f, if (side < 0) -0.97f else 1.02f, 0.72f, 0.73f, 0.74f, Surface.STEEL_DECK) // hubcap
        }
        box(2.1f, 2.28f, 0.36f, 0.62f, -0.92f, 0.92f, 0.70f, 0.71f, 0.72f, Surface.STEEL_DECK)  // chrome bumper
        box(-2.28f, -2.1f, 0.36f, 0.62f, -0.92f, 0.92f, 0.70f, 0.71f, 0.72f, Surface.STEEL_DECK)
        box(-2.1f, 2.1f, 0.58f, 0.64f, -0.93f, 0.93f, 0.72f, 0.72f, 0.70f, Surface.STEEL_DECK)  // side chrome strip
        for (v in floatArrayOf(-0.78f, 0.52f)) {
            box(2.12f, 2.18f, 0.66f, 0.80f, v, v + 0.26f, 0.95f, 0.92f, 0.78f, Surface.PLAIN)   // headlights
            box(-2.18f, -2.12f, 0.66f, 0.80f, v, v + 0.26f, 0.62f, 0.04f, 0.04f, Surface.PLAIN) // tail lights
        }
    }

    private fun nkBus(cx: Float, cz: Float) {
        colliders.add(AABB(cx - 4.9f, 0f, cz - 1.3f, cx + 4.9f, 2.7f, cz + 1.3f, "wall"))
        val y = 0.80f; val yr = 0.58f; val yg = 0.06f
        nk(cx - 4.8f, 0.38f, cz - 1.25f, cx + 4.8f, 2.55f, cz + 1.25f, Surface.VEHICLE_PAINT, y, yr, yg, false)
        nk(cx - 4.8f, 2.55f, cz - 1.15f, cx + 4.8f, 2.65f, cz + 1.15f, Surface.VEHICLE_PAINT, y * 0.97f, yr * 0.97f, yg, false)
        nk(cx - 4.83f, 0.95f, cz - 1.27f, cx + 4.83f, 1.07f, cz + 1.27f, Surface.PLAIN, 0.05f, 0.05f, 0.05f, false)
        nk(cx - 4.83f, 0.40f, cz - 1.27f, cx + 4.83f, 0.50f, cz + 1.27f, Surface.PLAIN, 0.05f, 0.05f, 0.05f, false)
        for (side in floatArrayOf(-1f, 1f)) {
            val zA = cz + side * 1.255f; val zB = cz + side * 1.30f
            nk(cx - 4.2f, 1.55f, minOf(zA, zB), cx + 4.1f, 2.25f, maxOf(zA, zB), Surface.GLASS, 0.16f, 0.20f, 0.24f, false)
            var x = cx - 4.2f
            while (x <= cx + 4.0f) { nk(x, 1.55f, minOf(zA, zB), x + 0.09f, 2.25f, maxOf(zA, zB), Surface.PLAIN, y, yr, yg, false); x += 0.85f }
            for (wx in floatArrayOf(cx - 2.9f, cx + 3.1f)) {
                val z0 = if (side < 0) cz - 1.33f else cz + 1.1f
                nk(wx - 0.52f, 0.14f, z0 - 0.02f, wx + 0.52f, 0.86f, z0 + 0.25f, Surface.PLAIN, 0.04f, 0.04f, 0.045f, false)
                nk(wx - 0.38f, 0f, z0 - 0.02f, wx + 0.38f, 1.0f, z0 + 0.25f, Surface.PLAIN, 0.04f, 0.04f, 0.045f, false)
                nk(wx - 0.2f, 0.28f, if (side < 0) cz - 1.36f else cz + 1.33f, wx + 0.2f, 0.66f, if (side < 0) cz - 1.33f else cz + 1.36f, Surface.STEEL_DECK, 0.62f, 0.63f, 0.64f, false)
            }
        }
        nk(cx + 4.78f, 1.4f, cz - 1.0f, cx + 4.84f, 2.3f, cz + 1.0f, Surface.PLAIN, 0.06f, 0.08f, 0.10f, false)
        for (v in floatArrayOf(-0.95f, 0.65f)) nk(cx + 4.78f, 0.7f, cz + v, cx + 4.86f, 0.9f, cz + v + 0.3f, Surface.PLAIN, 0.95f, 0.92f, 0.78f, false)
        for (v in floatArrayOf(-1.0f, 0.8f)) nk(cx - 4.86f, 0.7f, cz + v, cx - 4.78f, 1.5f, cz + v + 0.2f, Surface.PLAIN, 0.65f, 0.05f, 0.05f, false)
        nk(cx - 0.5f, 2.65f, cz - 0.4f, cx + 0.5f, 2.78f, cz + 0.4f, Surface.PLAIN, 0.7f, 0.7f, 0.68f, false)
    }

    private fun nkTree(x: Float, z: Float) {
        val rnd = java.util.Random((x * 131 + z * 17).toLong())
        val h = 3.4f + rnd.nextFloat() * 1.2f
        nk(x - 0.24f, 0f, z - 0.24f, x + 0.24f, h * 0.55f, z + 0.24f, Surface.WOOD, 0.26f, 0.19f, 0.13f)
        nk(x - 0.17f, h * 0.55f, z - 0.17f, x + 0.17f, h, z + 0.17f, Surface.WOOD, 0.26f, 0.19f, 0.13f, false)
        nk(x - 0.9f, h * 0.7f, z - 0.07f, x, h * 0.7f + 0.14f, z + 0.07f, Surface.WOOD, 0.26f, 0.19f, 0.13f, false)
        nk(x, h * 0.8f, z - 0.07f, x + 0.9f, h * 0.8f + 0.12f, z + 0.07f, Surface.WOOD, 0.26f, 0.19f, 0.13f, false)
        for (i in 0 until 70) {
            val a = rnd.nextFloat() * 6.2832f
            val rr = sqrt(rnd.nextFloat()) * 2.3f
            val cx = x + cos(a) * rr
            val cz = z + sin(a) * rr
            val cy = h + 0.6f + (rnd.nextFloat() - 0.35f) * 1.9f * (1f - rr / 3.0f)
            val sz = 0.28f + rnd.nextFloat() * 0.32f
            val t = 0.85f + rnd.nextFloat() * 0.3f
            nk(cx - sz, cy - sz * 0.7f, cz - sz, cx + sz, cy + sz * 0.7f, cz + sz, Surface.FOLIAGE, 0.20f * t, 0.27f * t, 0.12f * t, false)
        }
    }

    private fun nkHedge(x0: Float, z0: Float, x1: Float, z1: Float) {
        nk(x0, 0f, z0, x1, 0.95f, z1, Surface.FOLIAGE, 0.18f, 0.26f, 0.12f)
    }

    private fun nkPicket(x0: Float, z0: Float, x1: Float, z1: Float) {
        val alongX = abs(x1 - x0) >= abs(z1 - z0)
        val lx = min(x0, x1); val hx = max(x0, x1); val lz = min(z0, z1); val hz = max(z0, z1)
        colliders.add(AABB(lx - 0.05f, 0f, lz - 0.05f, hx + 0.05f, 1.05f, hz + 0.05f, "wall"))
        val len = if (alongX) hx - lx else hz - lz
        var d = 0f
        while (d <= len) {
            val px = if (alongX) lx + d else lx
            val pz = if (alongX) lz else lz + d
            trimBox(px - 0.04f, 0f, pz - 0.04f, px + 0.04f, 1.0f, pz + 0.04f)
            d += 0.22f
        }
        if (alongX) {
            trimBox(lx, 0.25f, lz - 0.05f, hx, 0.35f, lz + 0.05f); trimBox(lx, 0.7f, lz - 0.05f, hx, 0.8f, lz + 0.05f)
        } else {
            trimBox(lx - 0.05f, 0.25f, lz, lx + 0.05f, 0.35f, hz); trimBox(lx - 0.05f, 0.7f, lz, lx + 0.05f, 0.8f, hz)
        }
    }

    private fun nkLamp(x: Float, z: Float) {
        nk(x - 0.07f, 0f, z - 0.07f, x + 0.07f, 4.4f, z + 0.07f, Surface.PLAIN, 0.09f, 0.10f, 0.10f)
        nk(x - 0.5f, 4.35f, z - 0.05f, x + 0.1f, 4.45f, z + 0.05f, Surface.PLAIN, 0.09f, 0.10f, 0.10f, false)
        nk(x - 0.6f, 4.25f, z - 0.12f, x - 0.3f, 4.35f, z + 0.12f, Surface.PLAIN, 0.95f, 0.88f, 0.70f, false)
    }

    private fun nkShed(x0: Float, z0: Float, x1: Float, z1: Float) {
        nk(x0, 0f, z0, x1, 2.5f, z1, Surface.SIDING, 0.46f, 0.52f, 0.55f)
        nk(x0 - 0.3f, 2.5f, z0 - 0.3f, x1 + 0.3f, 2.65f, z1 + 0.3f, Surface.ROOF_SHINGLE, 0.20f, 0.19f, 0.19f, false)
        val mx = (x0 + x1) * 0.5f
        trimBox(mx - 0.5f, 0f, z0 - 0.03f, mx + 0.5f, 2.0f, z0 + 0.0f)
        trimBox(mx - 0.5f, 0f, z1, mx + 0.5f, 2.0f, z1 + 0.03f)
    }

    /** Suburban yard: a house at each end of a street, lawns, cars and a bus between them. */
    private fun buildNuketownArena() {
        halfSize = 24f
        val lawn = Surface.GRASS
        // Ground. The collider is the lawn; the street and pavements are laid over it.
        colliders.add(AABB(-24f, -1f, -24f, 24f, 0f, 24f, "floor"))
        nk(-95f, -1f, -95f, 95f, -0.02f, 95f, Surface.DIRT, 0.36f, 0.33f, 0.28f, false)
        nk(-24f, -1f, -24f, 24f, 0f, 24f, Surface.DIRT, 0.45f, 0.37f, 0.27f, false)
        for (sz in floatArrayOf(-1f, 1f)) {
            nk(-20.8f, 0f, min(sz * 4.7f, sz * 6.5f), 20.8f, 0.012f, max(sz * 4.7f, sz * 6.5f), lawn, 0.27f, 0.31f, 0.17f, false)
            nk(-20.8f, 0f, min(sz * 6.5f, sz * 18.3f), -7.3f, 0.012f, max(sz * 6.5f, sz * 18.3f), lawn, 0.26f, 0.30f, 0.17f, false)
            nk(7.3f, 0f, min(sz * 6.5f, sz * 18.3f), 20.8f, 0.012f, max(sz * 6.5f, sz * 18.3f), lawn, 0.28f, 0.31f, 0.17f, false)
            nk(-7.3f, 0f, min(sz * 13.5f, sz * 18.3f), 7.3f, 0.012f, max(sz * 13.5f, sz * 18.3f), lawn, 0.27f, 0.30f, 0.17f, false)
        }
        // Distant desert mesas so the world does not end at the fence.
        for (mm in listOf(listOf(-60f, -75f, 28f, 8f, 14f), listOf(35f, -80f, 36f, 8f, 20f), listOf(80f, 10f, 8f, 30f, 16f), listOf(-82f, 20f, 8f, 26f, 12f), listOf(-10f, 82f, 40f, 8f, 17f)))
            nk(mm[0] - mm[2], -1f, mm[1] - mm[3], mm[0] + mm[2], mm[4], mm[1] + mm[3], Surface.DIRT, 0.50f, 0.36f, 0.26f, false)
        nk(-21f, 0f, -3.4f, 21f, 0.03f, 3.4f, Surface.ASPHALT, 0.17f, 0.17f, 0.18f, false)
        for (i in -10..10) nk(i * 2f - 0.5f, 0.03f, -0.06f, i * 2f + 0.5f, 0.04f, 0.06f, Surface.PLAIN, 0.78f, 0.66f, 0.22f, false)
        for (side in floatArrayOf(-1f, 1f)) {
            val a = side * 3.4f; val b = side * 4.7f
            nk(-21f, 0f, min(a, b), 21f, 0.07f, max(a, b), Surface.CONCRETE_SLAB, 0.55f, 0.54f, 0.51f, false)
            nk(-21f, 0f, min(a, a + side * 0.12f), 21f, 0.09f, max(a, a + side * 0.12f), Surface.PLAIN, 0.60f, 0.59f, 0.56f, false)
        }
        // Driveways and paths to the front doors.
        nk(7.4f, 0f, 4.7f, 10.4f, 0.04f, 12.5f, Surface.CONCRETE_SLAB, 0.50f, 0.49f, 0.46f, false)
        nk(-10.4f, 0f, -12.5f, -7.4f, 0.04f, -4.7f, Surface.CONCRETE_SLAB, 0.50f, 0.49f, 0.46f, false)
        for (z in floatArrayOf(-1f, 1f)) {
            nk(-4.2f, 0f, min(z * 4.7f, z * 6.5f), -3.0f, 0.04f, max(z * 4.7f, z * 6.5f), Surface.CONCRETE_SLAB, 0.52f, 0.51f, 0.48f, false)
            nk(2.2f, 0f, min(z * 4.7f, z * 6.5f), 3.4f, 0.04f, max(z * 4.7f, z * 6.5f), Surface.CONCRETE_SLAB, 0.52f, 0.51f, 0.48f, false)
        }

        // Boundary: a tall wooden privacy fence on brick piers.
        val fr = 0.46f; val fg = 0.33f; val fb = 0.21f
        val xh = 21f; val zh = 18.5f
        nk(-xh - 0.3f, -1f, -zh - 0.3f, xh + 0.3f, 3.4f, -zh, Surface.WOOD, fr, fg, fb)
        nk(-xh - 0.3f, -1f, zh, xh + 0.3f, 3.4f, zh + 0.3f, Surface.WOOD, fr, fg, fb)
        nk(-xh - 0.3f, -1f, -zh, -xh, 3.4f, zh, Surface.WOOD, fr, fg, fb)
        nk(xh, -1f, -zh, xh + 0.3f, 3.4f, zh, Surface.WOOD, fr, fg, fb)
        for (px in floatArrayOf(-21f, -15f, -9f, -3f, 3f, 9f, 15f, 21f)) for (e in floatArrayOf(-zh, zh))
            nk(px - 0.28f, 0f, e - 0.28f, px + 0.28f, 3.7f, e + 0.28f, Surface.BRICK, 0.52f, 0.27f, 0.20f, false)
        for (pz in floatArrayOf(-18f, -12f, -6f, 0f, 6f, 12f, 18f)) for (e in floatArrayOf(-xh, xh))
            nk(e - 0.28f, 0f, pz - 0.28f, e + 0.28f, 3.7f, pz + 0.28f, Surface.BRICK, 0.52f, 0.27f, 0.20f, false)

        // [dir] is +1 when the back of the house lies at larger z than the front.
        fun house(frontZ: Float, backZ: Float, surf: Int, r: Float, g: Float, b: Float, rr: Float, rg: Float, rb: Float) {
            val h = 3.2f
            val dir = if (backZ > frontZ) 1f else -1f
            val z0 = min(frontZ, backZ); val z1 = max(frontZ, backZ)
            val mid = (frontZ + backZ) * 0.5f
            val t = 0.15f
            fun zz(d: Float) = frontZ + dir * d
            fun door(a: Float, b2: Float) = floatArrayOf(a, b2, 0f, 2.4f)
            fun window(a: Float, b2: Float) = floatArrayOf(a, b2, 1.0f, 2.2f)

            fun trimOnX(gp: FloatArray, z: Float) {
                val a = gp[0]; val b2 = gp[1]; val sill = gp[2]; val top = gp[3]
                trimBox(a, sill, z - 0.19f, a + 0.08f, top, z + 0.19f)
                trimBox(b2 - 0.08f, sill, z - 0.19f, b2, top, z + 0.19f)
                trimBox(a - 0.06f, top, z - 0.21f, b2 + 0.06f, top + 0.10f, z + 0.21f)
                if (sill > 0f) {
                    trimBox(a - 0.08f, sill - 0.07f, z - 0.26f, b2 + 0.08f, sill, z + 0.26f)
                    val m = (a + b2) * 0.5f
                    trimBox(m - 0.025f, sill, z - 0.05f, m + 0.025f, top, z + 0.05f)
                    trimBox(a, (sill + top) * 0.5f - 0.025f, z - 0.05f, b2, (sill + top) * 0.5f + 0.025f, z + 0.05f)
                }
            }
            fun trimOnZ(gp: FloatArray, x: Float) {
                val a = gp[0]; val b2 = gp[1]; val sill = gp[2]; val top = gp[3]
                trimBox(x - 0.19f, sill, a, x + 0.19f, top, a + 0.08f)
                trimBox(x - 0.19f, sill, b2 - 0.08f, x + 0.19f, top, b2)
                trimBox(x - 0.21f, top, a - 0.06f, x + 0.21f, top + 0.10f, b2 + 0.06f)
                if (sill > 0f) {
                    trimBox(x - 0.26f, sill - 0.07f, a - 0.08f, x + 0.26f, sill, b2 + 0.08f)
                    val m = (a + b2) * 0.5f
                    trimBox(x - 0.05f, sill, m - 0.025f, x + 0.05f, top, m + 0.025f)
                    trimBox(x - 0.05f, (sill + top) * 0.5f - 0.025f, a, x + 0.05f, (sill + top) * 0.5f + 0.025f, b2)
                }
            }
            fun wallX(x0: Float, x1: Float, z: Float, trim: Boolean, sr: Float, sg: Float, sb: Float, vararg gaps: FloatArray) {
                var cur = x0
                for (gp in gaps.sortedBy { it[0] }) {
                    if (gp[0] > cur) nk(cur, 0f, z - t, gp[0], h, z + t, surf, sr, sg, sb)
                    if (gp[2] > 0f) nk(gp[0], 0f, z - t, gp[1], gp[2], z + t, surf, sr, sg, sb)
                    nk(gp[0], gp[3], z - t, gp[1], h, z + t, surf, sr, sg, sb)
                    if (trim) trimOnX(gp, z)
                    cur = gp[1]
                }
                if (cur < x1) nk(cur, 0f, z - t, x1, h, z + t, surf, sr, sg, sb)
            }
            fun wallZ(a0: Float, a1: Float, x: Float, sr: Float, sg: Float, sb: Float, vararg gaps: FloatArray) {
                var cur = a0
                for (gp in gaps.sortedBy { it[0] }) {
                    if (gp[0] > cur) nk(x - t, 0f, cur, x + t, h, gp[0], surf, sr, sg, sb)
                    if (gp[2] > 0f) nk(x - t, 0f, gp[0], x + t, gp[2], gp[1], surf, sr, sg, sb)
                    nk(x - t, gp[3], gp[0], x + t, h, gp[1], surf, sr, sg, sb)
                    trimOnZ(gp, x)
                    cur = gp[1]
                }
                if (cur < a1) nk(x - t, 0f, cur, x + t, h, a1, surf, sr, sg, sb)
            }

            wallX(-7f, 7f, frontZ, true, r, g, b, door(-4.2f, -3.0f), window(-1.8f, -0.4f), door(2.2f, 3.4f), window(4.6f, 6.0f))
            wallX(-7f, 7f, backZ, true, r, g, b, door(-0.6f, 0.6f), window(-5.5f, -4.1f), window(4.1f, 5.5f))
            val win = floatArrayOf(mid - 0.7f, mid + 0.7f, 1.0f, 2.2f)
            wallZ(z0, z1, -7f, r, g, b, win)
            wallZ(z0, z1, 7f, r, g, b, win)
            // Plastered partition with two doorways.
            var cur = -7f
            for (gp in listOf(door(-1.0f, 0.2f), door(4.0f, 5.2f))) {
                if (gp[0] > cur) nk(cur, 0f, mid - 0.1f, gp[0], h, mid + 0.1f, Surface.CONCRETE_WALL, 0.78f, 0.77f, 0.72f)
                nk(gp[0], gp[3], mid - 0.1f, gp[1], h, mid + 0.1f, Surface.CONCRETE_WALL, 0.78f, 0.77f, 0.72f)
                cur = gp[1]
            }
            nk(cur, 0f, mid - 0.1f, 7f, h, mid + 0.1f, Surface.CONCRETE_WALL, 0.78f, 0.77f, 0.72f)

            // Foundation, corner boards, ceiling and floor.
            for (zf in floatArrayOf(z0, z1)) nk(-7.22f, 0f, zf - 0.2f, 7.22f, 0.35f, zf + 0.14f, Surface.CONCRETE_WALL, 0.52f, 0.51f, 0.48f, false)
            for (xf in floatArrayOf(-7f, 7f)) nk(xf - 0.2f, 0f, z0, xf + 0.2f, 0.35f, z1, Surface.CONCRETE_WALL, 0.52f, 0.51f, 0.48f, false)
            for (xf in floatArrayOf(-7f, 7f)) for (zf in floatArrayOf(z0, z1)) trimBox(xf - 0.19f, 0f, zf - 0.19f, xf + 0.19f, h, zf + 0.19f)
            nk(-6.84f, 0f, z0 + 0.16f, 6.84f, 0.03f, z1 - 0.16f, Surface.WOOD, 0.46f, 0.31f, 0.19f, false)
            nk(-6.85f, 3.08f, z0 + 0.15f, 6.85f, 3.2f, z1 - 0.15f, Surface.PLAIN, 0.80f, 0.79f, 0.75f, false)

            // Pitched roof. The flat collider is what soldiers and bullets meet; the slopes are for the eye.
            colliders.add(AABB(-7.4f, 3.2f, z0 - 0.4f, 7.4f, 3.45f, z1 + 0.4f, "roof"))
            batch.surface = Surface.ROOF_SHINGLE
            batch.addRamp(Ramp(-7.6f, 7.6f, z0 - 0.7f, mid, 3.0f, 5.4f, 1), 3.0f, rr, rg, rb)
            batch.addRamp(Ramp(-7.6f, 7.6f, mid, z1 + 0.7f, 5.4f, 3.0f, 1), 3.0f, rr, rg, rb)
            batch.surface = Surface.PLAIN
            nk(-7.6f, 5.38f, mid - 0.1f, 7.6f, 5.5f, mid + 0.1f, Surface.ROOF_SHINGLE, rr * 0.8f, rg * 0.8f, rb * 0.8f, false)
            trimBox(-7.6f, 2.95f, z0 - 0.74f, 7.6f, 3.25f, z0 - 0.62f)
            trimBox(-7.6f, 2.95f, z1 + 0.62f, 7.6f, 3.25f, z1 + 0.74f)
            nk(4.3f, 3.2f, mid - 0.45f, 5.2f, 6.4f, mid + 0.45f, Surface.BRICK, 0.50f, 0.26f, 0.19f, false)
            nk(4.2f, 6.4f, mid - 0.55f, 5.3f, 6.55f, mid + 0.55f, Surface.CONCRETE_WALL, 0.55f, 0.54f, 0.5f, false)

            // Front steps and little roofs over each door.
            for (dx in floatArrayOf(-3.6f, 2.8f)) {
                val a = frontZ - dir * 0.15f; val c = frontZ - dir * 1.3f
                nk(dx - 0.85f, 0f, min(a, c), dx + 0.85f, 0.14f, max(a, c), Surface.CONCRETE_SLAB, 0.55f, 0.54f, 0.51f, false)
                val aa = frontZ - dir * 0.1f; val cc = frontZ - dir * 1.6f
                nk(dx - 0.95f, 2.65f, min(aa, cc), dx + 0.95f, 2.76f, max(aa, cc), Surface.ROOF_SHINGLE, rr, rg, rb, false)
                for (px in floatArrayOf(dx - 0.85f, dx + 0.75f)) trimBox(px, 0f, cc - 0.05f - 0.0f, px + 0.1f, 2.65f, cc + 0.05f)
            }

            // Furniture. Front room is the lounge, back room the kitchen and bedroom.
            fun fbox(xa: Float, xb: Float, da: Float, db: Float, y0: Float, y1: Float, surf2: Int, fr2: Float, fg2: Float, fb2: Float) =
                nk(xa, y0, min(zz(da), zz(db)), xb, y1, max(zz(da), zz(db)), surf2, fr2, fg2, fb2)
            fbox(-6.85f, -5.85f, 0.8f, 2.9f, 0f, 0.55f, Surface.PLAIN, 0.22f, 0.27f, 0.36f)       // sofa seat
            fbox(-6.85f, -6.4f, 0.8f, 2.9f, 0.55f, 1.0f, Surface.PLAIN, 0.20f, 0.25f, 0.33f)      // sofa back
            fbox(-2.0f, -0.8f, 1.2f, 2.2f, 0f, 0.5f, Surface.WOOD, 0.38f, 0.26f, 0.16f)           // coffee table
            fbox(5.4f, 6.8f, 0.5f, 1.2f, 0f, 1.1f, Surface.WOOD, 0.34f, 0.23f, 0.14f)             // cabinet
            fbox(1.0f, 6.0f, 6.3f, 6.85f, 0f, 0.95f, Surface.WOOD, 0.62f, 0.60f, 0.55f)           // kitchen counter
            fbox(1.5f, 4.5f, 4.7f, 5.3f, 0f, 0.95f, Surface.WOOD, 0.58f, 0.56f, 0.51f)            // island
            fbox(-6.8f, -4.6f, 4.0f, 6.0f, 0f, 0.6f, Surface.PLAIN, 0.60f, 0.58f, 0.52f)          // bed
            fbox(-3.6f, -2.4f, 6.3f, 6.85f, 0f, 2.0f, Surface.WOOD, 0.33f, 0.22f, 0.13f)          // wardrobe
        }
        house(-6.5f, -13.5f, Surface.SIDING, 0.80f, 0.74f, 0.55f, 0.24f, 0.21f, 0.20f)   // north: cream clapboard
        house(6.5f, 13.5f, Surface.BRICK, 0.56f, 0.28f, 0.21f, 0.20f, 0.20f, 0.22f)      // south: red brick

        nkBus(-15f, -2.1f)
        // Two low road barriers give the open middle of the street some cover without clogging it.
        nk(-5.2f, 0f, 1.3f, -2.8f, 0.85f, 1.8f, Surface.CONCRETE_WALL, 0.58f, 0.57f, 0.54f)
        nk(2.8f, 0f, -1.8f, 5.2f, 0.85f, -1.3f, Surface.CONCRETE_WALL, 0.58f, 0.57f, 0.54f)
        nkCar(12.5f, 2.3f, true, 0.30f, 0.50f, 0.48f)
        nkCar(-16.5f, 2.3f, true, 0.74f, 0.68f, 0.54f)
        nkCar(17.5f, -2.3f, true, 0.30f, 0.36f, 0.31f)
        nkCar(8.9f, 8.6f, false, 0.52f, 0.55f, 0.58f)
        nkCar(-8.9f, -8.6f, false, 0.20f, 0.20f, 0.22f)

        nkHedge(-6.9f, 4.9f, -5.1f, 5.9f); nkHedge(4.4f, 4.9f, 6.9f, 5.9f)
        nkHedge(-6.9f, -5.9f, -5.1f, -4.9f); nkHedge(4.4f, -5.9f, 6.9f, -4.9f)
        nkPicket(10.5f, 8.4f, 15.5f, 8.4f); nkPicket(-15.5f, -8.4f, -10.5f, -8.4f)
        nkPicket(-15.5f, 8.4f, -10.5f, 8.4f); nkPicket(10.5f, -8.4f, 15.5f, -8.4f)
        for ((x0, z0) in listOf(-18.5f to -8.6f, 13.5f to 8.1f, -18.5f to 8.1f, 13.5f to -8.6f)) {
            nk(x0, 0f, z0, x0 + 5f, 0.95f, z0 + 0.5f, Surface.BRICK, 0.54f, 0.28f, 0.21f)
            nk(x0 - 0.05f, 0.95f, z0 - 0.05f, x0 + 5.05f, 1.03f, z0 + 0.55f, Surface.CONCRETE_WALL, 0.60f, 0.59f, 0.56f, false)
        }
        for ((x, z) in listOf(-12f to -15.5f, 12f to 15.5f, -15f to 12f, 15f to -12f, -18.5f to 8f, 18.5f to -8f, -9f to 16f, 9f to -16f)) nkTree(x, z)
        // Street furniture: hydrants, mailboxes, bins, manholes, utility poles.
        for ((hx, hz) in listOf(-14f to 4.95f, 14f to -4.95f)) {
            nk(hx - 0.14f, 0f, hz - 0.14f, hx + 0.14f, 0.62f, hz + 0.14f, Surface.VEHICLE_PAINT, 0.62f, 0.14f, 0.10f, false)
            nk(hx - 0.18f, 0.54f, hz - 0.18f, hx + 0.18f, 0.64f, hz + 0.18f, Surface.VEHICLE_PAINT, 0.58f, 0.13f, 0.09f, false)
        }
        for ((mx, mz) in listOf(-4.9f to 5.2f, 4.9f to -5.2f)) {
            nk(mx - 0.04f, 0f, mz - 0.04f, mx + 0.04f, 1.0f, mz + 0.04f, Surface.WOOD, 0.30f, 0.22f, 0.15f, false)
            nk(mx - 0.12f, 1.0f, mz - 0.20f, mx + 0.12f, 1.2f, mz + 0.20f, Surface.STEEL_DECK, 0.28f, 0.30f, 0.30f, false)
        }
        for ((bx, bz) in listOf(-7.6f to 8.4f, 7.6f to -8.4f, 7.9f to 11.0f, -7.9f to -11.0f)) {
            nk(bx - 0.28f, 0f, bz - 0.28f, bx + 0.28f, 0.82f, bz + 0.28f, Surface.STEEL_DECK, 0.36f, 0.38f, 0.38f, false)
            nk(bx - 0.31f, 0.82f, bz - 0.31f, bx + 0.31f, 0.9f, bz + 0.31f, Surface.STEEL_DECK, 0.32f, 0.34f, 0.34f, false)
        }
        for (mxx in floatArrayOf(-9.5f, 12.5f)) nk(mxx - 0.45f, 0.03f, -1.2f - 0.45f, mxx + 0.45f, 0.05f, -1.2f + 0.45f, Surface.STEEL_DECK, 0.16f, 0.16f, 0.17f, false)
        for (px in floatArrayOf(-16f, 16f)) {
            val pz = if (px < 0f) 4.95f else -4.95f
            nk(px - 0.16f, 0f, pz - 0.16f, px + 0.16f, 7.2f, pz + 0.16f, Surface.WOOD, 0.24f, 0.18f, 0.12f)
            nk(px - 1.1f, 6.7f, pz - 0.06f, px + 1.1f, 6.85f, pz + 0.06f, Surface.WOOD, 0.24f, 0.18f, 0.12f, false)
        }
        nkLamp(-12f, -4.9f); nkLamp(12f, 4.9f); nkLamp(-18f, 4.9f); nkLamp(18f, -4.9f)
        nkShed(-20.6f, -17.8f, -17.4f, -14.6f); nkShed(17.4f, 14.6f, 20.6f, 17.8f)

        addCrate(-14.5f, 0f, -16.5f, 15f); addCrate(14.5f, 0f, 16.5f, -25f)
        addCrate(-16.5f, 0f, 16.0f, 40f); addCrate(16.5f, 0f, -16.0f, -10f)

        spawnPoints.addAll(listOf(
            Vec3(-4f, 0.1f, -16.5f), Vec3(4f, 0.1f, -16.5f), Vec3(-14.5f, 0.1f, -15.5f), Vec3(14.5f, 0.1f, -15.5f),
            Vec3(-4f, 0.1f, 16.5f), Vec3(4f, 0.1f, 16.5f), Vec3(-14.5f, 0.1f, 15.5f), Vec3(14.5f, 0.1f, 15.5f),
            Vec3(-17.5f, 0.1f, -6f), Vec3(17.5f, 0.1f, 6f)
        ))
        waypoints.addAll(listOf(
            Vec3(0f, 0.1f, -2.3f), Vec3(0f, 0.1f, 2.3f), Vec3(-8f, 0.1f, -2.3f), Vec3(8f, 0.1f, 2.3f),
            Vec3(-8f, 0.1f, 2.3f), Vec3(8f, 0.1f, -2.3f), Vec3(-16.5f, 0.1f, 0f), Vec3(16.5f, 0.1f, 0f),
            Vec3(-3.6f, 0.1f, -5.6f), Vec3(2.8f, 0.1f, -5.6f), Vec3(-3.6f, 0.1f, 5.6f), Vec3(2.8f, 0.1f, 5.6f),
            Vec3(-3.6f, 0.1f, -8.4f), Vec3(2.8f, 0.1f, -8.4f), Vec3(-3.6f, 0.1f, 8.4f), Vec3(2.8f, 0.1f, 8.4f),
            Vec3(-0.4f, 0.1f, -10f), Vec3(4.6f, 0.1f, -10f), Vec3(-0.4f, 0.1f, 10f), Vec3(4.6f, 0.1f, 10f),
            Vec3(0f, 0.1f, -11.9f), Vec3(3f, 0.1f, -12.3f), Vec3(0f, 0.1f, 11.9f), Vec3(3f, 0.1f, 12.3f),
            Vec3(-14f, 0.1f, -6.5f), Vec3(14f, 0.1f, 6.5f), Vec3(-14f, 0.1f, 6.5f), Vec3(14f, 0.1f, -6.5f),
            Vec3(-11f, 0.1f, -15.5f), Vec3(11f, 0.1f, 15.5f), Vec3(-11f, 0.1f, 15.5f), Vec3(11f, 0.1f, -15.5f),
            Vec3(0f, 0.1f, -16.5f), Vec3(0f, 0.1f, 16.5f)
        ))
        pickups.addAll(listOf(
            PickupSpawn(-18f, 0.65f, 0f, WeaponType.SNIPER),
            PickupSpawn(-3f, 0.65f, -11.5f, WeaponType.SHOTGUN),
            PickupSpawn(-3f, 0.65f, 11.5f, WeaponType.RIFLE),
            PickupSpawn(18f, 0.65f, 0f, null),
            PickupSpawn(6f, 0.65f, -16.5f, null),
            PickupSpawn(-6f, 0.65f, 16.5f, null)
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
