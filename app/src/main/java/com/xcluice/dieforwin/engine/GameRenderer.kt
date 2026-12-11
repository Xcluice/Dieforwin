package com.xcluice.dieforwin.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import com.xcluice.dieforwin.game.ArenaType
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.MatchPhase
import com.xcluice.dieforwin.game.SoldierEntity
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

    private lateinit var shadowShader: ShadowShader
    private lateinit var skyShader: SkyShader
    private lateinit var fastSkyShader: FastSkyShader
    private lateinit var litShader: LitShader
    private lateinit var fastLitShader: FastLitShader
    private lateinit var fxShader: FxShader
    private lateinit var bloomExtractShader: BloomExtractShader
    private lateinit var blurShader: BlurShader
    private lateinit var compositeShader: CompositeShader

    private lateinit var mapMesh: GpuMesh
    private lateinit var torsoA: GpuMesh
    private lateinit var torsoD: GpuMesh
    private lateinit var headMesh: GpuMesh
    private lateinit var upArmA: GpuMesh
    private lateinit var upArmD: GpuMesh
    private lateinit var foreArmA: GpuMesh
    private lateinit var foreArmD: GpuMesh
    private lateinit var thighA: GpuMesh
    private lateinit var thighD: GpuMesh
    private lateinit var shinA: GpuMesh
    private lateinit var shinD: GpuMesh

    private class Anim { var crouch = 0f; var sprint = 0f; var forward = 0f; var side = 0f }
    private val anims = HashMap<Int, Anim>()
    private val deathStart = HashMap<Int, Float>()
    private val rigInput = SoldierRig.Input()
    private val rigParts = Array(SoldierRig.PART_COUNT) { FloatArray(16) }
    private val staticStandParts = Array(SoldierRig.PART_COUNT) { FloatArray(16) }
    private val staticCrouchParts = Array(SoldierRig.PART_COUNT) { FloatArray(16) }
    private var activeFastLit = false
    private val soldierRoot = FloatArray(16)
    private val armMatrix = FloatArray(16)
    private lateinit var crateMesh: GpuMesh
    private lateinit var grenadeMesh: GpuMesh
    private lateinit var weaponMeshes: Map<WeaponType, GpuMesh>
    private lateinit var sphereMesh: GpuMesh
    private lateinit var cubeMesh: GpuMesh
    private lateinit var medkitMesh: GpuMesh
    private lateinit var pickupPadMesh: GpuMesh
    private lateinit var pickupRingMesh: GpuMesh

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val invVpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val baseMatrix = FloatArray(16)
    private val vmProjMatrix = FloatArray(16)
    private val lightProjMatrix = FloatArray(16)
    private val lightViewMatrix = FloatArray(16)
    private val lightSpaceMatrix = FloatArray(16)
    private val lightMvpMatrix = FloatArray(16)

    private val pointLightPos = FloatArray(16)
    private val pointLightCol = FloatArray(16)
    private val vmPointPos = FloatArray(16)
    private val vmPointCol = FloatArray(16)

    private val shadowSize = 1024
    private var shadowFbo = 0
    private var shadowTex = 0
    private var shadowReady = false

    private var pbrAlbedoTex = 0
    private var pbrNormalTex = 0
    private var pbrRmaTex = 0
    private var pbrReady = false

    /** Set from MainActivity; edited live from Settings > Performance. */
    val gfx = GraphicsConfig()
    private var lastFrameEndNs = 0L

    // Dynamic resolution scaling + smooth 60 FPS frame pacing
    private var dynamicScale = 1.0f
    private var emaRenderMs = 12.0f
    private var slowFrameStreak = 0
    private var fastFrameStreak = 0

    private var screenW = 1
    private var screenH = 1
    private var sceneW = 1
    private var sceneH = 1
    private var bloomW = 1
    private var bloomH = 1
    private var sceneFbo = 0
    private var sceneColorTex = 0
    private var sceneDepthRbo = 0
    private var bloomFboA = 0
    private var bloomTexA = 0
    private var bloomFboB = 0
    private var bloomTexB = 0
    private var postFboReady = false
    private var hdrFloatLinearSupported = false
    private var emptyVao = 0

    private var aspect = 16f / 9f
    private var lastTimeNs = 0L
    private var animTime = 0f
    private var ready = false
    private var adsBlend = 0f
    private var builtMapVersion = -1

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            onSurfaceCreatedInternal()
        } catch (t: Throwable) {
            Log.e("DieforwinGfx", "onSurfaceCreated failed", t)
            ready = false
        }
    }

    private fun onSurfaceCreatedInternal() {
        shadowFbo = 0; shadowTex = 0; shadowReady = false
        pbrAlbedoTex = 0; pbrNormalTex = 0; pbrRmaTex = 0; pbrReady = false
        sceneFbo = 0; sceneColorTex = 0; sceneDepthRbo = 0
        bloomFboA = 0; bloomTexA = 0; bloomFboB = 0; bloomTexB = 0
        postFboReady = false; emptyVao = 0
        dynamicScale = 1.0f; emaRenderMs = 12.0f; slowFrameStreak = 0; fastFrameStreak = 0

        val exts = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        val hasFloatColorBuf = exts.contains("EXT_color_buffer_float") || exts.contains("EXT_color_buffer_half_float")
        val hasHalfLinear = exts.contains("OES_texture_half_float_linear") || exts.contains("EXT_color_buffer_float")
        hdrFloatLinearSupported = hasFloatColorBuf && hasHalfLinear

        GLES30.glClearColor(0.10f, 0.14f, 0.22f, 1.0f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        shadowShader = ShadowShader()
        skyShader = SkyShader()
        fastSkyShader = FastSkyShader()
        litShader = LitShader()
        fastLitShader = FastLitShader()
        SoldierRig.pose(SoldierRig.Input(), staticStandParts)
        SoldierRig.pose(SoldierRig.Input().apply { crouch = 1f }, staticCrouchParts)
        fxShader = FxShader()
        bloomExtractShader = BloomExtractShader()
        blurShader = BlurShader()
        compositeShader = CompositeShader()

        val vaos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        emptyVao = vaos[0]

        initShadowFbo()
        pbrAlbedoTex = loadPbrTex2D("textures/pbr_albedo.webp")
        pbrNormalTex = loadPbrTex2D("textures/pbr_normal.webp")
        pbrRmaTex = loadPbrTex2D("textures/pbr_rma.webp")
        pbrReady = pbrAlbedoTex != 0 && pbrNormalTex != 0 && pbrRmaTex != 0

        mapMesh = world.map.buildGpuMesh()
        builtMapVersion = world.map.mapVersion
        fun load(name: String) = MeshLoader.loadDfm(context, "models/$name.dfm")
        torsoA = load("soldier_torso_a"); torsoD = load("soldier_torso_d")
        headMesh = load("soldier_head")
        upArmA = load("soldier_uparm_a"); upArmD = load("soldier_uparm_d")
        foreArmA = load("soldier_forearm_a"); foreArmD = load("soldier_forearm_d")
        thighA = load("soldier_thigh_a"); thighD = load("soldier_thigh_d")
        shinA = load("soldier_shin_a"); shinD = load("soldier_shin_d")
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
        medkitMesh = MeshLoader.buildMedkitMesh()
        pickupPadMesh = MeshLoader.buildPickupPadMesh()
        pickupRingMesh = MeshLoader.buildPickupRingMesh()
        lastTimeNs = System.nanoTime()
        ready = true
    }

    /** Uploads a 4x4 WebP PBR atlas via standard GL_TEXTURE_2D + GLUtils.texImage2D (universal Oreo+ compatibility). */
    private fun loadPbrTex2D(assetPath: String): Int {
        return try {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            val bmp = context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return 0
            val texs = IntArray(1)
            GLES30.glGenTextures(1, texs, 0)
            val texId = texs[0]
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
            bmp.recycle()
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            texId
        } catch (t: Throwable) {
            Log.e("DieforwinGfx", "Failed to load PBR atlas $assetPath", t)
            0
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        try {
            screenW = width.coerceAtLeast(1)
            screenH = height.coerceAtLeast(1)
            GLES30.glViewport(0, 0, screenW, screenH)
            aspect = screenW.toFloat() / screenH.toFloat()
            if (gfx.bloom) {
                val rw = (screenW * dynamicScale).toInt().coerceAtLeast(320)
                val rh = (screenH * dynamicScale).toInt().coerceAtLeast(180)
                initPostFbos(rw, rh)
            } else {
                releasePostFbos()
            }
        } catch (t: Throwable) {
            Log.e("DieforwinGfx", "onSurfaceChanged failed", t)
            postFboReady = false
        }
    }

    private fun initShadowFbo() {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        val fbos = IntArray(1)
        val texs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        shadowFbo = fbos[0]
        shadowTex = texs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24,
            shadowSize, shadowSize, 0,
            GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
            GLES30.GL_TEXTURE_2D, shadowTex, 0
        )
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        shadowReady = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun releasePostFbos() {
        if (sceneFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(sceneFbo), 0)
        if (sceneColorTex != 0) GLES30.glDeleteTextures(1, intArrayOf(sceneColorTex), 0)
        if (sceneDepthRbo != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(sceneDepthRbo), 0)
        if (bloomFboA != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(bloomFboA), 0)
        if (bloomTexA != 0) GLES30.glDeleteTextures(1, intArrayOf(bloomTexA), 0)
        if (bloomFboB != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(bloomFboB), 0)
        if (bloomTexB != 0) GLES30.glDeleteTextures(1, intArrayOf(bloomTexB), 0)
        sceneFbo = 0; sceneColorTex = 0; sceneDepthRbo = 0
        bloomFboA = 0; bloomTexA = 0; bloomFboB = 0; bloomTexB = 0
        postFboReady = false
    }

    private fun initPostFbos(w: Int, h: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        releasePostFbos()
        sceneW = w.coerceAtLeast(320)
        sceneH = h.coerceAtLeast(180)
        if (!hdrFloatLinearSupported) {
            postFboReady = false
            return
        }
        bloomW = (sceneW / 4).coerceAtLeast(64)
        bloomH = (sceneH / 4).coerceAtLeast(64)

        if (tryBuildPostPipeline(sceneW, sceneH, GLES30.GL_RGBA16F, GLES30.GL_HALF_FLOAT)) {
            postFboReady = true
        } else {
            releasePostFbos()
            postFboReady = false
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun tryBuildPostPipeline(w: Int, h: Int, internalFmt: Int, pixelType: Int): Boolean {
        val fbos = IntArray(3)
        val texs = IntArray(3)
        val rbos = IntArray(1)
        GLES30.glGenFramebuffers(3, fbos, 0)
        GLES30.glGenTextures(3, texs, 0)
        GLES30.glGenRenderbuffers(1, rbos, 0)

        sceneFbo = fbos[0]; bloomFboA = fbos[1]; bloomFboB = fbos[2]
        sceneColorTex = texs[0]; bloomTexA = texs[1]; bloomTexB = texs[2]
        sceneDepthRbo = rbos[0]

        fun setupColorTex(tex: Int, tw: Int, th: Int) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internalFmt, tw, th, 0, GLES30.GL_RGBA, pixelType, null)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        }

        setupColorTex(sceneColorTex, w, h)
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, sceneDepthRbo)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, w, h)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, sceneColorTex, 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, sceneDepthRbo)
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) return false

        setupColorTex(bloomTexA, bloomW, bloomH)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, bloomTexA, 0)
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) return false

        setupColorTex(bloomTexB, bloomW, bloomH)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboB)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, bloomTexB, 0)
        return GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
    }

    override fun onDrawFrame(gl: GL10?) {
        try {
            onDrawFrameInternal()
        } catch (t: Throwable) {
            Log.e("DieforwinGfx", "onDrawFrame failed", t)
        }
    }

    private fun updateDynamicResolution(renderMs: Float) {
        if (!postFboReady || screenW <= 1 || screenH <= 1) return
        emaRenderMs = emaRenderMs * 0.90f + renderMs * 0.10f
        val targetBudgetMs = if (gfx.fpsCap in 1..45) 26.0f else 18.5f
        if (emaRenderMs > targetBudgetMs) {
            slowFrameStreak++
            fastFrameStreak = 0
            if (slowFrameStreak >= 45 && dynamicScale > 0.65f) {
                dynamicScale = (dynamicScale - 0.10f).coerceAtLeast(0.65f)
                slowFrameStreak = 0
                initPostFbos((screenW * dynamicScale).toInt(), (screenH * dynamicScale).toInt())
            }
        } else if (emaRenderMs < targetBudgetMs - 5.5f) {
            fastFrameStreak++
            slowFrameStreak = 0
            if (fastFrameStreak >= 180 && dynamicScale < 1.0f) {
                dynamicScale = (dynamicScale + 0.10f).coerceAtMost(1.0f)
                fastFrameStreak = 0
                initPostFbos((screenW * dynamicScale).toInt(), (screenH * dynamicScale).toInt())
            }
        } else {
            slowFrameStreak = (slowFrameStreak - 1).coerceAtLeast(0)
        }
    }

    private fun onDrawFrameInternal() {
        if (!ready) return
        val cap = gfx.fpsCap
        if (cap > 0) {
            val targetNs = 1_000_000_000L / cap
            val deadlineNs = lastFrameEndNs + targetNs
            val remainingNs = deadlineNs - System.nanoTime()
            val useSpinWait = cap >= 60 && android.os.Build.VERSION.SDK_INT >= 29
            if (useSpinWait) {
                if (remainingNs > 2_000_000L) {
                    try { Thread.sleep((remainingNs - 1_500_000L) / 1_000_000L) } catch (_: InterruptedException) {}
                }
                while (System.nanoTime() < deadlineNs) {
                    Thread.yield()
                }
            } else if (remainingNs > 1_000_000L) {
                try { Thread.sleep(remainingNs / 1_000_000L) } catch (_: InterruptedException) {}
            }
        }
        val frameStartNs = System.nanoTime()
        lastFrameEndNs = frameStartNs
        val now = frameStartNs
        val realDt = ((now - lastTimeNs) / 1_000_000_000.0f).coerceIn(0.001f, 0.2f)
        val dt = realDt.coerceAtMost(0.05f)
        lastTimeNs = now
        animTime += dt

        val noAnim = !gfx.animations
        val fastMode = (noAnim || (!gfx.shadows && !gfx.bloom)) && fastLitShader.programId != 0 && fastSkyShader.programId != 0
        val maxSteps = if (fastMode) 2 else 5
        val steps = kotlin.math.ceil(realDt / 0.04f).toInt().coerceIn(1, maxSteps)
        val stepDt = realDt / steps
        for (i in 0 until steps) world.update(stepDt)
        onFrameTick()

        val p = world.playerOrNull ?: return
        val isFpsActive = firstPerson && world.phase == MatchPhase.PLAYING && world.matchIntroTimer <= 0.01f && p.alive
        val targetAds = if (p.aiming) 1f else 0f
        adsBlend = if (noAnim) targetAds else adsBlend + (targetAds - adsBlend) * (dt * 14f).coerceAtMost(1f)

        if (world.map.mapVersion != builtMapVersion) {
            mapMesh.release()
            mapMesh = world.map.buildGpuMesh()
            builtMapVersion = world.map.mapVersion
        }
        val arena = world.map.arenaType

        if (!noAnim) updateSoldierAnims(dt)
        renderShadowPass(arena)

        if (gfx.bloom && !postFboReady && hdrFloatLinearSupported && screenW > 1 && screenH > 1) {
            initPostFbos((screenW * dynamicScale).toInt(), (screenH * dynamicScale).toInt())
        } else if (!gfx.bloom && postFboReady) {
            releasePostFbos()
        }
        val usePost = postFboReady && gfx.bloom
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, if (usePost) sceneFbo else 0)
        GLES30.glViewport(0, 0, if (usePost) sceneW else screenW, if (usePost) sceneH else screenH)
        GLES30.glClearColor(arena.horizonR, arena.horizonG, arena.horizonB, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        Matrix.perspectiveM(projMatrix, 0, world.currentFov, aspect, 0.12f, 240f)

        var camX = world.camPos.x
        var camY = world.camPos.y
        var camZ = world.camPos.z
        var lookX = world.camLookAt.x
        var lookY = world.camLookAt.y
        var lookZ = world.camLookAt.z

        if (isFpsActive) {
            val fwd = MathUtil.forwardFromYawPitch(p.yaw, p.pitch)
            if (noAnim) {
                camX = p.pos.x
                camY = p.pos.y + p.eyeHeight
                camZ = p.pos.z
                lookX = camX + fwd.x * 20f
                lookY = camY + fwd.y * 20f
                lookZ = camZ + fwd.z * 20f
            } else {
                val speed01 = (p.vel.horizLength() / 7.5f).coerceIn(0f, 1f)
                val bobY = sin(p.walkCycle * 2f) * 0.032f * speed01 * (1f - adsBlend * 0.65f)
                val shakeAmt = world.camShake * 0.115f
                val sx = sin(animTime * 68f) * shakeAmt
                val sy = cos(animTime * 59f) * shakeAmt * 0.85f
                camX = p.pos.x + sx
                camY = p.pos.y + p.eyeHeight + bobY + sy
                camZ = p.pos.z
                lookX = camX + fwd.x * 20f + sin(animTime * 74f) * world.camShake * 0.24f
                lookY = camY + fwd.y * 20f + cos(animTime * 63f) * world.camShake * 0.28f
                lookZ = camZ + fwd.z * 20f
            }
        }

        val upTiltX = if (!noAnim && isFpsActive && world.camShake > 0.02f) sin(animTime * 52f) * world.camShake * 0.055f else 0f
        Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, lookX, lookY, lookZ, upTiltX, 1f, 0f)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
        world.hudViewProjection = vpMatrix.copyOf()
        Matrix.invertM(invVpMatrix, 0, vpMatrix, 0)

        activeFastLit = fastMode
        val shadowFlag = if (!fastMode && shadowReady && gfx.shadows) 1f else 0f

        if (fastMode) {
            GLES30.glUseProgram(fastLitShader.programId)
            GLES30.glUniform1f(fastLitShader.uHasPbr, if (pbrReady) 1f else 0f)
            if (pbrReady) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, pbrAlbedoTex)
                GLES30.glUniform1i(fastLitShader.uAlbedoTex, 1)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            }
            GLES30.glUniform3f(fastLitShader.uCamPos, camX, camY, camZ)
            GLES30.glUniform3f(fastLitShader.uSunDir, arena.sunDirX, arena.sunDirY, arena.sunDirZ)
            GLES30.glUniform3f(fastLitShader.uSunColor, arena.sunR, arena.sunG, arena.sunB)
            GLES30.glUniform3f(fastLitShader.uZenithColor, arena.zenithR, arena.zenithG, arena.zenithB)
            GLES30.glUniform3f(fastLitShader.uHorizonColor, arena.horizonR, arena.horizonG, arena.horizonB)
            GLES30.glUniform3f(fastLitShader.uGroundColor, arena.groundR, arena.groundG, arena.groundB)
            GLES30.glUniform1f(fastLitShader.uFogDensity, arena.fogDensity)
        } else {
            gatherDynamicPointLights()
            GLES30.glUseProgram(litShader.programId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            if (shadowReady && gfx.shadows) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
            }
            GLES30.glUniform1i(litShader.uShadowMap, 0)
            GLES30.glUniform1f(litShader.uShadowTexel, 1.0f / shadowSize.toFloat())
            GLES30.glUniform1f(litShader.uHasPbr, if (pbrReady) 1f else 0f)

            if (pbrReady) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, pbrAlbedoTex)
                GLES30.glUniform1i(litShader.uAlbedoTex, 1)

                GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, pbrNormalTex)
                GLES30.glUniform1i(litShader.uNormalTex, 2)

                GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, pbrRmaTex)
                GLES30.glUniform1i(litShader.uRmaTex, 3)

                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            }

            GLES30.glUniformMatrix4fv(litShader.uLightSpace, 1, false, lightSpaceMatrix, 0)
            GLES30.glUniform3f(litShader.uCamPos, camX, camY, camZ)
            GLES30.glUniform3f(litShader.uSunDir, arena.sunDirX, arena.sunDirY, arena.sunDirZ)
            GLES30.glUniform3f(litShader.uEnvUp, 0f, 1f, 0f)
            GLES30.glUniform3f(litShader.uSunColor, arena.sunR, arena.sunG, arena.sunB)
            GLES30.glUniform3f(litShader.uZenithColor, arena.zenithR, arena.zenithG, arena.zenithB)
            GLES30.glUniform3f(litShader.uHorizonColor, arena.horizonR, arena.horizonG, arena.horizonB)
            GLES30.glUniform3f(litShader.uGroundColor, arena.groundR, arena.groundG, arena.groundB)
            GLES30.glUniform1f(litShader.uFogDensity, arena.fogDensity)
            GLES30.glUniform4fv(litShader.uPointLightPos, 4, pointLightPos, 0)
            GLES30.glUniform4fv(litShader.uPointLightCol, 4, pointLightCol, 0)
            GLES30.glUniform1f(litShader.uToneMapDirect, if (usePost) 0f else 1f)
        }

        if (!fastMode) GLES30.glUniform4f(litShader.uMaterial, 0.06f, 0.80f, 0f, shadowFlag)
        Matrix.setIdentityM(modelMatrix, 0)
        drawLitMesh(mapMesh, 1f, 1f, 1f, 0f)

        if (!fastMode) GLES30.glUniform4f(litShader.uMaterial, 0.14f, 0.68f, 2f, shadowFlag)
        for (c in world.map.crates) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, c.x, c.y, c.z)
            Matrix.rotateM(modelMatrix, 0, c.yawDeg, 0f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, c.scale, c.scale, c.scale)
            drawLitMesh(crateMesh, 0.96f, 0.95f, 0.90f, 0f)
        }

        for (pk in world.map.pickups) {
            if (pk.cooldown > 0f) continue
            val bob = if (noAnim) 0f else sin(animTime * 2.8f + pk.x * 0.7f + pk.z * 0.5f) * 0.10f
            // Low-profile octagonal tactical supply pad beneath every drop
            if (!fastMode) GLES30.glUniform4f(litShader.uMaterial, 0.52f, 0.38f, 2f, shadowFlag)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, pk.x, pk.y - 0.48f, pk.z)
            drawLitMesh(pickupPadMesh, 0.92f, 0.94f, 0.98f, 0.04f)

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, pk.x, pk.y + 0.06f + bob, pk.z)
            if (!noAnim) Matrix.rotateM(modelMatrix, 0, animTime * 68f + pk.x * 19f, 0f, 1f, 0f)
            if (pk.weaponType != null) {
                if (!fastMode) GLES30.glUniform4f(litShader.uMaterial, 0.84f, 0.24f, 1f, shadowFlag)
                Matrix.rotateM(modelMatrix, 0, 16f, 0f, 0f, 1f)
                Matrix.scaleM(modelMatrix, 0, 1.28f, 1.28f, 1.28f)
                drawLitMesh(weaponMeshes[pk.weaponType]!!, 1.18f, 1.14f, 1.06f, 0.12f)
            } else {
                if (!fastMode) GLES30.glUniform4f(litShader.uMaterial, 0.32f, 0.42f, 2f, shadowFlag)
                Matrix.rotateM(modelMatrix, 0, 12f, 1f, 0f, 0.4f)
                Matrix.scaleM(modelMatrix, 0, 1.12f, 1.12f, 1.12f)
                drawLitMesh(medkitMesh, 1.02f, 1.02f, 1.00f, 0.10f)
            }
        }

        val hidePlayerBody = isFpsActive || (p.aiming && p.activeWeapon.type.isSniperScope)
        for (s in world.soldiers) {
            if (!s.alive) {
                if (noAnim) continue
                val since = animTime - deathStart.getOrPut(s.id) { animTime }
                if (since < DEATH_ANIM_SEC && !s.isPlayer) drawSoldier(s, (since / 0.55f).coerceAtMost(1f), shadowFlag, false)
                continue
            }
            deathStart.remove(s.id)
            if (s.isPlayer && hidePlayerBody) continue
            drawSoldier(s, 0f, shadowFlag, noAnim)
        }

        if (!fastMode) GLES30.glUniform4f(litShader.uMaterial, 0.45f, 0.42f, 2f, shadowFlag)
        for (g in world.grenades) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, g.pos.x, g.pos.y, g.pos.z)
            if (!noAnim) Matrix.rotateM(modelMatrix, 0, animTime * 360f, 1f, 0.6f, 0.3f)
            Matrix.scaleM(modelMatrix, 0, 1.6f, 1.6f, 1.6f)
            val gFlash = if (!noAnim && (animTime * 10).toInt() % 2 == 0) 0.55f else 0f
            drawLitMesh(grenadeMesh, 0.95f, 0.95f, 0.90f, gFlash)
        }

        // Ejecting gleaming brass shell casings
        val lowFx = fastMode
        if (!lowFx && world.shellCasings.isNotEmpty()) {
            GLES30.glUniform4f(litShader.uMaterial, 0.92f, 0.22f, 1f, 0f)
            for (c in world.shellCasings) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, c.pos.x, c.pos.y, c.pos.z)
                Matrix.rotateM(modelMatrix, 0, c.rotDeg, 1f, 0.4f, 0.7f)
                Matrix.scaleM(modelMatrix, 0, 0.024f, 0.024f, 0.068f)
                drawLitMesh(cubeMesh, 1.18f, 0.92f, 0.36f, 0.15f)
            }
        }

        // Draw sky AFTER opaque world geometry so Early-Z skips ~75% of sky pixels
        drawSkyDome(arena, usePost, fastMode)

        GLES30.glUseProgram(fxShader.programId)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        GLES30.glDepthMask(false)

        val fxScale = if (usePost) 1.0f else 0.55f
        // Holographic beacon rings under active weapon & medkit drops
        for (pk in world.map.pickups) {
            if (pk.cooldown > 0f) continue
            val pulse = if (noAnim) 0.72f else (0.58f + 0.34f * sin(animTime * 4.0f + pk.x))
            val rScale = if (noAnim) 1.0f else (0.94f + 0.10f * sin(animTime * 3.2f + pk.z))
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, pk.x, pk.y - 0.41f, pk.z)
            Matrix.scaleM(modelMatrix, 0, rScale, 1f, rScale)
            if (pk.weaponType != null) {
                drawFxMesh(pickupRingMesh, 1.95f * fxScale, 1.48f * fxScale, 0.38f * fxScale, 0.55f * pulse)
            } else {
                drawFxMesh(pickupRingMesh, 0.28f * fxScale, 1.85f * fxScale, 0.72f * fxScale, 0.58f * pulse)
            }
        }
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
            Matrix.scaleM(modelMatrix, 0, 0.028f, 0.028f, len)
            val alpha = (tr.life / tr.maxLife).coerceIn(0f, 1f) * 0.90f
            if (tr.isPlayer) {
                drawFxMesh(cubeMesh, 2.20f * fxScale, 1.55f * fxScale, 0.52f * fxScale, alpha)
            } else {
                drawFxMesh(cubeMesh, 1.75f * fxScale, 1.35f * fxScale, 0.92f * fxScale, alpha * 0.80f)
            }
        }

        // Additive bullet impact sparks
        if (!lowFx) for (sp in world.impactSparks) {
            val frac = (sp.life / sp.maxLife).coerceIn(0f, 1f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, sp.pos.x, sp.pos.y, sp.pos.z)
            Matrix.scaleM(modelMatrix, 0, 0.055f, 0.055f, 0.055f)
            drawFxMesh(cubeMesh, 2.55f * fxScale, 1.65f * fxScale, 0.45f * fxScale, frac * 0.92f)
        }

        for (ex in world.explosions) {
            val progress = 1f - (ex.life / ex.maxLife)
            val rad = 0.6f + progress * ex.radius
            val alpha = (ex.life / ex.maxLife).coerceIn(0f, 1f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, ex.pos.x, ex.pos.y + 0.4f, ex.pos.z)
            Matrix.scaleM(modelMatrix, 0, rad, rad * 0.85f, rad)
            drawFxMesh(sphereMesh, 2.40f * fxScale, 1.15f * fxScale, 0.32f * fxScale, alpha * 0.72f)
        }

        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        // Persistent dark scorched bullet-hole impact decals
        if (!lowFx) for (dc in world.impactDecals) {
            val frac = (dc.life / 2.5f).coerceIn(0f, 1f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, dc.pos.x, dc.pos.y, dc.pos.z)
            Matrix.scaleM(modelMatrix, 0, dc.size, dc.size, dc.size)
            drawFxMesh(sphereMesh, 0.06f, 0.06f, 0.07f, frac * 0.72f)
        }

        // Expanding grenade smoke plumes
        if (!noAnim) for ((smIdx, sm) in world.smokePuffs.withIndex()) {
            if (lowFx && (smIdx and 1) != 0) continue
            val prog = (1f - (sm.life / sm.maxLife)).coerceIn(0f, 1f)
            val rad = sm.startRadius + (sm.endRadius - sm.startRadius) * prog
            val fadeIn = (prog / 0.14f).coerceIn(0f, 1f)
            val fadeOut = ((1f - prog) / 0.55f).coerceIn(0f, 1f)
            val alpha = fadeIn * fadeOut * 0.52f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, sm.pos.x, sm.pos.y, sm.pos.z)
            Matrix.scaleM(modelMatrix, 0, rad, rad * 0.88f, rad)
            drawFxMesh(sphereMesh, 0.24f, 0.25f, 0.27f, alpha)
        }

        if (!noAnim) for (bl in world.bloodFx) {
            val frac = (bl.life / bl.maxLife).coerceIn(0f, 1f)
            val rad = bl.size * (0.8f + (1f - frac) * 1.15f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, bl.pos.x, bl.pos.y, bl.pos.z)
            Matrix.scaleM(modelMatrix, 0, rad, rad, rad)
            drawFxMesh(sphereMesh, 0.46f, 0.03f, 0.04f, frac * 0.48f)
        }

        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)

        if (isFpsActive && !(p.aiming && p.activeWeapon.type.isSniperScope)) {
            drawFirstPersonWeapon(p, arena, usePost, fastMode, noAnim)
        }

        if (usePost) {
            renderPostProcess()
            val renderMs = (System.nanoTime() - frameStartNs) / 1_000_000f
            updateDynamicResolution(renderMs)
        }
    }

    private fun renderShadowPass(arena: ArenaType) {
        if (!shadowReady || !gfx.shadows) return
        val sunLen = sqrt(arena.sunDirX * arena.sunDirX + arena.sunDirY * arena.sunDirY + arena.sunDirZ * arena.sunDirZ).coerceAtLeast(0.001f)
        val focus = world.playerOrNull
        val cx = if (focus != null && world.map.halfSize > 34f) kotlin.math.floor(focus.pos.x / 2f) * 2f else 0f
        val cz = if (focus != null && world.map.halfSize > 34f) kotlin.math.floor(focus.pos.z / 2f) * 2f else 0f
        val sx = cx + (arena.sunDirX / sunLen) * 58f
        val sy = (arena.sunDirY / sunLen) * 58f
        val sz = cz + (arena.sunDirZ / sunLen) * 58f

        Matrix.orthoM(lightProjMatrix, 0, -46f, 46f, -46f, 46f, 2f, 132f)
        Matrix.setLookAtM(lightViewMatrix, 0, sx, sy, sz, cx, 0f, cz, 0f, 1f, 0f)
        Matrix.multiplyMM(lightSpaceMatrix, 0, lightProjMatrix, 0, lightViewMatrix, 0)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glViewport(0, 0, shadowSize, shadowSize)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glUseProgram(shadowShader.programId)

        GLES30.glUniformMatrix4fv(shadowShader.uLightMvp, 1, false, lightSpaceMatrix, 0)
        mapMesh.draw()

        for (c in world.map.crates) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, c.x, c.y, c.z)
            Matrix.rotateM(modelMatrix, 0, c.yawDeg, 0f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, c.scale, c.scale, c.scale)
            Matrix.multiplyMM(lightMvpMatrix, 0, lightSpaceMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(shadowShader.uLightMvp, 1, false, lightMvpMatrix, 0)
            crateMesh.draw()
        }

        for (s in world.soldiers) {
            if (!s.alive) continue
            poseSoldier(s, 0f)
            for (part in SHADOW_PARTS) {
                Matrix.multiplyMM(modelMatrix, 0, soldierRoot, 0, rigParts[part.first], 0)
                Matrix.multiplyMM(lightMvpMatrix, 0, lightSpaceMatrix, 0, modelMatrix, 0)
                GLES30.glUniformMatrix4fv(shadowShader.uLightMvp, 1, false, lightMvpMatrix, 0)
                shadowMesh(part.second).draw()
            }
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun drawSkyDome(arena: ArenaType, usePost: Boolean, fastMode: Boolean) {
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        if (fastMode) {
            GLES30.glUseProgram(fastSkyShader.programId)
            GLES30.glUniformMatrix4fv(fastSkyShader.uInvVp, 1, false, invVpMatrix, 0)
            GLES30.glUniform3f(fastSkyShader.uSunDir, arena.sunDirX, arena.sunDirY, arena.sunDirZ)
            GLES30.glUniform3f(fastSkyShader.uSunColor, arena.sunR, arena.sunG, arena.sunB)
            GLES30.glUniform3f(fastSkyShader.uZenithColor, arena.zenithR, arena.zenithG, arena.zenithB)
            GLES30.glUniform3f(fastSkyShader.uHorizonColor, arena.horizonR, arena.horizonG, arena.horizonB)
            GLES30.glUniform3f(fastSkyShader.uGroundColor, arena.groundR, arena.groundG, arena.groundB)
        } else {
            GLES30.glUseProgram(skyShader.programId)
            GLES30.glUniformMatrix4fv(skyShader.uInvVp, 1, false, invVpMatrix, 0)
            GLES30.glUniform3f(skyShader.uSunDir, arena.sunDirX, arena.sunDirY, arena.sunDirZ)
            GLES30.glUniform3f(skyShader.uSunColor, arena.sunR, arena.sunG, arena.sunB)
            GLES30.glUniform3f(skyShader.uZenithColor, arena.zenithR, arena.zenithG, arena.zenithB)
            GLES30.glUniform3f(skyShader.uHorizonColor, arena.horizonR, arena.horizonG, arena.horizonB)
            GLES30.glUniform3f(skyShader.uGroundColor, arena.groundR, arena.groundG, arena.groundB)
            GLES30.glUniform1f(skyShader.uTime, animTime)
            GLES30.glUniform1f(skyShader.uToneMapDirect, if (usePost) 0f else 1f)
        }

        GLES30.glBindVertexArray(emptyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)

        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)
        GLES30.glDepthFunc(GLES30.GL_LESS)
    }

    private fun gatherDynamicPointLights() {
        for (i in 0 until 16) {
            pointLightPos[i] = 0f
            pointLightCol[i] = 0f
        }
        var idx = 0

        for (ex in world.explosions) {
            if (idx >= 4) break
            val alpha = (ex.life / ex.maxLife).coerceIn(0f, 1f)
            val o = idx * 4
            pointLightPos[o] = ex.pos.x
            pointLightPos[o + 1] = ex.pos.y + 1.0f
            pointLightPos[o + 2] = ex.pos.z
            pointLightPos[o + 3] = 15.0f
            pointLightCol[o] = 2.6f
            pointLightCol[o + 1] = 1.15f
            pointLightCol[o + 2] = 0.30f
            pointLightCol[o + 3] = alpha * 5.0f
            idx++
        }

        for (s in world.soldiers) {
            if (idx >= 4) break
            if (!s.alive || s.muzzleFlash <= 0.08f) continue
            val fwdX = -sin(s.yaw)
            val fwdZ = -cos(s.yaw)
            val o = idx * 4
            pointLightPos[o] = s.pos.x + fwdX * 0.9f
            pointLightPos[o + 1] = s.pos.y + (if (s.crouching) 1.0f else 1.4f)
            pointLightPos[o + 2] = s.pos.z + fwdZ * 0.9f
            pointLightPos[o + 3] = 8.5f
            pointLightCol[o] = 2.4f
            pointLightCol[o + 1] = 1.35f
            pointLightCol[o + 2] = 0.45f
            pointLightCol[o + 3] = s.muzzleFlash * 3.6f
            idx++
        }
    }

    private fun renderPostProcess() {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glBindVertexArray(emptyVao)

        val bloomOn = gfx.bloom
        if (bloomOn) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
            GLES30.glViewport(0, 0, bloomW, bloomH)
            GLES30.glUseProgram(bloomExtractShader.programId)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
            GLES30.glUniform1i(bloomExtractShader.uSceneTex, 0)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

            GLES30.glUseProgram(blurShader.programId)
            GLES30.glUniform1i(blurShader.uTex, 0)
            val invW = 1.0f / bloomW.toFloat()
            val invH = 1.0f / bloomH.toFloat()
            for (pass in 0 until 2) {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboB)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA)
                GLES30.glUniform2f(blurShader.uTexelDir, invW * (1f + pass * 0.7f), 0f)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexB)
                GLES30.glUniform2f(blurShader.uTexelDir, 0f, invH * (1f + pass * 0.7f))
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            }
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, screenW, screenH)
        GLES30.glUseProgram(compositeShader.programId)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
        GLES30.glUniform1i(compositeShader.uSceneTex, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA)
        GLES30.glUniform1i(compositeShader.uBloomTex, 1)
        GLES30.glUniform1f(compositeShader.uBloomStrength, if (bloomOn) 0.28f else 0f)
        GLES30.glUniform1f(compositeShader.uExposure, 1.16f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindVertexArray(0)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun drawFirstPersonWeapon(
        p: com.xcluice.dieforwin.game.SoldierEntity,
        arena: ArenaType,
        usePost: Boolean,
        fastMode: Boolean,
        noAnim: Boolean
    ) {
        val wType = p.activeWeapon.type
        val wMesh = weaponMeshes[wType] ?: return

        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        Matrix.perspectiveM(vmProjMatrix, 0, 54f, aspect, 0.03f, 12f)

        val speed01 = if (noAnim) 0f else (p.vel.horizLength() / 7.5f).coerceIn(0f, 1f)
        val swayX = if (noAnim) 0f else cos(p.walkCycle) * 0.020f * speed01 * (1f - adsBlend * 0.75f)
        val swayY = if (noAnim) 0f else absSin(p.walkCycle) * 0.016f * speed01 * (1f - adsBlend * 0.75f)
        val recoilKick = if (noAnim) 0f else p.muzzleFlash.coerceIn(0f, 1f)
        val isReloading = !noAnim && p.reloadTimer > 0f
        val relProg = if (isReloading) (1f - (p.reloadTimer / wType.reloadTime)).coerceIn(0f, 1f) else 0f
        val relEnv = if (isReloading) sin(relProg * Math.PI.toFloat()) else 0f
        val meleeThrust = if (noAnim) 0f else sin(p.meleeAnim * Math.PI.toFloat())

        val hipX = when (wType) {
            WeaponType.PISTOL -> 0.21f
            WeaponType.SNIPER -> 0.27f
            else -> 0.25f
        }
        val hipY = when (wType) {
            WeaponType.PISTOL -> -0.19f
            WeaponType.SNIPER -> -0.24f
            else -> -0.23f
        }
        val hipZ = when (wType) {
            WeaponType.PISTOL -> -0.44f
            WeaponType.SNIPER -> -0.74f
            else -> -0.62f
        }

        val adsX = 0.0f
        val adsY = when (wType) {
            WeaponType.PISTOL -> -0.104f
            WeaponType.SHOTGUN -> -0.098f
            else -> -0.142f
        }
        val adsZ = hipZ + 0.08f

        var relDx = 0f; var relDy = 0f; var relDz = 0f
        var relPitch = 0f; var relYaw = 0f; var relRoll = 0f
        if (isReloading) {
            when (wType) {
                WeaponType.RIFLE -> {
                    val magSlap = if (relProg in 0.56f..0.72f) sin(((relProg - 0.56f) / 0.16f) * Math.PI.toFloat()) else 0f
                    val boltRack = if (relProg in 0.78f..0.95f) sin(((relProg - 0.78f) / 0.17f) * Math.PI.toFloat()) else 0f
                    relDx = -0.055f * relEnv
                    relDy = -0.085f * relEnv + 0.032f * magSlap - 0.012f * boltRack
                    relDz = 0.04f * relEnv + 0.045f * boltRack
                    relPitch = -16f * relEnv + 9f * magSlap - 6f * boltRack
                    relYaw = 14f * relEnv
                    relRoll = 36f * relEnv - 14f * boltRack
                }
                WeaponType.SHOTGUN -> {
                    val shellPulse = if (relProg in 0.12f..0.76f) absSin(((relProg - 0.12f) / 0.64f) * 4f * Math.PI.toFloat()) else 0f
                    val pumpRack = if (relProg in 0.80f..0.96f) sin(((relProg - 0.80f) / 0.16f) * Math.PI.toFloat()) else 0f
                    relDx = -0.04f * relEnv
                    relDy = -0.06f * relEnv + 0.024f * shellPulse - 0.018f * pumpRack
                    relDz = 0.055f * pumpRack
                    relPitch = 24f * relEnv + 5f * shellPulse - 12f * pumpRack
                    relYaw = 12f * relEnv
                    relRoll = 28f * relEnv - 10f * pumpRack
                }
                WeaponType.SNIPER -> {
                    val boltCycle = if (relProg in 0.70f..0.94f) sin(((relProg - 0.70f) / 0.24f) * Math.PI.toFloat()) else 0f
                    relDx = -0.05f * relEnv + 0.025f * boltCycle
                    relDy = -0.105f * relEnv + 0.025f * boltCycle
                    relDz = 0.065f * boltCycle
                    relPitch = -22f * relEnv + 12f * boltCycle
                    relYaw = 16f * relEnv - 8f * boltCycle
                    relRoll = 32f * relEnv - 18f * boltCycle
                }
                WeaponType.PISTOL -> {
                    val magSeat = if (relProg in 0.45f..0.68f) sin(((relProg - 0.45f) / 0.23f) * Math.PI.toFloat()) else 0f
                    val slideSnap = if (relProg in 0.78f..0.95f) sin(((relProg - 0.78f) / 0.17f) * Math.PI.toFloat()) else 0f
                    relDx = -0.045f * relEnv
                    relDy = -0.07f * relEnv + 0.036f * magSeat
                    relDz = 0.035f * slideSnap
                    relPitch = 18f * relEnv + 10f * magSeat - 8f * slideSnap
                    relYaw = 18f * relEnv
                    relRoll = 42f * relEnv - 15f * slideSnap
                }
            }
        }

        val gx = hipX + (adsX - hipX) * adsBlend + swayX + relDx
        val gy = hipY + (adsY - hipY) * adsBlend - swayY + relDy + recoilKick * 0.022f
        val gz = hipZ + (adsZ - hipZ) * adsBlend + relDz + recoilKick * 0.088f - meleeThrust * 0.22f

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, gx, gy, gz)
        Matrix.rotateM(modelMatrix, 0, -2.5f * (1f - adsBlend) + relYaw + meleeThrust * 28f, 0f, 1f, 0f)
        Matrix.rotateM(modelMatrix, 0, recoilKick * 10.5f + relPitch, 1f, 0f, 0f)
        Matrix.rotateM(modelMatrix, 0, relRoll - meleeThrust * 18f, 0f, 0f, 1f)

        val vmScale = when (wType) {
            WeaponType.PISTOL -> 0.92f
            WeaponType.SNIPER -> 0.78f
            else -> 0.84f
        }
        val sprintK = if (noAnim) 0f else (anims[p.id]?.sprint ?: 0f)
        Matrix.rotateM(modelMatrix, 0, 38f * sprintK, 0f, 1f, 0f)
        Matrix.rotateM(modelMatrix, 0, -16f * sprintK, 1f, 0f, 0f)
        Matrix.scaleM(modelMatrix, 0, vmScale, vmScale, vmScale)

        val vmSunX = viewMatrix[0] * arena.sunDirX + viewMatrix[4] * arena.sunDirY + viewMatrix[8] * arena.sunDirZ
        val vmSunY = viewMatrix[1] * arena.sunDirX + viewMatrix[5] * arena.sunDirY + viewMatrix[9] * arena.sunDirZ
        val vmSunZ = viewMatrix[2] * arena.sunDirX + viewMatrix[6] * arena.sunDirY + viewMatrix[10] * arena.sunDirZ

        val vmUpX = viewMatrix[4]
        val vmUpY = viewMatrix[5]
        val vmUpZ = viewMatrix[6]

        for (i in 0 until 16) {
            vmPointPos[i] = 0f
            vmPointCol[i] = 0f
        }
        val barrelY = when (wType) {
            WeaponType.PISTOL -> 0.072f
            WeaponType.SHOTGUN -> 0.046f
            WeaponType.SNIPER -> 0.042f
            WeaponType.RIFLE -> 0.068f
        }
        val barrelZ = when (wType) {
            WeaponType.PISTOL -> -0.23f
            WeaponType.SHOTGUN -> -0.64f
            WeaponType.SNIPER -> -0.72f
            WeaponType.RIFLE -> -0.60f
        }
        if (recoilKick > 0.05f) {
            vmPointPos[0] = gx
            vmPointPos[1] = gy + barrelY * vmScale
            vmPointPos[2] = gz + barrelZ * vmScale
            vmPointPos[3] = 2.6f
            vmPointCol[0] = 2.8f
            vmPointCol[1] = 1.45f
            vmPointCol[2] = 0.45f
            vmPointCol[3] = recoilKick * 4.5f
        }

        if (fastMode) {
            GLES30.glUseProgram(fastLitShader.programId)
            GLES30.glUniform3f(fastLitShader.uCamPos, 0f, 0f, 0f)
            GLES30.glUniform3f(fastLitShader.uSunDir, vmSunX, vmSunY, vmSunZ)
            GLES30.glUniform3f(fastLitShader.uSunColor, arena.sunR, arena.sunG, arena.sunB)
            GLES30.glUniform3f(fastLitShader.uZenithColor, arena.zenithR, arena.zenithG, arena.zenithB)
            GLES30.glUniform3f(fastLitShader.uHorizonColor, arena.horizonR, arena.horizonG, arena.horizonB)
            GLES30.glUniform3f(fastLitShader.uGroundColor, arena.groundR, arena.groundG, arena.groundB)
            GLES30.glUniform1f(fastLitShader.uFogDensity, 0f)
            GLES30.glUniform1f(fastLitShader.uHasPbr, 0f)
            Matrix.multiplyMM(mvpMatrix, 0, vmProjMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(fastLitShader.uMvp, 1, false, mvpMatrix, 0)
            GLES30.glUniformMatrix4fv(fastLitShader.uModel, 1, false, modelMatrix, 0)
            val camo = world.equippedWeaponCamo
            GLES30.glUniform3f(fastLitShader.uTint, camo.tintR, camo.tintG, camo.tintB)
            GLES30.glUniform1f(fastLitShader.uFlash, 0f)
            wMesh.draw()
            if (!noAnim) drawViewmodelArms(p, wType)
        } else {
            GLES30.glUseProgram(litShader.programId)
            GLES30.glUniform3f(litShader.uCamPos, 0f, 0f, 0f)
            GLES30.glUniform3f(litShader.uSunDir, vmSunX, vmSunY, vmSunZ)
            GLES30.glUniform3f(litShader.uEnvUp, vmUpX, vmUpY, vmUpZ)
            GLES30.glUniform3f(litShader.uSunColor, arena.sunR, arena.sunG, arena.sunB)
            GLES30.glUniform3f(litShader.uZenithColor, arena.zenithR, arena.zenithG, arena.zenithB)
            GLES30.glUniform3f(litShader.uHorizonColor, arena.horizonR, arena.horizonG, arena.horizonB)
            GLES30.glUniform3f(litShader.uGroundColor, arena.groundR, arena.groundG, arena.groundB)
            GLES30.glUniform1f(litShader.uFogDensity, 0f)
            val camo = world.equippedWeaponCamo
            GLES30.glUniform4f(litShader.uMaterial, camo.metallic, camo.roughness, 1f, 0f)
            GLES30.glUniform4fv(litShader.uPointLightPos, 4, vmPointPos, 0)
            GLES30.glUniform4fv(litShader.uPointLightCol, 4, vmPointCol, 0)
            GLES30.glUniform1f(litShader.uToneMapDirect, if (usePost) 0f else 1f)

            Matrix.multiplyMM(mvpMatrix, 0, vmProjMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(litShader.uMvp, 1, false, mvpMatrix, 0)
            GLES30.glUniformMatrix4fv(litShader.uModel, 1, false, modelMatrix, 0)
            GLES30.glUniform3f(litShader.uTint, camo.tintR, camo.tintG, camo.tintB)
            GLES30.glUniform1f(litShader.uFlash, recoilKick * 0.22f)
            wMesh.draw()
            if (!noAnim) drawViewmodelArms(p, wType)
        }

        if (recoilKick > 0.12f) {
            val fxScale = if (usePost) 1.0f else 0.55f
            GLES30.glUseProgram(fxShader.programId)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            GLES30.glDepthMask(false)

            Matrix.translateM(modelMatrix, 0, 0f, barrelY, barrelZ)
            Matrix.rotateM(modelMatrix, 0, animTime * 1400f, 0f, 0f, 1f)
            val fs = 0.085f + recoilKick * 0.11f
            Matrix.scaleM(modelMatrix, 0, fs, fs, fs * 1.5f)
            Matrix.multiplyMM(mvpMatrix, 0, vmProjMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(fxShader.uMvp, 1, false, mvpMatrix, 0)
            GLES30.glUniform4f(fxShader.uColor, 2.8f * fxScale, 1.85f * fxScale, 0.65f * fxScale, recoilKick * 0.95f)
            sphereMesh.draw()

            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
        }
    }

    private fun updateSoldierAnims(dt: Float) {
        val blend = (dt * 12f).coerceAtMost(1f)
        for (s in world.soldiers) {
            val anim = anims.getOrPut(s.id) { Anim() }
            val speed = s.vel.horizLength()
            val fwdX = -sin(s.yaw); val fwdZ = -cos(s.yaw)
            val rightX = cos(s.yaw); val rightZ = -sin(s.yaw)
            anim.crouch += ((if (s.crouching) 1f else 0f) - anim.crouch) * blend
            anim.sprint += ((if (s.sprinting) 1f else 0f) - anim.sprint) * blend
            val scale = if (s.alive) (speed / 4.5f).coerceAtMost(1f) else 0f
            anim.forward += ((if (speed > 0.2f) (s.vel.x * fwdX + s.vel.z * fwdZ) / speed else 0f) * scale - anim.forward) * blend
            anim.side += ((if (speed > 0.2f) -(s.vel.x * rightX + s.vel.z * rightZ) / speed else 0f) * scale - anim.side) * blend
        }
    }

    private fun poseSoldier(s: SoldierEntity, fall: Float) {
        val anim = anims.getOrPut(s.id) { Anim() }
        rigInput.crouch = anim.crouch
        rigInput.sprint = anim.sprint
        rigInput.pitch = s.pitch
        rigInput.walkPhase = s.walkCycle * 1.35f
        rigInput.moveForward = anim.forward
        rigInput.moveSide = anim.side
        rigInput.recoil = s.muzzleFlash.coerceIn(0f, 1f)
        rigInput.reload = if (s.reloadTimer > 0f) 1f - (s.reloadTimer / s.activeWeapon.type.reloadTime) else 0f
        rigInput.melee = s.meleeAnim
        rigInput.pistol = s.activeWeapon.type == WeaponType.PISTOL
        SoldierRig.pose(rigInput, rigParts)

        Matrix.setIdentityM(soldierRoot, 0)
        Matrix.translateM(soldierRoot, 0, s.pos.x, s.pos.y, s.pos.z)
        Matrix.rotateM(soldierRoot, 0, Math.toDegrees(s.yaw.toDouble()).toFloat() + 180f, 0f, 1f, 0f)
        if (fall > 0f) {
            val ease = fall * fall
            Matrix.translateM(soldierRoot, 0, 0f, 0.14f * ease, 0f)
            Matrix.rotateM(soldierRoot, 0, -88f * ease, 1f, 0f, 0f)
        }
    }

    private fun shadowMesh(index: Int): GpuMesh = when (index) {
        SoldierRig.TORSO -> torsoA
        SoldierRig.HEAD -> headMesh
        SoldierRig.UPARM_R, SoldierRig.UPARM_R + 1 -> upArmA
        SoldierRig.FOREARM_R, SoldierRig.FOREARM_R + 1 -> foreArmA
        SoldierRig.THIGH_R, SoldierRig.THIGH_R + 1 -> thighA
        else -> shinA
    }

    private fun drawSoldier(s: SoldierEntity, fall: Float, shadowFlag: Float, noAnim: Boolean) {
        val parts = if (noAnim) {
            Matrix.setIdentityM(soldierRoot, 0)
            Matrix.translateM(soldierRoot, 0, s.pos.x, s.pos.y, s.pos.z)
            Matrix.rotateM(soldierRoot, 0, Math.toDegrees(s.yaw.toDouble()).toFloat() + 180f, 0f, 1f, 0f)
            if (s.crouching) staticCrouchParts else staticStandParts
        } else {
            poseSoldier(s, fall)
            rigParts
        }
        val flash = s.hitFlash * 0.7f
        if (!activeFastLit) GLES30.glUniform4f(litShader.uMaterial, 0.05f, 0.72f, 2f, shadowFlag)
        fun part(index: Int, mesh: GpuMesh, tinted: Boolean) {
            Matrix.multiplyMM(modelMatrix, 0, soldierRoot, 0, parts[index], 0)
            if (tinted) drawLitMesh(mesh, s.tintR, s.tintG, s.tintB, flash) else drawLitMesh(mesh, 1f, 1f, 1f, flash)
        }
        part(SoldierRig.TORSO, torsoA, true)
        if (!noAnim) part(SoldierRig.TORSO, torsoD, false)
        part(SoldierRig.HEAD, headMesh, false)
        for (i in 0..1) {
            part(SoldierRig.UPARM_R + i, upArmA, true)
            part(SoldierRig.FOREARM_R + i, foreArmA, true)
            part(SoldierRig.THIGH_R + i, thighA, true)
            part(SoldierRig.SHIN_R + i, shinA, true)
            if (!noAnim) {
                part(SoldierRig.UPARM_R + i, upArmD, false)
                part(SoldierRig.FOREARM_R + i, foreArmD, false)
                part(SoldierRig.THIGH_R + i, thighD, false)
                part(SoldierRig.SHIN_R + i, shinD, false)
            }
        }

        val wMesh = weaponMeshes[s.activeWeapon.type] ?: return
        val wCamo = if (s.isPlayer) world.equippedWeaponCamo else null
        if (!activeFastLit) {
            val met = wCamo?.metallic ?: 0.84f
            val rgh = wCamo?.roughness ?: 0.30f
            GLES30.glUniform4f(litShader.uMaterial, met, rgh, 1f, shadowFlag)
        }
        Matrix.multiplyMM(modelMatrix, 0, soldierRoot, 0, parts[SoldierRig.WEAPON], 0)
        Matrix.rotateM(modelMatrix, 0, 180f, 0f, 1f, 0f)
        val ws = if (s.activeWeapon.type == WeaponType.PISTOL) 0.72f else 0.76f
        Matrix.scaleM(modelMatrix, 0, ws * 0.78f, ws, ws)
        val wr = if (wCamo != null) wCamo.tintR * 0.78f else 0.80f
        val wg = if (wCamo != null) wCamo.tintG * 0.78f else 0.80f
        val wb = if (wCamo != null) wCamo.tintB * 0.78f else 0.82f
        drawLitMesh(wMesh, wr, wg, wb, if (noAnim) 0f else s.muzzleFlash * 0.45f)
    }

    private fun drawViewmodelArms(p: SoldierEntity, wType: WeaponType) {
        val pistol = wType == WeaponType.PISTOL
        val gripR = SoldierRig.point(modelMatrix, 0.01f, -0.085f, if (pistol) 0.10f else 0.17f)
        var gripL = SoldierRig.point(modelMatrix, -0.025f, -0.085f, if (pistol) 0.09f else -0.17f)
        if (p.reloadTimer > 0f) {
            val prog = (1f - (p.reloadTimer / wType.reloadTime)).coerceIn(0f, 1f)
            val k = sin(prog * Math.PI.toFloat())
            gripL = when (wType) {
                WeaponType.SHOTGUN -> {
                    val pump = if (prog in 0.80f..0.96f) sin(((prog - 0.80f) / 0.16f) * Math.PI.toFloat()) else 0f
                    val feed = if (prog in 0.12f..0.76f) absSin(((prog - 0.12f) / 0.64f) * 4f * Math.PI.toFloat()) else 0f
                    Vec3(gripL.x - 0.03f * k, gripL.y - 0.18f * (1f - feed) * k, gripL.z + 0.12f * k + 0.10f * pump)
                }
                WeaponType.SNIPER -> {
                    val bolt = if (prog in 0.70f..0.94f) sin(((prog - 0.70f) / 0.24f) * Math.PI.toFloat()) else 0f
                    Vec3(gripL.x - 0.05f * k + 0.08f * bolt, gripL.y - 0.24f * k + 0.20f * bolt, gripL.z + 0.10f * k + 0.12f * bolt)
                }
                WeaponType.PISTOL -> {
                    Vec3(gripL.x - 0.04f * k, gripL.y - 0.22f * k, gripL.z + 0.06f * k)
                }
                WeaponType.RIFLE -> {
                    val rack = if (prog in 0.78f..0.95f) sin(((prog - 0.78f) / 0.17f) * Math.PI.toFloat()) else 0f
                    Vec3(gripL.x - 0.05f * k + 0.04f * rack, gripL.y - 0.26f * k + 0.22f * rack, gripL.z + 0.09f * k + 0.06f * rack)
                }
            }
        }
        val elbows = listOf(Vec3(0.40f, -0.52f, -0.08f) to gripR, Vec3(-0.30f, -0.50f, -0.16f) to gripL)
        for ((elbow, hand) in elbows) {
            SoldierRig.bone(armMatrix, elbow, hand, elbow.dist(hand) / SoldierRig.FOREARM)
            Matrix.multiplyMM(mvpMatrix, 0, vmProjMatrix, 0, armMatrix, 0)
            if (activeFastLit) {
                GLES30.glUniformMatrix4fv(fastLitShader.uMvp, 1, false, mvpMatrix, 0)
                GLES30.glUniformMatrix4fv(fastLitShader.uModel, 1, false, armMatrix, 0)
                GLES30.glUniform3f(fastLitShader.uTint, p.tintR, p.tintG, p.tintB)
                foreArmA.draw()
                GLES30.glUniform3f(fastLitShader.uTint, 1f, 1f, 1f)
                foreArmD.draw()
            } else {
                GLES30.glUniformMatrix4fv(litShader.uMvp, 1, false, mvpMatrix, 0)
                GLES30.glUniformMatrix4fv(litShader.uModel, 1, false, armMatrix, 0)
                GLES30.glUniform4f(litShader.uMaterial, 0.05f, 0.72f, 2f, 0f)
                GLES30.glUniform3f(litShader.uTint, p.tintR, p.tintG, p.tintB)
                foreArmA.draw()
                GLES30.glUniform3f(litShader.uTint, 1f, 1f, 1f)
                foreArmD.draw()
            }
        }
    }

    private fun drawLitMesh(mesh: GpuMesh, r: Float, g: Float, b: Float, flash: Float) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        if (activeFastLit) {
            GLES30.glUniformMatrix4fv(fastLitShader.uMvp, 1, false, mvpMatrix, 0)
            GLES30.glUniformMatrix4fv(fastLitShader.uModel, 1, false, modelMatrix, 0)
            GLES30.glUniform3f(fastLitShader.uTint, r, g, b)
            GLES30.glUniform1f(fastLitShader.uFlash, flash)
        } else {
            GLES30.glUniformMatrix4fv(litShader.uMvp, 1, false, mvpMatrix, 0)
            GLES30.glUniformMatrix4fv(litShader.uModel, 1, false, modelMatrix, 0)
            GLES30.glUniform3f(litShader.uTint, r, g, b)
            GLES30.glUniform1f(litShader.uFlash, flash)
        }
        mesh.draw()
    }

    private fun drawFxMesh(mesh: GpuMesh, r: Float, g: Float, b: Float, a: Float) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(fxShader.uMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniform4f(fxShader.uColor, r, g, b, a)
        mesh.draw()
    }

    private companion object {
        const val DEATH_ANIM_SEC = 2.0f
        val SHADOW_PARTS = intArrayOf(
            SoldierRig.TORSO, SoldierRig.HEAD,
            SoldierRig.UPARM_R, SoldierRig.UPARM_R + 1, SoldierRig.FOREARM_R, SoldierRig.FOREARM_R + 1,
            SoldierRig.THIGH_R, SoldierRig.THIGH_R + 1, SoldierRig.SHIN_R, SoldierRig.SHIN_R + 1
        ).map { it to it }
    }

    private fun absSin(x: Float): Float {
        val s = sin(x)
        return if (s < 0f) -s else s
    }
}
