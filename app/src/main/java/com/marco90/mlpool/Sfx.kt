package com.marco90.mlpool

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.VibrationEffect
import android.os.Vibrator
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.*
import kotlin.random.Random

/** Suoni creati dall'app stessa (nessun file esterno) e vibrazione. */
class Sfx(ctx: Context, private val store: Store) {
    private val app = ctx.applicationContext
    private val pool: SoundPool? = try {
        SoundPool.Builder().setMaxStreams(10).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
    } catch (e: Exception) { null }
    private val ids = IntArray(KINDS)
    private var last = 0L
    @Suppress("DEPRECATION")
    private val vib = app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    init {
        thread(name = "suoni") {
            try {
                for (k in 0 until KINDS) {
                    val f = File(app.cacheDir, "s${k}_2.wav")
                    if (!f.exists()) f.writeBytes(wav(make(k)))
                    ids[k] = pool?.load(f.path, 1) ?: 0
                }
            } catch (_: Exception) { }
        }
    }

    fun play(kind: Int, speed: Double = 300.0) {
        if (!store.sound || ids[kind] == 0) return
        val now = System.nanoTime()
        if (kind <= CUSHION && now - last < 12_000_000) return
        last = now
        val v = if (kind <= CUE) (speed / 430).pow(.8).coerceIn(.02, 1.0).toFloat() else 1f
        pool?.play(ids[kind], v, v, 1, 0, if (kind == BALL) 0.95f + Random.nextFloat() * .1f else 1f)
    }

    fun buzz(ms: Long, strength: Int = 120) {
        if (!store.buzz || vib?.hasVibrator() != true) return
        try { vib.vibrate(VibrationEffect.createOneShot(ms, strength)) } catch (_: Exception) { }
    }

    fun release() { pool?.release() }

    companion object {
        const val BALL = 0
        const val CUSHION = 1
        const val CUE = 2
        const val POCKET = 3
        const val WIN = 4
        const val LOSE = 5
        private const val KINDS = 6
        private const val RATE = 44100

        private fun make(kind: Int): FloatArray {
            val rnd = Random(kind + 3)
            val out = FloatArray((RATE * doubleArrayOf(.09, .16, .1, .42, .9, .7)[kind]).toInt())
            fun tone(f: Double, g: Double, decay: Double, at: Double = .0, wave: Int = 0) {
                val s = (at * RATE).toInt()
                for (i in s until out.size) {
                    val t = (i - s).toDouble() / RATE; val p = sin(2 * PI * f * t)
                    out[i] += ((if (wave == 0) p else p + .35 * sin(4 * PI * f * t) + .15 * sin(6 * PI * f * t)) * g * exp(-t / decay) * min(1.0, t * 3000)).toFloat()
                }
            }
            // rumore filtrato: [low] taglia gli acuti, [high] i bassi
            fun hiss(low: Double, high: Double, g: Double, decay: Double, at: Double = .0) {
                var a = 0.0; var b = 0.0; val ka = 1 - exp(-2 * PI * low / RATE); val kb = 1 - exp(-2 * PI * high / RATE); val s = (at * RATE).toInt()
                for (i in s until out.size) {
                    val t = (i - s).toDouble() / RATE
                    a += (rnd.nextDouble(-1.0, 1.0) - a) * ka; b += (a - b) * kb
                    out[i] += ((a - b) * g * exp(-t / decay)).toFloat()
                }
            }
            when (kind) {
                BALL -> { tone(2350.0, .5, .009); tone(3920.0, .28, .006); tone(6100.0, .12, .003); hiss(7000.0, 900.0, .5, .003) }
                CUSHION -> { hiss(420.0, 40.0, 2.6, .03); tone(95.0, .45, .035) }
                CUE -> { tone(690.0, .4, .014, 0.0, 1); tone(1480.0, .2, .008); hiss(2600.0, 300.0, .8, .008) }
                POCKET -> { for ((i, at) in doubleArrayOf(0.0, .085, .19).withIndex()) { hiss(700.0 - i * 90, 90.0, 1.5 - i * .4, .025, at); tone(150.0 - i * 18, .3 - i * .07, .04, at) } }
                WIN -> for ((i, f) in doubleArrayOf(523.25, 659.25, 783.99, 1046.5).withIndex()) tone(f, .2, .22, i * .1, 1)
                LOSE -> for ((i, f) in doubleArrayOf(392.0, 329.63, 261.63).withIndex()) tone(f, .2, .2, i * .14, 1)
            }
            val fade = RATE / 200
            for (i in 0 until min(fade, out.size)) out[out.size - 1 - i] *= i.toFloat() / fade
            return out
        }

        private fun wav(s: FloatArray): ByteArray {
            val b = ByteBuffer.allocate(44 + s.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + s.size * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            b.putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(s.size * 2)
            for (v in s) b.putShort((v.coerceIn(-1f, 1f) * 32000).toInt().toShort())
            return b.array()
        }
    }
}
