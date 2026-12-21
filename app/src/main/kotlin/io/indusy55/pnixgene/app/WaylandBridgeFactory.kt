package io.indusy55.pnixgene.app

import android.content.Context
import android.os.Build
import kotlin.math.roundToInt
import android.system.Os
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.core.runtime.WaylandEndpoint
import io.indusy55.pnixgene.runtime.PnixRuntime
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nu.shel.wldroid.compositor.CompositorConfig
import nu.shel.wldroid.compositor.CompositorSession
import nu.shel.wldroid.compositor.XkbExtractor

data class PreparedCompositor(
  val config: CompositorConfig,
  val xwaylandEnabled: Boolean,
  val cacheDir: File,
  val xwaylandTmpDir: File?,
)

/** Indicates whether this process can load the native wlroots Android compositor. */
object WaylandNative {
  @Volatile private var probed: Boolean? = null

  fun isAvailable(): Boolean {
    probed?.let { return it }
    val available =
      runCatching {
        System.loadLibrary("wldroid-compositor")
        true
      }
        .getOrDefault(false)
    probed = available
    return available
  }

  fun supportedAbiNote(): String = Build.SUPPORTED_ABIS.joinToString(", ").ifEmpty { "unknown" }

  /**
   * Changes the compositor's Wayland output scale (1/120ths) through our patched WLDroid
   * compositor. wl_compositor v6 wl_surface.preferred_buffer_scale and
   * wp_fractional_scale_v1 are driven from the resulting wlr_output state.
   */
  fun applyOutputScale(scale: Float): Boolean {
    if (!isAvailable()) return false
    return runCatching {
        setOutputScale((scale * 120f).roundToInt().coerceIn(60, 360))
        true
      }
      .getOrDefault(false)
  }

  private external fun setOutputScale(scale120: Int)
}

/**
 * Prepares a Wayland compositor session for the single-app workbench or a multi-window slot.
 *
 * The compositor itself is the WLDroid wlroots Android backend (ANativeWindow output,
 * AHardwareBuffer client buffers, xdg-shell, XWayland, text-input-v3). It runs on an
 * ANativeWindow backed by the Compose surface. No screen scraping or VNC encoding is involved:
 * guest clients connect directly to the compositor's Wayland/X11 sockets inside PRoot.
 */
class WaylandBridgeFactory(
  private val context: Context,
  private val runtime: PnixRuntime,
) {
  suspend fun prepare(environment: PnixEnvironment?, sessionKey: String): PreparedCompositor =
    withContext(Dispatchers.IO) {
      val safeKey = sessionKey.replace(Regex("[^a-zA-Z0-9_-]"), "-").ifEmpty { "workbench" }
      val sessionCache = File(context.cacheDir, "pnix-wayland/$safeKey").absoluteFile
      sessionCache.mkdirs()
      // XKB data is large and identical for every compositor; extract it once and share it.
      val xkbPath = XkbExtractor(context).extract(File(context.cacheDir, "pnix-wayland/xkb").absolutePath)

      val guestXwayland = environment?.let { File(it.rootfsPath, "usr/bin/Xwayland") }
      val canRunXwayland =
        environment != null &&
          guestXwayland?.isFile == true &&
          runtime.xwaylandHelperBinary.isFile &&
          runtime.xwaylandHelperBinary.canExecute() &&
          runtime.runtimeAvailable()

      if (canRunXwayland) {
        val tempDir = File(sessionCache, "xwayland-tmp").absoluteFile
        prepareXWaylandTempDir(tempDir)
        // The native helper inherited by wlroots fork+exec reads these variables when it execs
        // PnixRoot inside the guest rootfs. FDs such as -listenfd/-displayfd stay inherited.
        Os.setenv("PNIX_XWAYLAND_ROOTFS", environment.rootfsPath, true)
        Os.setenv("PNIX_XWAYLAND_PROOT", runtime.prootBinary.absolutePath, true)
        Os.setenv("PNIX_XWAYLAND_LOADER", runtime.loaderBinary.absolutePath, true)
        Os.setenv("PNIX_XWAYLAND_TMP", tempDir.absolutePath, true)
        PreparedCompositor(
          config =
            CompositorConfig(
              cacheDir = sessionCache.absolutePath,
              xkbBasePath = xkbPath,
              xwaylandEnabled = true,
              xwaylandBinaryPath = runtime.xwaylandHelperBinary.absolutePath,
              xwaylandTmpDir = tempDir.absolutePath,
              gpuMode = "SOFTWARE",
              testClientEnabled = false,
              ahbRegistrySocketPath = "",
            ),
          xwaylandEnabled = true,
          cacheDir = sessionCache,
          xwaylandTmpDir = tempDir,
        )
      } else {
        PreparedCompositor(
          config =
            CompositorConfig(
              cacheDir = sessionCache.absolutePath,
              xkbBasePath = xkbPath,
              xwaylandEnabled = false,
              xwaylandBinaryPath = "",
              xwaylandTmpDir = "",
              gpuMode = "SOFTWARE",
              testClientEnabled = false,
              ahbRegistrySocketPath = "",
            ),
          xwaylandEnabled = false,
          cacheDir = sessionCache,
          xwaylandTmpDir = null,
        )
      }
    }

  fun endpointFor(session: CompositorSession, prepared: PreparedCompositor): WaylandEndpoint? {
    val raw = session.socketPath.value ?: return null
    val rawFile = File(raw)
    val hostRuntimeDir =
      if (rawFile.isAbsolute) rawFile.parentFile?.absolutePath ?: File(prepared.cacheDir, "wayland-runtime").absolutePath
      else File(prepared.cacheDir, "wayland-runtime").absolutePath
    val socketName = rawFile.name
    val display = session.xwaylandDisplay.value?.takeIf { it.isNotBlank() && prepared.xwaylandEnabled }
    val x11HostDir =
      if (display != null && prepared.xwaylandTmpDir != null) {
        File(prepared.xwaylandTmpDir, ".X11-unix").absolutePath
      } else {
        null
      }
    return WaylandEndpoint(
      runtimeDir = hostRuntimeDir,
      socketName = socketName,
      xwaylandDisplay = display,
      guestRuntimeDir = WaylandEndpoint.DEFAULT_GUEST_RUNTIME_DIR,
      x11HostDir = x11HostDir,
    )
  }

  private fun prepareXWaylandTempDir(tempDir: File) {
    tempDir.mkdirs()
    // Remove stale sockets/locks left by a previous session in the same slot.
    tempDir.listFiles()?.forEach { child ->
      if (child.name.startsWith(".X") && child.name.endsWith("-lock")) child.delete()
    }
    val x11Dir = File(tempDir, ".X11-unix")
    x11Dir.deleteRecursively()
    x11Dir.mkdirs()
    File(tempDir, "proot-tmp").mkdirs()
    File(tempDir, "shm").mkdirs()
    File(tempDir, "tmp").mkdirs()
  }
}
