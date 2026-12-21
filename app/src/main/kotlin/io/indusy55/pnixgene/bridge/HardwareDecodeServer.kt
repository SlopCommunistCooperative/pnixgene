package io.indusy55.pnixgene.bridge

import android.media.Image
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import io.indusy55.pnixgene.core.bridge.BridgeProtocol
import io.indusy55.pnixgene.core.bridge.VideoDecodeProtocol as Proto
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Authenticated loopback MediaCodec decoder bridge for the guest V4L2 shim.
 *
 * Multiple guest processes may connect concurrently (one hardware MediaCodec instance per
 * connection, capped at [Proto.MAX_ACTIVE_DECODERS]). Each connection accepts compressed
 * access units and streams decoded NV12 frames back asynchronously; the guest shim owns V4L2
 * buffer state and timing.
 */
class HardwareDecodeServer(
  private val port: Int = BridgeProtocol.VIDEO_DECODE_PORT,
  private val tokenProvider: () -> String,
  private val bindAddress: InetAddress = InetAddress.getByName("127.0.0.1"),
) : AutoCloseable {
  @Volatile private var running = false
  private var serverSocket: ServerSocket? = null
  private var acceptThread: Thread? = null
  private val activeConnections = AtomicInteger(0)
  private val clients = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()

  @Volatile var boundPort: Int = -1
    private set

  val isRunning: Boolean
    get() = running

  @Synchronized
  fun start() {
    if (running) return
    val socket = ServerSocket()
    try {
      socket.reuseAddress = true
      socket.bind(InetSocketAddress(bindAddress, port), 8)
      serverSocket = socket
      boundPort = socket.localPort
      running = true
      acceptThread =
        Thread({ acceptLoop(socket) }, "pnix-video-accept").apply {
          isDaemon = true
          start()
        }
    } catch (error: Exception) {
      running = false
      runCatching { socket.close() }
      serverSocket = null
      throw IOException("Unable to bind video decode bridge on $bindAddress:$port: ${error.message}", error)
    }
  }

  @Synchronized
  fun stop() {
    running = false
    runCatching { serverSocket?.close() }
    serverSocket = null
    clients.toList().forEach { runCatching { it.close() } }
    clients.clear()
  }

  override fun close() = stop()

  private fun acceptLoop(server: ServerSocket) {
    while (running && !server.isClosed) {
      val socket =
        try {
          server.accept()
        } catch (_: IOException) {
          break
        }
      val count = activeConnections.incrementAndGet()
      if (count > Proto.MAX_ACTIVE_DECODERS) {
        activeConnections.decrementAndGet()
        runCatching {
          socket.getOutputStream().apply {
            write("ERR busy\n".toByteArray(StandardCharsets.UTF_8))
            flush()
          }
        }
        runCatching { socket.close() }
        continue
      }
      clients.add(socket)
      Thread(
          {
            try {
              handleConnection(socket)
            } finally {
              clients.remove(socket)
              activeConnections.decrementAndGet()
              runCatching { socket.close() }
            }
          },
          "pnix-video-conn",
        )
        .apply {
          isDaemon = true
          start()
        }
    }
  }

  private fun handleConnection(socket: Socket) {
    try {
      socket.soTimeout = 5_000
      val input = BufferedInputStream(socket.getInputStream())
      val output = socket.getOutputStream()
      if (!authenticate(socket, input, output)) return
      socket.soTimeout = 0
      runDecoderSession(socket, input, output)
    } catch (error: Exception) {
      Log.d(TAG, "video decode connection ended: ${error.message}")
    }
  }

  private fun authenticate(socket: Socket, input: InputStream, output: OutputStream): Boolean {
    val line = readHandshakeLine(socket, input) ?: return false
    val token = Proto.parseHandshake(line) ?: run {
      runCatching {
        output.write("ERR unauthorized\n".toByteArray(StandardCharsets.UTF_8))
        output.flush()
      }
      return false
    }
    val expected = tokenProvider()
    val valid =
      expected.isNotBlank() &&
        MessageDigest.isEqual(
          expected.toByteArray(StandardCharsets.UTF_8),
          token.toByteArray(StandardCharsets.UTF_8),
        )
    if (!valid) {
      runCatching {
        output.write("ERR unauthorized\n".toByteArray(StandardCharsets.UTF_8))
        output.flush()
      }
      return false
    }
    output.write("OK\n".toByteArray(StandardCharsets.UTF_8))
    output.flush()
    return true
  }

  private fun readHandshakeLine(socket: Socket, input: InputStream): String? {
    val out = ByteArrayOutputStream()
    val deadline = SystemClock.elapsedRealtime() + 5_000
    while (out.size() <= Proto.HANDSHAKE_MAX_BYTES && SystemClock.elapsedRealtime() < deadline) {
      val value =
        try {
          input.read()
        } catch (_: SocketTimeoutException) {
          return null
        }
      if (value < 0) return null
      out.write(value)
      if (value == '\n'.code) return out.toString(StandardCharsets.UTF_8.name())
    }
    return null
  }

  private sealed interface Task {
    data class Frame(
      val codecId: Int,
      val width: Int,
      val height: Int,
      val flags: Int,
      val payload: ByteArray,
    ) : Task

    data object Flush : Task

    data object Close : Task
  }

  private fun runDecoderSession(socket: Socket, input: InputStream, output: OutputStream) {
    val tasks = LinkedBlockingQueue<Task>(8)
    val active = AtomicBoolean(true)
    val writeLock = Any()
    val decoder = DecoderPipeline(
      onFrame = { width, height, nv12 ->
        sendResponse(writeLock, output, Proto.ResponseType.FRAME, width, height, nv12)
      },
    )
    val decodeThread =
      Thread(
          {
            try {
              while (active.get()) {
                val task = tasks.poll(5, TimeUnit.MILLISECONDS)
                when (task) {
                  null -> {
                    try {
                      decoder.drainOutputs(10_000)
                    } catch (error: Exception) {
                      sendError(writeLock, output, error)
                      active.set(false)
                      runCatching { socket.shutdownInput() }
                    }
                  }
                  is Task.Frame -> {
                    try {
                      decoder.queueFrame(
                        codecId = task.codecId,
                        width = task.width,
                        height = task.height,
                        data = task.payload,
                        flags = task.flags,
                      )
                    } catch (error: Exception) {
                      sendError(writeLock, output, error)
                      active.set(false)
                      runCatching { socket.shutdownInput() }
                    }
                  }
                  is Task.Flush -> {
                    runCatching { decoder.flush() }
                    sendResponse(writeLock, output, Proto.ResponseType.FLUSHED)
                  }
                  is Task.Close -> break
                }
              }
            } catch (_: InterruptedException) {
              // Tear down below.
            } finally {
              runCatching { decoder.release() }
            }
          },
          "pnix-video-decoder",
        )
        .apply {
          isDaemon = true
          start()
        }

    try {
      while (active.get() && !socket.isClosed) {
        val headerBytes = readExactly(input, Proto.HEADER_BYTES) ?: break
        val header = Proto.decodeHeader(headerBytes) ?: break
        val type = Proto.RequestType.fromWireId(header.type) ?: break
        if (type == Proto.RequestType.CLOSE) break
        val payload =
          if (header.payloadSize > 0) {
            readExactly(input, header.payloadSize) ?: break
          } else {
            ByteArray(0)
          }
        when (type) {
          Proto.RequestType.FRAME -> {
            if (Proto.Codec.fromWireId(header.codecId) == null) {
              sendError(writeLock, output, IOException("unsupported codec id ${header.codecId}"))
              break
            }
            val offered =
              try {
                tasks.offer(
                  Task.Frame(header.codecId, header.width, header.height, header.flags, payload),
                  1,
                  TimeUnit.SECONDS,
                )
              } catch (_: InterruptedException) {
                false
              }
            if (!offered) {
              sendError(writeLock, output, IOException("video decoder queue full"))
              break
            }
          }
          Proto.RequestType.FLUSH -> {
            tasks.offer(Task.Flush, 1, TimeUnit.SECONDS)
          }
          Proto.RequestType.CLOSE -> break
        }
      }
    } finally {
      active.set(false)
      tasks.offer(Task.Close)
      socket.shutdownInput()
      decodeThread.join(1_500)
    }
  }

  private fun readExactly(input: InputStream, size: Int): ByteArray? {
    if (size < 0 || size > Proto.MAX_PAYLOAD_BYTES) return null
    val out = ByteArray(size)
    var offset = 0
    while (offset < size) {
      val read = input.read(out, offset, size - offset)
      if (read <= 0) return null
      offset += read
    }
    return out
  }

  private fun sendResponse(
    lock: Any,
    output: OutputStream,
    type: Proto.ResponseType,
    width: Int = 0,
    height: Int = 0,
    payload: ByteArray = ByteArray(0),
    flags: Int = 0,
  ) {
    synchronized(lock) {
      try {
        output.write(
          Proto.encodeHeader(
            Proto.PacketHeader(
              type = type.wireId,
              codecId = 0,
              width = width,
              height = height,
              payloadSize = payload.size,
              flags = flags,
            ),
          ),
        )
        if (payload.isNotEmpty()) output.write(payload)
        output.flush()
      } catch (_: IOException) {
        // Guest disconnected; the read loop will observe EOF and tear down the codec.
      }
    }
  }

  private fun sendError(lock: Any, output: OutputStream, error: Throwable) {
    val message = (error.message ?: error.javaClass.simpleName).take(512)
    Log.w(TAG, "decoder error: $message")
    sendResponse(
      lock,
      output,
      Proto.ResponseType.ERROR,
      payload = message.toByteArray(StandardCharsets.UTF_8),
    )
  }

  /**
   * Owns one MediaCodec decoder instance and converts its YUV420 output to packed NV12 at the
   * guest's requested V4L2 capture size. All methods run on the per-connection decoder thread.
   */
  private class DecoderPipeline(private val onFrame: (Int, Int, ByteArray) -> Unit) {
    private var codec: MediaCodec? = null
    private var mime: String? = null
    private var requestedWidth = 0
    private var requestedHeight = 0
    private var outputFormat: MediaFormat? = null
    private var ptsUs = 0L
    private var codecSpec: Proto.Codec? = null
    private var codecSpecificData: List<ByteArray> = emptyList()
    private var lastConfiguredCsd: List<ByteArray> = emptyList()

    fun queueFrame(codecId: Int, width: Int, height: Int, data: ByteArray, flags: Int) {
      val spec = Proto.Codec.fromWireId(codecId) ?: throw IOException("unsupported codec id $codecId")
      val w = normalize(width)
      val h = normalize(height)
      val extracted = extractCodecSpecificData(spec, data)
      if (extracted.isNotEmpty()) codecSpecificData = extracted
      ensureCodec(spec, w, h)
      val active = codec ?: throw IOException("decoder is not configured")
      val deadline = SystemClock.elapsedRealtime() + 600
      var queued = false
      while (!queued) {
        val inputIndex = active.dequeueInputBuffer(5_000)
        if (inputIndex >= 0) {
          val inputBuffer = active.getInputBuffer(inputIndex) ?: throw IOException("decoder input buffer unavailable")
          inputBuffer.clear()
          if (data.size > inputBuffer.capacity()) {
            throw IOException("access unit ${data.size} exceeds MediaCodec input capacity ${inputBuffer.capacity()}")
          }
          inputBuffer.put(data)
          active.queueInputBuffer(inputIndex, 0, data.size, ptsUs, flags)
          ptsUs += 33_333L
          queued = true
        } else {
          drainOutputs(0)
          if (SystemClock.elapsedRealtime() > deadline) throw IOException("decoder input buffer timeout")
        }
      }
      drainOutputs(0)
    }

    fun drainOutputs(timeoutUs: Long) {
      val active = codec ?: return
      val info = MediaCodec.BufferInfo()
      var first = true
      while (true) {
        val index =
          try {
            active.dequeueOutputBuffer(info, if (first) timeoutUs else 0L)
          } catch (error: IllegalStateException) {
            throw IOException("decoder state error: ${error.message}", error)
          }
        first = false
        when {
          index == MediaCodec.INFO_TRY_AGAIN_LATER -> return
          index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
            outputFormat = runCatching { active.outputFormat }.getOrNull()
            continue
          }
          index == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> continue
          index >= 0 -> {
            val hasEos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
            if (info.size > 0) {
              val frame = extractNv12(active, index, requestedWidth, requestedHeight)
              if (frame != null) onFrame(requestedWidth, requestedHeight, frame)
            }
            active.releaseOutputBuffer(index, false)
            if (hasEos) return
          }
          else -> return
        }
      }
    }

    fun flush() {
      val active = codec ?: return
      runCatching { active.flush() }
      runCatching { active.start() }
      ptsUs = 0L
    }

    fun release() {
      codec?.let { active ->
        runCatching { active.stop() }
        runCatching { active.release() }
      }
      codec = null
      mime = null
      codecSpec = null
      codecSpecificData = emptyList()
      lastConfiguredCsd = emptyList()
      outputFormat = null
    }

    private fun sameCsd(first: List<ByteArray>, second: List<ByteArray>): Boolean =
      first.size == second.size && first.indices.all { first[it].contentEquals(second[it]) }

    private fun ensureCodec(spec: Proto.Codec, width: Int, height: Int) {
      val csdChanged =
        codec != null &&
          codecSpec == spec &&
          requestedWidth == width &&
          requestedHeight == height &&
          codecSpecificData.isNotEmpty() &&
          !sameCsd(lastConfiguredCsd, codecSpecificData)
      if (codec != null && !csdChanged && mime == spec.mime && requestedWidth == width && requestedHeight == height) return
      val csd = codecSpecificData
      release()
      val format = MediaFormat.createVideoFormat(spec.mime, width, height)
      format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8 * 1024 * 1024)
      csd.forEachIndexed { index, bytes ->
        if (bytes.isNotEmpty()) {
          format.setByteBuffer("csd-$index", ByteBuffer.wrap(bytes))
        }
      }
      val instance = MediaCodec.createDecoderByType(spec.mime)
      try {
        instance.configure(format, null, null, 0)
        instance.start()
      } catch (error: Exception) {
        runCatching { instance.release() }
        throw IOException("MediaCodec ${spec.mime} configure failed: ${error.message}", error)
      }
      codec = instance
      mime = spec.mime
      codecSpec = spec
      lastConfiguredCsd = csd
      requestedWidth = width
      requestedHeight = height
      outputFormat = runCatching { instance.outputFormat }.getOrNull()
      ptsUs = 0L
      Log.i(TAG, "MediaCodec started: ${spec.mime} ${width}x${height} csd=${csd.size}")
    }

    private fun extractCodecSpecificData(spec: Proto.Codec, data: ByteArray): List<ByteArray> {
      if (spec != Proto.Codec.H264 && spec != Proto.Codec.HEVC) return emptyList()
      val found = mutableListOf<Pair<Int, ByteArray>>()
      var cursor = 0
      while (cursor + 3 < data.size) {
        val start =
          when {
            data[cursor] == 0.toByte() &&
              data[cursor + 1] == 0.toByte() &&
              data[cursor + 2] == 1.toByte() -> cursor
            cursor + 4 <= data.size - 1 &&
              data[cursor] == 0.toByte() &&
              data[cursor + 1] == 0.toByte() &&
              data[cursor + 2] == 0.toByte() &&
              data[cursor + 3] == 1.toByte() -> cursor
            else -> -1
          }
        if (start < 0) {
          cursor++
          continue
        }
        val prefix = if (data[start + 2] == 1.toByte()) 3 else 4
        val nalStart = start + prefix
        if (nalStart >= data.size) break
        val nalEnd = findAnnexBNalEnd(data, nalStart)
        val type =
          if (spec == Proto.Codec.H264) {
            data[nalStart].toInt() and 0x1f
          } else {
            ((data[nalStart].toInt() and 0xff) shr 1) and 0x3f
          }
        val wanted =
          if (spec == Proto.Codec.H264) {
            type == 7 || type == 8
          } else {
            type == 32 || type == 33 || type == 34
          }
        if (wanted && nalEnd > nalStart) {
          found += type to data.copyOfRange(start, nalEnd)
        }
        cursor = if (nalEnd > start) nalEnd else nalStart + 1
      }
      if (found.isEmpty()) return emptyList()
      return if (spec == Proto.Codec.H264) {
        listOfNotNull(
          found.firstOrNull { it.first == 7 }?.second,
          found.firstOrNull { it.first == 8 }?.second,
        )
      } else {
        val combined = ByteArrayOutputStream()
        for (type in listOf(32, 33, 34)) {
          found.firstOrNull { it.first == type }?.second?.let { combined.write(it) }
        }
        listOf(combined.toByteArray()).filter { it.isNotEmpty() }
      }
    }

    private fun findAnnexBNalEnd(data: ByteArray, nalStart: Int): Int {
      var index = nalStart + 1
      while (index + 2 < data.size) {
        if (data[index] == 0.toByte() && data[index + 1] == 0.toByte()) {
          if (data[index + 2] == 1.toByte()) return index
          if (index + 3 < data.size && data[index + 2] == 0.toByte() && data[index + 3] == 1.toByte()) return index
        }
        index++
      }
      return data.size
    }

    private fun extractNv12(active: MediaCodec, index: Int, width: Int, height: Int): ByteArray? {
      val image = runCatching { active.getOutputImage(index) }.getOrNull()
      if (image != null) {
        try {
          return imageToNv12(image, width, height)
        } finally {
          runCatching { image.close() }
        }
      }
      val buffer = runCatching { active.getOutputBuffer(index) }.getOrNull() ?: return null
      return bufferToNv12(buffer, width, height)
    }

    private fun imageToNv12(image: Image, width: Int, height: Int): ByteArray? {
      val planes = image.planes
      if (planes.size < 3) return null
      val out = ByteArray(width * height * 3 / 2)
      val crop = image.cropRect
      if (crop.width() <= 0 || crop.height() <= 0) return null
      val yPlane = planes[0]
      val uPlane = planes[1]
      val vPlane = planes[2]
      val yBuffer = yPlane.buffer
      val uBuffer = uPlane.buffer
      val vBuffer = vPlane.buffer
      val cropLeft = crop.left.coerceAtLeast(0)
      val cropTop = crop.top.coerceAtLeast(0)
      val cropWidth = crop.width()
      val cropHeight = crop.height()
      val direct = cropWidth == width && cropHeight == height && yPlane.pixelStride == 1
      if (direct) {
        val yDup = yBuffer.duplicate()
        for (row in 0 until height) {
          val srcPosition = (cropTop + row) * yPlane.rowStride + cropLeft
          yDup.position(srcPosition)
          yDup.get(out, row * width, width)
        }
        val uvOffset = width * height
        val semiPlanar = uPlane.pixelStride == 2 && vPlane.pixelStride == 2 && (cropLeft and 1) == 0
        if (semiPlanar && (cropTop and 1) == 0) {
          val uvDup = uBuffer.duplicate()
          var copied = true
          for (row in 0 until height / 2) {
            val srcPosition = (cropTop / 2 + row) * uPlane.rowStride + cropLeft
            if (srcPosition < 0 || srcPosition + width > uvDup.limit()) {
              copied = false
              break
            }
            uvDup.position(srcPosition)
            uvDup.get(out, uvOffset + row * width, width)
          }
          if (copied) return out
        }
      }
      // Generic cropped/scaled copy for aligned strides, odd crop offsets, and planar YUV.
      val yRowStride = yPlane.rowStride
      val yPixelStride = yPlane.pixelStride
      val uRowStride = uPlane.rowStride
      val uPixelStride = uPlane.pixelStride
      val vRowStride = vPlane.rowStride
      val vPixelStride = vPlane.pixelStride
      for (row in 0 until height) {
        val sourceY = cropTop + row * cropHeight / height
        for (column in 0 until width) {
          val sourceX = cropLeft + column * cropWidth / width
          val offset = sourceY * yRowStride + sourceX * yPixelStride
          if (offset < 0 || offset >= yBuffer.limit()) return null
          out[row * width + column] = yBuffer.get(offset)
        }
      }
      var uvIndex = width * height
      for (row in 0 until height / 2) {
        val sourceY = cropTop + (row * 2) * cropHeight / height
        for (column in 0 until width / 2) {
          val sourceX = cropLeft + (column * 2) * cropWidth / width
          val uOffset = (sourceY / 2) * uRowStride + (sourceX / 2) * uPixelStride
          val vOffset = (sourceY / 2) * vRowStride + (sourceX / 2) * vPixelStride
          if (uOffset < 0 || uOffset >= uBuffer.limit() || vOffset < 0 || vOffset >= vBuffer.limit()) {
            return null
          }
          out[uvIndex++] = uBuffer.get(uOffset)
          out[uvIndex++] = vBuffer.get(vOffset)
        }
      }
      return out
    }

    private fun bufferToNv12(buffer: ByteBuffer, width: Int, height: Int): ByteArray? {
      val format = outputFormat ?: return null
      val stride = runCatching { format.getInteger("stride") }.getOrDefault(width)
      val sliceHeight = runCatching { format.getInteger("slice-height") }.getOrDefault(height)
      val effectiveStride = maxOf(stride, width)
      val effectiveSlice = maxOf(sliceHeight, height)
      val needed = effectiveStride * effectiveSlice + effectiveStride * (height / 2)
      if (buffer.capacity() < needed) return null
      val out = ByteArray(width * height * 3 / 2)
      val dup = buffer.duplicate()
      for (row in 0 until height) {
        dup.position(row * effectiveStride)
        dup.get(out, row * width, width)
      }
      val uvSourceBase = effectiveStride * effectiveSlice
      var dst = width * height
      for (row in 0 until height / 2) {
        dup.position(uvSourceBase + row * effectiveStride)
        dup.get(out, dst, width)
        dst += width
      }
      return out
    }

    private companion object {
      fun normalize(value: Int): Int {
        val even = if (value <= 0) 16 else value and 1.inv()
        return even.coerceIn(16, 8192)
      }
    }
  }

  private companion object {
    const val TAG = "PnixVideoBridge"
  }
}
