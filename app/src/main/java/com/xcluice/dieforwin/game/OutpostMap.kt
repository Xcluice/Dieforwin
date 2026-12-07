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
    NUKETOWN(
        "NUKETOWN", "1950s NEVADA TEST SITE",
        0.48f, 0.74f, 0.94f,
        0.48f, 0.72f, 0.50f,
        1.92f, 1.80f, 1.50f,
        0.08f, 0.34f, 0.78f,
        0.74f, 0.85f, 0.95f,
        0.48f, 0.39f, 0.28f,
        0.0014f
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

    /**
     * 1:1 Call of Duty Black Ops / CODM Nuketown:
     * - 1950s Nevada nuclear test site cul-de-sac with mowed green lawns, asphalt road, curbs & sidewalks
     * - North 2-story Mint/Turquoise Green House (West garage, kitchen/living room, indoor stairs, 2nd floor sniper bedroom & rear balcony)
     * - South 2-story Mustard-Yellow House (East garage, kitchen/living room, indoor stairs, 2nd floor sniper bedroom & rear balcony)
     * - Walkable Yellow School Bus & Walkable 1950s Red/White Moving Truck in mid-street, Military Jeep & Classic Sedan on the West cul-de-sac
     * - "WELCOME TO NUKETOWN" sign with Population Counter & Doomsday Clock, East roadblock, Fallout Shelter (North), Tool Shed & Swing Set (South)
     * - 1950s Nuclear Test Mannequins + Outside-the-fence Pink House & Nevada desert mesas
     */
    private fun buildNuketownArena() {
        halfSize = 25f

        // 1. BASE SUBURBAN LAWNS (Mowed green grass) + OUTER NEVADA DESERT SAND
        addSurfBox(-25f, -1.0f, -25f, 25f, 0f, 25f, Surface.GRASS, 0.25f, 0.44f, 0.17f, collide = true, tag = "floor")
        // Outer desert sand apron beyond fences (visual only)
        addSurfBox(-68f, -1.05f, -68f, 68f, -0.06f, 68f, Surface.DIRT, 0.66f, 0.54f, 0.37f, collide = false)

        // 2. CENTRAL CUL-DE-SAC ASPHALT STREET, CURBS, SIDEWALKS & DRIVEWAYS
        addSurfBox(-24.8f, -0.01f, -5.0f, 24.8f, 0.025f, 5.0f, Surface.ASPHALT, 0.17f, 0.175f, 0.185f, collide = false)
        // West cul-de-sac flare
        addSurfBox(-24.8f, -0.01f, -7.2f, -14.0f, 0.025f, 7.2f, Surface.ASPHALT, 0.17f, 0.175f, 0.185f, collide = false)
        // Pale concrete curbs & sidewalks along street
        addSurfBox(-14.0f, 0f, -5.55f, 24.8f, 0.09f, -4.95f, Surface.CONCRETE_SLAB, 0.64f, 0.63f, 0.59f, collide = false)
        addSurfBox(-14.0f, 0f, 4.95f, 24.8f, 0.09f, 5.55f, Surface.CONCRETE_SLAB, 0.64f, 0.63f, 0.59f, collide = false)
        // Green House West Garage Driveway & Front Walkway
        addSurfBox(-7.4f, 0f, -8.0f, -2.4f, 0.04f, -5.0f, Surface.CONCRETE_SLAB, 0.60f, 0.59f, 0.55f, collide = false)
        addSurfBox(0.3f, 0f, -8.0f, 2.3f, 0.04f, -5.0f, Surface.CONCRETE_SLAB, 0.62f, 0.61f, 0.57f, collide = false)
        // Yellow House East Garage Driveway & Front Walkway
        addSurfBox(2.4f, 0f, 5.0f, 7.4f, 0.04f, 8.0f, Surface.CONCRETE_SLAB, 0.60f, 0.59f, 0.55f, collide = false)
        addSurfBox(-2.3f, 0f, 5.0f, -0.3f, 0.04f, 8.0f, Surface.CONCRETE_SLAB, 0.62f, 0.61f, 0.57f, collide = false)
        // Faded yellow center-street road dashes
        for (i in -6..11) {
            val sx = i * 2.1f
            addSurfBox(sx - 0.55f, 0.02f, -0.10f, sx + 0.55f, 0.04f, 0.10f, Surface.PLAIN, 0.78f, 0.64f, 0.16f, collide = false)
        }

        // 3. AUTHENTIC WOODEN PRIVACY FENCES AROUND PERIMETER (NO OUTPOST BUNKER WALLS!)
        fun woodFenceX(x0: Float, x1: Float, z: Float, h: Float = 2.0f) {
            addSurfBox(x0, 0f, z - 0.10f, x1, h, z + 0.10f, Surface.WOOD, 0.54f, 0.42f, 0.28f, collide = true)
            // Top cap rail & posts
            addSurfBox(x0, h, z - 0.13f, x1, h + 0.08f, z + 0.13f, Surface.WOOD, 0.46f, 0.35f, 0.22f, collide = false)
            var px = x0
            while (px <= x1 + 0.01f) {
                addSurfBox(px - 0.11f, 0f, z - 0.14f, px + 0.11f, h + 0.14f, z + 0.14f, Surface.WOOD, 0.42f, 0.32f, 0.20f, collide = false)
                px += 3.0f
            }
        }
        fun woodFenceZ(z0: Float, z1: Float, x: Float, h: Float = 2.0f) {
            addSurfBox(x - 0.10f, 0f, z0, x + 0.10f, h, z1, Surface.WOOD, 0.54f, 0.42f, 0.28f, collide = true)
            addSurfBox(x - 0.13f, h, z0, x + 0.13f, h + 0.08f, z1, Surface.WOOD, 0.46f, 0.35f, 0.22f, collide = false)
            var pz = z0
            while (pz <= z1 + 0.01f) {
                addSurfBox(x - 0.14f, 0f, pz - 0.11f, x + 0.14f, h + 0.14f, pz + 0.11f, Surface.WOOD, 0.42f, 0.32f, 0.20f, collide = false)
                pz += 3.0f
            }
        }
        // Perimeter backyard wooden fences
        woodFenceX(-24.8f, 24.8f, -24.8f, 2.2f)
        woodFenceX(-24.8f, 24.8f, 24.8f, 2.2f)
        woodFenceZ(-24.8f, -7.2f, -24.8f, 2.2f)
        woodFenceZ(7.2f, 24.8f, -24.8f, 2.2f)
        woodFenceZ(-24.8f, -5.2f, 24.8f, 2.2f)
        woodFenceZ(5.2f, 24.8f, 24.8f, 2.2f)
        // Low white picket fence across the West dead end (so you can see the Pink House!)
        addSurfBox(-24.9f, 0f, -7.2f, -24.6f, 1.15f, 7.2f, Surface.WOOD, 0.88f, 0.87f, 0.84f, collide = true)

        // Side-yard divider fences (separating front lawns & backyards with wide COD flank alleyways)
        woodFenceX(-24.6f, -13.2f, -11.5f, 1.85f)
        woodFenceX(13.2f, 24.6f, -11.5f, 1.85f)
        woodFenceX(-24.6f, -13.2f, 11.5f, 1.85f)
        woodFenceX(13.2f, 24.6f, 11.5f, 1.85f)
        // Low backyard flank cover (white wooden fence sections / garden walls)
        addSurfBox(-12.8f, 0f, -16.8f, -10.5f, 1.2f, -16.4f, Surface.WOOD, 0.84f, 0.82f, 0.78f, collide = true)
        addSurfBox(10.5f, 0f, 16.4f, 12.8f, 1.2f, 16.8f, Surface.WOOD, 0.84f, 0.82f, 0.78f, collide = true)

        // 4. WALL HELPERS FOR 2-STORY 1950s CLAPBOARD HOUSES
        fun sidingWallX(x0: Float, x1: Float, z: Float, y0: Float, y1: Float, r: Float, g: Float, b: Float, vararg gaps: FloatArray) {
            var cur = x0
            for (gap in gaps.sortedBy { it[0] }) {
                if (gap[0] > cur) addSurfBox(cur, y0, z - 0.14f, gap[0], y1, z + 0.14f, Surface.SIDING, r, g, b)
                if (gap[2] > y0) addSurfBox(gap[0], y0, z - 0.14f, gap[1], gap[2], z + 0.14f, Surface.SIDING, r, g, b)
                if (gap[3] < y1) addSurfBox(gap[0], gap[3], z - 0.14f, gap[1], y1, z + 0.14f, Surface.SIDING, r, g, b)
                // Crisp white wooden frame trim around openings
                addSurfBox(gap[0] - 0.06f, gap[2], z - 0.17f, gap[0] + 0.05f, gap[3], z + 0.17f, Surface.PLAIN, 0.90f, 0.90f, 0.88f, collide = false)
                addSurfBox(gap[1] - 0.05f, gap[2], z - 0.17f, gap[1] + 0.06f, gap[3], z + 0.17f, Surface.PLAIN, 0.90f, 0.90f, 0.88f, collide = false)
                addSurfBox(gap[0] - 0.06f, gap[3] - 0.06f, z - 0.18f, gap[1] + 0.06f, gap[3] + 0.06f, z + 0.18f, Surface.PLAIN, 0.90f, 0.90f, 0.88f, collide = false)
                if (gap[2] > y0 + 0.1f) {
                    addSurfBox(gap[0] - 0.08f, gap[2] - 0.06f, z - 0.20f, gap[1] + 0.08f, gap[2] + 0.04f, z + 0.20f, Surface.PLAIN, 0.92f, 0.92f, 0.90f, collide = false)
                }
                cur = gap[1]
            }
            if (cur < x1) addSurfBox(cur, y0, z - 0.14f, x1, y1, z + 0.14f, Surface.SIDING, r, g, b)
        }

        fun sidingWallZ(z0: Float, z1: Float, x: Float, y0: Float, y1: Float, r: Float, g: Float, b: Float, vararg gaps: FloatArray) {
            var cur = z0
            for (gap in gaps.sortedBy { it[0] }) {
                if (gap[0] > cur) addSurfBox(x - 0.14f, y0, cur, x + 0.14f, y1, gap[0], Surface.SIDING, r, g, b)
                if (gap[2] > y0) addSurfBox(x - 0.14f, y0, gap[0], x + 0.14f, gap[2], gap[1], Surface.SIDING, r, g, b)
                if (gap[3] < y1) addSurfBox(x - 0.14f, gap[3], gap[0], x + 0.14f, y1, gap[1], Surface.SIDING, r, g, b)
                addSurfBox(x - 0.17f, gap[2], gap[0] - 0.06f, x + 0.17f, gap[3], gap[0] + 0.05f, Surface.PLAIN, 0.90f, 0.90f, 0.88f, collide = false)
                addSurfBox(x - 0.17f, gap[2], gap[1] - 0.05f, x + 0.17f, gap[3], gap[1] + 0.06f, Surface.PLAIN, 0.90f, 0.90f, 0.88f, collide = false)
                addSurfBox(x - 0.18f, gap[3] - 0.06f, gap[0] - 0.06f, x + 0.18f, gap[3] + 0.06f, gap[1] + 0.06f, Surface.PLAIN, 0.90f, 0.90f, 0.88f, collide = false)
                if (gap[2] > y0 + 0.1f) {
                    addSurfBox(x - 0.20f, gap[2] - 0.06f, gap[0] - 0.08f, x + 0.20f, gap[2] + 0.04f, gap[1] + 0.08f, Surface.PLAIN, 0.92f, 0.92f, 0.90f, collide = false)
                }
                cur = gap[1]
            }
            if (cur < z1) addSurfBox(x - 0.14f, y0, cur, x + 0.14f, y1, z1, Surface.SIDING, r, g, b)
        }

        // Build a complete 2-story 1950s Nuketown house!
        // isNorth = true -> Green House (Z: -16..-8, faces +Z, Garage on West X: -7.5..-2.5, Main house X: -2.5..+7.5)
        // isNorth = false -> Yellow House (Z: +8..+16, faces -Z, Garage on East X: +2.5..+7.5, Main house X: -7.5..+2.5)
        fun buildNuketownHouse(
            isNorth: Boolean,
            sr: Float, sg: Float, sb: Float,
            roofR: Float, roofG: Float, roofB: Float,
            brickR: Float, brickG: Float, brickB: Float
        ) {
            val zFront = if (isNorth) -8.0f else 8.0f
            val zBack = if (isNorth) -16.0f else 16.0f
            val zMin = min(zFront, zBack)
            val zMax = max(zFront, zBack)
            val zMid = (zMin + zMax) * 0.5f

            val xGar0 = if (isNorth) -7.5f else 2.5f
            val xGar1 = if (isNorth) -2.5f else 7.5f
            val xMain0 = if (isNorth) -2.5f else -7.5f
            val xMain1 = if (isNorth) 7.5f else 2.5f
            val xGarOuter = if (isNorth) -7.5f else 7.5f
            val xMainOuter = if (isNorth) 7.5f else -7.5f
            val xDivider = if (isNorth) -2.5f else 2.5f
            val dir = if (isNorth) 1f else -1f // +1 points toward street for North house, -1 for South house

            // Brick foundation trim around exterior base
            addSurfBox(-7.62f, 0f, zMin - 0.16f, 7.62f, 0.42f, zMin + 0.16f, Surface.BRICK, brickR, brickG, brickB, collide = false)
            addSurfBox(-7.62f, 0f, zMax - 0.16f, 7.62f, 0.42f, zMax + 0.16f, Surface.BRICK, brickR, brickG, brickB, collide = false)
            addSurfBox(-7.62f, 0f, zMin, -7.38f, 0.42f, zMax, Surface.BRICK, brickR, brickG, brickB, collide = false)
            addSurfBox(7.38f, 0f, zMin, 7.62f, 0.42f, zMax, Surface.BRICK, brickR, brickG, brickB, collide = false)

            // Interior ground floors: Concrete in Garage, Checkered 1950s tile in Kitchen (back half), Hardwood in Living Room (front half)
            addSurfBox(xGar0 + 0.1f, 0f, zMin + 0.1f, xGar1 - 0.1f, 0.045f, zMax - 0.1f, Surface.CONCRETE_SLAB, 0.48f, 0.48f, 0.46f, collide = false)
            if (isNorth) {
                addSurfBox(xMain0 + 0.1f, 0f, zMin + 0.1f, xMain1 - 0.1f, 0.045f, zMid, Surface.CHECKER_TILE, 0.80f, 0.80f, 0.78f, collide = false)
                addSurfBox(xMain0 + 0.1f, 0f, zMid, xMain1 - 0.1f, 0.045f, zMax - 0.1f, Surface.WOOD, 0.56f, 0.39f, 0.24f, collide = false)
            } else {
                addSurfBox(xMain0 + 0.1f, 0f, zMid, xMain1 - 0.1f, 0.045f, zMax - 0.1f, Surface.CHECKER_TILE, 0.80f, 0.80f, 0.78f, collide = false)
                addSurfBox(xMain0 + 0.1f, 0f, zMin + 0.1f, xMain1 - 0.1f, 0.045f, zMid, Surface.WOOD, 0.56f, 0.39f, 0.24f, collide = false)
            }

            // Ground floor Front Wall (wide open Garage bay + Front Door + Large Bay Window)
            val garDoor0 = xGar0 + 0.7f; val garDoor1 = xGar1 - 0.7f
            val frontDoor0 = if (isNorth) 0.4f else -2.2f
            val frontDoor1 = if (isNorth) 2.2f else -0.4f
            val frontWin0 = if (isNorth) 3.4f else -6.2f
            val frontWin1 = if (isNorth) 6.2f else -3.4f
            sidingWallX(
                -7.5f, 7.5f, zFront, 0f, 3.0f, sr, sg, sb,
                floatArrayOf(garDoor0, garDoor1, 0f, 2.55f),
                floatArrayOf(frontDoor0, frontDoor1, 0f, 2.45f),
                floatArrayOf(frontWin0, frontWin1, 1.0f, 2.35f)
            )
            // Ground floor Back Wall (Garage back door + Kitchen back door + Back window)
            val garBack0 = xGar0 + 1.5f; val garBack1 = xGar1 - 1.5f
            val backDoor0 = if (isNorth) 0.5f else -2.3f
            val backDoor1 = if (isNorth) 2.3f else -0.5f
            val backWin0 = if (isNorth) 3.8f else -6.2f
            val backWin1 = if (isNorth) 6.2f else -3.8f
            sidingWallX(
                -7.5f, 7.5f, zBack, 0f, 3.0f, sr, sg, sb,
                floatArrayOf(garBack0, garBack1, 0f, 2.4f),
                floatArrayOf(backDoor0, backDoor1, 0f, 2.45f),
                floatArrayOf(backWin0, backWin1, 1.0f, 2.3f)
            )
            // Ground floor Side Walls (Garage outer wall + Main outer wall with side window)
            sidingWallZ(zMin, zMax, xGarOuter, 0f, 3.0f, sr, sg, sb, floatArrayOf(zMid - 0.9f, zMid + 0.9f, 1.15f, 2.25f))
            sidingWallZ(zMin, zMax, xMainOuter, 0f, 3.0f, sr, sg, sb, floatArrayOf(zMid - 1.1f, zMid + 1.1f, 1.0f, 2.3f))
            // Interior wall between Garage and Main House (with wide interior connecting doorway)
            sidingWallZ(zMin, zMax, xDivider, 0f, 3.0f, 0.86f, 0.84f, 0.78f, floatArrayOf(zMid - 1.0f, zMid + 1.0f, 0f, 2.4f))

            // Garage flat roof over the 1-story garage wing (Y: 3.0..3.3) with crisp white fascia
            addSurfBox(xGar0 - 0.35f, 2.95f, zMin - 0.35f, xGar1 + 0.1f, 3.30f, zMax + 0.35f, Surface.ROOF_SHINGLE, roofR, roofG, roofB)
            addSurfBox(xGar0 - 0.40f, 2.95f, zMin - 0.40f, xGar1 + 0.12f, 3.12f, zMax + 0.40f, Surface.PLAIN, 0.92f, 0.92f, 0.90f, collide = false)

            // Front Porch overhang & white columns
            val porchZ0 = if (isNorth) zFront else zFront - 1.5f
            val porchZ1 = if (isNorth) zFront + 1.5f else zFront
            val px0 = if (isNorth) -0.1f else -2.7f
            val px1 = if (isNorth) 2.7f else 0.1f
            addSurfBox(px0, 0f, porchZ0, px1, 0.12f, porchZ1, Surface.CONCRETE_SLAB, 0.64f, 0.63f, 0.60f, collide = false)
            addSurfBox(px0 - 0.1f, 2.75f, porchZ0, px1 + 0.1f, 2.96f, porchZ1, Surface.PLAIN, 0.90f, 0.90f, 0.88f, collide = false)
            val colZ = if (isNorth) porchZ1 - 0.18f else porchZ0 + 0.18f
            addSurfBox(px0 + 0.08f, 0.12f, colZ - 0.09f, px0 + 0.26f, 2.76f, colZ + 0.09f, Surface.PLAIN, 0.92f, 0.92f, 0.90f, collide = false)
            addSurfBox(px1 - 0.26f, 0.12f, colZ - 0.09f, px1 - 0.08f, 2.76f, colZ + 0.09f, Surface.PLAIN, 0.92f, 0.92f, 0.90f, collide = false)

            // INDOOR WOODEN STAIRCASE (smoothly rises from Y=0.0 to Y=3.0 into 2nd floor!)
            val stX0 = if (isNorth) -2.25f else 0.45f
            val stX1 = if (isNorth) -0.45f else 2.25f
            if (isNorth) {
                // Starts near back (-14.8) at Y=0, climbs toward front (-9.2) to Y=3.0
                addWalkableRamp(Ramp(stX0, stX1, -14.8f, -9.2f, 0f, 3.0f, 1), 0f, 0.54f, 0.38f, 0.22f, Surface.WOOD)
            } else {
                // Starts near back (+14.8) at Y=0, climbs toward front (+9.2) to Y=3.0
                addWalkableRamp(Ramp(stX0, stX1, 9.2f, 14.8f, 3.0f, 0f, 1), 0f, 0.54f, 0.38f, 0.22f, Surface.WOOD)
            }

            // SECOND FLOOR SLAB (Main house footprint X: xMain0..xMain1, with stairwell cutout!)
            val floorY0 = 2.82f; val floorY1 = 3.0f
            if (isNorth) {
                // Right side of stairwell (X: -0.45..7.5, full Z: -16..-8)
                addSurfBox(-0.45f, floorY0, zMin, 7.5f, floorY1, zMax, Surface.WOOD, 0.52f, 0.37f, 0.23f, tag = "floor")
                // Front landing at top of stairs (X: -2.5..-0.45, Z: -9.2..-8.0)
                addSurfBox(-2.5f, floorY0, -9.2f, -0.45f, floorY1, -8.0f, Surface.WOOD, 0.52f, 0.37f, 0.23f, tag = "floor")
            } else {
                // Left side of stairwell (X: -7.5..+0.45, full Z: 8..16)
                addSurfBox(-7.5f, floorY0, zMin, 0.45f, floorY1, zMax, Surface.WOOD, 0.52f, 0.37f, 0.23f, tag = "floor")
                // Front landing at top of stairs (X: 0.45..2.5, Z: 8.0..9.2)
                addSurfBox(0.45f, floorY0, 8.0f, 2.5f, floorY1, 9.2f, Surface.WOOD, 0.52f, 0.37f, 0.23f, tag = "floor")
            }

            // SECOND FLOOR WALLS (Y: 3.0..5.7) — Iconic COD Sniper Bedroom!
            val snipe0 = if (isNorth) 1.4f else -5.2f
            val snipe1 = if (isNorth) 5.2f else -1.4f
            // Front 2nd-floor wall with wide iconic Sniper Window overlooking mid & opposite house!
            sidingWallX(xMain0, xMain1, zFront, 3.0f, 5.7f, sr, sg, sb, floatArrayOf(snipe0, snipe1, 3.95f, 5.25f))
            // Back 2nd-floor wall with open Balcony Doorway!
            val balcDoor0 = if (isNorth) 2.2f else -4.2f
            val balcDoor1 = if (isNorth) 4.2f else -2.2f
            sidingWallX(xMain0, xMain1, zBack, 3.0f, 5.7f, sr, sg, sb, floatArrayOf(balcDoor0, balcDoor1, 3.0f, 5.25f))
            // 2nd floor side walls
            sidingWallZ(zMin, zMax, xDivider, 3.0f, 5.7f, sr, sg, sb)
            sidingWallZ(zMin, zMax, xMainOuter, 3.0f, 5.7f, sr, sg, sb, floatArrayOf(zMid - 0.9f, zMid + 0.9f, 4.0f, 5.15f))

            // SECOND FLOOR REAR BALCONY OVERLOOKING BACKYARD (jump down directly into spawn!)
            val bZ0 = if (isNorth) zBack - 2.0f else zBack
            val bZ1 = if (isNorth) zBack else zBack + 2.0f
            val bX0 = if (isNorth) 1.0f else -6.4f
            val bX1 = if (isNorth) 6.4f else -1.0f
            addSurfBox(bX0, 2.82f, bZ0, bX1, 3.0f, bZ1, Surface.WOOD, 0.56f, 0.42f, 0.28f, tag = "floor")
            // White wooden balcony railings (low enough to shoot & jump over, open on one side)
            val railZ = if (isNorth) bZ0 + 0.08f else bZ1 - 0.08f
            addSurfBox(bX0, 3.0f, railZ - 0.07f, bX1, 3.95f, railZ + 0.07f, Surface.PLAIN, 0.90f, 0.90f, 0.87f, collide = true)
            // Balcony support posts down to backyard
            addSurfBox(bX0 + 0.08f, 0f, railZ - 0.09f, bX0 + 0.26f, 2.84f, railZ + 0.09f, Surface.PLAIN, 0.88f, 0.88f, 0.85f, collide = false)
            addSurfBox(bX1 - 0.26f, 0f, railZ - 0.09f, bX1 - 0.08f, 2.84f, railZ + 0.09f, Surface.PLAIN, 0.88f, 0.88f, 0.85f, collide = false)

            // PITCHED GABLED ASPHALT-SHINGLE ROOF + RED BRICK CHIMNEY
            batch.surface = Surface.ROOF_SHINGLE
            batch.addGableRoof(
                xMain0 - 0.45f, zMin - 0.45f, xMain1 + 0.45f, zMax + 0.45f,
                5.70f, 7.55f, roofR, roofG, roofB,
                sr, sg, sb
            )
            batch.surface = Surface.PLAIN
            // White eave fascia boards
            addSurfBox(xMain0 - 0.48f, 5.58f, zMin - 0.48f, xMain1 + 0.48f, 5.74f, zMin - 0.34f, Surface.PLAIN, 0.92f, 0.92f, 0.90f, collide = false)
            addSurfBox(xMain0 - 0.48f, 5.58f, zMax + 0.34f, xMain1 + 0.48f, 5.74f, zMax + 0.48f, Surface.PLAIN, 0.92f, 0.92f, 0.90f, collide = false)
            // Classic Red Brick Chimney on outer wall (iconic Nuketown chimney!)
            val chimX0 = if (isNorth) xMainOuter - 0.2f else xMainOuter - 0.7f
            val chimX1 = if (isNorth) xMainOuter + 0.7f else xMainOuter + 0.2f
            addSurfBox(chimX0, 0f, zMid + 1.4f, chimX1, 8.2f, zMid + 2.5f, Surface.BRICK, 0.56f, 0.24f, 0.18f, collide = true)

            // Corner white vertical trim boards on house exterior
            for (cx in floatArrayOf(-7.52f, 7.52f)) {
                for (cz in floatArrayOf(zMin, zMax)) {
                    val hTop = if ((isNorth && cx < 0f) || (!isNorth && cx > 0f)) 3.0f else 5.7f
                    addSurfBox(cx - 0.16f, 0.42f, cz - 0.16f, cx + 0.16f, hTop, cz + 0.16f, Surface.PLAIN, 0.92f, 0.92f, 0.90f, collide = false)
                }
            }

            // INTERIOR 1950s PROPS (Kitchen counter, pastel fridge, living room sofa & retro TV, 2nd floor bed)
            val kZ0 = if (isNorth) zMin + 0.25f else zMax - 1.15f
            val kZ1 = if (isNorth) zMin + 1.15f else zMax - 0.25f
            val kX0 = if (isNorth) 3.6f else -6.4f
            val kX1 = if (isNorth) 6.4f else -3.6f
            // Kitchen counter + pastel mint/cream 1950s fridge
            addSurfBox(kX0, 0.04f, kZ0, kX1, 0.92f, kZ1, Surface.WOOD, 0.78f, 0.74f, 0.66f, collide = true)
            val frX0 = if (isNorth) 6.45f else -7.35f
            val frX1 = if (isNorth) 7.35f else -6.45f
            addSurfBox(frX0, 0.04f, kZ0, frX1, 1.85f, kZ1, Surface.VEHICLE_PAINT, 0.76f, 0.88f, 0.84f, collide = true)
            // Living room retro console TV by outer wall
            val tvX0 = if (isNorth) 6.55f else -7.30f
            val tvX1 = if (isNorth) 7.30f else -6.55f
            addSurfBox(tvX0, 0.04f, zFront - dir * 1.9f - 0.45f, tvX1, 0.88f, zFront - dir * 1.9f + 0.45f, Surface.WOOD, 0.40f, 0.26f, 0.16f, collide = true)
            // 2nd floor bedroom bed (against side wall away from sniper window)
            val bedX0 = if (isNorth) 5.5f else -7.2f
            val bedX1 = if (isNorth) 7.2f else -5.5f
            addSurfBox(bedX0, 3.0f, zMid - 1.2f, bedX1, 3.62f, zMid + 0.9f, Surface.PLAIN, 0.72f, 0.28f, 0.26f, collide = true)
        }

        // NORTH HOUSE: 1950s Mint / Turquoise Green House
        buildNuketownHouse(
            isNorth = true,
            sr = 0.36f, sg = 0.60f, sb = 0.52f,
            roofR = 0.24f, roofG = 0.22f, roofB = 0.21f,
            brickR = 0.56f, brickG = 0.28f, brickB = 0.22f
        )

        // SOUTH HOUSE: 1950s Mustard / Warm Yellow House
        buildNuketownHouse(
            isNorth = false,
            sr = 0.82f, sg = 0.68f, sb = 0.26f,
            roofR = 0.32f, roofG = 0.26f, roofB = 0.22f,
            brickR = 0.66f, brickG = 0.54f, brickB = 0.40f
        )

        // 5. ICONIC WALKABLE YELLOW SCHOOL BUS (Center-West of street: X -9.5..-1.2, Z -1.55..+1.35)
        run {
            val bx0 = -9.5f; val bx1 = -1.2f
            val bz0 = -1.55f; val bz1 = 1.35f
            val hoodX0 = -11.1f
            // Bus chassis floor (walkable at Y=0.45 with smooth step-up!)
            addSurfBox(bx0, 0.25f, bz0, bx1, 0.46f, bz1, Surface.STEEL_DECK, 0.22f, 0.22f, 0.23f, collide = true, tag = "floor")
            // Front engine hood & chrome grille (facing West -X)
            addSurfBox(hoodX0, 0.32f, bz0 + 0.25f, bx0, 1.55f, bz1 - 0.25f, Surface.VEHICLE_PAINT, 0.88f, 0.66f, 0.08f, collide = true)
            addSurfBox(hoodX0 - 0.06f, 0.45f, bz0 + 0.45f, hoodX0 + 0.02f, 1.35f, bz1 - 0.45f, Surface.STEEL_DECK, 0.72f, 0.74f, 0.76f, collide = false)
            // Chrome front & rear bumpers
            addSurfBox(hoodX0 - 0.18f, 0.26f, bz0 + 0.08f, hoodX0, 0.50f, bz1 - 0.08f, Surface.STEEL_DECK, 0.68f, 0.70f, 0.72f, collide = false)
            addSurfBox(bx1, 0.26f, bz0 + 0.08f, bx1 + 0.16f, 0.50f, bz1 - 0.08f, Surface.STEEL_DECK, 0.68f, 0.70f, 0.72f, collide = false)
            // Lower yellow bus body sides (leaving wide front & rear walkable doorways!)
            // North side (-Z): solid middle from -7.6 to -2.8, open doorways at ends (-9.5..-7.6 and -2.8..-1.2)
            addSurfBox(-7.6f, 0.46f, bz0, -2.8f, 1.52f, bz0 + 0.16f, Surface.VEHICLE_PAINT, 0.88f, 0.66f, 0.08f, collide = true)
            // South side (+Z): solid middle from -7.6 to -2.8, open doorways at ends
            addSurfBox(-7.6f, 0.46f, bz1 - 0.16f, -2.8f, 1.52f, bz1, Surface.VEHICLE_PAINT, 0.88f, 0.66f, 0.08f, collide = true)
            // Black iconic school-bus rub-rails along both sides
            addSurfBox(-7.62f, 0.85f, bz0 - 0.03f, -2.78f, 0.98f, bz0 + 0.02f, Surface.PLAIN, 0.08f, 0.08f, 0.09f, collide = false)
            addSurfBox(-7.62f, 1.30f, bz0 - 0.03f, -2.78f, 1.43f, bz0 + 0.02f, Surface.PLAIN, 0.08f, 0.08f, 0.09f, collide = false)
            addSurfBox(-7.62f, 0.85f, bz1 - 0.02f, -2.78f, 0.98f, bz1 + 0.03f, Surface.PLAIN, 0.08f, 0.08f, 0.09f, collide = false)
            addSurfBox(-7.62f, 1.30f, bz1 - 0.02f, -2.78f, 1.43f, bz1 + 0.03f, Surface.PLAIN, 0.08f, 0.08f, 0.09f, collide = false)
            // Front windshield bulkhead & rear bulkhead (with open shoot-through rear window)
            addSurfBox(bx0, 0.46f, bz0, bx0 + 0.18f, 1.55f, bz1, Surface.VEHICLE_PAINT, 0.88f, 0.66f, 0.08f, collide = true)
            addSurfBox(bx0, 1.55f, bz0 + 0.15f, bx0 + 0.12f, 2.45f, bz1 - 0.15f, Surface.GLASS, 0.12f, 0.22f, 0.30f, collide = true)
            addSurfBox(bx1 - 0.18f, 0.46f, bz0, bx1, 1.52f, bz1, Surface.VEHICLE_PAINT, 0.88f, 0.66f, 0.08f, collide = true)
            // Window pillars along bus sides (leaving open shootable window bays!)
            for (px in floatArrayOf(-9.45f, -7.55f, -5.2f, -2.85f, -1.25f)) {
                addSurfBox(px - 0.09f, 1.50f, bz0, px + 0.09f, 2.55f, bz0 + 0.16f, Surface.VEHICLE_PAINT, 0.86f, 0.64f, 0.08f, collide = false)
                addSurfBox(px - 0.09f, 1.50f, bz1 - 0.16f, px + 0.09f, 2.55f, bz1, Surface.VEHICLE_PAINT, 0.86f, 0.64f, 0.08f, collide = false)
            }
            // Bus roof (iconic white/cream top with yellow upper fascia & emergency roof hatch)
            addSurfBox(bx0, 2.52f, bz0, bx1, 2.74f, bz1, Surface.VEHICLE_PAINT, 0.88f, 0.66f, 0.08f, collide = true)
            addSurfBox(bx0 + 0.15f, 2.74f, bz0 + 0.15f, bx1 - 0.15f, 2.86f, bz1 - 0.15f, Surface.PLAIN, 0.90f, 0.89f, 0.85f, collide = false)
            addSurfBox(-5.8f, 2.86f, -0.45f, -4.6f, 2.98f, 0.25f, Surface.PLAIN, 0.82f, 0.82f, 0.80f, collide = false)
            // Round black tires (4 wheels)
            batch.surface = Surface.PLAIN
            for (wx in floatArrayOf(-9.9f, -2.6f)) {
                batch.addWheelZ(wx, 0.45f, bz0 - 0.04f, 0.45f, 0.16f)
                batch.addWheelZ(wx, 0.45f, bz1 + 0.04f, 0.45f, 0.16f)
            }
        }

        // 6. ICONIC 1950s RED & WHITE MOVING TRUCK (Center-East of street: X +1.8..+10.4, Z -1.35..+1.55)
        run {
            val cabX0 = 1.8f; val cabX1 = 4.0f
            val trX0 = 4.1f; val trX1 = 10.4f
            val tz0 = -1.35f; val tz1 = 1.55f
            // 1950s Red Peterbilt COE Truck Cab (glossy red enamel + tinted windshield + chrome grille)
            addSurfBox(cabX0, 0.35f, tz0 + 0.10f, cabX1, 2.48f, tz1 - 0.10f, Surface.VEHICLE_PAINT, 0.72f, 0.13f, 0.11f, collide = true)
            addSurfBox(cabX0 - 0.04f, 1.48f, tz0 + 0.28f, cabX0 + 0.08f, 2.24f, tz1 - 0.28f, Surface.GLASS, 0.12f, 0.20f, 0.28f, collide = false)
            addSurfBox(cabX0 - 0.06f, 0.55f, tz0 + 0.45f, cabX0 + 0.02f, 1.25f, tz1 - 0.45f, Surface.STEEL_DECK, 0.76f, 0.78f, 0.80f, collide = false)
            addSurfBox(cabX0 - 0.16f, 0.30f, tz0 + 0.06f, cabX0, 0.52f, tz1 - 0.06f, Surface.STEEL_DECK, 0.70f, 0.72f, 0.74f, collide = false)
            // Walkable Open White/Cream Moving Trailer (floor at Y=0.55, rear ramp up into trailer!)
            addSurfBox(trX0, 0.35f, tz0, trX1, 0.56f, tz1, Surface.WOOD, 0.62f, 0.48f, 0.32f, collide = true, tag = "floor")
            addWalkableRamp(Ramp(trX1, trX1 + 1.6f, tz0 + 0.25f, tz1 - 0.25f, 0.56f, 0f, 0), 0f, 0.52f, 0.52f, 0.50f, Surface.STEEL_DECK)
            // Front wall & roof of trailer + side walls with iconic wide open side-door cutout on North/South!
            addSurfBox(trX0, 0.56f, tz0, trX0 + 0.18f, 2.85f, tz1, Surface.VEHICLE_PAINT, 0.88f, 0.86f, 0.82f, collide = true)
            addSurfBox(trX0, 2.75f, tz0, trX1, 2.95f, tz1, Surface.VEHICLE_PAINT, 0.88f, 0.86f, 0.82f, collide = true)
            // North trailer wall (closed front half, open back half for shooting/exiting)
            addSurfBox(trX0, 0.56f, tz0, trX0 + 3.4f, 2.75f, tz0 + 0.15f, Surface.VEHICLE_PAINT, 0.88f, 0.86f, 0.82f, collide = true)
            // South trailer wall (closed back half, open front half)
            addSurfBox(trX0 + 2.8f, 0.56f, tz1 - 0.15f, trX1, 2.75f, tz1, Surface.VEHICLE_PAINT, 0.88f, 0.86f, 0.82f, collide = true)
            // Red accent stripe along trailer sides
            addSurfBox(trX0, 1.35f, tz0 - 0.02f, trX0 + 3.4f, 1.56f, tz0 + 0.02f, Surface.VEHICLE_PAINT, 0.72f, 0.13f, 0.11f, collide = false)
            addSurfBox(trX0 + 2.8f, 1.35f, tz1 - 0.02f, trX1, 1.56f, tz1 + 0.02f, Surface.VEHICLE_PAINT, 0.72f, 0.13f, 0.11f, collide = false)
            // Moving boxes inside trailer for tactical cover
            addSurfBox(trX0 + 0.4f, 0.56f, tz0 + 0.35f, trX0 + 1.5f, 1.55f, tz0 + 1.35f, Surface.WOOD, 0.68f, 0.52f, 0.32f, collide = true)
            // Truck wheels
            batch.surface = Surface.PLAIN
            for (wx in floatArrayOf(2.8f, 8.6f, 9.5f)) {
                batch.addWheelZ(wx, 0.46f, tz0 - 0.04f, 0.46f, 0.16f)
                batch.addWheelZ(wx, 0.46f, tz1 + 0.04f, 0.46f, 0.16f)
            }
        }

        // 7. MILITARY OLIVE-DRAB JEEP (West-mid cover in front of Bus: X -15.4..-12.0, Z -2.8..-0.8)
        run {
            val jx0 = -15.4f; val jx1 = -12.0f; val jz0 = -2.8f; val jz1 = -0.8f
            addSurfBox(jx0, 0.32f, jz0, jx1, 1.18f, jz1, Surface.VEHICLE_PAINT, 0.28f, 0.34f, 0.22f, collide = true)
            addSurfBox(jx0 + 1.1f, 1.18f, jz0 + 0.12f, jx0 + 1.35f, 1.78f, jz1 - 0.12f, Surface.GLASS, 0.14f, 0.22f, 0.26f, collide = true)
            addSurfBox(jx0 + 1.35f, 1.18f, jz0 + 0.08f, jx1 - 0.1f, 1.38f, jz1 - 0.08f, Surface.PLAIN, 0.24f, 0.28f, 0.20f, collide = false)
            batch.surface = Surface.PLAIN
            for (wx in floatArrayOf(jx0 + 0.65f, jx1 - 0.65f)) {
                batch.addWheelZ(wx, 0.36f, jz0 - 0.04f, 0.36f, 0.13f)
                batch.addWheelZ(wx, 0.36f, jz1 + 0.04f, 0.36f, 0.13f)
            }
        }

        // 8. 1950s CLASSIC TURQUOISE SEDAN (West cul-de-sac in front of Pink House: X -21.2..-17.0, Z +1.0..+3.1)
        run {
            val cx0 = -21.2f; val cx1 = -17.0f; val cz0 = 1.0f; val cz1 = 3.1f
            addSurfBox(cx0, 0.28f, cz0, cx1, 1.02f, cz1, Surface.VEHICLE_PAINT, 0.26f, 0.62f, 0.64f, collide = true)
            addSurfBox(cx0 + 1.0f, 1.02f, cz0 + 0.14f, cx1 - 1.1f, 1.58f, cz1 - 0.14f, Surface.VEHICLE_PAINT, 0.88f, 0.87f, 0.84f, collide = true)
            addSurfBox(cx0 + 1.08f, 1.06f, cz0 + 0.10f, cx1 - 1.18f, 1.50f, cz1 - 0.10f, Surface.GLASS, 0.14f, 0.24f, 0.32f, collide = false)
            batch.surface = Surface.PLAIN
            for (wx in floatArrayOf(cx0 + 0.85f, cx1 - 0.85f)) {
                batch.addWheelZ(wx, 0.34f, cz0 - 0.03f, 0.34f, 0.12f)
                batch.addWheelZ(wx, 0.34f, cz1 + 0.03f, 0.34f, 0.12f)
            }
        }

        // 9. "WELCOME TO NUKETOWN" BILLBOARD SIGN + POPULATION COUNTER & DOOMSDAY CLOCK (East lawn)
        run {
            val sx0 = 13.0f; val sx1 = 16.4f; val sz = -6.6f
            // Twin timber posts
            addSurfBox(sx0 + 0.3f, 0f, sz - 0.12f, sx0 + 0.52f, 3.3f, sz + 0.12f, Surface.WOOD, 0.44f, 0.32f, 0.20f, collide = true)
            addSurfBox(sx1 - 0.52f, 0f, sz - 0.12f, sx1 - 0.3f, 3.3f, sz + 0.12f, Surface.WOOD, 0.44f, 0.32f, 0.20f, collide = true)
            // Retro 1950s pastel-blue & cream signboard
            addSurfBox(sx0, 1.35f, sz - 0.16f, sx1, 3.15f, sz + 0.16f, Surface.PLAIN, 0.28f, 0.58f, 0.76f, collide = true)
            addSurfBox(sx0 + 0.14f, 1.50f, sz - 0.19f, sx1 - 0.14f, 2.95f, sz + 0.19f, Surface.PLAIN, 0.92f, 0.90f, 0.84f, collide = false)
            // Red-and-gold retro top crest
            addSurfBox(sx0 + 0.35f, 3.15f, sz - 0.14f, sx1 - 0.35f, 3.55f, sz + 0.14f, Surface.VEHICLE_PAINT, 0.78f, 0.18f, 0.15f, collide = false)
            // Population Counter dark flip-digit plaque at bottom of sign
            addSurfBox(sx0 + 0.9f, 1.58f, sz - 0.22f, sx1 - 0.9f, 2.02f, sz + 0.22f, Surface.PLAIN, 0.12f, 0.13f, 0.15f, collide = false)
            // Brick planter box at base of sign
            addSurfBox(sx0 - 0.2f, 0f, sz - 0.55f, sx1 + 0.2f, 0.48f, sz + 0.55f, Surface.BRICK, 0.58f, 0.28f, 0.22f, collide = true)
        }

        // 10. EAST ROADBLOCK BARRICADE (Closing the East street vista)
        for (i in 0..2) {
            val bz = -3.4f + i * 3.4f
            addSurfBox(21.5f, 0f, bz - 1.2f, 22.3f, 1.15f, bz + 1.2f, Surface.CONCRETE_SLAB, 0.62f, 0.61f, 0.58f, collide = true)
            addSurfBox(21.45f, 0.75f, bz - 1.22f, 22.35f, 1.08f, bz + 1.22f, Surface.PLAIN, 0.86f, 0.66f, 0.10f, collide = false)
        }
        // Wooden test-site sawhorse barricade behind
        addSurfBox(24.1f, 0f, -5.0f, 24.7f, 1.35f, 5.0f, Surface.WOOD, 0.78f, 0.62f, 0.16f, collide = true)

        // 11. BACKYARD LANDMARKS (1:1 COD Nuketown Spawns!)
        // NORTH BACKYARD (Green House Spawn): Concrete Fallout Shelter / Bunker Hatch + Garden Bed
        addSurfBox(-13.2f, 0f, -23.0f, -8.8f, 0.95f, -19.2f, Surface.CONCRETE_SLAB, 0.52f, 0.52f, 0.50f, collide = true)
        addSurfBox(-12.4f, 0.95f, -22.2f, -9.6f, 1.15f, -20.0f, Surface.STEEL_DECK, 0.34f, 0.38f, 0.36f, collide = true)
        // North backyard wooden garden bed & green bushes
        addSurfBox(8.5f, 0f, -22.5f, 14.5f, 0.42f, -19.5f, Surface.WOOD, 0.48f, 0.34f, 0.22f, collide = true)
        addSurfBox(8.7f, 0.42f, -22.3f, 14.3f, 0.95f, -19.7f, Surface.GRASS, 0.20f, 0.46f, 0.16f, collide = false)

        // SOUTH BACKYARD (Yellow House Spawn): Wooden Tool Shed + 1950s Red/White Swing Set + Picnic Table
        run {
            // Wooden Tool Shed (X: +8.8..+12.8, Z: +19.2..+22.8, open door facing -Z)
            val shX0 = 8.8f; val shX1 = 12.8f; val shZ0 = 19.2f; val shZ1 = 22.8f
            addSurfBox(shX0, 0f, shZ1 - 0.16f, shX1, 2.3f, shZ1, Surface.WOOD, 0.58f, 0.44f, 0.28f, collide = true)
            addSurfBox(shX0, 0f, shZ0, shX0 + 0.16f, 2.3f, shZ1, Surface.WOOD, 0.58f, 0.44f, 0.28f, collide = true)
            addSurfBox(shX1 - 0.16f, 0f, shZ0, shX1, 2.3f, shZ1, Surface.WOOD, 0.58f, 0.44f, 0.28f, collide = true)
            addSurfBox(shX0, 0f, shZ0, shX0 + 1.2f, 2.3f, shZ0 + 0.16f, Surface.WOOD, 0.58f, 0.44f, 0.28f, collide = true)
            addSurfBox(shX1 - 1.2f, 0f, shZ0, shX1, 2.3f, shZ0 + 0.16f, Surface.WOOD, 0.58f, 0.44f, 0.28f, collide = true)
            batch.surface = Surface.ROOF_SHINGLE
            batch.addGableRoof(shX0 - 0.2f, shZ0 - 0.2f, shX1 + 0.2f, shZ1 + 0.2f, 2.3f, 3.05f, 0.30f, 0.25f, 0.22f, 0.56f, 0.42f, 0.26f)
            batch.surface = Surface.PLAIN
        }
        // 1950s Backyard Swing Set (X: -12.5..-8.5, Z: +20.2..+21.4)
        addSurfBox(-12.5f, 0f, 20.2f, -12.32f, 2.5f, 20.38f, Surface.VEHICLE_PAINT, 0.78f, 0.18f, 0.16f, collide = true)
        addSurfBox(-12.5f, 0f, 21.2f, -12.32f, 2.5f, 21.38f, Surface.VEHICLE_PAINT, 0.78f, 0.18f, 0.16f, collide = true)
        addSurfBox(-8.68f, 0f, 20.2f, -8.5f, 2.5f, 20.38f, Surface.VEHICLE_PAINT, 0.78f, 0.18f, 0.16f, collide = true)
        addSurfBox(-8.68f, 0f, 21.2f, -8.5f, 2.5f, 21.38f, Surface.VEHICLE_PAINT, 0.78f, 0.18f, 0.16f, collide = true)
        addSurfBox(-12.55f, 2.42f, 20.72f, -8.45f, 2.58f, 20.88f, Surface.PLAIN, 0.90f, 0.90f, 0.88f, collide = false)
        // Backyard wooden picnic table (South yard center)
        addSurfBox(-1.6f, 0f, 19.8f, 1.6f, 0.78f, 20.9f, Surface.WOOD, 0.60f, 0.44f, 0.28f, collide = true)

        // 12. 1950s NUCLEAR TEST MANNEQUINS (Iconic Nuketown props!)
        fun addMannequin(mx: Float, my: Float, mz: Float, shirtR: Float, shirtG: Float, shirtB: Float) {
            batch.surface = Surface.PLAIN
            // Base stand
            batch.addBox(mx - 0.22f, my, mz - 0.22f, mx + 0.22f, my + 0.05f, mz + 0.22f, 0.35f, 0.35f, 0.35f)
            // Legs
            batch.addCylinderY(mx - 0.10f, my + 0.05f, my + 0.82f, mz, 0.07f, 0.22f, 0.26f, 0.34f, 8)
            batch.addCylinderY(mx + 0.10f, my + 0.05f, my + 0.82f, mz, 0.07f, 0.22f, 0.26f, 0.34f, 8)
            // Torso (1950s pastel outfit)
            batch.addBox(mx - 0.20f, my + 0.82f, mz - 0.11f, mx + 0.20f, my + 1.40f, mz + 0.11f, shirtR, shirtG, shirtB)
            // Arms
            batch.addCylinderY(mx - 0.25f, my + 0.86f, my + 1.36f, mz, 0.05f, 0.84f, 0.75f, 0.66f, 6)
            batch.addCylinderY(mx + 0.25f, my + 0.86f, my + 1.36f, mz, 0.05f, 0.84f, 0.75f, 0.66f, 6)
            // Pale fiberglass mannequin head
            batch.addCylinderY(mx, my + 1.42f, my + 1.70f, mz, 0.11f, 0.86f, 0.78f, 0.70f, 8)
        }
        addMannequin(12.2f, 0f, -6.5f, 0.82f, 0.38f, 0.42f)   // By Welcome to Nuketown sign
        addMannequin(-1.2f, 0f, -6.4f, 0.34f, 0.56f, 0.76f)   // Green House front lawn
        addMannequin(1.2f, 0f, 6.4f, 0.76f, 0.58f, 0.28f)     // Yellow House front lawn
        addMannequin(-16.2f, 0f, -3.6f, 0.44f, 0.68f, 0.46f)  // Near Jeep
        addMannequin(3.2f, 0.05f, -10.8f, 0.72f, 0.42f, 0.62f)// Inside Green House living room
        addMannequin(-3.2f, 0.05f, 10.8f, 0.32f, 0.64f, 0.58f)// Inside Yellow House living room
        addMannequin(-4.5f, 0f, -20.5f, 0.80f, 0.48f, 0.30f)  // North backyard
        addMannequin(4.5f, 0f, 20.5f, 0.42f, 0.52f, 0.78f)    // South backyard

        // 13. OUTSIDE-THE-FENCE VISTA (Non-colliding: Iconic Pink House + Nevada Desert Mesas!)
        // Iconic Pastel-Pink House at West Cul-de-Sac Dead End (X: -35..-26.8, Z: -5.5..+5.5)
        addSurfBox(-35.0f, 0f, -5.5f, -26.8f, 4.4f, 5.5f, Surface.SIDING, 0.84f, 0.56f, 0.62f, collide = false)
        addSurfBox(-26.85f, 1.3f, -3.8f, -26.70f, 2.8f, -1.5f, Surface.GLASS, 0.14f, 0.22f, 0.30f, collide = false)
        addSurfBox(-26.85f, 1.3f, 1.5f, -26.70f, 2.8f, 3.8f, Surface.GLASS, 0.14f, 0.22f, 0.30f, collide = false)
        addSurfBox(-26.85f, 0f, -0.7f, -26.70f, 2.4f, 0.7f, Surface.WOOD, 0.90f, 0.90f, 0.88f, collide = false)
        batch.surface = Surface.ROOF_SHINGLE
        batch.addGableRoof(-35.5f, -6.0f, -26.3f, 6.0f, 4.4f, 6.5f, 0.34f, 0.28f, 0.26f, 0.84f, 0.56f, 0.62f)
        batch.surface = Surface.PLAIN
        // Distant neighboring 1950s test-site houses to the East & North-East
        addSurfBox(32f, 0f, -18f, 42f, 4.2f, -10f, Surface.SIDING, 0.64f, 0.72f, 0.78f, collide = false)
        batch.surface = Surface.ROOF_SHINGLE
        batch.addGableRoof(31.5f, -18.5f, 42.5f, -9.5f, 4.2f, 6.0f, 0.30f, 0.26f, 0.24f, 0.64f, 0.72f, 0.78f)
        addSurfBox(32f, 0f, 10f, 42f, 4.2f, 18f, Surface.SIDING, 0.78f, 0.70f, 0.56f, collide = false)
        batch.addGableRoof(31.5f, 9.5f, 42.5f, 18.5f, 4.2f, 6.0f, 0.32f, 0.26f, 0.22f, 0.78f, 0.70f, 0.56f)
        batch.surface = Surface.PLAIN
        // Distant Nevada Red-Rock Desert Hills / Mesas ringing the horizon
        addSurfBox(-66f, -1f, -66f, 66f, 11f, -52f, Surface.DIRT, 0.64f, 0.44f, 0.30f, collide = false)
        addSurfBox(-66f, -1f, 52f, 66f, 9.5f, 66f, Surface.DIRT, 0.62f, 0.43f, 0.29f, collide = false)
        addSurfBox(-66f, -1f, -52f, -52f, 12.5f, 52f, Surface.DIRT, 0.60f, 0.42f, 0.28f, collide = false)
        addSurfBox(54f, -1f, -52f, 66f, 8.5f, 52f, Surface.DIRT, 0.66f, 0.46f, 0.31f, collide = false)

        // 14. SPAWNS, WAYPOINTS & PICKUPS (1:1 COD Team Spawns: North Green Backyard vs South Yellow Backyard)
        spawnPoints.addAll(listOf(
            // Bravo Team (North / Green House Backyard)
            Vec3(-3.5f, 0.1f, -21.5f), Vec3(3.5f, 0.1f, -21.5f), Vec3(-18.5f, 0.1f, -19.5f), Vec3(18.5f, 0.1f, -19.5f),
            // Alpha Team (South / Yellow House Backyard)
            Vec3(-3.5f, 0.1f, 21.5f), Vec3(3.5f, 0.1f, 21.5f), Vec3(-18.5f, 0.1f, 19.5f), Vec3(18.5f, 0.1f, 19.5f),
            // Mid flank spawns (for FFA / overflow)
            Vec3(-20f, 0.1f, -4.5f), Vec3(18f, 0.1f, 4.5f)
        ))
        waypoints.addAll(listOf(
            // Mid street, Bus interior, Moving Truck interior, West/East flanks
            Vec3(0.4f, 0.1f, 0f), Vec3(-5.2f, 0.55f, 0f), Vec3(6.8f, 0.65f, 0.1f),
            Vec3(-11.5f, 0.1f, -4.2f), Vec3(-11.5f, 0.1f, 4.2f), Vec3(12.5f, 0.1f, -3.8f), Vec3(12.5f, 0.1f, 3.8f),
            // Green House (ground, garage, 2nd floor sniper room, balcony)
            Vec3(-5.0f, 0.1f, -12.0f), Vec3(1.3f, 0.1f, -6.5f), Vec3(2.8f, 0.1f, -12.0f),
            Vec3(3.2f, 3.1f, -10.5f), Vec3(3.2f, 3.1f, -16.8f),
            // Yellow House (ground, garage, 2nd floor sniper room, balcony)
            Vec3(5.0f, 0.1f, 12.0f), Vec3(-1.3f, 0.1f, 6.5f), Vec3(-2.8f, 0.1f, 12.0f),
            Vec3(-3.2f, 3.1f, 10.5f), Vec3(-3.2f, 3.1f, 16.8f),
            // Backyards & Side Alleys
            Vec3(-17f, 0.1f, -16f), Vec3(17f, 0.1f, -16f), Vec3(-17f, 0.1f, 16f), Vec3(17f, 0.1f, 16f),
            Vec3(0f, 0.1f, -20.5f), Vec3(0f, 0.1f, 20.5f)
        ))
        pickups.addAll(listOf(
            PickupSpawn(3.2f, 3.65f, -9.8f, WeaponType.SNIPER),     // Green House 2nd-floor Sniper Window
            PickupSpawn(-3.2f, 3.65f, 9.8f, WeaponType.SNIPER),     // Yellow House 2nd-floor Sniper Window
            PickupSpawn(-5.2f, 1.10f, -0.1f, WeaponType.SHOTGUN),   // Inside Yellow School Bus
            PickupSpawn(7.0f, 1.20f, 0.1f, WeaponType.RIFLE),       // Inside Moving Truck
            PickupSpawn(-16.5f, 0.65f, 0f, null),                   // West cul-de-sac medkit
            PickupSpawn(16.5f, 0.65f, 0f, null)                     // East roadblock medkit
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
