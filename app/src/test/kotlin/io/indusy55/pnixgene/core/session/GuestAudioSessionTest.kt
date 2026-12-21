package io.indusy55.pnixgene.core.session

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestAudioSessionTest {
  @Test
  fun wrapAddsSessionScriptAndLoopbackPortWhenInstalledAndEnabled() {
    val rootfs = Files.createTempDirectory("pnix-audio-rootfs").toFile()
    try {
      val script = File(rootfs, GuestAudioSession.SCRIPT.removePrefix("/"))
      script.parentFile?.mkdirs()
      script.writeText("#!/bin/bash\n")
      val originalArgv = listOf("/usr/bin/chromium", "--ozone-platform=wayland")
      val originalEnv = mapOf("HOME" to "/root", "LANG" to "C.UTF-8")

      val (argv, env) =
        GuestAudioSession.wrap(
          rootfsPath = rootfs.absolutePath,
          argv = originalArgv,
          guestEnv = originalEnv,
          enabled = true,
        )

      assertEquals(listOf(GuestAudioSession.SCRIPT) + originalArgv, argv)
      assertEquals("C.UTF-8", env["LANG"])
      assertEquals("/root", env["HOME"])
      val port = env[GuestAudioSession.ENV_PULSE_PORT]?.toIntOrNull()
      assertTrue(port != null && port in 1024..65535)
      assertTrue(port !in setOf(47615, 47616, 47617, 47618))
      // Wrapping is idempotent if a caller already ran the helper.
      val (againArgv, againEnv) =
        GuestAudioSession.wrap(rootfs.absolutePath, argv, env, enabled = true)
      assertEquals(argv, againArgv)
      assertEquals(env, againEnv)
    } finally {
      rootfs.deleteRecursively()
    }
  }

  @Test
  fun wrapLeavesLaunchUntouchedWhenDisabledOrHelperMissing() {
    val rootfs = Files.createTempDirectory("pnix-audio-rootfs").toFile()
    try {
      val argv = listOf("/usr/bin/xterm")
      val env = mapOf("HOME" to "/root")
      val (disabledArgv, disabledEnv) =
        GuestAudioSession.wrap(rootfs.absolutePath, argv, env, enabled = false)
      assertEquals(argv, disabledArgv)
      assertEquals(env, disabledEnv)

      val (missingArgv, missingEnv) =
        GuestAudioSession.wrap(rootfs.absolutePath, argv, env, enabled = true)
      assertEquals(argv, missingArgv)
      assertEquals(env, missingEnv)
      assertTrue(GuestAudioSession.allocateLoopbackPort() != 0)
      assertNotEquals(47616, GuestAudioSession.allocateLoopbackPort())
    } finally {
      rootfs.deleteRecursively()
    }
  }
}
