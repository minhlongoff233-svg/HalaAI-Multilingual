package com.hala.multilingual.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

sealed interface RecordResult {
    /** Âm thanh WAV 16 kHz mono 16-bit, sẵn sàng gửi lên máy chủ (STT / chấm phát âm). */
    class Ok(val wav: ByteArray, val durationMs: Long) : RecordResult

    /** Không nghe thấy tiếng nói. */
    data object Silent : RecordResult

    data class Failed(val message: String) : RecordResult
}

/**
 * Thu âm micro (WAV 16 kHz) để gửi lên máy chủ nhận dạng/chấm phát âm.
 * Tự dừng khi im lặng hoặc hết thời gian. Người gọi phải kiểm tra quyền RECORD_AUDIO trước.
 */
class AudioRecorder {
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    @Volatile
    private var stopRequested = false

    /** Dừng thu ngay và trả về phần đã thu. */
    fun stop() {
        stopRequested = true
    }

    @SuppressLint("MissingPermission")
    suspend fun record(
        maxMs: Long = 12_000,
        silenceMs: Long = 1_500,
        noSpeechMs: Long = 6_000,
    ): RecordResult = withContext(Dispatchers.IO) {
        stopRequested = false
        val rate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return@withContext RecordResult.Failed("Thiết bị không hỗ trợ thu âm 16 kHz.")
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 4,
            )
        } catch (e: SecurityException) {
            return@withContext RecordResult.Failed("Chưa được cấp quyền micro.")
        } catch (e: IllegalArgumentException) {
            return@withContext RecordResult.Failed("Không mở được micro.")
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return@withContext RecordResult.Failed("Không mở được micro (có thể ứng dụng khác đang dùng).")
        }

        val pcm = ByteArrayOutputStream()
        val buf = ShortArray(1600)
        var heard = false
        var lastVoice = 0L
        val start = SystemClock.elapsedRealtime()
        try {
            rec.startRecording()
            while (isActive && !stopRequested) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) break
                if (n == 0) continue
                var sum = 0.0
                val bytes = ByteArray(n * 2)
                for (i in 0 until n) {
                    val s = buf[i].toInt()
                    sum += (s * s).toDouble()
                    bytes[2 * i] = (s and 0xFF).toByte()
                    bytes[2 * i + 1] = ((s shr 8) and 0xFF).toByte()
                }
                pcm.write(bytes)
                val rms = sqrt(sum / n)
                _level.value = (rms / 6000.0).toFloat().coerceIn(0f, 1f)
                val now = SystemClock.elapsedRealtime()
                if (rms > VOICE_RMS) {
                    heard = true
                    lastVoice = now
                }
                if (heard && now - lastVoice > silenceMs) break
                if (!heard && now - start > noSpeechMs) break
                if (now - start > maxMs) break
            }
        } catch (e: IllegalStateException) {
            return@withContext RecordResult.Failed("Không bắt đầu thu âm được (micro đang bận).")
        } finally {
            runCatching { rec.stop() }
            rec.release()
            _level.value = 0f
        }
        val duration = SystemClock.elapsedRealtime() - start
        if (!heard) RecordResult.Silent else RecordResult.Ok(wav(pcm.toByteArray(), rate), duration)
    }

    private fun wav(pcm: ByteArray, rate: Int): ByteArray {
        val total = pcm.size + 44
        val bb = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray())
        bb.putInt(total - 8)
        bb.put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray())
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(1) // mono
        bb.putInt(rate)
        bb.putInt(rate * 2)
        bb.putShort(2)
        bb.putShort(16)
        bb.put("data".toByteArray())
        bb.putInt(pcm.size)
        bb.put(pcm)
        return bb.array()
    }

    private companion object {
        const val VOICE_RMS = 900.0
    }
}
