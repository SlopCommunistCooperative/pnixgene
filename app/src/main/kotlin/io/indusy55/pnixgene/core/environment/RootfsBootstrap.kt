package io.indusy55.pnixgene.core.environment

import java.io.File
import java.nio.file.Files

data class BootstrapConfig(
  val bridgeToken: String,
  val dnsServers: List<String> = DEFAULT_DNS,
  val hostname: String = "pnixgene",
) {
  companion object {
    val DEFAULT_DNS = listOf("1.1.1.1", "8.8.8.8", "2606:4700:4700::1111")
  }
}

/**
 * Writes the host-side files that adapt a pristine LXC Debian 13 rootfs to Pnixgene:
 * DNS/hosts/APT configuration, the authenticated XDG bridge helpers, the audio bridge scripts and
 * the desktop starter bootstrap script. Everything here is plain file I/O so it is unit-testable
 * on the JVM and reused by [EnvironmentRepairer].
 */
class RootfsBootstrap(
  private val rootfsDir: File,
  private val config: BootstrapConfig,
) {
  fun applyAll() {
    ensureLayout()
    applyNetwork()
    applyAptSources()
    applyBridge()
    applyProfile()
  }

  fun ensureLayout() {
    rootfsDir.mkdirs()
    listOf(
      "dev",
      "proc",
      "sys",
      "tmp",
      "run/pnix",
      "etc/pnix",
      "etc/chromium.d",
      "etc/profile.d",
      "root",
      "home",
      "usr/local/bin",
      "usr/local/share/applications",
      ".l2s",
    ).forEach { relative -> File(rootfsDir, relative).mkdirs() }
  }

  fun applyNetwork() {
    val dns = sanitizeDns(config.dnsServers)
    writeFile(
      "etc/resolv.conf",
      buildString {
        appendLine("# Managed by Pnixgene")
        dns.forEach { appendLine("nameserver $it") }
        appendLine("options edns0 trust-ad")
      },
    )
    writeFile("etc/hostname", "${sanitizeHostname(config.hostname)}\n")
    writeFile(
      "etc/hosts",
      buildString {
        appendLine("127.0.0.1 localhost")
        appendLine("127.0.0.1 ${sanitizeHostname(config.hostname)}")
        appendLine("::1 localhost ip6-localhost ip6-loopback")
        appendLine("ff02::1 ip6-allnodes")
        appendLine("ff02::2 ip6-allrouters")
      },
    )
  }

  fun applyAptSources() {
    // The LXC image ships /etc/apt/sources.list with the same suites; clear it so APT does not
    // report duplicate targets or fetch every index twice.
    writeFile(
      "etc/apt/sources.list",
      "# Managed by Pnixgene: Debian sources live in /etc/apt/sources.list.d/debian.sources\n",
    )
    writeFile(
      "etc/apt/sources.list.d/debian.sources",
      """
      Types: deb
      URIs: http://deb.debian.org/debian
      Suites: trixie trixie-updates
      Components: main contrib non-free non-free-firmware
      Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg

      Types: deb
      URIs: http://deb.debian.org/debian-security
      Suites: trixie-security
      Components: main contrib non-free non-free-firmware
      Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg
      """
        .trimIndent() + "\n",
    )
  }

  fun applyBridge() {
    File(rootfsDir, "etc/pnix").mkdirs()
    File(rootfsDir, "usr/local/bin").mkdirs()
    File(rootfsDir, "usr/local/share/applications").mkdirs()
    File(rootfsDir, "etc/profile.d").mkdirs()

    val token = config.bridgeToken.trim()
    require(token.length >= 16) { "Bridge token must contain at least 16 characters" }
    require(token.none { it == '\n' || it == '\r' }) { "Bridge token must be a single line" }
    val tokenFile = writeFile("etc/pnix/bridge.token", "$token\n")
    tokenFile.setReadable(true, true)
    tokenFile.setWritable(true, true)
    tokenFile.setExecutable(false, false)

    writeExecutable("usr/local/bin/pnix-ctl", PNIX_CTL_SCRIPT)
    writeExecutable("usr/local/bin/xdg-open", XDG_OPEN_SCRIPT)
    writeExecutable("usr/local/bin/pnix-notify", PNIX_NOTIFY_SCRIPT)
    writeExecutable("usr/local/bin/pnix-clipboard", PNIX_CLIPBOARD_SCRIPT)
    writeExecutable("usr/local/bin/pnix-audio-up", PNIX_AUDIO_UP_SCRIPT)
    writeExecutable("usr/local/bin/pnix-audio-stop", PNIX_AUDIO_STOP_SCRIPT)
    writeExecutable("usr/local/bin/pnix-bootstrap-desktop", PNIX_BOOTSTRAP_DESKTOP_SCRIPT)
    // Debian's Chromium launcher sources /etc/chromium.d/* before exec. PRoot presents a fake
    // uid 0 inside Android's app sandbox, which Chromium's SUID/namespace sandbox rejects.
    writeFile("etc/chromium.d/pnixgene", PNIX_CHROMIUM_FLAGS)
  }

  fun applyProfile() {
    writeFile("etc/profile.d/pnix.sh", PROFILE_SCRIPT)
  }

  private fun writeExecutable(relativePath: String, content: String): File {
    val file = writeFile(relativePath, content)
    file.setReadable(true, false)
    file.setWritable(true, true)
    file.setExecutable(true, false)
    return file
  }

  private fun writeFile(relativePath: String, content: String): File {
    val file = File(rootfsDir, relativePath)
    val path = file.toPath()
    // LXC images may ship managed files as symlinks (for example Debian 13's
    // /etc/resolv.conf -> /run/systemd/resolve/stub-resolv.conf). Extraction rewrites those
    // targets into the rootfs, where the target directory may not exist; writing through the
    // dangling symlink then fails with ENOENT. Replace the link with a regular file instead.
    if (Files.isSymbolicLink(path)) {
      Files.deleteIfExists(path)
    } else if (file.isDirectory) {
      file.deleteRecursively()
    }
    file.parentFile?.mkdirs()
    file.writeText(content, Charsets.UTF_8)
    return file
  }

  companion object {
    val HELPER_NAMES =
      listOf(
        "pnix-ctl",
        "xdg-open",
        "pnix-notify",
        "pnix-clipboard",
        "pnix-audio-up",
        "pnix-audio-stop",
        "pnix-bootstrap-desktop",
      )

    val DEFAULT_DNS: List<String> = BootstrapConfig.DEFAULT_DNS

    private val IPV4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
    private val IPV6 = Regex("^[0-9a-fA-F:]{2,45}$")

    fun sanitizeDns(servers: List<String>): List<String> {
      val cleaned = servers.map { it.trim() }.filter { isIpLike(it) }.distinct()
      return cleaned.ifEmpty { DEFAULT_DNS }
    }

    fun isIpLike(value: String): Boolean {
      if (IPV4.matches(value)) {
        return value.split('.').all { part ->
          val number = part.toIntOrNull() ?: return@all false
          number in 0..255 && (part.length == 1 || !part.startsWith("0"))
        }
      }
      return value.contains(':') && IPV6.matches(value)
    }

    fun sanitizeHostname(value: String): String {
      val cleaned = value.lowercase().replace(Regex("[^a-z0-9-]"), "-").trim('-')
      return cleaned.ifEmpty { "pnixgene" }.take(63)
    }

    internal fun sh(template: String): String = template.trimIndent().replace('§', '$') + "\n"
  }
}

private val PNIX_CTL_SCRIPT =
  RootfsBootstrap.sh(
    """
    #!/bin/bash
    # Pnixgene XDG control bridge client. Runs inside the Debian guest.
    set -u
    PORT=47615
    TOKEN="§(cat /etc/pnix/bridge.token 2>/dev/null || true)"
    b64() { printf '%s' "§{1-}" | base64 -w0; }

    op="§{1-}"
    shift || true
    args=()
    case "§op" in
      open) op=OPEN; args=("§(b64 "§{1-}")") ;;
      notify) op=NOTIFY; args=("§(b64 "§{1-}")" "§(b64 "§{2-}")") ;;
      clipboard-get) op=CLIPBOARD_GET ;;
      clipboard-set) op=CLIPBOARD_SET; args=("§(b64 "§{1-}")") ;;
      ping) op=PING ;;
      *)
        echo "usage: pnix-ctl open <uri> | notify <title> <body> | clipboard-get | clipboard-set <text> | ping" >&2
        exit 2
        ;;
    esac

    if [ -z "§TOKEN" ]; then
      echo "pnix-ctl: bridge token is missing" >&2
      exit 1
    fi
    if ! exec 3<>"/dev/tcp/127.0.0.1/§PORT"; then
      echo "pnix-ctl: Pnixgene XDG bridge is not listening on 127.0.0.1:§PORT" >&2
      exit 1
    fi
    printf '%s\t%s' "§op" "§TOKEN" >&3
    for arg in "§{args[@]}"; do printf '\t%s' "§arg" >&3; done
    printf '\n' >&3
    IFS= read -r line <&3 || { echo "pnix-ctl: no response from bridge" >&2; exit 1; }

    case "§op" in
      CLIPBOARD_GET)
        if [[ "§line" == OK$'\t'* ]]; then printf '%s' "§{line#OK$'\t'}" | base64 -d; echo; exit 0; fi
        ;;
      OPEN|NOTIFY|CLIPBOARD_SET|PING)
        if [[ "§line" == OK* ]]; then exit 0; fi
        ;;
    esac
    echo "pnix-ctl: §line" >&2
    exit 1
    """,
  )

private val XDG_OPEN_SCRIPT =
  RootfsBootstrap.sh(
    """
    #!/bin/bash
    # Route xdg-open inside Debian to the Pnixgene Android control bridge.
    exec /usr/local/bin/pnix-ctl open "§{1-}"
    """,
  )

private val PNIX_NOTIFY_SCRIPT =
  RootfsBootstrap.sh(
    """
    #!/bin/bash
    # Post an Android notification through Pnixgene.
    exec /usr/local/bin/pnix-ctl notify "§{1-}" "§{2-}"
    """,
  )

private val PNIX_CLIPBOARD_SCRIPT =
  RootfsBootstrap.sh(
    """
    #!/bin/bash
    # Exchange text with the Android clipboard.
    case "§{1-}" in
      get) exec /usr/local/bin/pnix-ctl clipboard-get ;;
      set) exec /usr/local/bin/pnix-ctl clipboard-set "§{2-}" ;;
      *) echo "usage: pnix-clipboard get | set <text>" >&2; exit 2 ;;
    esac
    """,
  )

private val PNIX_AUDIO_UP_SCRIPT =
  RootfsBootstrap.sh(
    """
    #!/bin/bash
    # Start guest PulseAudio null sinks and stream PCM to the Pnixgene Android audio bridge.
    set -u
    command -v pulseaudio >/dev/null 2>&1 || { echo "pulseaudio is not installed; run pnix-bootstrap-desktop" >&2; exit 1; }
    command -v socat >/dev/null 2>&1 || { echo "socat is not installed; run pnix-bootstrap-desktop" >&2; exit 1; }
    command -v parec >/dev/null 2>&1 || { echo "pulseaudio-utils is not installed" >&2; exit 1; }

    pulseaudio --start --exit-idle-time=-1 >/dev/null 2>&1 || true
    pactl load-module module-null-sink sink_name=pnix_output sink_properties=device.description=PnixOutput >/dev/null 2>&1 || true
    pactl load-module module-null-sink sink_name=pnix_input sink_properties=device.description=PnixInput >/dev/null 2>&1 || true
    pactl set-default-sink pnix_output >/dev/null 2>&1 || true
    pactl set-default-source pnix_input.monitor >/dev/null 2>&1 || true

    mkdir -p /run/pnix
    if [ -f /run/pnix/audio-play.pid ] && kill -0 "§(cat /run/pnix/audio-play.pid 2>/dev/null)" 2>/dev/null; then
      echo "Pnixgene audio playback bridge already running"
    else
      ( parec --device=pnix_output.monitor --format=s16le --rate=48000 --channels=2 --latency-msec=40 \
          | socat - TCP:127.0.0.1:47616 >/dev/null 2>&1 ) &
      echo §! > /run/pnix/audio-play.pid
      echo "Pnixgene audio playback bridge started"
    fi

    if [ -f /run/pnix/audio-mic.pid ] && kill -0 "§(cat /run/pnix/audio-mic.pid 2>/dev/null)" 2>/dev/null; then
      echo "Pnixgene microphone bridge already running"
    else
      ( socat TCP:127.0.0.1:47617 - 2>/dev/null \
          | pacat --playback --device=pnix_input --format=s16le --rate=48000 --channels=1 --latency-msec=40 >/dev/null 2>&1 ) &
      echo §! > /run/pnix/audio-mic.pid
      echo "Pnixgene microphone bridge started"
    fi
    """,
  )

private val PNIX_AUDIO_STOP_SCRIPT =
  RootfsBootstrap.sh(
    """
    #!/bin/bash
    # Stop guest PCM bridge processes started by pnix-audio-up.
    for pidfile in /run/pnix/audio-play.pid /run/pnix/audio-mic.pid; do
      if [ -f "§pidfile" ]; then
        pid="§(cat "§pidfile" 2>/dev/null || true)"
        if [ -n "§pid" ]; then kill "§pid" 2>/dev/null || true; fi
        rm -f "§pidfile"
      fi
    done
    echo "Pnixgene audio bridge stopped"
    """,
  )

private val PNIX_CHROMIUM_FLAGS =
  RootfsBootstrap.sh(
    """
    # Managed by Pnixgene. Debian's /usr/bin/chromium sources this directory before exec.
    # PRoot runs the guest as a fake uid 0 inside Android's app sandbox, where Chromium's
    # setuid/namespace sandbox cannot start; /dev/shm is an app-private small bind.
    export CHROMIUM_FLAGS="§CHROMIUM_FLAGS --no-sandbox --disable-dev-shm-usage --touch-events=enabled"
    """,
  )

private val PNIX_BOOTSTRAP_DESKTOP_SCRIPT =
  RootfsBootstrap.sh(
    """
    #!/bin/bash
    # Install a small, genuine Wayland/XWayland desktop starter set inside Debian 13 and write
    # Desktop Entry files for the installed starters.
    set -euo pipefail
    export DEBIAN_FRONTEND=noninteractive

    # Recover from a previous package run interrupted by Android process death.
    dpkg --configure -a || true

    apt_get() {
      apt-get -o Acquire::http::Timeout=10 -o Acquire::https::Timeout=10 -o Acquire::Retries=1 "$@"
    }
    apt_get update || echo "pnix-bootstrap-desktop: apt update failed; trying cached indexes"
    if ! apt_get install -y --no-install-recommends \
      xwayland xterm x11-apps pulseaudio pulseaudio-utils socat \
      libgl1-mesa-dri libegl1 libgles2 libwayland-client0 fonts-dejavu-core desktop-file-utils; then
      apt_get -f install -y --no-install-recommends || true
      apt_get install -y --no-install-recommends \
        xwayland xterm x11-apps pulseaudio pulseaudio-utils socat \
        libgl1-mesa-dri libegl1 libgles2 libwayland-client0 fonts-dejavu-core desktop-file-utils
    fi
    apt_get install -y --no-install-recommends mousepad dbus-x11 || echo "pnix-bootstrap-desktop: optional packages skipped"

    APPS=/usr/local/share/applications
    mkdir -p "§APPS"

    if [ -x /usr/bin/xterm ]; then
      printf '%s\n' \
        '[Desktop Entry]' \
        'Type=Application' \
        'Name=XTerm' \
        'Name[zh_CN]=XTerm 终端' \
        'Comment=Terminal emulator for Wayland and XWayland sessions' \
        'Comment[zh_CN]=运行在 Wayland 与 XWayland 会话中的终端模拟器' \
        'Exec=xterm' \
        'Icon=utilities-terminal' \
        'Terminal=false' \
        'Categories=System;TerminalEmulator;' \
        'Keywords=terminal;shell;console;' \
        > "§APPS/pnix-xterm.desktop"
    fi

    if [ -x /usr/bin/xclock ]; then
      printf '%s\n' \
        '[Desktop Entry]' \
        'Type=Application' \
        'Name=XClock' \
        'Name[zh_CN]=XClock 时钟' \
        'Comment=Analog clock for X11 sessions' \
        'Comment[zh_CN]=用于 X11 会话的模拟时钟' \
        'Exec=xclock' \
        'Icon=clock' \
        'Terminal=false' \
        'Categories=Utility;Clock;' \
        > "§APPS/pnix-xclock.desktop"
    fi

    if [ -x /usr/bin/xeyes ]; then
      printf '%s\n' \
        '[Desktop Entry]' \
        'Type=Application' \
        'Name=XEyes' \
        'Name[zh_CN]=XEyes 眼睛' \
        'Comment=Eyes that follow the pointer in X11 sessions' \
        'Comment[zh_CN]=在 X11 会话中跟随指针转动的眼睛' \
        'Exec=xeyes' \
        'Icon=applications-graphics' \
        'Terminal=false' \
        'Categories=Utility;' \
        > "§APPS/pnix-xeyes.desktop"
    fi

    if [ -x /usr/bin/mousepad ] && [ ! -f /usr/share/applications/mousepad.desktop ]; then
      printf '%s\n' \
        '[Desktop Entry]' \
        'Type=Application' \
        'Name=Mousepad' \
        'Name[zh_CN]=Mousepad 文本编辑器' \
        'Comment=Simple text editor' \
        'Comment[zh_CN]=简洁的文本编辑器' \
        'Exec=mousepad' \
        'Icon=accessories-text-editor' \
        'Terminal=false' \
        'Categories=Utility;TextEditor;' \
        > "§APPS/mousepad.desktop"
    fi

    update-desktop-database /usr/local/share/applications >/dev/null 2>&1 || true
    echo "Pnixgene desktop packages installed."
    """,
  )

private val PROFILE_SCRIPT =
  RootfsBootstrap.sh(
    """
    # Pnixgene guest environment
    export PNIXGENE=1
    export XDG_SESSION_TYPE="§{XDG_SESSION_TYPE:-wayland}"
    export XDG_CURRENT_DESKTOP="§{XDG_CURRENT_DESKTOP:-pnixgene}"
    export PATH="/usr/local/bin:§PATH"
    """,
  )
