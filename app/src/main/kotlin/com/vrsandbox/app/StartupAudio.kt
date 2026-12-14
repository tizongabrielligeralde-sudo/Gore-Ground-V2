package com.vrsandbox.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

class StartupAudio {

    enum class VocalReaction {
        HURT,
        GRUNT,
        DOWN,
        IDLE
    }

    fun playStartupChime() {
        Thread {
            try {
                val sampleRate = 44100
                val durationSec = 2.2f
                val totalSamples = (sampleRate * durationSec).toInt()
                val samples = ShortArray(totalSamples)

                val fBase = 110.0
                val fFifth = 164.81
                val fSeventh = 196.0
                val fNinth = 246.94

                for (i in 0 until totalSamples) {
                    val t = i.toDouble() / sampleRate
                    val swell = if (t < 0.55) {
                        0.5 - 0.5 * cos(PI * (t / 0.55))
                    } else {
                        1.0
                    }
                    val tail = exp(-1.25 * maxOf(0.0, t - 0.45))
                    val env = swell * tail

                    val chimeEnv = if (t > 0.2) {
                        val ct = t - 0.2
                        minOf(1.0, ct / 0.18) * exp(-2.2 * ct)
                    } else {
                        0.0
                    }

                    val padWave = (
                        0.45 * sin(2.0 * PI * fBase * t) +
                        0.25 * sin(2.0 * PI * fFifth * t) +
                        0.15 * sin(2.0 * PI * fSeventh * t)
                    ) * env

                    val chimeWave = (
                        0.22 * sin(2.0 * PI * fNinth * t) +
                        0.14 * sin(2.0 * PI * (fNinth * 1.5) * t)
                    ) * chimeEnv

                    val mixed = (padWave + chimeWave).coerceIn(-1.0, 1.0)
                    samples[i] = (mixed * Short.MAX_VALUE * 0.42).toInt().toShort()
                }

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
                    .setBufferSizeInBytes(samples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep((durationSec * 1000L).toLong() + 150L)
                track.release()
            } catch (_: Exception) {
            }
        }.start()
    }

    fun playImpact(intensity: Float = 1f, heavy: Boolean = false) {
        // Hook impact sound synthesis or playback here
    }

    fun playVocalReaction(reaction: VocalReaction = VocalReaction.HURT, intensity: Float = 1f) {
        // Hook NPC vocal reaction sound synthesis or playback here
    }
}
