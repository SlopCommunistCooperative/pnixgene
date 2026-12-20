package io.indusy55.pnixgene.core.bridge

import io.indusy55.pnixgene.bridge.PnixControlServer
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeTest {
  private val token = "0123456789abcdef0123456789abcdef"

  @Test
  fun protocolRoundTripsUnicodeAndRejectsMalformedLines() {
    val uri = "https://例子.test/path?a=1&b=二"
    val line = BridgeProtocol.encodeRequest(BridgeOp.OPEN, token, listOf(uri))
    val decoded = BridgeProtocol.decodeRequest(line)!!
    assertEquals(BridgeOp.OPEN, decoded.op)
    assertEquals(token, decoded.token)
    assertEquals(listOf(uri), decoded.args)

    assertNull(BridgeProtocol.decodeRequest("OPEN\t$token")) // missing arg
    assertNull(BridgeProtocol.decodeRequest("NOTIFY\t$token\t%%%")) // invalid base64
    assertNull(BridgeProtocol.decodeRequest("BOGUS\t$token"))
    assertNull(BridgeProtocol.decodeRequest("PING\t$token\t" + "A".repeat(BridgeProtocol.MAX_LINE_CHARS)))

    val ok = BridgeResponse.ok("clipboard 文本")
    val okLine = BridgeProtocol.encodeResponse(ok)
    assertEquals(okLine, BridgeProtocol.encodeResponse(BridgeProtocol.decodeResponse(okLine)!!))
    val err = BridgeResponse.error(BridgeErrorCode.DENIED, "permission")
    val errLine = BridgeProtocol.encodeResponse(err)
    val decodedErr = BridgeProtocol.decodeResponse(errLine)!!
    assertFalse(decodedErr.ok)
    assertEquals(BridgeErrorCode.DENIED, decodedErr.errorCode)
    assertEquals("permission", decodedErr.errorDetail)
  }

  @Test
  fun controlServerDispatchesAuthorizedRequestsAndRejectsBadTokens() {
    val opened = CopyOnWriteArrayList<String>()
    val notified = CopyOnWriteArrayList<Pair<String, String>>()
    var clipboard = "initial"
    val actions =
      object : BridgeActions {
        override fun openUri(uri: String): BridgeActionResult {
          opened.add(uri)
          return BridgeActionResult.ok()
        }

        override fun notify(title: String, body: String): BridgeActionResult {
          notified.add(title to body)
          return BridgeActionResult.error(BridgeErrorCode.DENIED, "no permission")
        }

        override fun clipboardGet(): BridgeActionResult = BridgeActionResult.ok(clipboard)

        override fun clipboardSet(text: String): BridgeActionResult {
          clipboard = text
          return BridgeActionResult.ok()
        }
      }
    val server = PnixControlServer(port = 0, tokenProvider = { token }, actions = actions)
    server.start()
    try {
      assertEquals(BridgeResponse.ok(), request(server, BridgeProtocol.encodeRequest(BridgeOp.PING, token, emptyList())))
      assertEquals(
        BridgeResponse.ok(),
        request(server, BridgeProtocol.encodeRequest(BridgeOp.OPEN, token, listOf("https://example.org/路径"))),
      )
      assertEquals(listOf("https://example.org/路径"), opened)

      val denied = request(server, BridgeProtocol.encodeRequest(BridgeOp.NOTIFY, token, listOf("标题", "内容")))
      assertFalse(denied.ok)
      assertEquals(BridgeErrorCode.DENIED, denied.errorCode)
      assertEquals(listOf("标题" to "内容"), notified)

      assertEquals(
        BridgeResponse.ok(),
        request(server, BridgeProtocol.encodeRequest(BridgeOp.CLIPBOARD_SET, token, listOf("hello"))),
      )
      assertEquals(BridgeResponse.ok("hello"), request(server, BridgeProtocol.encodeRequest(BridgeOp.CLIPBOARD_GET, token, emptyList())))
      assertEquals("hello", clipboard)

      val unauthorized = request(server, BridgeProtocol.encodeRequest(BridgeOp.PING, "wrong", emptyList()))
      assertFalse(unauthorized.ok)
      assertEquals(BridgeErrorCode.UNAUTHORIZED, unauthorized.errorCode)

      val invalid = request(server, "not-a-request")
      assertFalse(invalid.ok)
      assertEquals(BridgeErrorCode.INVALID, invalid.errorCode)
    } finally {
      server.stop()
    }
  }

  @Test
  fun pcmBridgeStreamsPlaybackIntoAndroidSink() {
    val sink = CollectingSink()
    val server = PcmBridgeServer(0, 0, sinkFactory = { sink }, sourceFactory = { null })
    server.start()
    try {
      val payload = ByteArray(3840) { index -> (index % 251).toByte() }
      Socket(InetAddress.getLoopbackAddress(), server.boundPlaybackPort).use { socket ->
        socket.getOutputStream().write(payload)
        socket.getOutputStream().flush()
      }
      assertTrue("sink must be closed when client disconnects", sink.closed.await(3, TimeUnit.SECONDS))
      assertArrayEquals(payload, sink.bytes.toByteArray())
    } finally {
      server.stop()
    }
  }

  @Test
  fun pcmBridgeStreamsMicrophoneSourceToGuest() {
    val microphoneBytes = ByteArray(4096) { index -> ((index * 7) % 251).toByte() }
    val source = ChunkSource(microphoneBytes)
    val server = PcmBridgeServer(0, 0, sinkFactory = { CollectingSink() }, sourceFactory = { source })
    server.start()
    try {
      val received = ByteArrayOutputStream()
      Socket(InetAddress.getLoopbackAddress(), server.boundMicPort).use { socket ->
        socket.soTimeout = 3000
        socket.getInputStream().copyTo(received)
      }
      assertArrayEquals(microphoneBytes, received.toByteArray())
      assertTrue(source.closed.await(3, TimeUnit.SECONDS))
    } finally {
      server.stop()
    }
  }

  private fun request(server: PnixControlServer, line: String): BridgeResponse {
    Socket(InetAddress.getLoopbackAddress(), server.boundPort).use { socket ->
      socket.soTimeout = 3000
      socket.getOutputStream().write((line + "\n").toByteArray(Charsets.UTF_8))
      socket.getOutputStream().flush()
      val responseLine = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8)).readLine()
      return BridgeProtocol.decodeResponse(responseLine)!!
    }
  }

  private class CollectingSink : PcmSink {
    val bytes = ByteArrayOutputStream()
    val closed = CountDownLatch(1)

    override fun open() = Unit

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
      synchronized(bytes) { bytes.write(buffer, offset, length) }
    }

    override fun close() {
      closed.countDown()
    }
  }

  private class ChunkSource(private val payload: ByteArray) : PcmSource {
    private var offset = 0
    val closed = CountDownLatch(1)

    override fun read(buffer: ByteArray): Int {
      val remaining = payload.size - offset
      if (remaining <= 0) return -1
      val count = minOf(buffer.size, remaining)
      System.arraycopy(payload, offset, buffer, 0, count)
      offset += count
      return count
    }

    override fun close() {
      closed.countDown()
    }
  }
}
