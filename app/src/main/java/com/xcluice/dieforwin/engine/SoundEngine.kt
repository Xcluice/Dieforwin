package com.xcluice.dieforwin.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.xcluice.dieforwin.R
import kotlin.random.Random

/**
 * Hardware-mixed low-latency SoundPool engine playing layered firearm & combat audio (OGG).
 * Accepts null Context for headless JVM unit tests.
 */
class SoundEngine(context: Context? = null) {
    @Volatile var muted: Boolean = false
    private val rng = Random(System.currentTimeMillis())

    private val pool: SoundPool? = if (context != null) {
        SoundPool.Builder()
            .setMaxStreams(24)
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

    private fun weaponSoundId(weaponIndex: Int): Int = when (weaponIndex) {
        0 -> sfxRifle
        1 -> sfxShotgun
        2 -> sfxSniper
        else -> sfxPistol
    }

    /** Full-power local player gunshot with layered low-end punch. */
    fun playWeaponShot(weaponIndex: Int) {
        lastWeaponIndex = weaponIndex
        val id = weaponSoundId(weaponIndex)
        when (weaponIndex) {
            0 -> { // AK-47: sharp crack + heavy mid-low thump
                val p = 0.94f + rng.nextFloat() * 0.09f
                play(id, 1.0f, p)
                play(id, 0.72f, p * 0.76f)
            }
            1 -> { // M870: booming scatter blast + deep sub-kick
                val p = 0.93f + rng.nextFloat() * 0.06f
                play(id, 1.0f, p)
                play(id, 0.88f, p * 0.70f)
                play(sfxExplosion, 0.30f, 1.38f)
            }
            2 -> { // AWP: thunderous supersonic crack + deep cannon tail
                val p = 0.92f + rng.nextFloat() * 0.05f
                play(id, 1.0f, p)
                play(id, 0.92f, p * 0.68f)
                play(sfxExplosion, 0.34f, 1.45f)
            }
            else -> { // USP-45: crisp tactical snap + body layer
                val p = 0.96f + rng.nextFloat() * 0.08f
                play(id, 1.0f, p)
                play(id, 0.55f, p * 0.80f)
            }
        }
    }

    /** Spatial distance-attenuated gunshot for remote LAN players and bots. */
    fun playWeaponShotAtDistance(weaponIndex: Int, dist: Float) {
        if (dist > 52f) return
        val norm = (1f - (dist / 52f)).coerceIn(0f, 1f)
        val vol = (0.16f + norm * norm * 0.82f).coerceIn(0.16f, 0.98f)
        val id = weaponSoundId(weaponIndex)
        val distPitchDrop = 1f - (dist / 52f) * 0.14f
        val pitch = (0.93f + rng.nextFloat() * 0.08f) * distPitchDrop
        play(id, vol, pitch)
        if (dist < 22f && (weaponIndex == 1 || weaponIndex == 2)) {
            play(id, vol * 0.58f, pitch * 0.72f)
        }
    }

    fun playExplosion() {
        val p = 0.94f + rng.nextFloat() * 0.08f
        play(sfxExplosion, 1.0f, p)
        play(sfxExplosion, 0.80f, p * 0.66f)
    }

    fun playMelee() = play(sfxKnife, 1.0f, 0.95f + rng.nextFloat() * 0.08f)
    fun playHit() = play(sfxHit, 0.95f, 1.10f + rng.nextFloat() * 0.08f)

    fun playKill() {
        play(sfxHit, 1.0f, 1.28f)
        play(sfxPickup, 0.88f, 1.18f)
    }

    fun playHeadshot() {
        play(sfxHit, 1.0f, 1.52f)
        play(sfxPickup, 0.98f, 1.40f)
        play(sfxSwap, 0.55f, 1.72f)
    }

    fun playStreak() {
        play(sfxPickup, 1.0f, 1.30f)
        play(sfxSwap, 0.85f, 1.48f)
    }

    /** Crisp tactical radio chirp for quick-chat voice pings. */
    fun playRadioPing() {
        play(sfxSwap, 0.70f, 1.85f)
        play(sfxPickup, 0.78f, 1.62f)
    }

    /** Deep bass drop for the match-winning slow-motion final kill. */
    fun playSlowMoBoom() {
        play(sfxExplosion, 0.92f, 0.52f)
        play(sfxPickup, 0.90f, 0.82f)
    }

    fun playTick() = play(sfxSwap, 0.58f, 1.58f)

    fun playReload(weaponIndex: Int = lastWeaponIndex) {
        val id = when (weaponIndex) {
            1 -> sfxReloadShotgun
            2 -> sfxReloadSniper
            3 -> sfxReloadPistol
            else -> sfxReloadRifle
        }
        play(id, 0.96f, 1.0f)
    }

    fun playSwap() = play(sfxSwap, 0.90f, 1.0f)
    fun playPickup() = play(sfxPickup, 0.92f, 1.0f)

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
