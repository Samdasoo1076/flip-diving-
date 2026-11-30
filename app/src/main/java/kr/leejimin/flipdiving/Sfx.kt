package kr.leejimin.flipdiving

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Every sound in the game is synthesised as PCM at start-up: no mp3 assets, no downloads.
 * Short clips are written once into MODE_STATIC tracks and replayed from a small pool.
 */
class Sfx {
    companion object {
        const val SR = 22050
        const val WHOOSH = "whoosh"
        const val SPLASH = "splash"
        const val FANFARE = "fanfare"
        const val FLOP = "flop"
        const val COIN = "coin"
        const val CLICK = "click"
        const val TICK = "tick"
        const val UNLOCK = "unlock"
        const val BOUNCE = "bounce"
    }

    @Volatile
    var enabled: Boolean = true

    @Volatile
    private var ready = false

    private val clips = LinkedHashMap<String, ShortArray>()
    private val pools = HashMap<String, Array<AudioTrack>>()
    private val cursor = HashMap<String, Int>()

    fun prepare() {
        if (ready) return
        Thread {
            try {
                buildClips()
                buildTracks()
                ready = true
            } catch (ignored: Throwable) {
                // Audio is a nicety: the game keeps working without it.
                ready = false
            }
        }.apply { isDaemon = true; name = "sfx-synth" }.start()
    }

    fun play(name: String) {
        if (!enabled || !ready) return
        val pool = pools[name] ?: return
        val index = (cursor[name] ?: 0) % pool.size
        cursor[name] = index + 1
        val track = pool[index]
        try {
            track.stop()
            track.setPlaybackHeadPosition(0)
            track.play()
        } catch (ignored: Throwable) {
        }
    }

    fun release() {
        ready = false
        for (pool in pools.values) for (track in pool) {
            try {
                track.stop()
                track.release()
            } catch (ignored: Throwable) {
            }
        }
        pools.clear()
    }

    private fun buildTracks() {
        for ((name, clip) in clips) {
            val pool = Array(2) { createTrack(clip) }
            pools[name] = pool
        }
    }

    private fun createTrack(clip: ShortArray): AudioTrack {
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
                    .setSampleRate(SR)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(clip.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(clip, 0, clip.size)
        return track
    }

    // ---- synthesis -------------------------------------------------------------------

    private fun buildClips() {
        clips[WHOOSH] = whoosh()
        clips[SPLASH] = splash()
        clips[FANFARE] = fanfare()
        clips[FLOP] = flop()
        clips[COIN] = coin()
        clips[CLICK] = blip(880f, 0.05f, 0.35f)
        clips[TICK] = blip(1500f, 0.03f, 0.3f)
        clips[UNLOCK] = unlock()
        clips[BOUNCE] = bounce()
    }

    private fun samples(seconds: Float): Int = (SR * seconds).toInt()

    private fun whoosh(): ShortArray {
        val n = samples(0.55f)
        val out = ShortArray(n)
        val random = Random(7)
        var low = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / n
            val raw = random.nextFloat() * 2f - 1f
            val cutoff = 0.02f + 0.25f * sin(t * PI.toFloat())
            low += (raw - low) * cutoff
            val env = sin(t * PI.toFloat()).let { it * it } * 0.45f
            val flutter = 1f + 0.25f * sin(i * 0.02f)
            out[i] = (low * env * flutter * 22000f).toInt().coerceIn(-32000, 32000).toShort()
        }
        return out
    }

    private fun splash(): ShortArray {
        val n = samples(0.6f)
        val out = FloatArray(n)
        val random = Random(21)
        var low = 0f
        var phase = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / SR
            val frac = i.toFloat() / n
            val raw = random.nextFloat() * 2f - 1f
            low += (raw - low) * 0.45f
            val burst = exp(-t * 14f) * 0.9f + exp(-t * 3.2f) * 0.35f
            out[i] += (low * burst * 0.85f)
            // descending thump
            val freq = 260f * exp(-t * 9f) + 45f
            phase += 2f * PI.toFloat() * freq / SR
            out[i] += sin(phase) * exp(-t * 7f) * 0.55f
            // little bubbles
            if (random.nextFloat() < 0.0018f) {
                val start = i
                val freqB = 700f + random.nextFloat() * 900f
                val len = (SR * 0.05f).toInt()
                for (j in 0 until len) {
                    val idx = start + j
                    if (idx >= n) break
                    val t2 = j.toFloat() / len
                    out[idx] += sin(2f * PI.toFloat() * freqB * j / SR) * exp(-t2 * 6f) * 0.3f
                }
            }
            out[i] *= (1f - frac * 0.3f)
        }
        return toPcm(out)
    }

    private fun fanfare(): ShortArray {
        val notes = floatArrayOf(523.25f, 659.25f, 783.99f, 1046.5f)
        val n = samples(0.95f)
        val out = FloatArray(n)
        for ((k, freq) in notes.withIndex()) {
            val start = (SR * 0.09f * k).toInt()
            for (i in 0 until (SR * 0.55f).toInt()) {
                val idx = start + i
                if (idx >= n) break
                val t = i.toFloat() / SR
                val env = exp(-t * 4.2f) * (1f - exp(-t * 60f))
                val tone = sin(2f * PI.toFloat() * freq * t) * 0.55f +
                    sin(2f * PI.toFloat() * freq * 2f * t) * 0.2f +
                    sin(2f * PI.toFloat() * freq * 3f * t) * 0.08f
                out[idx] += tone * env * 0.45f
            }
        }
        return toPcm(out)
    }

    private fun flop(): ShortArray {
        val n = samples(0.5f)
        val out = FloatArray(n)
        val random = Random(99)
        var low = 0f
        var phase = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / SR
            val raw = random.nextFloat() * 2f - 1f
            low += (raw - low) * 0.12f
            out[i] += low * exp(-t * 12f) * 1.1f
            val freq = 150f * exp(-t * 12f) + 38f
            phase += 2f * PI.toFloat() * freq / SR
            out[i] += sin(phase) * exp(-t * 9f) * 0.85f
            // wet slap
            if (i < SR * 0.03f) out[i] += raw * 0.5f
        }
        return toPcm(out)
    }

    private fun coin(): ShortArray {
        val n = samples(0.3f)
        val out = FloatArray(n)
        val freqs = floatArrayOf(1568f, 2093f)
        for ((k, f) in freqs.withIndex()) {
            val start = (SR * 0.05f * k).toInt()
            for (i in 0 until (SR * 0.22f).toInt()) {
                val idx = start + i
                if (idx >= n) break
                val t = i.toFloat() / SR
                out[idx] += sin(2f * PI.toFloat() * f * t) * exp(-t * 18f) * 0.4f
            }
        }
        return toPcm(out)
    }

    private fun unlock(): ShortArray {
        val notes = floatArrayOf(440f, 554.37f, 659.25f, 880f, 1108.7f)
        val n = samples(1.1f)
        val out = FloatArray(n)
        for ((k, f) in notes.withIndex()) {
            val start = (SR * 0.08f * k).toInt()
            for (i in 0 until (SR * 0.6f).toInt()) {
                val idx = start + i
                if (idx >= n) break
                val t = i.toFloat() / SR
                val env = exp(-t * 5f) * (1f - exp(-t * 80f))
                out[idx] += (sin(2f * PI.toFloat() * f * t) * 0.5f + sin(4f * PI.toFloat() * f * t) * 0.12f) * env * 0.4f
            }
        }
        return toPcm(out)
    }

    private fun bounce(): ShortArray {
        val n = samples(0.35f)
        val out = FloatArray(n)
        var phase = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / SR
            val freq = 180f + 520f * exp(-t * 18f)
            phase += 2f * PI.toFloat() * freq / SR
            out[i] = sin(phase) * exp(-t * 10f) * 0.55f
        }
        return toPcm(out)
    }

    private fun blip(freq: Float, seconds: Float, gain: Float): ShortArray {
        val n = samples(seconds)
        val out = FloatArray(n)
        for (i in 0 until n) {
            val t = i.toFloat() / SR
            out[i] = sin(2f * PI.toFloat() * freq * t) * exp(-t * 40f) * gain
        }
        return toPcm(out)
    }

    private fun toPcm(input: FloatArray): ShortArray {
        val out = ShortArray(input.size)
        for (i in input.indices) {
            val v = (input[i] * 22000f).toInt()
            out[i] = v.coerceIn(-32000, 32000).toShort()
        }
        return out
    }
}
