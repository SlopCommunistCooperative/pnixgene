package io.indusy55.pnixgene.bridge

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import io.indusy55.pnixgene.core.bridge.PCM_BYTES_PER_SAMPLE
import io.indusy55.pnixgene.core.bridge.PCM_INPUT_CHANNELS
import io.indusy55.pnixgene.core.bridge.PCM_OUTPUT_CHANNELS
import io.indusy55.pnixgene.core.bridge.PCM_SAMPLE_RATE
import io.indusy55.pnixgene.core.bridge.PcmSink
import io.indusy55.pnixgene.core.bridge.PcmSource
import java.io.IOException

/** AudioTrack sink for raw s16le 48 kHz stereo PCM arriving from the guest audio bridge. */
class AudioTrackPcmSink : PcmSink {
  private var track: AudioTrack? = null
  private var playing = false
  private var consecutiveSilentBytes = 0

  @Synchronized
  override fun open() {
    runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
    val minBuffer =
      AudioTrack.getMinBufferSize(
        PCM_SAMPLE_RATE,
        if (PCM_OUTPUT_CHANNELS == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
      )
    if (minBuffer <= 0) throw IOException("AudioTrack min buffer unavailable: $minBuffer")
    // Prefer a jitter buffer over a tiny fast-track buffer: under heavy CPU load a fast track
    // underruns every few frames and becomes audible stutter. 200 ms is still responsive while
    // giving the bridge enough slack to absorb guest PulseAudio / PRoot scheduling spikes.
    val jitterBufferBytes =
      PCM_SAMPLE_RATE * PCM_OUTPUT_CHANNELS * PCM_BYTES_PER_SAMPLE * JITTER_BUFFER_MS / 1000
    val bufferSize = maxOf(minBuffer, jitterBufferBytes)
    val audioTrack =
      AudioTrack.Builder()
        .setAudioAttributes(
          AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build(),
        )
        .setAudioFormat(
          AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(PCM_SAMPLE_RATE)
            .setChannelMask(
              if (PCM_OUTPUT_CHANNELS == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO,
            )
            .build(),
        )
        .setBufferSizeInBytes(bufferSize)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_NONE)
        .build()
    if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
      audioTrack.release()
      throw IOException("AudioTrack failed to initialize")
    }
    track = audioTrack
    playing = false
    consecutiveSilentBytes = 0
  }

  @Synchronized
  override fun write(buffer: ByteArray, offset: Int, length: Int) {
    val audioTrack = track ?: throw IOException("AudioTrack is not open")
    if (length <= 0) return
    val silent = isAllZero(buffer, offset, length)
    if (silent) {
      if (!playing) return
      consecutiveSilentBytes += length
      if (consecutiveSilentBytes >= JITTER_BUFFER_MS * 2 * bytesPerMs()) {
        runCatching {
          audioTrack.pause()
          audioTrack.flush()
        }
        playing = false
        consecutiveSilentBytes = 0
        return
      }
    } else {
      consecutiveSilentBytes = 0
      if (!playing) {
        if (audioTrack.playState != AudioTrack.PLAYSTATE_PLAYING) audioTrack.play()
        playing = true
      }
    }
    var written = 0
    while (written < length) {
      val result = audioTrack.write(buffer, offset + written, length - written, AudioTrack.WRITE_BLOCKING)
      if (result < 0) throw IOException("AudioTrack write failed: $result")
      if (result == 0) break
      written += result
    }
  }

  @Synchronized
  override fun close() {
    val audioTrack = track
    track = null
    playing = false
    consecutiveSilentBytes = 0
    if (audioTrack != null) {
      runCatching { audioTrack.pause() }
      runCatching { audioTrack.flush() }
      runCatching { audioTrack.release() }
    }
  }

  private fun bytesPerMs(): Int =
    (PCM_SAMPLE_RATE * PCM_OUTPUT_CHANNELS * PCM_BYTES_PER_SAMPLE) / 1000

  private fun isAllZero(buffer: ByteArray, offset: Int, length: Int): Boolean {
    val end = offset + length
    var index = offset
    while (index < end) {
      if (buffer[index].toInt() != 0) return false
      index++
    }
    return true
  }

  private companion object {
    const val JITTER_BUFFER_MS = 200
  }
}

/** AudioRecord source streaming raw s16le 48 kHz mono microphone PCM to the guest. */
@SuppressLint("MissingPermission")
class AudioRecordPcmSource : PcmSource {
  private val record: AudioRecord
  @Volatile private var closed = false

  init {
    runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
    val minBuffer =
      AudioRecord.getMinBufferSize(
        PCM_SAMPLE_RATE,
        if (PCM_INPUT_CHANNELS == 1) AudioFormat.CHANNEL_IN_MONO else AudioFormat.CHANNEL_IN_STEREO,
        AudioFormat.ENCODING_PCM_16BIT,
      )
    if (minBuffer <= 0) throw IOException("AudioRecord min buffer unavailable: $minBuffer")
    val audioRecord =
      AudioRecord.Builder()
        .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        .setAudioFormat(
          AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(PCM_SAMPLE_RATE)
            .setChannelMask(
              if (PCM_INPUT_CHANNELS == 1) AudioFormat.CHANNEL_IN_MONO else AudioFormat.CHANNEL_IN_STEREO,
            )
            .build(),
        )
        .setBufferSizeInBytes(maxOf(minBuffer * 2, 4096))
        .build()
    if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
      audioRecord.release()
      throw IOException("AudioRecord failed to initialize")
    }
    audioRecord.startRecording()
    record = audioRecord
  }

  override fun read(buffer: ByteArray): Int {
    if (closed) return -1
    val read = record.read(buffer, 0, buffer.size)
    return if (read > 0) read else -1
  }

  override fun close() {
    if (closed) return
    closed = true
    runCatching { record.stop() }
    runCatching { record.release() }
  }
}
