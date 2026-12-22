package com.example.game

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

class SoundEngine(context: Context) {

  private val sampleRate = 22050
  private val audioExecutor: ExecutorService = Executors.newFixedThreadPool(4)
  private val vibrator: Vibrator? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val vm = context.getSystemService(VibratorManager::class.java)
      vm?.defaultVibrator
    } else {
      @Suppress("DEPRECATION")
      context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

  @Volatile var muted: Boolean = false

  // Pre-rendered PCM clips for zero-latency gunfire & feedback
  private val clipCache: Map<String, ShortArray> = buildMap {
    put("fire_m4a1", synthGunshot(0.11f, baseFreq = 190f, noiseWeight = 0.72f, decay = 28f))
    put("fire_ax50", synthGunshot(0.32f, baseFreq = 125f, noiseWeight = 0.80f, decay = 9.5f))
    put("fire_volt9", synthPlasma(0.10f))
    put("fire_origin12", synthGunshot(0.24f, baseFreq = 110f, noiseWeight = 0.86f, decay = 13f))
    put("fire_karambit", synthSlash(0.15f))
    put("hit", synthChime(1650f, 920f, 0.05f, 0.32f))
    put("head", synthDualChime(1650f, 2450f, 0.16f, 0.38f))
    put("kill", synthDualChime(640f, 1180f, 0.15f, 0.36f))
    put("reload0", synthChime(420f, 240f, 0.06f, 0.25f))
    put("reload1", synthChime(520f, 760f, 0.07f, 0.28f))
    put("reload2", synthChime(820f, 440f, 0.07f, 0.30f))
    put("bolt", synthDualChime(580f, 790f, 0.18f, 0.25f))
    put("pin", synthChime(1400f, 2200f, 0.055f, 0.25f))
    put("bounce", synthChime(210f, 105f, 0.05f, 0.25f))
    put("c4beep", synthChime(1950f, 1950f, 0.05f, 0.22f))
    put("explosion", synthExplosion(0.68f, big = false))
    put("explosion_big", synthExplosion(1.05f, big = true))
    put("flashbang", synthFlashRing(1.6f))
    put("uav", synthDualChime(1320f, 1760f, 0.22f, 0.22f))
    put("jet", synthJetFlyby(1.3f))
    put("hurt", synthGunshot(0.16f, baseFreq = 135f, noiseWeight = 0.45f, decay = 18f))
    put("streak", synthStreakFanfare())
  }

  fun play(key: String) {
    if (muted) return
    val pcm = clipCache[key] ?: return
    audioExecutor.execute { playPcm(pcm) }
  }

  fun playFire(weapon: WeaponId) {
    val key =
      when (weapon) {
        WeaponId.M4A1 -> "fire_m4a1"
        WeaponId.AX50 -> "fire_ax50"
        WeaponId.VOLT9 -> "fire_volt9"
        WeaponId.ORIGIN12 -> "fire_origin12"
        WeaponId.KARAMBIT -> "fire_karambit"
      }
    play(key)
  }

  fun vibratePulse(ms: Long) {
    val v = vibrator ?: return
    if (!v.hasVibrator()) return
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
      } else {
        @Suppress("DEPRECATION")
        v.vibrate(ms)
      }
    } catch (_: SecurityException) {}
  }

  fun vibratePattern(timings: LongArray) {
    val v = vibrator ?: return
    if (!v.hasVibrator()) return
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        v.vibrate(VibrationEffect.createWaveform(timings, -1))
      } else {
        @Suppress("DEPRECATION")
        v.vibrate(timings, -1)
      }
    } catch (_: SecurityException) {}
  }

  fun release() {
    audioExecutor.shutdownNow()
  }

  private fun playPcm(samples: ShortArray) {
    try {
      val byteSize = samples.size * 2
      val track =
        AudioTrack(
          AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build(),
          AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build(),
          byteSize,
          AudioTrack.MODE_STATIC,
          AudioManager.AUDIO_SESSION_ID_GENERATE,
        )
      track.write(samples, 0, samples.size)
      track.play()
      Thread.sleep((samples.size * 1000L / sampleRate) + 40L)
      track.stop()
      track.release()
    } catch (_: Throwable) {}
  }

  private fun synthGunshot(dur: Float, baseFreq: Float, noiseWeight: Float, decay: Float): ShortArray {
    val n = (sampleRate * dur).toInt()
    val out = ShortArray(n)
    var lp = 0f
    for (i in 0 until n) {
      val t = i.toFloat() / sampleRate
      val env = exp(-t * decay)
      val f = baseFreq * (1f - t * 2.2f).coerceAtLeast(0.28f)
      val punch = sin(2f * PI.toFloat() * f * t)
      val noise = Random.nextFloat() * 2f - 1f
      lp += 0.35f * (noise - lp)
      val s = (punch * (1f - noiseWeight) + lp * noiseWeight) * env * 0.85f
      out[i] = (s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
    }
    return out
  }

  private fun synthPlasma(dur: Float): ShortArray {
    val n = (sampleRate * dur).toInt()
    val out = ShortArray(n)
    for (i in 0 until n) {
      val t = i.toFloat() / sampleRate
      val env = exp(-t * 22f)
      val freq = 960f * exp(-t * 14f) + 180f
      val s = (sin(2f * PI.toFloat() * freq * t) * 0.6f + sin(2f * PI.toFloat() * freq * 2.1f * t) * 0.3f) * env
      out[i] = (s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
    }
    return out
  }

  private fun synthSlash(dur: Float): ShortArray {
    val n = (sampleRate * dur).toInt()
    val out = ShortArray(n)
    var prev = 0f
    for (i in 0 until n) {
      val t = i.toFloat() / sampleRate
      val env = sin((t / dur) * PI.toFloat())
      val noise = Random.nextFloat() * 2f - 1f
      val hp = noise - prev * 0.82f
      prev = noise
      val s = (hp * 0.55f + sin(2f * PI.toFloat() * (520f - t * 2200f) * t) * 0.25f) * env
      out[i] = (s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
    }
    return out
  }

  private fun synthChime(fStart: Float, fEnd: Float, dur: Float, gain: Float): ShortArray {
    val n = (sampleRate * dur).toInt()
    val out = ShortArray(n)
    for (i in 0 until n) {
      val t = i.toFloat() / sampleRate
      val p = t / dur
      val f = fStart + (fEnd - fStart) * p
      val env = (1f - p).pow(1.4f)
      val s = sin(2f * PI.toFloat() * f * t) * env * gain
      out[i] = (s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
    }
    return out
  }

  private fun synthDualChime(f1: Float, f2: Float, dur: Float, gain: Float): ShortArray {
    val n = (sampleRate * dur).toInt()
    val out = ShortArray(n)
    val half = n / 2
    for (i in 0 until n) {
      val t = i.toFloat() / sampleRate
      val f = if (i < half) f1 else f2
      val localP = if (i < half) i.toFloat() / half else (i - half).toFloat() / half
      val env = (1f - localP).pow(1.3f)
      val s = sin(2f * PI.toFloat() * f * t) * env * gain
      out[i] = (s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
    }
    return out
  }

  private fun synthExplosion(dur: Float, big: Boolean): ShortArray {
    val n = (sampleRate * dur).toInt()
    val out = ShortArray(n)
    var lp = 0f
    val alpha = if (big) 0.08f else 0.13f
    for (i in 0 until n) {
      val t = i.toFloat() / sampleRate
      val env = exp(-t * (if (big) 3.2f else 5.2f))
      val noise = Random.nextFloat() * 2f - 1f
      lp += alpha * (noise - lp)
      val sub = sin(2f * PI.toFloat() * (if (big) 55f else 78f) * exp(-t * 2f) * t)
      val s = (lp * 1.4f + sub * 0.45f) * env * 0.9f
      out[i] = (s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
    }
    return out
  }

  private fun synthFlashRing(dur: Float): ShortArray {
    val n = (sampleRate * dur).toInt()
    val out = ShortArray(n)
    for (i in 0 until n) {
      val t = i.toFloat() / sampleRate
      val env = exp(-t * 1.8f)
      val bang = if (t < 0.18f) (Random.nextFloat() * 2f - 1f) * (1f - t / 0.18f) * 0.6f else 0f
      val ring = sin(2f * PI.toFloat() * 3850f * t) * env * 0.34f
      out[i] = ((bang + ring).coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
    }
    return out
  }

  private fun synthJetFlyby(dur: Float): ShortArray {
    val n = (sampleRate * dur).toInt()
    val out = ShortArray(n)
    var lp = 0f
    for (i in 0 until n) {
      val t = i.toFloat() / sampleRate
      val env = sin((t / dur) * PI.toFloat())
      val noise = Random.nextFloat() * 2f - 1f
      lp += (0.08f + 0.35f * env) * (noise - lp)
      val turbine = sin(2f * PI.toFloat() * (420f - t * 180f) * t) * 0.14f
      val s = (lp * 0.72f + turbine) * env * 0.85f
      out[i] = (s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
    }
    return out
  }

  private fun synthStreakFanfare(): ShortArray {
    val dur = 0.42f
    val n = (sampleRate * dur).toInt()
    val out = ShortArray(n)
    val notes = floatArrayOf(587f, 880f, 1174f)
    for (i in 0 until n) {
      val t = i.toFloat() / sampleRate
      val idx = ((t / dur) * 3f).toInt().coerceIn(0, 2)
      val localT = (t - idx * (dur / 3f)) / (dur / 3f)
      val env = (1f - localT).coerceIn(0f, 1f)
      val s = sin(2f * PI.toFloat() * notes[idx] * t) * env * 0.34f
      out[i] = (s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
    }
    return out
  }
}
