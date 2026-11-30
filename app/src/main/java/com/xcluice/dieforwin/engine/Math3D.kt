package com.xcluice.dieforwin.engine

import kotlin.math.*

data class Vec3(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f) {
    fun set(nx: Float, ny: Float, nz: Float): Vec3 {
        x = nx; y = ny; z = nz; return this
    }
    fun set(o: Vec3): Vec3 { x = o.x; y = o.y; z = o.z; return this }
    fun copyVec(): Vec3 = Vec3(x, y, z)
    fun lengthSq(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSq())
    fun horizLength(): Float = sqrt(x * x + z * z)

    fun normalized(): Vec3 {
        val l = length()
        return if (l > 1e-6f) Vec3(x / l, y / l, z / l) else Vec3(0f, 0f, -1f)
    }

    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)

    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
    fun distSq(o: Vec3): Float {
        val dx = x - o.x; val dy = y - o.y; val dz = z - o.z
        return dx * dx + dy * dy + dz * dz
    }
    fun dist(o: Vec3): Float = sqrt(distSq(o))
}

data class AABB(
    val minX: Float, val minY: Float, val minZ: Float,
    val maxX: Float, val maxY: Float, val maxZ: Float,
    val tag: String = ""
) {
    fun containsXZ(x: Float, z: Float, margin: Float = 0f): Boolean =
        x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin

    fun rayIntersect(orig: Vec3, dir: Vec3, maxDist: Float): Float {
        var tMin = 0f
        var tMax = maxDist

        if (abs(dir.x) < 1e-6f) {
            if (orig.x < minX || orig.x > maxX) return -1f
        } else {
            val inv = 1f / dir.x
            var t1 = (minX - orig.x) * inv
            var t2 = (maxX - orig.x) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1); tMax = min(tMax, t2)
            if (tMin > tMax) return -1f
        }

        if (abs(dir.y) < 1e-6f) {
            if (orig.y < minY || orig.y > maxY) return -1f
        } else {
            val inv = 1f / dir.y
            var t1 = (minY - orig.y) * inv
            var t2 = (maxY - orig.y) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1); tMax = min(tMax, t2)
            if (tMin > tMax) return -1f
        }

        if (abs(dir.z) < 1e-6f) {
            if (orig.z < minZ || orig.z > maxZ) return -1f
        } else {
            val inv = 1f / dir.z
            var t1 = (minZ - orig.z) * inv
            var t2 = (maxZ - orig.z) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1); tMax = min(tMax, t2)
            if (tMin > tMax) return -1f
        }

        return if (tMin >= 0f && tMin <= maxDist) tMin else -1f
    }
}

data class Ramp(
    val minX: Float, val maxX: Float,
    val minZ: Float, val maxZ: Float,
    val yStart: Float, val yEnd: Float,
    val axis: Int
) {
    fun heightAt(x: Float, z: Float, radius: Float = 0.2f): Float? {
        if (x < minX - radius || x > maxX + radius || z < minZ - radius || z > maxZ + radius) {
            return null
        }
        val t = if (axis == 0) {
            ((x - minX) / (maxX - minX)).coerceIn(0f, 1f)
        } else {
            ((z - minZ) / (maxZ - minZ)).coerceIn(0f, 1f)
        }
        return yStart + (yEnd - yStart) * t
    }
}

object MathUtil {
    fun clamp(v: Float, lo: Float, hi: Float): Float = max(lo, min(hi, v))
    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    fun normalizeAngle(rad: Float): Float {
        var a = rad
        while (a > PI) a -= (2.0 * PI).toFloat()
        while (a < -PI) a += (2.0 * PI).toFloat()
        return a
    }

    fun lerpAngle(from: Float, to: Float, t: Float): Float {
        val diff = normalizeAngle(to - from)
        return from + diff * clamp(t, 0f, 1f)
    }

    fun forwardFromYawPitch(yaw: Float, pitch: Float): Vec3 {
        val cp = cos(pitch)
        return Vec3(
            -sin(yaw) * cp,
            sin(pitch),
            -cos(yaw) * cp
        ).normalized()
    }

    fun raySphereHit(orig: Vec3, dir: Vec3, center: Vec3, radius: Float, maxDist: Float): Float {
        val ocX = orig.x - center.x
        val ocY = orig.y - center.y
        val ocZ = orig.z - center.z
        val b = ocX * dir.x + ocY * dir.y + ocZ * dir.z
        val c = ocX * ocX + ocY * ocY + ocZ * ocZ - radius * radius
        val disc = b * b - c
        if (disc < 0f) return -1f
        val t = -b - sqrt(disc)
        if (t in 0f..maxDist) return t
        return -1f
    }
}
