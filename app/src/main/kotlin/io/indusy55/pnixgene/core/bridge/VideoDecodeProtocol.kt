package io.indusy55.pnixgene.core.bridge

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Binary framing for the authenticated loopback MediaCodec decoder bridge used by the guest
 * `libpnix_v4l2.so` shim. Each side sends fixed 24-byte little-endian headers followed by an
 * optional payload; the connection starts with one `PNIXVID1 <token>\n` line.
 */
object VideoDecodeProtocol {
  const val MAGIC = "PNIXVID1"
  const val HEADER_BYTES = 24
  const val HANDSHAKE_MAX_BYTES = 256
  const val MAX_PAYLOAD_BYTES = 16 * 1024 * 1024
  const val MAX_ACTIVE_DECODERS = 4

  enum class Codec(val wireId: Int, val mime: String) {
    H264(1, "video/avc"),
    HEVC(2, "video/hevc"),
    VP9(3, "video/x-vnd.on2.vp9"),
    AV1(4, "video/av01");

    companion object {
      fun fromWireId(id: Int): Codec? = entries.firstOrNull { it.wireId == id }
    }
  }

  enum class RequestType(val wireId: Int) {
    FRAME(1),
    FLUSH(2),
    CLOSE(3);

    companion object {
      fun fromWireId(id: Int): RequestType? = entries.firstOrNull { it.wireId == id }
    }
  }

  enum class ResponseType(val wireId: Int) {
    FRAME(1),
    ERROR(2),
    FLUSHED(3),
  }

  data class PacketHeader(
    val type: Int,
    val codecId: Int,
    val width: Int,
    val height: Int,
    val payloadSize: Int,
    val flags: Int = 0,
  )

  fun encodeHeader(header: PacketHeader): ByteArray =
    ByteBuffer.allocate(HEADER_BYTES)
      .order(ByteOrder.LITTLE_ENDIAN)
      .putInt(header.type)
      .putInt(header.codecId)
      .putInt(header.width)
      .putInt(header.height)
      .putInt(header.payloadSize)
      .putInt(header.flags)
      .array()

  fun decodeHeader(bytes: ByteArray, offset: Int = 0): PacketHeader? {
    if (bytes.size - offset < HEADER_BYTES) return null
    val buffer = ByteBuffer.wrap(bytes, offset, HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    val header =
      PacketHeader(
        type = buffer.int,
        codecId = buffer.int,
        width = buffer.int,
        height = buffer.int,
        payloadSize = buffer.int,
        flags = buffer.int,
      )
    if (header.payloadSize < 0 || header.payloadSize > MAX_PAYLOAD_BYTES) return null
    if (header.width < 0 || header.height < 0 || header.width > 16_384 || header.height > 16_384) return null
    return header
  }

  fun encodeResponse(
    type: ResponseType,
    width: Int = 0,
    height: Int = 0,
    payload: ByteArray = ByteArray(0),
    flags: Int = 0,
  ): ByteArray {
    val header = encodeHeader(PacketHeader(type.wireId, 0, width, height, payload.size, flags))
    if (payload.isEmpty()) return header
    return ByteArray(header.size + payload.size).also {
      System.arraycopy(header, 0, it, 0, header.size)
      System.arraycopy(payload, 0, it, header.size, payload.size)
    }
  }

  fun encodeRequest(
    type: RequestType,
    codec: Codec = Codec.H264,
    width: Int = 0,
    height: Int = 0,
    payload: ByteArray = ByteArray(0),
    flags: Int = 0,
  ): ByteArray {
    val header = encodeHeader(PacketHeader(type.wireId, codec.wireId, width, height, payload.size, flags))
    if (payload.isEmpty()) return header
    return ByteArray(header.size + payload.size).also {
      System.arraycopy(header, 0, it, 0, header.size)
      System.arraycopy(payload, 0, it, header.size, payload.size)
    }
  }

  fun handshakeLine(token: String): ByteArray =
    "$MAGIC $token\n".toByteArray(Charsets.UTF_8)

  /** Returns the token from a `PNIXVID1 <token>` handshake line, or null when malformed. */
  fun parseHandshake(line: String): String? {
    val trimmed = line.trimEnd('\r', '\n')
    if (trimmed.length > HANDSHAKE_MAX_BYTES) return null
    val prefix = "$MAGIC "
    if (!trimmed.startsWith(prefix)) return null
    val token = trimmed.substring(prefix.length)
    if (token.isEmpty() || token.length > 128 || token.any { it.isWhitespace() || it.code < 0x21 }) return null
    return token
  }
}
