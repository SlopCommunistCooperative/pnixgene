package io.indusy55.pnixgene.bridge

import io.indusy55.pnixgene.core.bridge.BridgeActions
import io.indusy55.pnixgene.core.bridge.BridgeErrorCode
import io.indusy55.pnixgene.core.bridge.BridgeOp
import io.indusy55.pnixgene.core.bridge.BridgeProtocol
import io.indusy55.pnixgene.core.bridge.BridgeResponse
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Authenticated loopback server for the guest-side `pnix-ctl`/`xdg-open` helpers. Each connection
 * carries one request line and one response line. Only 127.0.0.1 is bound.
 */
class PnixControlServer(
  private val port: Int,
  private val tokenProvider: () -> String,
  private val actions: BridgeActions,
  private val bindAddress: InetAddress = InetAddress.getByName("127.0.0.1"),
) : AutoCloseable {
  @Volatile private var running = false
  private var serverSocket: ServerSocket? = null
  private var acceptThread: Thread? = null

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
        Thread({ acceptLoop(socket) }, "pnix-control-bridge").apply {
          isDaemon = true
          start()
        }
    } catch (error: Exception) {
      running = false
      runCatching { socket.close() }
      serverSocket = null
      throw IOException("Unable to bind control bridge on $bindAddress:$port: ${error.message}", error)
    }
  }

  @Synchronized
  fun stop() {
    running = false
    runCatching { serverSocket?.close() }
    serverSocket = null
  }

  override fun close() = stop()

  private fun acceptLoop(server: ServerSocket) {
    while (running && !server.isClosed) {
      val client =
        try {
          server.accept()
        } catch (_: IOException) {
          break
        }
      handleClient(client)
    }
  }

  private fun handleClient(client: java.net.Socket) {
    try {
      client.use { socket ->
        socket.soTimeout = 5_000
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))
        val line = readLimitedLine(reader, BridgeProtocol.MAX_LINE_CHARS)
        val response =
          if (line == null) {
            BridgeResponse.error(BridgeErrorCode.INVALID, "request too long or empty")
          } else {
            handle(line)
          }
        writer.write(BridgeProtocol.encodeResponse(response))
        writer.write("\n")
        writer.flush()
      }
    } catch (_: Exception) {
      // A malformed or disconnected guest client must never bring down the bridge.
    }
  }

  private fun readLimitedLine(reader: BufferedReader, limit: Int): String? {
    val builder = StringBuilder()
    while (true) {
      val value = reader.read()
      if (value < 0) break
      val c = value.toChar()
      if (c == '\n') break
      if (c != '\r') {
        if (builder.length >= limit) return null
        builder.append(c)
      }
    }
    return if (builder.isEmpty()) null else builder.toString()
  }

  /** Handles one request line. Exposed for unit tests. */
  fun handle(line: String): BridgeResponse {
    val request =
      BridgeProtocol.decodeRequest(line)
        ?: return BridgeResponse.error(BridgeErrorCode.INVALID, "malformed request")
    val expected = tokenProvider()
    if (expected.isBlank() ||
      !MessageDigest.isEqual(
        expected.toByteArray(StandardCharsets.UTF_8),
        request.token.toByteArray(StandardCharsets.UTF_8),
      )
    ) {
      return BridgeResponse.error(BridgeErrorCode.UNAUTHORIZED)
    }
    return when (request.op) {
      BridgeOp.PING -> actions.ping()
      BridgeOp.OPEN -> actions.openUri(request.args[0])
      BridgeOp.NOTIFY -> actions.notify(request.args[0], request.args[1])
      BridgeOp.CLIPBOARD_GET -> actions.clipboardGet()
      BridgeOp.CLIPBOARD_SET -> actions.clipboardSet(request.args[0])
    }.toResponse()
  }
}
