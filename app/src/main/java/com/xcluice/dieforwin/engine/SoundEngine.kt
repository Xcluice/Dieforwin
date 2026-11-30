package com.xcluice.dieforwin.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class SoundEngine {
    private val sampleRate = 22050
    private val pool = Executors.newFixedThreadPool(3)
    @Volatile var muted: Boolean = false

    private val riflePcm = synthShot(0.11f, 165f, 65f, 0.85f)
    private val sniperPcm = synthShot(0.24f, 110f, 38f, 0.95f)
    private val shotgunPcm = synthShot(0.20f, 95f, 34f, 1.0f)
    private val pistolPcm = synthShot(0.08f, 230f, 95f, 0.72f)
    private val explosionPcm = synthExplosion(0.55f)
    private val meleePcm = synthWhoosh(0.12f)
    private val hitPcm = synthTone(0.055f, 1150f, 820f, 0.45f)
    private val killPcm = synthTone(0.13f, 620f, 980f, 0.55f)
    private val reloadPcm = synthTone(0.09f, 420f, 560f, 0.35f)

    fun playWeaponShot(weaponIndex: Int) {
        val pcm = when (weaponIndex) {
            0 -> riflePcm
            1 -> shotgunPcm
            2 -> sniperPcm
            else -> pistolPcm
        }
        play(pcm)
    }

    fun playExplosion() = play(explosionPcm)
    fun playMelee() = play(meleePcm)
    fun playHit() = play(hitPcm)
    fun playKill() = play(killPcm)
    fun playReload() = play(reloadPcm)

    private fun play(pcm: ShortArray) {
        if (muted) return
        pool.execute {
            try {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep((pcm.size * 1000L / sampleRate) + 40L)
                track.stop()
                track.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun synthShot(durationSec: Float, fStart: Float, fEnd: Float, gain: Float): ShortArray {
        val n = (sampleRate * durationSec).toInt()
        val out = ShortArray(n)
        val rng = Random(42)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val env = exp(-t * 9.5f)
            val freq = fStart + (fEnd - fStart) * t
            phase += 2.0 * PI * freq / sampleRate
            val punch = sin(phase).toFloat() * exp(-t * 14f)
            val noise = (rng.nextFloat() * 2f - 1f) * env
            val s = (punch * 0.55f + noise * 0.72f) * gain
            out[i] = (s.coerceIn(-1f, 1f) * 28000f).toInt().toShort()
        }
        return out
    }

    private fun synthExplosion(durationSec: Float): ShortArray {
        val n = (sampleRate * durationSec).toInt()
        val out = ShortArray(n)
        val rng = Random(7)
        var lp = 0f
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val env = exp(-t * 4.2f)
            val raw = rng.nextFloat() * 2f - 1f
            lp = lp * 0.86f + raw * 0.14f
            phase += 2.0 * PI * (62.0 - 38.0 * t) / sampleRate
            val sub = sin(phase).toFloat() * exp(-t * 5.5f)
            val s = (lp * 1.4f + sub * 0.75f) * env
            out[i] = (s.coerceIn(-1f, 1f) * 30000f).toInt().toShort()
        }
        return out
    }

    private fun synthWhoosh(durationSec: Float): ShortArray {
        val n = (sampleRate * durationSec).toInt()
        val out = ShortArray(n)
        val rng = Random(13)
        var lp = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val env = sin(t * PI).toFloat()
            val raw = rng.nextFloat() * 2f - 1f
            lp = lp * 0.72f + raw * 0.28f
            out[i] = ((lp * env * 0.7f).coerceIn(-1f, 1f) * 26000f).toInt().toShort()
        }
        return out
    }

    private fun synthTone(durationSec: Float, f0: Float, f1: Float, gain: Float): ShortArray {
        val n = (sampleRate * durationSec).toInt()
        val out = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val env = (1f - t) * (1f - t)
            val freq = f0 + (f1 - f0) * t
            phase += 2.0 * PI * freq / sampleRate
            val s = sin(phase).toFloat() * env * gain
            out[i] = (s.coerceIn(-1f, 1f) * 26000f).toInt().toShort()
        }
        return out
    }

    fun release() {
        pool.shutdownNow()
    }
}
