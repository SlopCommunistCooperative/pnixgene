package io.indusy55.pnixgene.core.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDecodeProtocolTest {
  @Test
  fun headerRoundTripAndBounds() {
    val original = VideoDecodeProtocol.PacketHeader(1, 2, 3840, 2160, 128, 7)
    val encoded = VideoDecodeProtocol.encodeHeader(original)
    assertEquals(VideoDecodeProtocol.HEADER_BYTES, encoded.size)
    assertEquals(original, VideoDecodeProtocol.decodeHeader(encoded))

    val prefixed = ByteArray(5) + encoded
    assertEquals(original, VideoDecodeProtocol.decodeHeader(prefixed, 5))
    assertNull(VideoDecodeProtocol.decodeHeader(encoded.copyOf(10)))
    assertNull(VideoDecodeProtocol.decodeHeader(encoded.copyOf().also { it[19] = 0x7f }))
    val negativeWidth = encoded.copyOf()
    negativeWidth[11] = 0xff.toByte()
    assertNull(VideoDecodeProtocol.decodeHeader(negativeWidth))
  }

  @Test
  fun requestFramesPayloadAfterHeader() {
    val payload = byteArrayOf(0, 0, 1, 0x65.toByte(), 0x55, 0x66)
    val packet = VideoDecodeProtocol.encodeRequest(VideoDecodeProtocol.RequestType.FRAME, payload = payload)
    assertEquals(24 + payload.size, packet.size)
    val header = VideoDecodeProtocol.decodeHeader(packet)
    assertNotNull(header)
    assertEquals(VideoDecodeProtocol.RequestType.FRAME.wireId, header!!.type)
    assertEquals(VideoDecodeProtocol.Codec.H264.wireId, header.codecId)
    assertEquals(payload.size, header.payloadSize)
    assertArrayEquals(payload, packet.copyOfRange(24, packet.size))
  }

  @Test
  fun responseFramesPayloadAfterHeader() {
    val frame = ByteArray(64) { it.toByte() }
    val packet =
      VideoDecodeProtocol.encodeResponse(
        VideoDecodeProtocol.ResponseType.FRAME,
        width = 1920,
        height = 1080,
        payload = frame,
        flags = 3,
      )
    val header = VideoDecodeProtocol.decodeHeader(packet)!!
    assertEquals(VideoDecodeProtocol.ResponseType.FRAME.wireId, header.type)
    assertEquals(1920, header.width)
    assertEquals(1080, header.height)
    assertEquals(3, header.flags)
    assertArrayEquals(frame, packet.copyOfRange(24, packet.size))
  }

  @Test
  fun handshakeLineUsesPerInstallToken() {
    val token = "0123456789abcdef0123456789abcdef"
    val line = String(VideoDecodeProtocol.handshakeLine(token))
    assertEquals("PNIXVID1 $token\n", line)
    assertEquals(token, VideoDecodeProtocol.parseHandshake(line))
    assertEquals(token, VideoDecodeProtocol.parseHandshake("PNIXVID1 $token\r\n"))
    assertNull(VideoDecodeProtocol.parseHandshake("PNIXVID1 "))
    assertNull(VideoDecodeProtocol.parseHandshake("PNIXVID1 has space\n"))
    assertNull(VideoDecodeProtocol.parseHandshake("WRONG $token\n"))
    assertNull(VideoDecodeProtocol.parseHandshake("PNIXVID1 " + "a".repeat(129)))
    assertNotNull(VideoDecodeProtocol.parseHandshake("PNIXVID1 " + "a".repeat(128)))
  }

  @Test
  fun enumWireIdsAreUniqueAndKnown() {
    assertEquals(listOf(1, 2, 3, 4), VideoDecodeProtocol.Codec.entries.map { it.wireId })
    assertEquals("video/avc", VideoDecodeProtocol.Codec.H264.mime)
    assertEquals(VideoDecodeProtocol.Codec.VP9, VideoDecodeProtocol.Codec.fromWireId(3))
    assertNull(VideoDecodeProtocol.Codec.fromWireId(99))
    assertEquals(listOf(1, 2, 3), VideoDecodeProtocol.RequestType.entries.map { it.wireId })
    assertEquals(listOf(1, 2, 3), VideoDecodeProtocol.ResponseType.entries.map { it.wireId })
  }

  @Test
  fun decoderBridgeUsesDedicatedAuthenticatedPort() {
    assertTrue(BridgeProtocol.VIDEO_DECODE_PORT != BridgeProtocol.CONTROL_PORT)
    assertTrue(BridgeProtocol.VIDEO_DECODE_PORT != BridgeProtocol.AUDIO_PLAY_PORT)
    assertTrue(BridgeProtocol.VIDEO_DECODE_PORT != BridgeProtocol.AUDIO_MIC_PORT)
    assertEquals(47619, BridgeProtocol.VIDEO_DECODE_PORT)
    assertTrue(VideoDecodeProtocol.MAX_ACTIVE_DECODERS >= 1)
    assertTrue(VideoDecodeProtocol.MAX_PAYLOAD_BYTES >= 8 * 1024 * 1024)
  }
}
