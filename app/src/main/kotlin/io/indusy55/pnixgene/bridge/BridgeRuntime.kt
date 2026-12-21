package io.indusy55.pnixgene.bridge

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import io.indusy55.pnixgene.core.bridge.BridgeProtocol
import io.indusy55.pnixgene.core.bridge.PcmBridgeServer
import io.indusy55.pnixgene.core.bridge.PcmSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BridgeStatus(
  val controlActive: Boolean = false,
  val controlError: String? = null,
  val audioActive: Boolean = false,
  val audioError: String? = null,
  val controlPort: Int = BridgeProtocol.CONTROL_PORT,
  val playbackPort: Int = BridgeProtocol.AUDIO_PLAY_PORT,
  val micPort: Int = BridgeProtocol.AUDIO_MIC_PORT,
  val videoActive: Boolean = false,
  val videoError: String? = null,
  val videoPort: Int = BridgeProtocol.VIDEO_DECODE_PORT,
)

/**
 * Owns the loopback control and PCM audio bridges in the main process. Started when a Pnixgene
 * Activity binds [BridgeService] and stopped when the last visible Activity unbinds.
 */
class BridgeRuntime(
  private val context: Context,
  private val tokenProvider: () -> String,
  private val audioEnabled: () -> Boolean,
) : AutoCloseable {
  private val controlServer =
    PnixControlServer(
      port = BridgeProtocol.CONTROL_PORT,
      tokenProvider = tokenProvider,
      actions = AndroidBridgeActions(context),
    )

  private var audioServer: PcmBridgeServer? = null
  private var videoServer: HardwareDecodeServer? = null
  private var videoError: String? = null
  private val _status = MutableStateFlow(BridgeStatus())
  val status: StateFlow<BridgeStatus> = _status.asStateFlow()

  @Synchronized
  fun start() {
    var controlError: String? = null
    if (!controlServer.isRunning) {
      controlError =
        try {
          controlServer.start()
          null
        } catch (error: Exception) {
          error.message ?: "control bridge bind failed"
        }
    }
    val wantedAudio = audioEnabled()
    val audioRunning = audioServer?.isRunning == true
    val current = _status.value
    var audioActive = audioRunning
    var audioError: String? = current.audioError
    if (wantedAudio != audioRunning) {
      val (active, error) = restartAudioLocked()
      audioActive = active
      audioError = error
    } else if (!wantedAudio) {
      audioError = null
    }
    if (videoServer?.isRunning != true) {
      videoError =
        try {
          val server =
            HardwareDecodeServer(
              port = BridgeProtocol.VIDEO_DECODE_PORT,
              tokenProvider = tokenProvider,
            )
          server.start()
          videoServer = server
          null
        } catch (error: Exception) {
          videoServer = null
          error.message ?: "video decode bridge bind failed"
        }
    } else {
      videoError = null
    }
    _status.value =
      BridgeStatus(
        controlActive = controlServer.isRunning,
        controlError = controlError,
        audioActive = audioActive,
        audioError = audioError,
        controlPort = if (controlServer.boundPort > 0) controlServer.boundPort else BridgeProtocol.CONTROL_PORT,
        playbackPort = audioServer?.boundPlaybackPort?.takeIf { it > 0 } ?: BridgeProtocol.AUDIO_PLAY_PORT,
        micPort = audioServer?.boundMicPort?.takeIf { it > 0 } ?: BridgeProtocol.AUDIO_MIC_PORT,
        videoActive = videoServer?.isRunning == true,
        videoError = videoError,
        videoPort = videoServer?.boundPort?.takeIf { it > 0 } ?: BridgeProtocol.VIDEO_DECODE_PORT,
      )
  }

  /** Reconciles the audio server with the persisted setting while the control bridge is active. */
  @Synchronized
  fun syncAudio() {
    if (!controlServer.isRunning) return
    val current = _status.value
    val wanted = audioEnabled()
    if (wanted == current.audioActive && wanted == (audioServer?.isRunning == true)) return
    val (audioActive, audioError) = restartAudioLocked()
    _status.value =
      current.copy(
        audioActive = audioActive,
        audioError = audioError,
        playbackPort = audioServer?.boundPlaybackPort?.takeIf { it > 0 } ?: BridgeProtocol.AUDIO_PLAY_PORT,
        micPort = audioServer?.boundMicPort?.takeIf { it > 0 } ?: BridgeProtocol.AUDIO_MIC_PORT,
      )
  }

  @Synchronized
  fun stop() {
    stopAudioLocked()
    videoServer?.let { server -> runCatching { server.stop() } }
    videoServer = null
    videoError = null
    controlServer.stop()
    _status.value = BridgeStatus()
  }

  override fun close() = stop()

  private fun restartAudioLocked(): Pair<Boolean, String?> {
    stopAudioLocked()
    if (!audioEnabled()) return false to null
    return try {
      val server =
        PcmBridgeServer(
          playbackPort = BridgeProtocol.AUDIO_PLAY_PORT,
          micPort = BridgeProtocol.AUDIO_MIC_PORT,
          sinkFactory = { AudioTrackPcmSink() },
          sourceFactory = { createMicSource() },
        )
      server.start()
      audioServer = server
      true to null
    } catch (error: Exception) {
      audioServer = null
      false to (error.message ?: "audio bridge bind failed")
    }
  }

  private fun stopAudioLocked() {
    audioServer?.let { server -> runCatching { server.stop() } }
    audioServer = null
  }

  private fun createMicSource(): PcmSource? {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
        PackageManager.PERMISSION_GRANTED
    ) {
      return null
    }
    return runCatching { AudioRecordPcmSource() }.getOrNull()
  }
}
