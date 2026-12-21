package io.indusy55.pnixgene.core.bridge

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards the bundled aarch64 guest shim and its launch-script preload contract. */
class GuestVideoShimPackagingTest {
  private fun existing(candidates: List<String>): File {
    val root = listOf(File("."), File(".."))
    val match = candidates.flatMap { candidate -> root.map { File(it, candidate) } }.firstOrNull { it.isFile }
    assertNotNull("Missing expected project file; tried $candidates", match)
    return match!!
  }

  private fun shimFile(): File = existing(listOf("app/src/main/assets/guest/libpnix_v4l2.so", "src/main/assets/guest/libpnix_v4l2.so"))

  private fun scriptFile(path: String): File = existing(listOf(path, "../$path"))

  @Test
  fun guestShimIsAnAarch64SharedObject() {
    val bytes = shimFile().readBytes()
    assertTrue("Guest shim is unexpectedly small: ${bytes.size}", bytes.size > 10_000)
    assertEquals(0x7f, bytes[0].toInt())
    assertEquals('E'.code, bytes[1].toInt())
    assertEquals('L'.code, bytes[2].toInt())
    assertEquals('F'.code, bytes[3].toInt())
    assertEquals(2, bytes[4].toInt()) // ELFCLASS64
    assertEquals(1, bytes[5].toInt()) // little-endian
    val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    assertEquals(3, header.getShort(16).toInt()) // ET_DYN shared object
    assertEquals(183, header.getShort(18).toInt()) // EM_AARCH64
    assertTrue("Missing embedded V4L2/MediaCodec protocol framing", bytes.containsAscii("PNIXVID1"))
  }

  @Test
  fun guestShimCarriesInterposedSymbolsAndTokenContract() {
    val bytes = shimFile().readBytes()
    for (symbol in listOf("open", "openat", "close", "ioctl", "poll", "mmap", "mmap64")) {
      assertTrue("Guest shim does not export $symbol", bytes.containsAscii(symbol))
    }
    assertTrue(bytes.containsAscii("/etc/pnix/bridge.token"))
    assertTrue(bytes.containsAscii("video bridge connect failed"))
    assertTrue(bytes.containsAscii("pnix_v4l2"))
  }

  @Test
  fun launchScriptPreloadsShimOnlyWhenInstalled() {
    val script = scriptFile("app/src/main/assets/gpu/launch-app.sh").readText()
    val guard = script.indexOf("if [ -f \"${'$'}{PNIX_VIDEO_SHIM}\" ]")
    assertTrue("launch-app.sh must guard the optional shim with a file check", guard >= 0)
    assertTrue(script.contains("PNIX_VIDEO_SHIM=\"${'$'}{SHIM_BASE}/libpnix_v4l2.so\""))
    assertTrue(script.contains("LD_PRELOAD_PARTS"))
    assertTrue(script.indexOf("LD_PRELOAD_PARTS=\"${'$'}{LIB_DIR}/libdrm-shim.so\"") < guard)
  }

  @Test
  fun guestShimBuildIsReproducibleFromTrackedSource() {
    val source = scriptFile("native/guest-v4l2-shim/pnix_v4l2.c").readText()
    val buildScript = scriptFile("scripts/build-guest-v4l2-shim.sh").readText()
    val timeHeader = scriptFile("native/guest-v4l2-shim/include/sys/time.h").readText()
    assertTrue(source.contains("VIDIOC_QUERYCAP"))
    assertTrue(source.contains("VIDIOC_REQBUFS"))
    assertTrue(source.contains("VIDIOC_STREAMON"))
    assertTrue(source.contains("pthread_create"))
    assertTrue(buildScript.contains("--target=aarch64-linux-gnu"))
    assertTrue(buildScript.contains("-nostdlib"))
    assertTrue(buildScript.contains("libpnix_v4l2.so"))
    assertTrue(timeHeader.contains("struct timeval"))
  }

  private fun ByteArray.containsAscii(value: String): Boolean {
    val needle = value.toByteArray(Charsets.US_ASCII)
    outer@ for (start in 0..(size - needle.size)) {
      for (index in needle.indices) {
        if (this[start + index] != needle[index]) continue@outer
      }
      return true
    }
    return false
  }
}
