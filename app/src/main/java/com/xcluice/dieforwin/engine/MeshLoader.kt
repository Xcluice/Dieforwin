package com.xcluice.dieforwin.engine

import android.content.Context
import android.opengl.GLES30
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class GpuMesh(
    val vao: Int,
    val vbo: Int,
    val ibo: Int,
    val indexCount: Int,
    val indexType: Int
) {
    fun draw() {
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, indexType, 0)
        GLES30.glBindVertexArray(0)
    }

    fun release() {
        GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        GLES30.glDeleteBuffers(2, intArrayOf(vbo, ibo), 0)
    }
}

object MeshLoader {
    fun loadDfm(context: Context, assetPath: String): GpuMesh {
        val rawBytes = context.assets.open(assetPath).use { input ->
            val bos = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var n = input.read(buf)
            while (n > 0) {
                bos.write(buf, 0, n)
                n = input.read(buf)
            }
            bos.toByteArray()
        }
        val bb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
        val m0 = bb.get().toInt().toChar()
        val m1 = bb.get().toInt().toChar()
        val m2 = bb.get().toInt().toChar()
        val m3 = bb.get().toInt().toChar()
        require("$m0$m1$m2$m3" == "DFM1") { "Invalid DFM header in $assetPath" }

        val vCount = bb.int
        val iCount = bb.int
        val flags = bb.int
        val useU32 = (flags and 1) != 0

        val vBytes = vCount * 9 * 4
        val vBuf = ByteBuffer.allocateDirect(vBytes).order(ByteOrder.nativeOrder())
        vBuf.put(rawBytes, 16, vBytes)
        vBuf.position(0)

        val iBytes = iCount * (if (useU32) 4 else 2)
        val iBuf = ByteBuffer.allocateDirect(iBytes).order(ByteOrder.nativeOrder())
        iBuf.put(rawBytes, 16 + vBytes, iBytes)
        iBuf.position(0)

        return upload(vBuf, iBuf, iCount, if (useU32) GLES30.GL_UNSIGNED_INT else GLES30.GL_UNSIGNED_SHORT)
    }

    fun upload(vBuf: ByteBuffer, iBuf: ByteBuffer, indexCount: Int, indexType: Int): GpuMesh {
        val vaos = IntArray(1)
        val bufs = IntArray(2)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(2, bufs, 0)

        val vao = vaos[0]
        val vbo = bufs[0]
        val ibo = bufs[1]

        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vBuf.capacity(), vBuf, GLES30.GL_STATIC_DRAW)

        val stride = 9 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, stride, 6 * 4)

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, iBuf.capacity(), iBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)

        return GpuMesh(vao, vbo, ibo, indexCount, indexType)
    }

    fun buildUnitSphere(stacks: Int = 8, slices: Int = 12): GpuMesh {
        val b = StaticBatchBuilder()
        val pi = Math.PI.toFloat()
        for (i in 0 until stacks) {
            val phi1 = pi * i / stacks - pi * 0.5f
            val phi2 = pi * (i + 1) / stacks - pi * 0.5f
            for (j in 0 until slices) {
                val th1 = 2f * pi * j / slices
                val th2 = 2f * pi * (j + 1) / slices
                val p00 = Vec3(cos(phi1) * cos(th1), sin(phi1), cos(phi1) * sin(th1))
                val p10 = Vec3(cos(phi2) * cos(th1), sin(phi2), cos(phi2) * sin(th1))
                val p11 = Vec3(cos(phi2) * cos(th2), sin(phi2), cos(phi2) * sin(th2))
                val p01 = Vec3(cos(phi1) * cos(th2), sin(phi1), cos(phi1) * sin(th2))
                b.addQuad(p00, p10, p11, p01, 1f, 1f, 1f)
            }
        }
        return b.build()
    }

    /** Flat disc of radius 1 facing up, used for contact shadows. */
    fun buildDisc(slices: Int = 18): GpuMesh {
        val b = StaticBatchBuilder()
        val step = 2f * Math.PI.toFloat() / slices
        val c = Vec3(0f, 0f, 0f)
        for (i in 0 until slices) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val p0 = Vec3(cos(a0), 0f, sin(a0))
            val p1 = Vec3(cos(a1), 0f, sin(a1))
            b.addQuad(c, p1, p0, p0, 0f, 0f, 0f)
        }
        return b.build()
    }

    fun buildUnitCube(): GpuMesh {
        val b = StaticBatchBuilder()
        b.addBox(-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f, 1f, 1f, 1f)
        return b.build()
    }

    /** Detailed 3D military first-aid / supply case with steel bumpers, latches, handle, and 3D red cross. */
    fun buildMedkitMesh(): GpuMesh {
        val b = StaticBatchBuilder()
        // Main ruggedized matte-white/olive case shell
        b.addBox(-0.30f, -0.13f, -0.20f, 0.30f, 0.13f, 0.20f, 0.88f, 0.89f, 0.85f)
        // Recessed dark mid-seam gasket
        b.addBox(-0.31f, -0.015f, -0.21f, 0.31f, 0.015f, 0.21f, 0.14f, 0.16f, 0.18f)
        // Heavy dark-steel corner bumpers
        for (sx in floatArrayOf(-1f, 1f)) for (sz in floatArrayOf(-1f, 1f)) {
            val x0 = if (sx < 0) -0.32f else 0.24f
            val x1 = if (sx < 0) -0.24f else 0.32f
            val z0 = if (sz < 0) -0.22f else 0.14f
            val z1 = if (sz < 0) -0.14f else 0.22f
            b.addBox(x0, -0.145f, z0, x1, 0.145f, z1, 0.16f, 0.18f, 0.20f)
        }
        // Twin front & rear metallic latches
        for (lx in floatArrayOf(-0.16f, 0.16f)) {
            b.addBox(lx - 0.03f, -0.06f, 0.20f, lx + 0.03f, 0.06f, 0.23f, 0.58f, 0.60f, 0.62f)
            b.addBox(lx - 0.03f, -0.06f, -0.23f, lx + 0.03f, 0.06f, -0.20f, 0.58f, 0.60f, 0.62f)
        }
        // Raised top carry handle (two uprights + grip bar)
        b.addBox(-0.11f, 0.13f, -0.025f, -0.075f, 0.20f, 0.025f, 0.18f, 0.20f, 0.22f)
        b.addBox(0.075f, 0.13f, -0.025f, 0.11f, 0.20f, 0.025f, 0.18f, 0.20f, 0.22f)
        b.addBox(-0.115f, 0.185f, -0.030f, 0.115f, 0.225f, 0.030f, 0.22f, 0.24f, 0.26f)
        // Bold 3D crimson medical cross (+) on top lid
        b.addBox(-0.12f, 0.13f, -0.035f, 0.12f, 0.155f, 0.035f, 0.88f, 0.12f, 0.12f)
        b.addBox(-0.035f, 0.13f, -0.11f, 0.035f, 0.155f, 0.11f, 0.88f, 0.12f, 0.12f)
        // Bold 3D crimson medical cross (+) on front (+Z) and back (-Z) faces
        b.addBox(-0.075f, -0.022f, 0.20f, 0.075f, 0.022f, 0.22f, 0.88f, 0.12f, 0.12f)
        b.addBox(-0.022f, -0.075f, 0.20f, 0.022f, 0.075f, 0.22f, 0.88f, 0.12f, 0.12f)
        b.addBox(-0.075f, -0.022f, -0.22f, 0.075f, 0.022f, -0.20f, 0.88f, 0.12f, 0.12f)
        b.addBox(-0.022f, -0.075f, -0.22f, 0.022f, 0.075f, -0.20f, 0.88f, 0.12f, 0.12f)
        return b.build()
    }

    /** Low-profile octagonal tactical supply pad rendered beneath floating weapon & medkit drops. */
    fun buildPickupPadMesh(): GpuMesh {
        val b = StaticBatchBuilder()
        b.addCylinderY(0f, -0.04f, 0.01f, 0f, 0.46f, 0.18f, 0.20f, 0.23f, segs = 8)
        b.addCylinderY(0f, 0.01f, 0.045f, 0f, 0.34f, 0.32f, 0.35f, 0.38f, segs = 8)
        return b.build()
    }

    /** Flat glowing ring mesh for pickup beacons (rendered with additive FxShader). */
    fun buildPickupRingMesh(innerR: Float = 0.44f, outerR: Float = 0.56f, segs: Int = 20): GpuMesh {
        val b = StaticBatchBuilder()
        val step = 2f * Math.PI.toFloat() / segs
        for (i in 0 until segs) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val p0 = Vec3(c0 * innerR, 0f, s0 * innerR)
            val p1 = Vec3(c0 * outerR, 0f, s0 * outerR)
            val p2 = Vec3(c1 * outerR, 0f, s1 * outerR)
            val p3 = Vec3(c1 * innerR, 0f, s1 * innerR)
            b.addQuad(p0, p1, p2, p3, 1f, 1f, 1f)
        }
        return b.build()
    }
}

/** Surface ids understood by the lit shader (see ShaderProgram.kt). */
object Surface {
    const val PLAIN = 0
    const val CONCRETE_SLAB = 1
    const val DIRT = 2
    const val CONCRETE_WALL = 3
    const val CONTAINER = 4
    const val WOOD = 5
    const val STONE = 6
    const val STEEL_DECK = 7
    const val SANDBAG = 9
    const val GRASS = 10
    const val ASPHALT = 11
    const val SIDING = 12
    const val BRICK = 13
    const val ROOF_SHINGLE = 14
    const val VEHICLE_PAINT = 15
    const val GLASS = 16
    const val CHECKER_TILE = 17
    const val FOLIAGE = 18
}

class StaticBatchBuilder {
    /** Surface applied to all geometry added from now on. */
    var surface = Surface.PLAIN
    val vertexCount: Int get() = vertCount

    private val verts = FloatArray(16384 * 9)
    private var vFloatCount = 0
    private var vertCount = 0
    private var vCap = verts.size
    private var vData = verts

    private var iData = IntArray(32768)
    private var iCount = 0

    private fun ensureVerts(extraVerts: Int) {
        val needed = vFloatCount + extraVerts * 9
        if (needed > vCap) {
            while (vCap < needed) vCap *= 2
            vData = vData.copyOf(vCap)
        }
    }

    private fun ensureIndices(extra: Int) {
        val needed = iCount + extra
        if (needed > iData.size) {
            var nc = iData.size
            while (nc < needed) nc *= 2
            iData = iData.copyOf(nc)
        }
    }

    private fun pushVert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, r: Float, g: Float, b: Float): Int {
        ensureVerts(1)
        val idx = vertCount++
        vData[vFloatCount++] = x
        vData[vFloatCount++] = y
        vData[vFloatCount++] = z
        vData[vFloatCount++] = nx
        vData[vFloatCount++] = ny
        vData[vFloatCount++] = nz
        vData[vFloatCount++] = r.coerceIn(0f, 0.998f) + 2f * surface
        vData[vFloatCount++] = g
        vData[vFloatCount++] = b
        return idx
    }

    fun addQuad(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, r: Float, g: Float, b: Float) {
        val ux = p1.x - p0.x; val uy = p1.y - p0.y; val uz = p1.z - p0.z
        val vx = p3.x - p0.x; val vy = p3.y - p0.y; val vz = p3.z - p0.z
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len > 1e-6f) { nx /= len; ny /= len; nz /= len } else { nx = 0f; ny = 1f; nz = 0f }

        val i0 = pushVert(p0.x, p0.y, p0.z, nx, ny, nz, r, g, b)
        val i1 = pushVert(p1.x, p1.y, p1.z, nx, ny, nz, r, g, b)
        val i2 = pushVert(p2.x, p2.y, p2.z, nx, ny, nz, r, g, b)
        val i3 = pushVert(p3.x, p3.y, p3.z, nx, ny, nz, r, g, b)

        ensureIndices(6)
        iData[iCount++] = i0; iData[iCount++] = i1; iData[iCount++] = i2
        iData[iCount++] = i0; iData[iCount++] = i2; iData[iCount++] = i3
    }

    fun addBox(
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float,
        r: Float, g: Float, b: Float,
        topTint: Float = 1.08f,
        sideTint: Float = 0.92f
    ) {
        val tr = (r * topTint).coerceAtMost(1f)
        val tg = (g * topTint).coerceAtMost(1f)
        val tb = (b * topTint).coerceAtMost(1f)
        val sr = r * sideTint
        val sg = g * sideTint
        val sb = b * sideTint

        addQuad(Vec3(minX, maxY, maxZ), Vec3(maxX, maxY, maxZ), Vec3(maxX, maxY, minZ), Vec3(minX, maxY, minZ), tr, tg, tb)
        addQuad(Vec3(minX, minY, minZ), Vec3(maxX, minY, minZ), Vec3(maxX, minY, maxZ), Vec3(minX, minY, maxZ), r * 0.65f, g * 0.65f, b * 0.65f)
        addQuad(Vec3(minX, minY, maxZ), Vec3(maxX, minY, maxZ), Vec3(maxX, maxY, maxZ), Vec3(minX, maxY, maxZ), sr, sg, sb)
        addQuad(Vec3(maxX, minY, minZ), Vec3(minX, minY, minZ), Vec3(minX, maxY, minZ), Vec3(maxX, maxY, minZ), sr * 0.92f, sg * 0.92f, sb * 0.92f)
        addQuad(Vec3(maxX, minY, maxZ), Vec3(maxX, minY, minZ), Vec3(maxX, maxY, minZ), Vec3(maxX, maxY, maxZ), sr * 0.96f, sg * 0.96f, sb * 0.96f)
        addQuad(Vec3(minX, minY, minZ), Vec3(minX, minY, maxZ), Vec3(minX, maxY, maxZ), Vec3(minX, maxY, minZ), sr * 0.88f, sg * 0.88f, sb * 0.88f)
    }

    /** A rounded, slightly squashed sack filling the given box. */
    fun addSandbag(cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float, r: Float, g: Float, b: Float) {
        fun sp(v: Float): Float = kotlin.math.sign(v) * Math.pow(kotlin.math.abs(v).toDouble(), 0.5).toFloat()
        val lat = floatArrayOf(-1.5708f, -0.80f, 0f, 0.80f, 1.5708f)
        val segs = 8
        fun at(i: Int, j: Int): Vec3 {
            val a = lat[i]
            val o = (j % segs) * (2f * Math.PI.toFloat() / segs) + Math.PI.toFloat() / segs
            return Vec3(cx + hx * sp(cos(a)) * sp(cos(o)), cy + hy * sp(sin(a)), cz + hz * sp(cos(a)) * sp(sin(o)))
        }
        for (i in 0 until lat.size - 1) {
            for (j in 0 until segs) {
                // Winding keeps faces outward. Pole rows use the quad's distinct edge for the normal.
                if (i == 0) addQuad(at(1, j), at(0, j), at(1, j + 1), at(1, j + 1), r, g, b)
                else addQuad(at(i, j), at(i + 1, j), at(i + 1, j + 1), at(i, j + 1), r, g, b)
            }
        }
    }

    fun addRamp(ramp: Ramp, baseY: Float, r: Float, g: Float, b: Float) {
        if (ramp.axis == 0) {
            val p0 = Vec3(ramp.minX, ramp.yStart, ramp.maxZ)
            val p1 = Vec3(ramp.maxX, ramp.yEnd, ramp.maxZ)
            val p2 = Vec3(ramp.maxX, ramp.yEnd, ramp.minZ)
            val p3 = Vec3(ramp.minX, ramp.yStart, ramp.minZ)
            addQuad(p0, p1, p2, p3, (r * 1.06f).coerceAtMost(1f), (g * 1.06f).coerceAtMost(1f), (b * 1.06f).coerceAtMost(1f))
            addQuad(Vec3(ramp.minX, baseY, ramp.maxZ), Vec3(ramp.maxX, baseY, ramp.maxZ), p1, p0, r * 0.82f, g * 0.82f, b * 0.82f)
            addQuad(Vec3(ramp.maxX, baseY, ramp.minZ), Vec3(ramp.minX, baseY, ramp.minZ), p3, p2, r * 0.82f, g * 0.82f, b * 0.82f)
            if (ramp.yEnd > ramp.yStart) {
                addQuad(Vec3(ramp.maxX, baseY, ramp.maxZ), Vec3(ramp.maxX, baseY, ramp.minZ), p2, p1, r * 0.78f, g * 0.78f, b * 0.78f)
            } else {
                addQuad(Vec3(ramp.minX, baseY, ramp.minZ), Vec3(ramp.minX, baseY, ramp.maxZ), p0, p3, r * 0.78f, g * 0.78f, b * 0.78f)
            }
        } else {
            val p0 = Vec3(ramp.minX, ramp.yStart, ramp.minZ)
            val p1 = Vec3(ramp.minX, ramp.yEnd, ramp.maxZ)
            val p2 = Vec3(ramp.maxX, ramp.yEnd, ramp.maxZ)
            val p3 = Vec3(ramp.maxX, ramp.yStart, ramp.minZ)
            addQuad(p0, p1, p2, p3, (r * 1.06f).coerceAtMost(1f), (g * 1.06f).coerceAtMost(1f), (b * 1.06f).coerceAtMost(1f))
            addQuad(Vec3(ramp.minX, baseY, ramp.minZ), Vec3(ramp.minX, baseY, ramp.maxZ), p1, p0, r * 0.82f, g * 0.82f, b * 0.82f)
            addQuad(Vec3(ramp.maxX, baseY, ramp.maxZ), Vec3(ramp.maxX, baseY, ramp.minZ), p3, p2, r * 0.82f, g * 0.82f, b * 0.82f)
            if (ramp.yEnd > ramp.yStart) {
                addQuad(Vec3(ramp.minX, baseY, ramp.maxZ), Vec3(ramp.maxX, baseY, ramp.maxZ), p2, p1, r * 0.78f, g * 0.78f, b * 0.78f)
            } else {
                addQuad(Vec3(ramp.maxX, baseY, ramp.minZ), Vec3(ramp.minX, baseY, ramp.minZ), p0, p3, r * 0.78f, g * 0.78f, b * 0.78f)
            }
        }
    }

    /** Pitched gabled roof with sloped shingle planes and triangular gable ends. */
    fun addGableRoof(
        minX: Float, minZ: Float, maxX: Float, maxZ: Float,
        eaveY: Float, ridgeY: Float,
        r: Float, g: Float, b: Float,
        gableR: Float = r * 1.15f, gableG: Float = g * 1.15f, gableB: Float = b * 1.15f
    ) {
        val midZ = (minZ + maxZ) * 0.5f
        val tr = (r * 1.05f).coerceAtMost(0.99f)
        val tg = (g * 1.05f).coerceAtMost(0.99f)
        val tb = (b * 1.05f).coerceAtMost(0.99f)
        // North slope (-Z)
        addQuad(Vec3(maxX, eaveY, minZ), Vec3(minX, eaveY, minZ), Vec3(minX, ridgeY, midZ), Vec3(maxX, ridgeY, midZ), r * 0.92f, g * 0.92f, b * 0.92f)
        // South slope (+Z)
        addQuad(Vec3(minX, eaveY, maxZ), Vec3(maxX, eaveY, maxZ), Vec3(maxX, ridgeY, midZ), Vec3(minX, ridgeY, midZ), tr, tg, tb)
        // Underside soffit
        addQuad(Vec3(minX, eaveY, minZ), Vec3(maxX, eaveY, minZ), Vec3(maxX, eaveY, maxZ), Vec3(minX, eaveY, maxZ), r * 0.55f, g * 0.55f, b * 0.55f)
        // West triangular gable (-X)
        val gr = gableR.coerceIn(0f, 0.99f); val gg = gableG.coerceIn(0f, 0.99f); val gb = gableB.coerceIn(0f, 0.99f)
        addQuad(Vec3(minX, eaveY, minZ), Vec3(minX, eaveY, maxZ), Vec3(minX, ridgeY, midZ), Vec3(minX, ridgeY, midZ), gr * 0.90f, gg * 0.90f, gb * 0.90f)
        // East triangular gable (+X)
        addQuad(Vec3(maxX, eaveY, maxZ), Vec3(maxX, eaveY, minZ), Vec3(maxX, ridgeY, midZ), Vec3(maxX, ridgeY, midZ), gr * 0.96f, gg * 0.96f, gb * 0.96f)
    }

    /** Vertical cylinder (trees, pillars, mannequin limbs, bushes). */
    fun addCylinderY(cx: Float, y0: Float, y1: Float, cz: Float, radius: Float, r: Float, g: Float, b: Float, segs: Int = 10) {
        val step = 2f * Math.PI.toFloat() / segs
        for (i in 0 until segs) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val x0 = cx + cos(a0) * radius; val z0 = cz + sin(a0) * radius
            val x1 = cx + cos(a1) * radius; val z1 = cz + sin(a1) * radius
            addQuad(Vec3(x0, y0, z0), Vec3(x1, y0, z1), Vec3(x1, y1, z1), Vec3(x0, y1, z0), r * 0.94f, g * 0.94f, b * 0.94f)
            addQuad(Vec3(cx, y1, cz), Vec3(x1, y1, z1), Vec3(x0, y1, z0), Vec3(x0, y1, z0), (r * 1.06f).coerceAtMost(0.99f), (g * 1.06f).coerceAtMost(0.99f), (b * 1.06f).coerceAtMost(0.99f))
        }
    }

    /** Wheel cylinder aligned along the Z axis (for vehicles parked along X). */
    fun addWheelZ(cx: Float, cy: Float, cz: Float, radius: Float, halfW: Float, r: Float = 0.08f, g: Float = 0.08f, b: Float = 0.09f, segs: Int = 10) {
        val step = 2f * Math.PI.toFloat() / segs
        val z0 = cz - halfW; val z1 = cz + halfW
        for (i in 0 until segs) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val x0 = cx + cos(a0) * radius; val y0 = cy + sin(a0) * radius
            val x1 = cx + cos(a1) * radius; val y1 = cy + sin(a1) * radius
            addQuad(Vec3(x0, y0, z1), Vec3(x1, y1, z1), Vec3(x1, y1, z0), Vec3(x0, y0, z0), r, g, b)
            addQuad(Vec3(cx, cy, z1), Vec3(x0, y0, z1), Vec3(x1, y1, z1), Vec3(x1, y1, z1), r * 1.2f, g * 1.2f, b * 1.2f)
            addQuad(Vec3(cx, cy, z0), Vec3(x1, y1, z0), Vec3(x0, y0, z0), Vec3(x0, y0, z0), r * 1.2f, g * 1.2f, b * 1.2f)
        }
    }

    fun build(): GpuMesh {
        val vBuf = ByteBuffer.allocateDirect(vFloatCount * 4).order(ByteOrder.nativeOrder())
        vBuf.asFloatBuffer().put(vData, 0, vFloatCount)
        vBuf.position(0)

        val iBuf = ByteBuffer.allocateDirect(iCount * 4).order(ByteOrder.nativeOrder())
        iBuf.asIntBuffer().put(iData, 0, iCount)
        iBuf.position(0)

        return MeshLoader.upload(vBuf, iBuf, iCount, GLES30.GL_UNSIGNED_INT)
    }
}
