package io.indusy55.pnixgene.core.runtime

import io.indusy55.pnixgene.core.bridge.BridgeProtocol

data class PnixBind(
  val hostPath: String,
  val guestPath: String,
)

data class ProotSessionDirs(
  val prootTmpDir: String,
  val shmDir: String,
  val tmpDir: String,
  val x11Dir: String? = null,
)

data class WaylandEndpoint(
  /** Host directory containing the compositor's Wayland socket. */
  val runtimeDir: String,
  /** Socket file name inside [runtimeDir], for example `wayland-0`. */
  val socketName: String,
  /** XWayland DISPLAY value such as `:0`, or null when XWayland is not running. */
  val xwaylandDisplay: String? = null,
  /** Directory bound inside the guest for XDG_RUNTIME_DIR. */
  val guestRuntimeDir: String = DEFAULT_GUEST_RUNTIME_DIR,
  /** Host directory containing the X11 Unix socket, bound to /tmp/.X11-unix in the guest. */
  val x11HostDir: String? = null,
  /** Host Unix socket used by the compositor and VirGL server to register AHardwareBuffers. */
  val ahbRegistrySocketPath: String? = null,
) {
  companion object {
    const val DEFAULT_GUEST_RUNTIME_DIR = "/run/pnix/wayland"
  }
}

data class ProotInvocation(
  val argv: List<String>,
  val environment: Map<String, String>,
)

/**
 * Pure builder for PnixRoot (PRoot fork) invocations. Kept free of Android APIs so every flag,
 * bind and guest environment variable is covered by JVM unit tests.
 */
object ProotCommandBuilder {
  const val DEFAULT_WORKDIR = "/root"
  const val GUEST_PATH = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"

  fun build(
    prootBinary: String,
    loaderPath: String,
    rootfsPath: String,
    dirs: ProotSessionDirs,
    guestCommand: List<String>,
    guestEnv: Map<String, String> = emptyMap(),
    extraBinds: List<PnixBind> = emptyList(),
    workDir: String = DEFAULT_WORKDIR,
    fakeRoot: Boolean = true,
    link2Symlink: Boolean = true,
  ): ProotInvocation {
    val args = mutableListOf<String>()
    args.add(prootBinary)
    if (fakeRoot) args.add("-0")
    args.addAll(listOf("-r", rootfsPath))
    args.addAll(listOf("-b", "/dev"))
    args.addAll(listOf("-b", "${dirs.shmDir.trimEnd('/')}:/dev/shm"))
    args.addAll(listOf("-b", "${dirs.tmpDir.trimEnd('/')}:/tmp"))
    args.addAll(listOf("-b", "/proc"))
    args.addAll(listOf("-b", "/sys"))
    dirs.x11Dir?.takeIf { it.isNotBlank() }?.let { x11 ->
      args.addAll(listOf("-b", "${x11.trimEnd('/')}:/tmp/.X11-unix"))
    }
    for (bind in extraBinds) {
      val host = bind.hostPath.trimEnd('/').ifEmpty { "/" }
      val guest = bind.guestPath.trimEnd('/').ifEmpty { "/" }
      args.add("-b")
      args.add(if (host == guest) host else "$host:$guest")
    }
    if (link2Symlink) args.add("--link2symlink")
    args.addAll(listOf("-w", workDir))
    if (guestEnv.isNotEmpty()) {
      args.add("/usr/bin/env")
      for ((key, value) in guestEnv.toSortedMap()) {
        args.add("$key=$value")
      }
    }
    args.addAll(guestCommand)

    val processEnv =
      buildMap {
        put("PROOT_TMP_DIR", dirs.prootTmpDir)
        if (loaderPath.isNotBlank()) put("PROOT_LOADER", loaderPath)
        put("PROOT_IGNORE_MISSING_BINDINGS", "1")
        // Seccomp-mode-2 acceleration is kept enabled: PnixRoot resumes only filtered
        // path syscalls, and translate_syscall() requests a sysexit stop whenever path
        // translation fails so the kernel cannot overwrite the synthetic error result.
        put("PATH", GUEST_PATH)
      }
    return ProotInvocation(argv = args, environment = processEnv)
  }

  fun guestEnvironment(
    endpoint: WaylandEndpoint?,
    extra: Map<String, String> = emptyMap(),
  ): Map<String, String> {
    val env = linkedMapOf<String, String>()
    env["HOME"] = "/root"
    env["USER"] = "root"
    env["LOGNAME"] = "root"
    env["SHELL"] = "/bin/bash"
    env["TERM"] = "xterm-256color"
    env["LANG"] = "C.UTF-8"
    env["PATH"] = GUEST_PATH
    // Android's adb shell exports TMPDIR=/data/local/tmp, which is not bound in the guest.
    env["TMPDIR"] = "/tmp"
    env["TMP"] = "/tmp"
    env["TEMP"] = "/tmp"
    env["XDG_SESSION_TYPE"] = "wayland"
    env["XDG_CURRENT_DESKTOP"] = "pnixgene"
    env["XDG_SESSION_DESKTOP"] = "pnixgene"
    env["MOZ_ENABLE_WAYLAND"] = "1"
    env["ELECTRON_NO_SANDBOX"] = "1"
    env["ELECTRON_DISABLE_SANDBOX"] = "1"
    // GPU mode env vars are supplied by GuestGpuPlanner; never force llvmpipe here.
    env["PNIX_BRIDGE_PORT"] = BridgeProtocol.CONTROL_PORT.toString()
    if (endpoint != null) {
      env["XDG_RUNTIME_DIR"] = endpoint.guestRuntimeDir
      env["WAYLAND_DISPLAY"] = endpoint.socketName
      val display = endpoint.xwaylandDisplay
      if (!display.isNullOrBlank()) {
        env["DISPLAY"] = display
        env["XAUTHORITY"] = "/dev/null"
      } else {
        env.remove("DISPLAY")
        env.remove("XAUTHORITY")
      }
    }
    env.putAll(extra)
    return env
  }

  fun shellQuote(value: String): String {
    if (value.isEmpty()) return "''"
    if (value.all { it.isLetterOrDigit() || it in "-_./:=," }) return value
    return "'" + value.replace("'", "'\"'\"'") + "'"
  }
}
