package com.xcluice.dieforwin.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.xcluice.dieforwin.R
import kotlin.random.Random

/**
 * Hardware-mixed low-latency SoundPool engine playing real recorded firearm & combat audio (OGG).
 */
class SoundEngine(context: Context) {
    @Volatile var muted: Boolean = false
    private val rng = Random(System.currentTimeMillis())

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(16)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val sfxRifle = pool.load(context, R.raw.sfx_rifle, 1)
    private val sfxShotgun = pool.load(context, R.raw.sfx_shotgun, 1)
    private val sfxSniper = pool.load(context, R.raw.sfx_sniper, 1)
    private val sfxPistol = pool.load(context, R.raw.sfx_pistol, 1)
    private val sfxExplosion = pool.load(context, R.raw.sfx_explosion, 1)
    private val sfxKnife = pool.load(context, R.raw.sfx_knife, 1)
    private val sfxReloadRifle = pool.load(context, R.raw.sfx_reload_rifle, 1)
    private val sfxReloadShotgun = pool.load(context, R.raw.sfx_reload_shotgun, 1)
    private val sfxReloadSniper = pool.load(context, R.raw.sfx_reload_sniper, 1)
    private val sfxReloadPistol = pool.load(context, R.raw.sfx_reload_pistol, 1)
    private val sfxSwap = pool.load(context, R.raw.sfx_swap, 1)
    private val sfxHit = pool.load(context, R.raw.sfx_hit, 1)
    private val sfxPickup = pool.load(context, R.raw.sfx_pickup, 1)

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

    fun playReload() {
        val id = when (lastWeaponIndex) {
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
        if (muted || soundId <= 0) return
        try {
            pool.play(soundId, volume, volume, 1, 0, rate)
        } catch (_: Throwable) {
        }
    }

    fun release() {
        try {
            pool.release()
        } catch (_: Throwable) {
        }
    }
}
