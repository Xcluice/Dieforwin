package com.xcluice.dieforwin.engine

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.MatchPhase
import com.xcluice.dieforwin.game.WeaponType
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class GameRenderer(
    private val context: Context,
    private val world: GameWorld,
    private val onFrameTick: () -> Unit
) : GLSurfaceView.Renderer {

    @Volatile var firstPerson: Boolean = true

    private lateinit var litShader: LitShader
    private lateinit var fxShader: FxShader

    private lateinit var mapMesh: GpuMesh
    private lateinit var bodyA: GpuMesh
    private lateinit var bodyD: GpuMesh
    private lateinit var armA: GpuMesh
    private lateinit var armD: GpuMesh
    private lateinit var legA: GpuMesh
    private lateinit var legD: GpuMesh
    private lateinit var crateMesh: GpuMesh
    private lateinit var grenadeMesh: GpuMesh
    private lateinit var weaponMeshes: Map<WeaponType, GpuMesh>
    private lateinit var sphereMesh: GpuMesh
    private lateinit var cubeMesh: GpuMesh

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val baseMatrix = FloatArray(16)
    private val vmProjMatrix = FloatArray(16)

    private var aspect = 16f / 9f
    private var lastTimeNs = 0L
    private var animTime = 0f
    private var ready = false
    private var adsBlend = 0f
    private var builtMapVersion = -1

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.56f, 0.62f, 0.68f, 1.0f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        litShader = LitShader()
        fxShader = FxShader()

        mapMesh = world.map.buildGpuMesh()
        builtMapVersion = world.map.mapVersion
        bodyA = MeshLoader.loadDfm(context, "models/chibi_body_a.dfm")
        bodyD = MeshLoader.loadDfm(context, "models/chibi_body_d.dfm")
        armA = MeshLoader.loadDfm(context, "models/chibi_arm_a.dfm")
        armD = MeshLoader.loadDfm(context, "models/chibi_arm_d.dfm")
        legA = MeshLoader.loadDfm(context, "models/chibi_leg_a.dfm")
        legD = MeshLoader.loadDfm(context, "models/chibi_leg_d.dfm")
        crateMesh = MeshLoader.loadDfm(context, "models/crate.dfm")
        grenadeMesh = MeshLoader.loadDfm(context, "models/grenade.dfm")
        weaponMeshes = mapOf(
            WeaponType.RIFLE to MeshLoader.loadDfm(context, "models/rifle.dfm"),
            WeaponType.SHOTGUN to MeshLoader.loadDfm(context, "models/shotgun.dfm"),
            WeaponType.SNIPER to MeshLoader.loadDfm(context, "models/sniper.dfm"),
            WeaponType.PISTOL to MeshLoader.loadDfm(context, "models/pistol.dfm")
        )
        sphereMesh = MeshLoader.buildUnitSphere()
        cubeMesh = MeshLoader.buildUnitCube()
        lastTimeNs = System.nanoTime()
        ready = true
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        aspect = if (height > 0) width.toFloat() / height.toFloat() else 16f / 9f
    }

    override fun onDrawFrame(gl: GL10?) {
        if (!ready) return
        val now = System.nanoTime()
        val dt = ((now - lastTimeNs) / 1_000_000_000.0f).coerceIn(0.001f, 0.05f)
        lastTimeNs = now
        animTime += dt

        world.update(dt)
        onFrameTick()

        val p = world.playerOrNull ?: return
        val isFpsActive = firstPerson && world.phase == MatchPhase.PLAYING && p.alive
        val targetAds = if (p.aiming) 1f else 0f
        adsBlend += (targetAds - adsBlend) * (dt * 14f).coerceAtMost(1f)

        if (world.map.mapVersion != builtMapVersion) {
            mapMesh.release()
            mapMesh = world.map.buildGpuMesh()
            builtMapVersion = world.map.mapVersion
        }
        val arena = world.map.arenaType
        GLES30.glClearColor(arena.skyR, arena.skyG, arena.skyB, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        Matrix.perspectiveM(projMatrix, 0, world.currentFov, aspect, 0.12f, 130f)

        var camX = world.camPos.x
        var camY = world.camPos.y
        var camZ = world.camPos.z
        var lookX = world.camLookAt.x
        var lookY = world.camLookAt.y
        var lookZ = world.camLookAt.z

        if (isFpsActive) {
            val speed01 = (p.vel.horizLength() / 7.5f).coerceIn(0f, 1f)
            val bobY = sin(p.walkCycle * 2f) * 0.032f * speed01 * (1f - adsBlend * 0.65f)
            val shakeAmt = world.camShake * 0.06f
            val sx = sin(animTime * 55f) * shakeAmt
            val sy = cos(animTime * 47f) * shakeAmt
            camX = p.pos.x + sx
            camY = p.pos.y + p.eyeHeight + bobY + sy
            camZ = p.pos.z
            val fwd = MathUtil.forwardFromYawPitch(p.yaw, p.pitch)
            lookX = camX + fwd.x * 20f
            lookY = camY + fwd.y * 20f
            lookZ = camZ + fwd.z * 20f
        }

        Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, lookX, lookY, lookZ, 0f, 1f, 0f)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUseProgram(litShader.programId)
        GLES30.glUniform3f(litShader.uCamPos, camX, camY, camZ)
        GLES30.glUniform3f(litShader.uFogColor, world.map.arenaType.skyR, world.map.arenaType.skyG, world.map.arenaType.skyB)

        Matrix.setIdentityM(modelMatrix, 0)
        drawLitMesh(mapMesh, 1f, 1f, 1f, 0f)

        for (c in world.map.crates) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, c.x, c.y, c.z)
            Matrix.rotateM(modelMatrix, 0, c.yawDeg, 0f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, c.scale, c.scale, c.scale)
            drawLitMesh(crateMesh, 0.95f, 0.96f, 0.92f, 0f)
        }

        for (pk in world.map.pickups) {
            if (pk.cooldown > 0f) continue
            val bob = sin(animTime * 3.0f + pk.x) * 0.12f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, pk.x, pk.y + bob, pk.z)
            Matrix.rotateM(modelMatrix, 0, animTime * 75f, 0f, 1f, 0f)
            if (pk.weaponType != null) {
                Matrix.scaleM(modelMatrix, 0, 1.15f, 1.15f, 1.15f)
                drawLitMesh(weaponMeshes[pk.weaponType]!!, 1.20f, 1.16f, 1.08f, 0.18f)
            } else {
                Matrix.scaleM(modelMatrix, 0, 0.42f, 0.30f, 0.42f)
                drawLitMesh(cubeMesh, 0.88f, 0.88f, 0.86f, 0.12f)
            }
        }

        val hidePlayerBody = isFpsActive || (p.aiming && p.activeWeapon.type.isSniperScope)
        for (s in world.soldiers) {
            if (!s.alive) continue
            if (s.isPlayer && hidePlayerBody) continue

            val crouchScaleY = if (s.crouching) 0.72f else 1.0f
            val speed01 = (s.vel.horizLength() / 6f).coerceIn(0f, 1f)
            val walkBob = absSin(s.walkCycle) * 0.05f * speed01
            val yawDeg = Math.toDegrees(s.yaw.toDouble()).toFloat() + 180f
            val pitchDeg = Math.toDegrees(s.pitch.toDouble()).toFloat()

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, s.pos.x, s.pos.y + walkBob, s.pos.z)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            Matrix.rotateM(modelMatrix, 0, sin(s.walkCycle) * 3f * speed01, 0f, 0f, 1f)
            Matrix.scaleM(modelMatrix, 0, 1.0f, crouchScaleY, 1.0f)
            System.arraycopy(modelMatrix, 0, baseMatrix, 0, 16)
            drawSoldierPart(bodyA, bodyD, s)

            val legSwing = sin(s.walkCycle) * 42f * speed01
            drawLimb(legA, legD, s, -0.14f, 0.51f, -legSwing)
            drawLimb(legA, legD, s, 0.14f, 0.51f, legSwing)
            val punch = sin(s.meleeAnim * Math.PI.toFloat()) * 40f
            val armPitch = (-72f - pitchDeg * 0.7f - punch).coerceIn(-150f, -20f)
            drawLimb(armA, armD, s, -0.34f, 1.12f, armPitch)
            drawLimb(armA, armD, s, 0.34f, 1.12f, armPitch + 14f)

            val wMesh = weaponMeshes[s.activeWeapon.type] ?: continue
            val rightX = cos(s.yaw)
            val rightZ = -sin(s.yaw)
            val fwdX = -sin(s.yaw)
            val fwdZ = -cos(s.yaw)
            val meleeOffset = sin(s.meleeAnim * Math.PI.toFloat()) * 0.45f
            val wx = s.pos.x + rightX * 0.24f + fwdX * (0.44f + meleeOffset)
            val wy = s.pos.y + (1.02f * crouchScaleY) + walkBob * 0.5f
            val wz = s.pos.z + rightZ * 0.24f + fwdZ * (0.44f + meleeOffset)

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, wx, wy, wz)
            Matrix.rotateM(modelMatrix, 0, Math.toDegrees(s.yaw.toDouble()).toFloat(), 0f, 1f, 0f)
            Matrix.rotateM(modelMatrix, 0, pitchDeg, 1f, 0f, 0f)
            if (s.meleeAnim > 0.01f) {
                Matrix.rotateM(modelMatrix, 0, s.meleeAnim * 55f, 0f, 1f, 0f)
            }
            drawLitMesh(wMesh, 1.12f, 1.12f, 1.14f, s.muzzleFlash * 0.45f)
        }

        for (g in world.grenades) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, g.pos.x, g.pos.y, g.pos.z)
            Matrix.rotateM(modelMatrix, 0, animTime * 360f, 1f, 0.6f, 0.3f)
            Matrix.scaleM(modelMatrix, 0, 1.6f, 1.6f, 1.6f)
            drawLitMesh(grenadeMesh, 0.95f, 0.95f, 0.90f, if ((animTime * 10).toInt() % 2 == 0) 0.5f else 0f)
        }

        GLES30.glUseProgram(fxShader.programId)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)

        for (tr in world.tracers.items) {
            if (tr.life <= 0f) continue
            val dx = tr.end.x - tr.start.x
            val dy = tr.end.y - tr.start.y
            val dz = tr.end.z - tr.start.z
            val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.1f)
            val mx = (tr.start.x + tr.end.x) * 0.5f
            val my = (tr.start.y + tr.end.y) * 0.5f
            val mz = (tr.start.z + tr.end.z) * 0.5f
            val yawDeg = Math.toDegrees(kotlin.math.atan2(dx.toDouble(), dz.toDouble())).toFloat()
            val horiz = sqrt(dx * dx + dz * dz)
            val pitchDeg = Math.toDegrees(-kotlin.math.atan2(dy.toDouble(), horiz.toDouble())).toFloat()

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, mx, my, mz)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            Matrix.rotateM(modelMatrix, 0, pitchDeg, 1f, 0f, 0f)
            Matrix.scaleM(modelMatrix, 0, 0.035f, 0.035f, len)
            val alpha = (tr.life / tr.maxLife).coerceIn(0f, 1f) * 0.85f
            if (tr.isPlayer) {
                drawFxMesh(cubeMesh, 0.96f, 0.82f, 0.36f, alpha)
            } else {
                drawFxMesh(cubeMesh, 0.92f, 0.88f, 0.82f, alpha * 0.75f)
            }
        }

        for (ex in world.explosions) {
            val progress = 1f - (ex.life / ex.maxLife)
            val rad = 0.6f + progress * ex.radius
            val alpha = (ex.life / ex.maxLife).coerceIn(0f, 1f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, ex.pos.x, ex.pos.y + 0.4f, ex.pos.z)
            Matrix.scaleM(modelMatrix, 0, rad, rad * 0.85f, rad)
            drawFxMesh(sphereMesh, 0.92f, 0.60f, 0.24f, alpha * 0.65f)
        }

        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)

        if (isFpsActive && !(p.aiming && p.activeWeapon.type.isSniperScope)) {
            drawFirstPersonWeapon(p)
        }
    }

    private fun drawFirstPersonWeapon(p: com.xcluice.dieforwin.game.SoldierEntity) {
        val wType = p.activeWeapon.type
        val wMesh = weaponMeshes[wType] ?: return

        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        Matrix.perspectiveM(vmProjMatrix, 0, 56f, aspect, 0.04f, 12f)

        val speed01 = (p.vel.horizLength() / 7.5f).coerceIn(0f, 1f)
        val swayX = cos(p.walkCycle) * 0.022f * speed01 * (1f - adsBlend * 0.7f)
        val swayY = absSin(p.walkCycle) * 0.018f * speed01 * (1f - adsBlend * 0.7f)
        val recoilKick = p.muzzleFlash.coerceIn(0f, 1f)
        val reloadTilt = if (p.reloadTimer > 0f) 1f else 0f
        val meleeThrust = sin(p.meleeAnim * Math.PI.toFloat())

        val hipX = when (wType) {
            WeaponType.PISTOL -> 0.22f
            WeaponType.SNIPER -> 0.27f
            else -> 0.26f
        }
        val hipY = when (wType) {
            WeaponType.PISTOL -> -0.20f
            WeaponType.SNIPER -> -0.25f
            else -> -0.24f
        }
        val hipZ = when (wType) {
            WeaponType.PISTOL -> -0.44f
            WeaponType.SNIPER -> -0.78f
            else -> -0.64f
        }

        val adsX = 0.0f
        val adsY = if (wType == WeaponType.PISTOL) -0.13f else -0.155f
        val adsZ = hipZ + 0.08f

        val gx = hipX + (adsX - hipX) * adsBlend + swayX
        val gy = hipY + (adsY - hipY) * adsBlend - swayY - reloadTilt * 0.14f + recoilKick * 0.018f
        val gz = hipZ + (adsZ - hipZ) * adsBlend + recoilKick * 0.075f - meleeThrust * 0.22f

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, gx, gy, gz)
        Matrix.rotateM(modelMatrix, 0, -2.5f * (1f - adsBlend) + meleeThrust * 28f, 0f, 1f, 0f)
        Matrix.rotateM(modelMatrix, 0, recoilKick * 8.5f - reloadTilt * 32f, 1f, 0f, 0f)
        Matrix.rotateM(modelMatrix, 0, reloadTilt * 24f - meleeThrust * 18f, 0f, 0f, 1f)

        val vmScale = when (wType) {
            WeaponType.PISTOL -> 0.85f
            WeaponType.SNIPER -> 0.78f
            else -> 0.82f
        }
        Matrix.scaleM(modelMatrix, 0, vmScale, vmScale, vmScale)

        GLES30.glUseProgram(litShader.programId)
        GLES30.glUniform3f(litShader.uCamPos, 0f, 0f, 0f)
        GLES30.glUniform3f(litShader.uFogColor, world.map.arenaType.skyR, world.map.arenaType.skyG, world.map.arenaType.skyB)
        Matrix.multiplyMM(mvpMatrix, 0, vmProjMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(litShader.uMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(litShader.uModel, 1, false, modelMatrix, 0)
        GLES30.glUniform3f(litShader.uTint, 1.18f, 1.18f, 1.20f)
        GLES30.glUniform1f(litShader.uFlash, recoilKick * 0.35f)
        wMesh.draw()

        if (recoilKick > 0.15f) {
            val barrelZ = when (wType) {
                WeaponType.PISTOL -> -0.26f
                WeaponType.SNIPER -> -0.78f
                else -> -0.64f
            }
            GLES30.glUseProgram(fxShader.programId)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            GLES30.glDepthMask(false)

            Matrix.translateM(modelMatrix, 0, 0f, 0.05f, barrelZ)
            Matrix.rotateM(modelMatrix, 0, animTime * 1400f, 0f, 0f, 1f)
            val fs = 0.09f + recoilKick * 0.11f
            Matrix.scaleM(modelMatrix, 0, fs, fs, fs * 1.4f)
            Matrix.multiplyMM(mvpMatrix, 0, vmProjMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(fxShader.uMvp, 1, false, mvpMatrix, 0)
            GLES30.glUniform4f(fxShader.uColor, 1.0f, 0.84f, 0.42f, recoilKick * 0.9f)
            sphereMesh.draw()

            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
        }
    }

    private fun drawLitMesh(mesh: GpuMesh, r: Float, g: Float, b: Float, flash: Float) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(litShader.uMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(litShader.uModel, 1, false, modelMatrix, 0)
        GLES30.glUniform3f(litShader.uTint, r, g, b)
        GLES30.glUniform1f(litShader.uFlash, flash)
        mesh.draw()
    }

    private fun drawSoldierPart(armor: GpuMesh, detail: GpuMesh, s: com.xcluice.dieforwin.game.SoldierEntity) {
        drawLitMesh(armor, s.tintR, s.tintG, s.tintB, s.hitFlash)
        drawLitMesh(detail, 1f, 1f, 1f, s.hitFlash)
    }

    private fun drawLimb(armor: GpuMesh, detail: GpuMesh, s: com.xcluice.dieforwin.game.SoldierEntity, px: Float, py: Float, angleDeg: Float) {
        System.arraycopy(baseMatrix, 0, modelMatrix, 0, 16)
        Matrix.translateM(modelMatrix, 0, px, py, 0f)
        Matrix.rotateM(modelMatrix, 0, angleDeg, 1f, 0f, 0f)
        drawSoldierPart(armor, detail, s)
    }

    private fun drawFxMesh(mesh: GpuMesh, r: Float, g: Float, b: Float, a: Float) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(fxShader.uMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniform4f(fxShader.uColor, r, g, b, a)
        mesh.draw()
    }

    private fun absSin(x: Float): Float {
        val s = sin(x)
        return if (s < 0f) -s else s
    }
}
