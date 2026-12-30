package com.kabukabu.balancebar.core

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class TestToneChannel {
    LEFT,
    CENTER,
    RIGHT
}

/**
 * 現在の左右バランスを耳で確認するためのソフトなテストトーン再生機。
 * USAGE_MEDIA で再生するため AudioSystem.setMasterBalance の設定がそのまま反映される。
 * 追加権限は不要。
 */
object BalanceTonePlayer {

    private const val SAMPLE_RATE = 44100
    private const val DURATION_MS = 420
    private const val FADE_MS = 28
    private const val FREQUENCY_HZ = 440.0
    private const val GAIN = 0.28

    private val activeTrack = AtomicReference<AudioTrack?>(null)

    suspend fun play(channel: TestToneChannel) = withContext(Dispatchers.IO) {
        stopCurrent()
        var track: AudioTrack? = null
        try {
            val pcm = generateStereoPcm(channel)
            val bufferBytes = pcm.size * 2
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()

            track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                return@withContext
            }

            activeTrack.set(track)
            track.write(pcm, 0, pcm.size)
            track.play()

            // STATIC 再生が終わるまで待機（途中で別チャンネルが押されたら中断）
            val endTime = System.currentTimeMillis() + DURATION_MS + 60L
            while (System.currentTimeMillis() < endTime && activeTrack.get() === track) {
                Thread.sleep(25L)
            }
        } catch (_: Throwable) {
            // 音声出力デバイス切替中などの AudioTrack 例外は無視
        } finally {
            if (track != null && activeTrack.compareAndSet(track, null)) {
                releaseSafely(track)
            }
        }
    }

    fun stopCurrent() {
        val prev = activeTrack.getAndSet(null) ?: return
        releaseSafely(prev)
    }

    private fun releaseSafely(track: AudioTrack) {
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.stop()
            }
        } catch (_: Throwable) {
        }
        try {
            track.release()
        } catch (_: Throwable) {
        }
    }

    private fun generateStereoPcm(channel: TestToneChannel): ShortArray {
        val totalFrames = (SAMPLE_RATE * DURATION_MS) / 1000
        val fadeFrames = ((SAMPLE_RATE * FADE_MS) / 1000).coerceAtMost(totalFrames / 2)
        val out = ShortArray(totalFrames * 2)

        val leftGain = if (channel == TestToneChannel.RIGHT) 0.0 else GAIN
        val rightGain = if (channel == TestToneChannel.LEFT) 0.0 else GAIN

        for (i in 0 until totalFrames) {
            val env = when {
                i < fadeFrames -> 0.5 * (1.0 - cos(PI * i / fadeFrames))
                i >= totalFrames - fadeFrames -> {
                    val rem = totalFrames - 1 - i
                    0.5 * (1.0 - cos(PI * rem / fadeFrames))
                }
                else -> 1.0
            }
            val wave = sin(2.0 * PI * FREQUENCY_HZ * i / SAMPLE_RATE) * env
            val leftSample = (wave * leftGain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            val rightSample = (wave * rightGain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            out[i * 2] = leftSample
            out[i * 2 + 1] = rightSample
        }
        return out
    }
}
