package com.xcluice.dieforwin.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.xcluice.dieforwin.R
import kotlin.random.Random

/**
 * Hardware-mixed low-latency SoundPool engine playing real recorded firearm & combat audio (OGG).
 * Accepts null Context for headless JVM unit tests.
 */
class SoundEngine(context: Context? = null) {
    @Volatile var muted: Boolean = false
    private val rng = Random(System.currentTimeMillis())

    private val pool: SoundPool? = if (context != null) {
        SoundPool.Builder()
            .setMaxStreams(16)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
    } else null

    private fun loadSfx(ctx: Context?, resId: Int): Int =
        if (ctx != null && pool != null) pool.load(ctx, resId, 1) else 0

    private val sfxRifle = loadSfx(context, R.raw.sfx_rifle)
    private val sfxShotgun = loadSfx(context, R.raw.sfx_shotgun)
    private val sfxSniper = loadSfx(context, R.raw.sfx_sniper)
    private val sfxPistol = loadSfx(context, R.raw.sfx_pistol)
    private val sfxExplosion = loadSfx(context, R.raw.sfx_explosion)
    private val sfxKnife = loadSfx(context, R.raw.sfx_knife)
    private val sfxReloadRifle = loadSfx(context, R.raw.sfx_reload_rifle)
    private val sfxReloadShotgun = loadSfx(context, R.raw.sfx_reload_shotgun)
    private val sfxReloadSniper = loadSfx(context, R.raw.sfx_reload_sniper)
    private val sfxReloadPistol = loadSfx(context, R.raw.sfx_reload_pistol)
    private val sfxSwap = loadSfx(context, R.raw.sfx_swap)
    private val sfxHit = loadSfx(context, R.raw.sfx_hit)
    private val sfxPickup = loadSfx(context, R.raw.sfx_pickup)

    @Volatile private var lastWeaponIndex = 0

    fun playWeaponShot(weaponIndex: Int) {
        lastWeaponIndex = weaponIndex
        val id = when (weaponIndex) {
            0 -> sfxRifle
            1 -> sfxShotgun
            2 -> sfxSniper
            else -> sfxPistol
        }
        val pitch = when (weaponIndex) {
            0 -> 0.95f + rng.nextFloat() * 0.10f
            1 -> 0.96f + rng.nextFloat() * 0.06f
            2 -> 0.94f + rng.nextFloat() * 0.06f
            else -> 0.96f + rng.nextFloat() * 0.09f
        }
        play(id, 1.0f, pitch)
    }

    fun playExplosion() = play(sfxExplosion, 1.0f, 0.95f + rng.nextFloat() * 0.10f)
    fun playMelee() = play(sfxKnife, 0.95f, 0.96f + rng.nextFloat() * 0.08f)
    fun playHit() = play(sfxHit, 0.85f, 1.08f + rng.nextFloat() * 0.08f)
    fun playKill() {
        play(sfxHit, 0.95f, 1.25f)
        play(sfxPickup, 0.75f, 1.15f)
    }

    fun playHeadshot() {
        play(sfxHit, 1.0f, 1.48f)
        play(sfxPickup, 0.92f, 1.38f)
    }

    fun playStreak() {
        play(sfxPickup, 0.95f, 1.28f)
        play(sfxSwap, 0.75f, 1.46f)
    }

    fun playTick() = play(sfxSwap, 0.45f, 1.55f)

    fun playReload(weaponIndex: Int = lastWeaponIndex) {
        val id = when (weaponIndex) {
            1 -> sfxReloadShotgun
            2 -> sfxReloadSniper
            3 -> sfxReloadPistol
            else -> sfxReloadRifle
        }
        play(id, 0.90f, 1.0f)
    }

    fun playSwap() = play(sfxSwap, 0.85f, 1.0f)
    fun playPickup() = play(sfxPickup, 0.85f, 1.0f)

    private fun play(soundId: Int, volume: Float, rate: Float) {
        val p = pool ?: return
        if (muted || soundId <= 0) return
        try {
            p.play(soundId, volume, volume, 1, 0, rate)
        } catch (_: Throwable) {
        }
    }

    fun release() {
        try {
            pool?.release()
        } catch (_: Throwable) {
        }
    }
}
