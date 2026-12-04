package com.xcluice.dieforwin.engine

import kotlin.math.*

/**
 * Procedural skeleton for the soldier model. Pure math (no GL) so it can be unit tested.
 * All matrices are column-major, in model space: feet at y=0, front +Z, the soldier's right is -X.
 */
object SoldierRig {
    const val TORSO = 0
    const val HEAD = 1
    const val UPARM_R = 2
    const val UPARM_L = 3
    const val FOREARM_R = 4
    const val FOREARM_L = 5
    const val THIGH_R = 6
    const val THIGH_L = 7
    const val SHIN_R = 8
    const val SHIN_L = 9
    const val WEAPON = 10
    const val PART_COUNT = 11

    const val UPPER_ARM = 0.31f
    const val FOREARM = 0.30f
    const val THIGH = 0.45f
    const val SHIN = 0.45f
    const val ANKLE_Y = 0.08f

    class Input {
        var crouch = 0f      // 0 standing .. 1 crouched
        var pitch = 0f       // aim pitch, positive looks up
        var walkPhase = 0f
        var moveForward = 0f // -1..1 in model space
        var moveSide = 0f    // -1..1 in model space
        var sprint = 0f      // 0..1
        var recoil = 0f      // 0..1
        var reload = 0f      // 0..1 progress, 0 when not reloading
        var melee = 0f       // 1..0
        var pistol = false
    }

    /** Joint positions from the last [pose] call: used by tests and by the weapon placement. */
    class Joints {
        val handR = Vec3(); val handL = Vec3()
        val footR = Vec3(); val footL = Vec3()
        val gun = Vec3(); val head = Vec3()
    }

    fun pose(i: Input, out: Array<FloatArray>, joints: Joints = Joints()) {
        val speed = sqrt(i.moveForward * i.moveForward + i.moveSide * i.moveSide).coerceAtMost(1f)
        val bob = abs(sin(i.walkPhase)) * 0.035f * speed
        val hipY = lerp(0.955f, 0.50f, i.crouch) + bob - 0.02f * speed
        val lean = lerp(0.05f, 0.40f, i.crouch) + i.sprint * 0.28f + i.moveForward.coerceAtLeast(0f) * 0.07f

        // Torso pivots at the hips.
        val torso = out[TORSO]
        translation(torso, 0f, hipY, 0f)
        rotateY(torso, sin(i.walkPhase) * 0.07f * speed)
        rotateX(torso, lean)

        val neck = point(torso, 0f, 0.535f, 0f)
        val head = out[HEAD]
        translation(head, neck.x, neck.y, neck.z)
        rotateX(head, (-i.pitch * 0.55f).coerceIn(-0.6f, 0.6f) + lean * 0.25f)
        joints.head.set(point(head, 0f, 0.12f, 0f))

        // The gun is anchored to the chest and pitches with the aim; sprinting carries it low and across.
        val chest = point(torso, 0f, 0.40f, 0f)
        val aimPitch = lerp(i.pitch, -0.75f, i.sprint) + if (i.reload > 0f) -0.35f else 0f
        val yawOff = i.sprint * 0.75f
        val reachZ = (if (i.pistol) 0.42f else 0.285f) - i.recoil * 0.045f + sin(i.melee * PI.toFloat()) * 0.12f
        val gunX = if (i.pistol) -0.03f else -0.085f
        val gunY = lerp(-0.035f, -0.14f, i.sprint)
        val cp = cos(aimPitch); val sp = sin(aimPitch)
        val gunPos = Vec3(chest.x + gunX, chest.y + gunY * cp + reachZ * sp, chest.z - gunY * sp + reachZ * cp)
        joints.gun.set(gunPos)

        val gun = out[WEAPON]
        translation(gun, gunPos.x, gunPos.y, gunPos.z)
        rotateY(gun, yawOff)
        rotateX(gun, -aimPitch)

        // Hand targets in gun space (+Z towards the muzzle).
        val gripR = point(gun, 0f, -0.075f, if (i.pistol) -0.10f else -0.17f)
        var gripL = if (i.pistol) point(gun, 0.035f, -0.095f, -0.09f) else point(gun, 0.015f, -0.050f, 0.15f)
        if (i.reload > 0f) {
            // Off hand drops to the pouches for a fresh magazine and comes back.
            val k = sin(i.reload.coerceIn(0f, 1f) * PI.toFloat())
            val pouch = point(torso, 0.07f, 0.20f, 0.19f)
            gripL = Vec3(lerp(gripL.x, pouch.x, k), lerp(gripL.y, pouch.y, k), lerp(gripL.z, pouch.z, k))
        }

        // Arms
        val shR = point(torso, -0.215f, 0.455f, 0f)
        val shL = point(torso, 0.215f, 0.455f, 0f)
        limb(out[UPARM_R], out[FOREARM_R], shR, gripR, UPPER_ARM, FOREARM, Vec3(-0.7f, -1f, -0.2f), joints.handR)
        limb(out[UPARM_L], out[FOREARM_L], shL, gripL, UPPER_ARM, FOREARM, Vec3(0.7f, -1f, 0f), joints.handL)

        // Legs: feet step along the direction of travel, knees bend forward.
        val stride = 0.30f + 0.14f * i.sprint
        val lift = 0.14f + 0.10f * i.sprint
        for (side in 0..1) {
            val sx = if (side == 0) -1f else 1f
            val phase = i.walkPhase + if (side == 0) 0f else PI.toFloat()
            val swing = sin(phase) * stride
            val footX = sx * lerp(0.115f, 0.175f, i.crouch) + swing * i.moveSide * 0.6f
            val footZ = swing * i.moveForward + sx * 0.14f * i.crouch + 0.01f
            val footY = ANKLE_Y + max(0f, cos(phase)) * lift * speed
            val hip = Vec3(sx * 0.095f, hipY, 0f)
            limb(
                out[if (side == 0) THIGH_R else THIGH_L], out[if (side == 0) SHIN_R else SHIN_L],
                hip, Vec3(footX, footY, footZ), THIGH, SHIN, Vec3(sx * 0.12f, 0f, 1f),
                if (side == 0) joints.footR else joints.footL
            )
        }
    }

    /** Two-bone IK. Writes both bone matrices and the reached end point. */
    fun limb(upper: FloatArray, lower: FloatArray, root: Vec3, target: Vec3, l1: Float, l2: Float, pole: Vec3, endOut: Vec3) {
        val to = target - root
        val raw = to.length()
        val dir = to.normalized()
        val d = raw.coerceIn(abs(l1 - l2) + 0.001f, l1 + l2 - 0.001f)
        val a = (l1 * l1 - l2 * l2 + d * d) / (2f * d)
        val h = sqrt(max(0f, l1 * l1 - a * a))
        var perp = pole - dir * pole.dot(dir)
        perp = if (perp.lengthSq() < 1e-6f) Vec3(0f, 0f, 1f) else perp.normalized()
        val joint = root + dir * a + perp * h
        val end = root + dir * d
        endOut.set(end)
        bone(upper, root, joint, 1f)
        bone(lower, joint, end, 1f)
    }

    /** Matrix that maps a mesh hanging along -Y from the origin onto the segment [from] -> [to]. */
    fun bone(m: FloatArray, from: Vec3, to: Vec3, stretch: Float) {
        val y = (from - to).normalized()
        var z = Vec3(0f, 0f, 1f) - y * y.z
        z = if (z.lengthSq() < 1e-4f) (Vec3(0f, 1f, 0f) - y * y.y).normalized() else z.normalized()
        val x = Vec3(y.y * z.z - y.z * z.y, y.z * z.x - y.x * z.z, y.x * z.y - y.y * z.x)
        m[0] = x.x; m[1] = x.y; m[2] = x.z; m[3] = 0f
        m[4] = y.x * stretch; m[5] = y.y * stretch; m[6] = y.z * stretch; m[7] = 0f
        m[8] = z.x; m[9] = z.y; m[10] = z.z; m[11] = 0f
        m[12] = from.x; m[13] = from.y; m[14] = from.z; m[15] = 1f
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun translation(m: FloatArray, x: Float, y: Float, z: Float) {
        m.fill(0f)
        m[0] = 1f; m[5] = 1f; m[10] = 1f; m[15] = 1f
        m[12] = x; m[13] = y; m[14] = z
    }

    /** m = m * Rx(a): positive angle tips +Y towards +Z. */
    private fun rotateX(m: FloatArray, a: Float) {
        val c = cos(a); val s = sin(a)
        for (r in 0..2) {
            val y = m[4 + r]; val z = m[8 + r]
            m[4 + r] = y * c + z * s
            m[8 + r] = z * c - y * s
        }
    }

    /** m = m * Ry(a): positive angle turns +Z towards +X. */
    private fun rotateY(m: FloatArray, a: Float) {
        val c = cos(a); val s = sin(a)
        for (r in 0..2) {
            val x = m[r]; val z = m[8 + r]
            m[r] = x * c - z * s
            m[8 + r] = x * s + z * c
        }
    }

    fun point(m: FloatArray, x: Float, y: Float, z: Float) = Vec3(
        m[0] * x + m[4] * y + m[8] * z + m[12],
        m[1] * x + m[5] * y + m[9] * z + m[13],
        m[2] * x + m[6] * y + m[10] * z + m[14]
    )
}
