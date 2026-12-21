package io.indusy55.pnixgene.core.bridge

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

const val PCM_SAMPLE_RATE = 48_000
const val PCM_BYTES_PER_SAMPLE = 2
const val PCM_OUTPUT_CHANNELS = 2
const val PCM_INPUT_CHANNELS = 1
const val PCM_PLAY_CHUNK_BYTES = 3_840 // 20 ms stereo s16le @ 48 kHz
const val PCM_MIC_CHUNK_BYTES = 1_920 // 20 ms mono s16le @ 48 kHz

interface PcmSink {
  /** Prepare the hardware sink. May throw if audio hardware is unavailable. */
  fun open()

  /** Blocking write of [length] bytes from [buffer] starting at [offset]. */
  fun write(buffer: ByteArray, offset: Int, length: Int)

  fun close()
}

interface PcmSource {
  /** Read up to `buffer.size` bytes. Returns 0/negative when the source ends. */
  fun read(buffer: ByteArray): Int

  fun close()
}

/**
 * Loopback PCM server for the guest audio bridge:
 * - playback port: guest connects and streams s16le 48 kHz stereo bytes into a [PcmSink]
 * - microphone port: guest connects and receives s16le 48 kHz mono bytes from a [PcmSource]
 *
 * Pure JVM networking code; Android AudioTrack/AudioRecord implementations live in the app layer.
 */
class PcmBridgeServer(
  private val playbackPort: Int,
  private val micPort: Int,
  private val sinkFactory: () -> PcmSink,
  private val sourceFactory: () -> PcmSource?,
  private val bindAddress: InetAddress = InetAddress.getByName("127.0.0.1"),
) : AutoCloseable {
  @Volatile private var running = false
  private var playbackServer: ServerSocket? = null
  private var micServer: ServerSocket? = null
  private var playbackAcceptThread: Thread? = null
  private var micAcceptThread: Thread? = null
  private val clients: MutableSet<Socket> = ConcurrentHashMap.newKeySet()
  private val activeSinks: MutableSet<PcmSink> = ConcurrentHashMap.newKeySet()
  private val activeSources: MutableSet<PcmSource> = ConcurrentHashMap.newKeySet()

  @Volatile var boundPlaybackPort: Int = -1
    private set
  @Volatile var boundMicPort: Int = -1
    private set

  val isRunning: Boolean
    get() = running

  @Synchronized
  fun start() {
    if (running) return
    var play: ServerSocket? = null
    var mic: ServerSocket? = null
    try {
      play = bindServer(playbackPort)
      mic = bindServer(micPort)
      playbackServer = play
      micServer = mic
      boundPlaybackPort = play.localPort
      boundMicPort = mic.localPort
      running = true
      playbackAcceptThread =
        Thread({ acceptLoop(play, "pnix-audio-play") { socket -> handlePlayback(socket) } }, "pnix-audio-play-accept").apply {
          isDaemon = true
          start()
        }
      micAcceptThread =
        Thread({ acceptLoop(mic, "pnix-audio-mic") { socket -> handleMicrophone(socket) } }, "pnix-audio-mic-accept").apply {
          isDaemon = true
          start()
        }
    } catch (error: Exception) {
      running = false
      runCatching { play?.close() }
      runCatching { mic?.close() }
      playbackServer = null
      micServer = null
      throw IOException("Unable to bind PCM audio bridge: ${error.message}", error)
    }
  }

  @Synchronized
  fun stop() {
    if (!running && playbackServer == null && micServer == null) return
    running = false
    runCatching { playbackServer?.close() }
    runCatching { micServer?.close() }
    playbackServer = null
    micServer = null
    clients.toList().forEach { runCatching { it.close() } }
    clients.clear()
    activeSinks.toList().forEach { runCatching { it.close() } }
    activeSinks.clear()
    activeSources.toList().forEach { runCatching { it.close() } }
    activeSources.clear()
  }

  override fun close() = stop()

  private fun bindServer(port: Int): ServerSocket {
    val socket = ServerSocket()
    socket.reuseAddress = true
    socket.bind(InetSocketAddress(bindAddress, port), 4)
    return socket
  }

  private fun acceptLoop(server: ServerSocket, threadName: String, handler: (Socket) -> Unit) {
    while (running && !server.isClosed) {
      val socket =
        try {
          server.accept()
        } catch (_: IOException) {
          break
        }
      clients.add(socket)
      Thread({ handler(socket) }, "$threadName-conn").apply {
        isDaemon = true
        start()
      }
    }
  }

  private fun handlePlayback(socket: Socket) {
    var sink: PcmSink? = null
    try {
      sink = sinkFactory()
      activeSinks.add(sink)
      sink.open()
      runCatching { socket.tcpNoDelay = true }
      socket.use { client ->
        val input = client.getInputStream()
        val buffer = ByteArray(PCM_PLAY_CHUNK_BYTES)
        while (running && !client.isClosed) {
          val read = input.read(buffer)
          if (read <= 0) break
          sink.write(buffer, 0, read)
        }
      }
    } catch (_: Exception) {
      // Client disconnected or hardware sink failed; the bridge stays available for the next client.
    } finally {
      sink?.let {
        activeSinks.remove(it)
        runCatching { it.close() }
      }
      closeClient(socket)
    }
  }

  private fun handleMicrophone(socket: Socket) {
    var source: PcmSource? = null
    try {
      source = sourceFactory()
      if (source == null) return
      activeSources.add(source)
      socket.use { client ->
        val output = client.getOutputStream()
        val buffer = ByteArray(PCM_MIC_CHUNK_BYTES)
        while (running && !client.isClosed) {
          val read = source.read(buffer)
          if (read <= 0) break
          output.write(buffer, 0, read)
          output.flush()
        }
      }
    } catch (_: Exception) {
      // Client disconnected or capture unavailable.
    } finally {
      source?.let {
        activeSources.remove(it)
        runCatching { it.close() }
      }
      closeClient(socket)
    }
  }

  private fun closeClient(socket: Socket) {
    clients.remove(socket)
    runCatching { socket.close() }
  }
}
