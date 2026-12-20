package io.indusy55.pnixgene.ui

import io.indusy55.pnixgene.core.desktop.AppCategory
import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.model.EnvironmentStatus
import io.indusy55.pnixgene.core.model.HealthCheckId
import io.indusy55.pnixgene.core.model.HealthFinding
import io.indusy55.pnixgene.core.model.HealthReport
import io.indusy55.pnixgene.core.model.HealthSeverity
import io.indusy55.pnixgene.core.model.PnixEnvironment

object Samples {
  val environment =
    PnixEnvironment(
      id = "debian-13",
      name = "Debian 13",
      arch = "arm64",
      rootfsPath = "/data/user/0/io.indusy55.pnixgene/files/instances/debian-13",
      imageUrl = "https://images.linuxcontainers.org/images/debian/trixie/arm64/default/20261218_05:24/rootfs.tar.xz",
      imageSha256 = "10c05f2f4778f4735adda1e3d82a8e36f8e50cf75754a75d08b268f3f20b22b1",
      createdAt = 1_797_000_000_000L,
      lastLaunchedAt = 1_797_360_000_000L,
      sizeBytes = 312L * 1024 * 1024,
      status = EnvironmentStatus.READY,
    )

  val entries =
    listOf(
      DesktopEntry(
        id = "pnix-xterm",
        sourcePath = "/usr/local/share/applications/pnix-xterm.desktop",
        name = "XTerm",
        comment = "Terminal emulator for Wayland and XWayland sessions",
        exec = "xterm",
        icon = "utilities-terminal",
        categories = listOf("System", "TerminalEmulator"),
        terminal = false,
        noDisplay = false,
        tryExec = null,
        startupWmClass = null,
        path = null,
      ),
      DesktopEntry(
        id = "mousepad",
        sourcePath = "/usr/share/applications/mousepad.desktop",
        name = "Mousepad",
        comment = "Simple text editor",
        exec = "mousepad %F",
        icon = "accessories-text-editor",
        categories = listOf("Utility", "TextEditor"),
        terminal = false,
        noDisplay = false,
        tryExec = null,
        startupWmClass = null,
        path = null,
      ),
      DesktopEntry(
        id = "firefox-esr",
        sourcePath = "/usr/share/applications/firefox-esr.desktop",
        name = "Firefox ESR",
        comment = "Web browser",
        exec = "firefox-esr %u",
        icon = "firefox-esr",
        categories = listOf("Network", "WebBrowser"),
        terminal = false,
        noDisplay = false,
        tryExec = null,
        startupWmClass = null,
        path = null,
      ),
      DesktopEntry(
        id = "pnix-xclock",
        sourcePath = "/usr/local/share/applications/pnix-xclock.desktop",
        name = "XClock",
        comment = "Analog clock for X11 sessions",
        exec = "xclock",
        icon = "clock",
        categories = listOf("Utility", "Clock"),
        terminal = false,
        noDisplay = false,
        tryExec = null,
        startupWmClass = null,
        path = null,
      ),
      DesktopEntry(
        id = "lximage-qt",
        sourcePath = "/usr/share/applications/lximage-qt.desktop",
        name = "LXImage",
        comment = "Image viewer and screenshot tool",
        exec = "lximage-qt %F",
        icon = "image-viewer",
        categories = listOf("Graphics", "Viewer"),
        terminal = false,
        noDisplay = false,
        tryExec = null,
        startupWmClass = null,
        path = null,
      ),
      DesktopEntry(
        id = "pnix-xeyes",
        sourcePath = "/usr/local/share/applications/pnix-xeyes.desktop",
        name = "XEyes",
        comment = "Eyes that follow the pointer in X11 sessions",
        exec = "xeyes",
        icon = "applications-graphics",
        categories = listOf("Utility"),
        terminal = false,
        noDisplay = false,
        tryExec = null,
        startupWmClass = null,
        path = null,
      ),
    )

  val health =
    HealthReport(
      checks =
        listOf(
          HealthFinding(HealthCheckId.OS_RELEASE, HealthSeverity.OK, arg = "Debian GNU/Linux 13 (trixie)"),
          HealthFinding(HealthCheckId.CRITICAL_FILES, HealthSeverity.OK),
          HealthFinding(HealthCheckId.USRMERGE_LINKS, HealthSeverity.OK),
          HealthFinding(HealthCheckId.RESOLVER, HealthSeverity.OK, arg = "1.1.1.1, 8.8.8.8"),
          HealthFinding(HealthCheckId.HOSTS, HealthSeverity.OK),
          HealthFinding(HealthCheckId.APT_SOURCES, HealthSeverity.OK),
          HealthFinding(HealthCheckId.BRIDGE_HELPERS, HealthSeverity.OK),
          HealthFinding(HealthCheckId.BRIDGE_TOKEN, HealthSeverity.OK),
          HealthFinding(HealthCheckId.EXEC_PERMISSIONS, HealthSeverity.OK),
          HealthFinding(HealthCheckId.LINK2SYMLINK_DIR, HealthSeverity.OK),
          HealthFinding(HealthCheckId.DPKG_STATE, HealthSeverity.OK),
          HealthFinding(HealthCheckId.XWAYLAND, HealthSeverity.OK),
          HealthFinding(HealthCheckId.AUDIO_PACKAGES, HealthSeverity.OK),
          HealthFinding(HealthCheckId.PROOT_RUNTIME, HealthSeverity.OK),
          HealthFinding(HealthCheckId.STORAGE_SPACE, HealthSeverity.OK),
        ),
      generatedAt = 1_797_360_000_000L,
    )

  val categories = AppCategory.entries.toList()
}
