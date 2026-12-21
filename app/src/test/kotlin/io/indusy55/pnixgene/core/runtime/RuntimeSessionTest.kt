package io.indusy55.pnixgene.core.runtime

import io.indusy55.pnixgene.core.desktop.AppCategory
import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.model.LaunchErrorCode
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.core.session.DesktopLaunchPlanner
import io.indusy55.pnixgene.core.session.LaunchDestination
import io.indusy55.pnixgene.core.session.ShortcutIds
import io.indusy55.pnixgene.core.session.WindowSlots
import io.indusy55.pnixgene.core.session.destinationFor
import io.indusy55.pnixgene.ui.components.formatBytes
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeSessionTest {
  @Test
  fun prootCommandBuilderEmitsExpectedFlagsBindsAndEnvironment() {
    val invocation =
      ProotCommandBuilder.build(
        prootBinary = "/data/lib/libpnix-proot.so",
        loaderPath = "/data/lib/libpnix-loader.so",
        rootfsPath = "/data/rootfs",
        dirs =
          ProotSessionDirs(
            prootTmpDir = "/tmp/proot",
            shmDir = "/tmp/shm/",
            tmpDir = "/tmp/tmp",
            x11Dir = "/host/x11/",
          ),
        guestCommand = listOf("/usr/bin/xterm", "-e", "top"),
        guestEnv = mapOf("B" to "2", "A" to "1"),
        extraBinds = listOf(PnixBind("/host/sdcard/", "/sdcard/"), PnixBind("/host/same", "/host/same")),
        workDir = "/home/user",
      )

    assertEquals(
      listOf(
        "/data/lib/libpnix-proot.so",
        "-0",
        "-r",
        "/data/rootfs",
        "-b",
        "/dev",
        "-b",
        "/tmp/shm:/dev/shm",
        "-b",
        "/tmp/tmp:/tmp",
        "-b",
        "/proc",
        "-b",
        "/sys",
        "-b",
        "/host/x11:/tmp/.X11-unix",
        "-b",
        "/host/sdcard:/sdcard",
        "-b",
        "/host/same",
        "--link2symlink",
        "-w",
        "/home/user",
        "/usr/bin/env",
        "A=1",
        "B=2",
        "/usr/bin/xterm",
        "-e",
        "top",
      ),
      invocation.argv,
    )
    assertEquals(
      mapOf(
        "PROOT_TMP_DIR" to "/tmp/proot",
        "PROOT_LOADER" to "/data/lib/libpnix-loader.so",
        "PROOT_IGNORE_MISSING_BINDINGS" to "1",
        "PROOT_NO_SECCOMP" to "1",
        "PATH" to ProotCommandBuilder.GUEST_PATH,
      ),
      invocation.environment,
    )

    val minimal =
      ProotCommandBuilder.build(
        prootBinary = "/p",
        loaderPath = "",
        rootfsPath = "/r",
        dirs = ProotSessionDirs("/pt", "/shm", "/tmp"),
        guestCommand = listOf("/bin/sh"),
        fakeRoot = false,
        link2Symlink = false,
      )
    assertEquals(listOf("/p", "-r", "/r", "-b", "/dev", "-b", "/shm:/dev/shm", "-b", "/tmp:/tmp", "-b", "/proc", "-b", "/sys", "-w", "/root", "/bin/sh"), minimal.argv)
    assertFalse("/usr/bin/env" in minimal.argv)
    assertFalse("--link2symlink" in minimal.argv)
    assertFalse("PROOT_LOADER" in minimal.environment)
  }

  @Test
  fun guestEnvironmentUsesBoundWaylandPathNotHostPath() {
    val endpoint =
      WaylandEndpoint(
        runtimeDir = "/data/user/0/io.indusy55.pnixgene/cache/wayland-runtime",
        socketName = "wayland-0",
        xwaylandDisplay = ":0",
        x11HostDir = "/data/user/0/io.indusy55.pnixgene/cache/xwayland-tmp/.X11-unix",
      )
    val env = ProotCommandBuilder.guestEnvironment(endpoint, extra = mapOf("PNIX_DESKTOP_ID" to "pnix-xterm"))
    assertEquals(WaylandEndpoint.DEFAULT_GUEST_RUNTIME_DIR, env["XDG_RUNTIME_DIR"])
    assertEquals("wayland-0", env["WAYLAND_DISPLAY"])
    assertEquals(":0", env["DISPLAY"])
    assertEquals("/dev/null", env["XAUTHORITY"])
    assertEquals("wayland", env["XDG_SESSION_TYPE"])
    assertEquals("47615", env["PNIX_BRIDGE_PORT"])
    assertEquals("C.UTF-8", env["LANG"])
    assertEquals("1", env["ELECTRON_DISABLE_SANDBOX"])
    assertEquals("pnix-xterm", env["PNIX_DESKTOP_ID"])
    assertFalse(env.values.any { it.contains("/data/user/0/") })

    val noX11 = ProotCommandBuilder.guestEnvironment(endpoint.copy(xwaylandDisplay = null))
    assertFalse("DISPLAY" in noX11)
    assertFalse("XAUTHORITY" in noX11)

    val noWayland = ProotCommandBuilder.guestEnvironment(null)
    assertFalse("XDG_RUNTIME_DIR" in noWayland)
    assertFalse("WAYLAND_DISPLAY" in noWayland)

    assertEquals("plain", ProotCommandBuilder.shellQuote("plain"))
    assertEquals("'/tmp/a b'", ProotCommandBuilder.shellQuote("/tmp/a b"))
    assertEquals("'it'\"'\"'s'", ProotCommandBuilder.shellQuote("it's"))
    assertEquals("''", ProotCommandBuilder.shellQuote(""))
  }

  @Test
  fun launchPlannerExpandsDesktopCommandsAndReportsInvalidExec() {
    val entry =
      DesktopEntry(
        id = "player",
        sourcePath = "/usr/share/applications/player.desktop",
        name = "My Player",
        comment = null,
        exec = "player %F --title=%c",
        icon = "player",
        categories = listOf("AudioVideo"),
        terminal = false,
        noDisplay = false,
        tryExec = null,
        startupWmClass = null,
        path = "/home/player",
      )
    val planned = DesktopLaunchPlanner.plan(entry).getOrThrow()
    assertEquals(listOf("player", "--title=My Player"), planned.argv)
    assertEquals("/home/player", planned.workDir)
    assertEquals(AppCategory.MEDIA_GRAPHICS, entry.category)

    val relativePath = DesktopLaunchPlanner.plan(entry.copy(path = "relative/path")).getOrThrow()
    assertEquals("/root", relativePath.workDir)

    val chromium = DesktopLaunchPlanner.plan(entry.copy(exec = "/usr/bin/chromium %U")).getOrThrow()
    assertEquals(
      listOf(
        "/usr/bin/chromium",
        "--no-sandbox",
        "--disable-dev-shm-usage",
        "--touch-events=enabled",
      ),
      chromium.argv,
    )
    val alreadyAdapted =
      DesktopLaunchPlanner.plan(
        entry.copy(
          exec = "/usr/bin/chromium --no-sandbox --disable-dev-shm-usage --touch-events=enabled %U",
        ),
      ).getOrThrow()
    assertEquals(
      listOf(
        "/usr/bin/chromium",
        "--no-sandbox",
        "--disable-dev-shm-usage",
        "--touch-events=enabled",
      ),
      alreadyAdapted.argv,
    )

    val broken = entry.copy(exec = "player \"unterminated")
    val failure = DesktopLaunchPlanner.plan(broken).exceptionOrNull()
    val launchError = DesktopLaunchPlanner.launchError(failure!!)
    assertEquals(LaunchErrorCode.EXEC_INVALID, launchError?.code)
    assertEquals("unterminated quote or escape", launchError?.detail)
    assertNull(DesktopLaunchPlanner.launchError(IllegalStateException("other")))
  }

  @Test
  fun launchDestinationsWindowSlotsAndShortcutIdsAreDeterministic() {
    assertEquals(LaunchDestination.WORKBENCH, destinationFor(LaunchMode.SINGLE_APP))
    assertEquals(LaunchDestination.NEW_WINDOW, destinationFor(LaunchMode.MULTI_WINDOW))

    assertEquals(listOf(1, 2, 3, 4, 1, 2), (0L..5L).map { WindowSlots.slotForLaunch(it) })
    assertEquals(4, WindowSlots.clamp(0))
    assertEquals(1, WindowSlots.clamp(5))
    assertEquals(3, WindowSlots.clamp(-1))

    assertEquals("pnix:debian-13:pnix-xterm", ShortcutIds.forDesktop("debian-13", "pnix-xterm"))
    val sanitized = ShortcutIds.forDesktop("debian 13", "org/app name")
    assertEquals("pnix:debian_13:org_app_name", sanitized)
    val longA = ShortcutIds.forDesktop("debian-13", "a".repeat(200))
    val longB = ShortcutIds.forDesktop("debian-13", "b".repeat(200))
    assertTrue(longA.length <= 100)
    assertEquals(longA, ShortcutIds.forDesktop("debian-13", "a".repeat(200)))
    assertTrue(longA != longB)
    assertTrue(longA.startsWith("pnix:debian-13:"))
  }

  @Test
  fun numberFormattingFollowsLocale() {
    assertEquals("1.5 KB", formatBytes(1536, Locale.US))
    assertEquals("0 B", formatBytes(0, Locale.US))
    assertEquals("2 GB", formatBytes(2L * 1024 * 1024 * 1024, Locale.US))
    assertTrue(formatBytes(1536, Locale.FRANCE).startsWith("1,5"))
  }
}
