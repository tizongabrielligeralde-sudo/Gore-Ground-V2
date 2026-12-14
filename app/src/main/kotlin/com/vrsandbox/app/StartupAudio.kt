package com.vrsandbox.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class StartupAudio {

    enum class VocalReaction {
        GASP,
        CHOKE,
        SCREAM
    }

    private val sampleRate = 22050
    private val executor = Executors.newSingleThreadExecutor()

    private val startupChimePcm: ShortArray by lazy { buildStartupChime() }
    private val impactLightPcm: ShortArray by lazy { buildImpactSound(baseFreq = 115.0, durationSec = 0.14, noiseMix = 0.45) }
    private val impactHeavyPcm: ShortArray by lazy { buildImpactSound(baseFreq = 68.0, durationSec = 0.28, noiseMix = 0.65) }
    private val gaspPcm: ShortArray by lazy { buildVocalFormant(startFreq = 310.0, endFreq = 490.0, durationSec = 0.24, vibratoRate = 6.0, throatiness = 0.25) }
    private val chokePcm: ShortArray by lazy { buildVocalFormant(startFreq = 220.0, endFreq = 155.0, durationSec = 0.45, vibratoRate = 14.0, throatiness = 0.65) }
    private val screamPcm: ShortArray by lazy { buildVocalFormant(startFreq = 680.0, endFreq = 420.0, durationSec = 0.58, vibratoRate = 11.0, throatiness = 0.40) }

    fun playStartupChime() {
        playPcmAsync(startupChimePcm)
    }

    fun playImpact(heavy: Boolean) {
        playPcmAsync(if (heavy) impactHeavyPcm else impactLightPcm)
    }

    fun playVocalReaction(reaction: VocalReaction) {
        val buffer = when (reaction) {
            VocalReaction.GASP -> gaspPcm
            VocalReaction.CHOKE -> chokePcm
            VocalReaction.SCREAM -> screamPcm
        }
        playPcmAsync(buffer)
    }

    fun release() {
        executor.shutdownNow()
    }

    private fun playPcmAsync(pcm: ShortArray) {
        if (executor.isShutdown) return
        executor.execute {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(pcm.size * 2)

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
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            try {
                track.write(pcm, 0, pcm.size)
                track.play()
                val durationMs = ((pcm.size.toDouble() / sampleRate.toDouble()) * 1000.0).toLong() + 40L
                Thread.sleep(durationMs.coerceIn(50L, 1500L))
            } catch (_: InterruptedException) {
                // Thread shutting down
            } finally {
                try {
                    track.stop()
                } catch (_: IllegalStateException) {
                }
                track.release()
            }
        }
    }

    private fun buildStartupChime(): ShortArray {
        val notes = listOf(523.25, 659.25, 783.99, 1046.50) // C5, E5, G5, C6
        val noteSamples = (sampleRate * 0.16).toInt()
        val total = noteSamples * notes.size
        val out = ShortArray(total)

        for ((idx, freq) in notes.withIndex()) {
            val offset = idx * noteSamples
            for (i in 0 until noteSamples) {
                val t = i.toDouble() / sampleRate
                val env = (1.0 - (i.toDouble() / noteSamples)) * exp(-2.2 * t)
                val fundamental = sin(2.0 * PI * freq * t)
                val harmonic = 0.35 * sin(2.0 * PI * freq * 2.0 * t)
                val sample = ((fundamental + harmonic) * env * 0.55).coerceIn(-1.0, 1.0)
                out[offset + i] = (sample * Short.MAX_VALUE).toInt().toShort()
            }
        }
        return out
    }

    private fun buildImpactSound(baseFreq: Double, durationSec: Double, noiseMix: Double): ShortArray {
        val count = (sampleRate * durationSec).toInt().coerceAtLeast(1)
        val out = ShortArray(count)
        var lcg = 0x5DEECE66DL

        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val pitchDropFreq = baseFreq * exp(-7.5 * t) + 28.0
            val envelope = exp(-11.0 * t)
            val tone = sin(2.0 * PI * pitchDropFreq * t)

            lcg = (lcg * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1L)
            val whiteNoise = (((lcg ushr 16) and 0xFFFFL).toDouble() / 32768.0) - 1.0

            val mixed = ((1.0 - noiseMix) * tone + noiseMix * whiteNoise) * envelope * 0.9
            out[i] = (mixed.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun buildVocalFormant(
        startFreq: Double,
        endFreq: Double,
        durationSec: Double,
        vibratoRate: Double,
        throatiness: Double
    ): ShortArray {
        val count = (sampleRate * durationSec).toInt().coerceAtLeast(1)
        val out = ShortArray(count)
        var phase = 0.0
        var lcg = 0x123456789ABCDEL

        for (i in 0 until count) {
            val progress = i.toDouble() / count
            val t = i.toDouble() / sampleRate

            // Attack and decay envelope so vocal bursts sound organic
            val attack = (progress / 0.12).coerceIn(0.0, 1.0)
            val release = ((1.0 - progress) / 0.25).coerceIn(0.0, 1.0)
            val env = attack * release

            val vibrato = sin(2.0 * PI * vibratoRate * t) * (startFreq * 0.06)
            val f0 = (startFreq + (endFreq - startFreq) * progress + vibrato).coerceAtLeast(65.0)
            phase += (2.0 * PI * f0) / sampleRate

            // Formant-like harmonics (fundamental + 2nd & 3rd vocal resonances)
            val voiceWave =
                0.55 * sin(phase) +
                0.30 * sin(2.0 * phase) +
                0.15 * sin(3.0 * phase)

            lcg = (lcg * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1L)
            val breathNoise = (((lcg ushr 16) and 0xFFFFL).toDouble() / 32768.0) - 1.0

            val combined = ((1.0 - throatiness) * voiceWave + throatiness * breathNoise) * env * 0.85
            out[i] = (combined.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }
}
