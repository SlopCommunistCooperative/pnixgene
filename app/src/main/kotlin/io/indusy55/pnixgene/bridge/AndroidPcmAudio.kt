package io.indusy55.pnixgene.bridge

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import io.indusy55.pnixgene.core.bridge.PCM_INPUT_CHANNELS
import io.indusy55.pnixgene.core.bridge.PCM_OUTPUT_CHANNELS
import io.indusy55.pnixgene.core.bridge.PCM_PLAY_CHUNK_BYTES
import io.indusy55.pnixgene.core.bridge.PCM_SAMPLE_RATE
import io.indusy55.pnixgene.core.bridge.PcmSink
import io.indusy55.pnixgene.core.bridge.PcmSource
import java.io.IOException

/** AudioTrack sink for raw s16le 48 kHz stereo PCM arriving from the guest audio bridge. */
class AudioTrackPcmSink : PcmSink {
  @Volatile private var track: AudioTrack? = null

  override fun open() {
    val minBuffer =
      AudioTrack.getMinBufferSize(
        PCM_SAMPLE_RATE,
        if (PCM_OUTPUT_CHANNELS == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
      )
    if (minBuffer <= 0) throw IOException("AudioTrack min buffer unavailable: $minBuffer")
    val bufferSize = maxOf(minBuffer, PCM_PLAY_CHUNK_BYTES * 2)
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
        .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        .build()
    if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
      audioTrack.release()
      throw IOException("AudioTrack failed to initialize")
    }
    audioTrack.play()
    track = audioTrack
  }

  override fun write(buffer: ByteArray, offset: Int, length: Int) {
    val audioTrack = track ?: throw IOException("AudioTrack is not open")
    var written = 0
    while (written < length) {
      val result = audioTrack.write(buffer, offset + written, length - written, AudioTrack.WRITE_BLOCKING)
      if (result < 0) throw IOException("AudioTrack write failed: $result")
      if (result == 0) break
      written += result
    }
  }

  override fun close() {
    val audioTrack = track
    track = null
    if (audioTrack != null) {
      runCatching { audioTrack.pause() }
      runCatching { audioTrack.flush() }
      runCatching { audioTrack.release() }
    }
  }
}

/** AudioRecord source streaming raw s16le 48 kHz mono microphone PCM to the guest. */
@SuppressLint("MissingPermission")
class AudioRecordPcmSource : PcmSource {
  private val record: AudioRecord
  @Volatile private var closed = false

  init {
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
