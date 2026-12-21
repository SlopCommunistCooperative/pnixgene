package io.indusy55.pnixgene.app

import android.content.Context
import android.os.Process as AndroidProcess
import android.util.Log
import io.indusy55.pnixgene.core.gpu.GpuCapabilities
import io.indusy55.pnixgene.core.gpu.GuestGpuPlanner
import io.indusy55.pnixgene.core.runtime.PnixBind
import io.indusy55.pnixgene.core.runtime.WaylandEndpoint
import io.indusy55.pnixgene.runtime.PnixRuntime
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nu.shel.wldroid.shims.ShimExtractor
import nu.shel.wldroid.virgl.GpuCapabilityDetector
import nu.shel.wldroid.virgl.GpuMode

/** Resources and lifecycle for one guest GPU launch. Always close after the guest exits. */
class GuestGpuLaunch internal constructor(
  val mode: GpuMode,
  val guestEnv: Map<String, String>,
  val extraBinds: List<PnixBind>,
  val tmpDir: File?,
  val argvPrefix: List<String>,
  private val virglProcess: Process?,
  private val cleanupDir: File?,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)

  fun wrapArgv(argv: List<String>): List<String> = argvPrefix + argv

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    virglProcess?.let { process ->
      runCatching { process.destroy() }
      if (runCatching { process.isAlive }.getOrDefault(false)) {
        runCatching { process.destroyForcibly() }
      }
    }
    cleanupDir?.let { dir -> runCatching { dir.deleteRecursively() } }
  }
}

/**
 * Resolves the device GPU mode, prepares the guest Mesa/shim setup inside the rootfs, starts a
 * per-session VirGL server for VirGL modes, and returns the launch bind mounts and environment.
 * Guest sysroot setup is cached per mode and guarded across Android processes with a file lock.
 */
class GuestGpuManager(
  private val context: Context,
  private val runtime: PnixRuntime,
  private val requestedMode: () -> GpuMode,
  private val requestedHardwareDecode: () -> Boolean = { true },
) {
  private val detector = GpuCapabilityDetector(context)
  private val shimExtractor = ShimExtractor(context)
  private val shimMutex = Mutex()
  private val setupMutex = Mutex()

  @Volatile private var shimSet: ShimExtractor.ShimSet? = null
  @Volatile private var scripts: Scripts? = null

  private val fakeDriDir: File by lazy {
    File(context.cacheDir, "pnix-gpu/dev-dri-${AndroidProcess.myPid()}").apply {
      mkdirs()
      listOf("renderD128", "card0").forEach { name ->
        val node = File(this, name)
        if (!node.exists()) runCatching { node.createNewFile() }
      }
    }
  }

  /** Empty /dev/dri for direct Turnip (KGSL is used directly) so libdrm enumerates nothing. */
  private val emptyDriDir: File by lazy {
    File(context.cacheDir, "pnix-gpu/empty-dri").apply { mkdirs() }
  }

  /**
   * Android restricts readdir on /sys/class/drm for app UIDs. Linux toolkits probe
   * `/sys/class/drm/renderD*` and the driver symlink to decide whether a GPU is present, so
   * expose an app-private view of the synthetic DRM devices for hardware GPU modes.
   */
  private val fakeDrmSysDir: File by lazy {
    File(context.cacheDir, "pnix-gpu/sys-drm-${AndroidProcess.myPid()}").apply {
      mkdirs()
      listOf("renderD128", "card0").forEach { name ->
        val deviceDir = File(this, "$name/device")
        deviceDir.mkdirs()
        val driver = File(deviceDir, "driver")
        if (!Files.exists(driver.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
          runCatching { Files.createSymbolicLink(driver.toPath(), Paths.get("msm_drm")) }
        }
      }
    }
  }

  private data class Scripts(val setup: File, val launch: File)

  fun capabilities(): GpuCapabilities =
    GpuCapabilities(
      kgslAccessible = runCatching { detector.isKgslAccessible() }.getOrDefault(false),
      adrenoGpu = runCatching { detector.isAdrenoGpu() }.getOrDefault(false),
      vulkanSupported = runCatching { detector.hasVulkanSupport() }.getOrDefault(false),
      virglServerAvailable = virglBinary().isFile,
    )

  fun resolveMode(mode: GpuMode = requestedMode()): GpuMode =
    GuestGpuPlanner.resolve(mode, capabilities())

  suspend fun prepareLaunch(
    envId: String,
    rootfsPath: String,
    endpoint: WaylandEndpoint?,
    onLine: (String) -> Unit = {},
  ): GuestGpuLaunch =
    withContext(Dispatchers.IO) {
      val log: (String) -> Unit = { message ->
        Log.i(TAG, message)
        onLine(message)
      }
      Log.i(
        TAG,
        "prepareLaunch rootfs=$rootfsPath requested=${runCatching { requestedMode() }.getOrDefault(GpuMode.AUTO)} caps=${capabilities()}",
      )
      if (rootfsPath.isBlank()) return@withContext softwareFallback(log)
      val caps = capabilities()
      val requested = runCatching { requestedMode() }.getOrDefault(GpuMode.AUTO)
      val resolved = GuestGpuPlanner.resolve(requested, caps)
      val shims =
        runCatching { ensureShims() }
          .getOrElse { error ->
            Log.w(TAG, "shim extraction failed", error)
            log("[gpu] shim extraction failed: ${error.message}")
            return@withContext softwareFallback(log)
          }
      val scriptFiles =
        runCatching { ensureScripts() }
          .getOrElse { error ->
            Log.w(TAG, "launch script extraction failed", error)
            log("[gpu] launch script extraction failed: ${error.message}")
            return@withContext softwareFallback(log)
          }
      if (resolved == GpuMode.SOFTWARE) {
        log("[gpu] resolved to SOFTWARE (requested=$requested, caps=$caps)")
        return@withContext buildSoftwareLaunch(rootfsPath, shims, scriptFiles)
      }
      log("[gpu] resolved mode: ${resolved.name} (requested=$requested)")
      try {
        prepareForMode(
          envId = envId,
          rootfsPath = rootfsPath,
          endpoint = endpoint,
          mode = resolved,
          shims = shims,
          scripts = scriptFiles,
          onLine = log,
        )
      } catch (error: Exception) {
        Log.w(TAG, "${resolved.name} setup failed", error)
        log("[gpu] ${resolved.name} setup failed: ${error.message ?: error.javaClass.simpleName}")
        if (resolved == GpuMode.TURNIP_DIRECT && caps.virglServerAvailable) {
          try {
            log("[gpu] retrying with VIRGL_GLES")
            return@withContext prepareForMode(
              envId = envId,
              rootfsPath = rootfsPath,
              endpoint = endpoint,
              mode = GpuMode.VIRGL_GLES,
              shims = shims,
              scripts = scriptFiles,
              onLine = log,
            )
          } catch (fallbackError: Exception) {
            Log.w(TAG, "VIRGL_GLES fallback failed", fallbackError)
            log(
              "[gpu] VIRGL_GLES fallback failed: ${fallbackError.message ?: fallbackError.javaClass.simpleName}",
            )
          }
        }
        log("[gpu] falling back to SOFTWARE rendering")
        buildSoftwareLaunch(rootfsPath, shims, scriptFiles)
      }
    }

  private fun virglBinary(): File =
    File(context.applicationInfo.nativeLibraryDir, "libpnix-virgl-server.so")

  private suspend fun ensureShims(): ShimExtractor.ShimSet {
    shimSet?.let { return it }
    return shimMutex.withLock {
      shimSet?.let { return@withLock it }
      val dir = File(context.cacheDir, "pnix-gpu/shims-${AndroidProcess.myPid()}").absoluteFile
      dir.mkdirs()
      val extracted = shimExtractor.extractAll(dir.absolutePath)
      shimSet = extracted
      extracted
    }
  }

  private suspend fun ensureScripts(): Scripts {
    scripts?.let { return it }
    return shimMutex.withLock {
      scripts?.let { return@withLock it }
      val dir = File(context.cacheDir, "pnix-gpu/scripts-${AndroidProcess.myPid()}").absoluteFile
      dir.mkdirs()
      val setup = extractAsset("gpu/setup-gpu.sh", File(dir, "setup-gpu.sh"))
      val launch = extractAsset("gpu/launch-app.sh", File(dir, "launch-app.sh"))
      Scripts(setup = setup, launch = launch).also { scripts = it }
    }
  }

  private fun extractAsset(assetPath: String, target: File): File {
    target.parentFile?.mkdirs()
    context.assets.open(assetPath).use { input ->
      target.outputStream().use { output -> input.copyTo(output) }
    }
    target.setExecutable(true, false)
    return target.absoluteFile
  }

  private fun buildSoftwareLaunch(
    rootfsPath: String,
    shims: ShimExtractor.ShimSet,
    scripts: Scripts,
  ): GuestGpuLaunch {
    prepareRootfsDirs(rootfsPath)
    ensureVideoShim(rootfsPath)
    syncEglOverride(rootfsPath, GpuMode.SOFTWARE)
    return GuestGpuLaunch(
      mode = GpuMode.SOFTWARE,
      guestEnv = GuestGpuPlanner.buildEnvironment(GpuMode.SOFTWARE),
      extraBinds = launchBindMounts(GpuMode.SOFTWARE, shims, scripts),
      tmpDir = null,
      argvPrefix = listOf("bash", "/opt/wldroid/launch-app.sh"),
      virglProcess = null,
      cleanupDir = null,
    )
  }

  private fun softwareFallback(onLine: (String) -> Unit): GuestGpuLaunch {
    onLine("[gpu] software fallback (rootfs unavailable)")
    return GuestGpuLaunch(
      mode = GpuMode.SOFTWARE,
      guestEnv = GuestGpuPlanner.buildEnvironment(GpuMode.SOFTWARE),
      extraBinds = emptyList(),
      tmpDir = null,
      argvPrefix = emptyList(),
      virglProcess = null,
      cleanupDir = null,
    )
  }

  private suspend fun prepareForMode(
    envId: String,
    rootfsPath: String,
    endpoint: WaylandEndpoint?,
    mode: GpuMode,
    shims: ShimExtractor.ShimSet,
    scripts: Scripts,
    onLine: (String) -> Unit,
  ): GuestGpuLaunch {
    if (mode == GpuMode.AUTO) throw IOException("Unresolved GPU mode")
    prepareRootfsDirs(rootfsPath)
    ensureVideoShim(rootfsPath)
    ensureSetup(envId, rootfsPath, mode, shims, scripts.setup, onLine)
    syncEglOverride(rootfsPath, mode)

    var virglProcess: Process? = null
    var sessionDir: File? = null
    var tmpDir: File? = null
    try {
      if (mode.requiresVirglServer) {
        // Unix domain sockets are limited to 108 bytes including the NUL. Android's cacheDir is
        // already ~39 bytes, so use a compact session id instead of a full UUID.
        val shortId = UUID.randomUUID().toString().take(8)
        val dir = File(context.cacheDir, "gpu/s-$shortId").absoluteFile
        val guestTmp = File(dir, "tmp")
        guestTmp.mkdirs()
        sessionDir = dir
        tmpDir = guestTmp
        val socketPath = File(guestTmp, ".virgl_test").absolutePath
        File(socketPath).delete()
        virglProcess = startVirglServer(socketPath, endpoint?.ahbRegistrySocketPath, onLine)
      }
      return GuestGpuLaunch(
        mode = mode,
        guestEnv = GuestGpuPlanner.buildEnvironment(mode),
        extraBinds = launchBindMounts(mode, shims, scripts),
        tmpDir = tmpDir,
        argvPrefix = listOf("bash", "/opt/wldroid/launch-app.sh"),
        virglProcess = virglProcess,
        cleanupDir = sessionDir,
      )
    } catch (error: Exception) {
      runCatching { virglProcess?.destroyForcibly() }
      runCatching { sessionDir?.deleteRecursively() }
      throw error
    }
  }

  private fun prepareRootfsDirs(rootfsPath: String) {
    File(rootfsPath, "opt/wldroid").mkdirs()
    File(rootfsPath, "opt/pnix").mkdirs()
    File(rootfsPath, "usr/lib/aarch64-linux-gnu").mkdirs()
  }

  /** Installs the guest glibc V4L2/MediaCodec shim that launch-app.sh preloads. */
  private fun ensureVideoShim(rootfsPath: String) {
    val target = File(rootfsPath, "opt/wldroid/libpnix_v4l2.so")
    if (!requestedHardwareDecode()) {
      // Removing the file disables preload for launches started after this point.
      if (target.exists()) target.delete()
      return
    }
    val bytes = context.assets.open("guest/libpnix_v4l2.so").use { it.readBytes() }
    if (target.isFile && runCatching { target.readBytes().contentEquals(bytes) }.getOrDefault(false)) {
      return
    }
    target.parentFile?.mkdirs()
    val temporary = File(target.parentFile, ".libpnix_v4l2.so.tmp")
    temporary.writeBytes(bytes)
    temporary.setExecutable(true, false)
    if (!temporary.renameTo(target)) {
      target.delete()
      temporary.renameTo(target)
    }
    target.setExecutable(true, false)
  }

  private fun launchBindMounts(
    mode: GpuMode,
    shims: ShimExtractor.ShimSet,
    scripts: Scripts,
  ): List<PnixBind> =
    buildList {
      add(
        PnixBind(
          hostPath = File(shims.netstub).parentFile?.absolutePath ?: shims.netstub,
          guestPath = "/opt/wldroid/netstub",
        ),
      )
      add(PnixBind(hostPath = scripts.launch.absolutePath, guestPath = "/opt/wldroid/launch-app.sh"))
      // App-private DRM nodes: /dev is host-bound and /dev/dri is not writable by the app UID.
      // VirGL modes need fake nodes intercepted by drm-shim; direct Turnip talks to KGSL and
      // only needs /dev/dri hidden so libdrm does not probe unreadable host nodes.
      add(
        PnixBind(
          hostPath = if (mode.requiresVirglServer) fakeDriDir.absolutePath else emptyDriDir.absolutePath,
          guestPath = "/dev/dri",
        ),
      )
      if (mode != GpuMode.SOFTWARE) {
        // Fake sysfs DRM class for toolkits that probe render nodes directly instead of libdrm.
        add(PnixBind(hostPath = fakeDrmSysDir.absolutePath, guestPath = "/sys/class/drm"))
      }
    }

  /**
   * Replaces WLDroid's prebuilt egl_override (missing most core EGL exports, which makes
   * libepoxy's epoxy_has_egl() fail in GTK4) with the fixed shim built from tracked source.
   * Non-VirGL modes remove the wrapper because launch-app.sh puts /opt/wldroid/lib first
   * on LD_LIBRARY_PATH unconditionally.
   */
  private fun syncEglOverride(rootfsPath: String, mode: GpuMode) {
    val target = File(rootfsPath, "opt/wldroid/lib/libEGL.so.1")
    val usesWrapper = mode == GpuMode.VIRGL_GLES || mode == GpuMode.VIRGL_ZINK || mode == GpuMode.VENUS
    if (!usesWrapper) {
      if (target.exists()) target.delete()
      return
    }
    val bytes = context.assets.open("guest/libpnix_egl_override.so").use { it.readBytes() }
    if (target.isFile && runCatching { target.readBytes().contentEquals(bytes) }.getOrDefault(false)) return
    target.parentFile?.mkdirs()
    val temporary = File(target.parentFile, ".libEGL.so.1.tmp")
    temporary.writeBytes(bytes)
    temporary.setExecutable(true, false)
    if (!temporary.renameTo(target)) {
      target.delete()
      temporary.renameTo(target)
    }
    target.setExecutable(true, false)
  }

  private fun setupMarker(rootfsPath: String, mode: GpuMode): File =
    File(rootfsPath, "opt/pnix/gpu-${mode.name}.ready")

  private fun setupReady(rootfsPath: String, mode: GpuMode): Boolean {
    val marker = setupMarker(rootfsPath, mode)
    if (!marker.isFile) return false
    if (runCatching { marker.readText().trim() }.getOrNull() != GuestGpuPlanner.SETUP_REVISION.toString()) {
      return false
    }
    if (!GuestGpuPlanner.requiredShimFiles(rootfsPath, mode).all { File(it).isFile }) return false
    if (mode == GpuMode.TURNIP_DIRECT && !hasVulkanIcd(rootfsPath, "freedreno")) return false
    if (mode == GpuMode.VIRGL_ZINK && !hasVulkanIcd(rootfsPath, "lvp")) return false
    return true
  }

  private fun hasVulkanIcd(rootfsPath: String, prefix: String): Boolean {
    val dir = File(rootfsPath, "usr/share/vulkan/icd.d")
    val files = dir.listFiles() ?: return false
    return files.any { it.isFile && it.name.startsWith(prefix) && it.name.endsWith(".json") }
  }

  private suspend fun ensureSetup(
    envId: String,
    rootfsPath: String,
    mode: GpuMode,
    shims: ShimExtractor.ShimSet,
    setupScript: File,
    onLine: (String) -> Unit,
  ) {
    if (setupReady(rootfsPath, mode)) {
      onLine("[gpu] guest drivers already prepared for ${mode.name}")
      return
    }
    setupMutex.withLock {
      if (setupReady(rootfsPath, mode)) return@withLock
      val lockFile = File(rootfsPath, "opt/pnix/gpu-setup.lock")
      lockFile.parentFile?.mkdirs()
      FileChannel.open(
        lockFile.toPath(),
        StandardOpenOption.CREATE,
        StandardOpenOption.WRITE,
      ).use { channel ->
        channel.lock().use {
          if (setupReady(rootfsPath, mode)) return@withLock
          onLine("[gpu] preparing guest drivers for ${mode.name} (first run installs Mesa)")
          val binds =
            listOf(
              PnixBind(hostPath = fakeDriDir.absolutePath, guestPath = "/dev/dri"),
              PnixBind(
                hostPath = File(shims.drmShim).parentFile?.absolutePath ?: shims.drmShim,
                guestPath = "/opt/wldroid/drm-shim",
              ),
              PnixBind(
                hostPath = File(shims.gbmShim).parentFile?.absolutePath ?: shims.gbmShim,
                guestPath = "/opt/wldroid/gbm-shim",
              ),
              PnixBind(
                hostPath = File(shims.eglOverride).parentFile?.absolutePath ?: shims.eglOverride,
                guestPath = "/opt/wldroid/egl-override",
              ),
              PnixBind(hostPath = setupScript.absolutePath, guestPath = "/opt/wldroid/setup-gpu.sh"),
            )
          val setupEnv =
            mapOf(
              "WLDROID_GPU_MODE" to mode.name,
              "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
              "HOME" to "/root",
              "LANG" to "C.UTF-8",
              "DEBIAN_FRONTEND" to "noninteractive",
            )
          val result =
            runtime.runStreaming(
              envId = "gpu-${mode.name.lowercase()}",
              rootfsPath = rootfsPath,
              argv = listOf("bash", "/opt/wldroid/setup-gpu.sh"),
              workDir = "/root",
              guestEnv = setupEnv,
              endpoint = null,
              extraBinds = binds,
              onLine = { line -> onLine("[gpu:setup] $line") },
            )
          if (result.error != null || result.exitCode != 0) {
            throw IOException(
              "setup-gpu.sh failed (exit=${result.exitCode}, ${result.error?.detail ?: "no error detail"})",
            )
          }
          if (mode == GpuMode.TURNIP_DIRECT && !hasVulkanIcd(rootfsPath, "freedreno")) {
            throw IOException("freedreno Vulkan ICD missing after setup (guest Mesa lacks Adreno 8xx support?)")
          }
          if (mode == GpuMode.VIRGL_ZINK && !hasVulkanIcd(rootfsPath, "lvp")) {
            throw IOException("lavapipe Vulkan ICD missing after setup")
          }
          if (!GuestGpuPlanner.requiredShimFiles(rootfsPath, mode).all { File(it).isFile }) {
            throw IOException("GPU shim installation incomplete after setup")
          }
          setupMarker(rootfsPath, mode).apply {
            parentFile?.mkdirs()
            writeText(GuestGpuPlanner.SETUP_REVISION.toString())
          }
          onLine("[gpu] guest drivers prepared for ${mode.name}")
        }
      }
    }
  }

  private fun startVirglServer(
    socketPath: String,
    ahbRegistrySocketPath: String?,
    onLine: (String) -> Unit,
  ): Process {
    val binary = virglBinary()
    if (!binary.isFile) throw IOException("virgl_test_server binary is missing for ${binary.absolutePath}")
    if (socketPath.toByteArray(Charsets.UTF_8).size >= 100) {
      throw IOException("vtest socket path is too long for sun_path: $socketPath")
    }
    File(socketPath).parentFile?.mkdirs()
    File(socketPath).delete()
    // Each guest app launch owns a dedicated per-session socket and server. Debian
    // Mesa 25's virpipe client negotiates the pre-v3 vtest protocol, which virgl 1.1
    // rejects only when --multi-clients is set.
    val command =
      listOf(
        binary.absolutePath,
        "--no-fork",
        "--socket-path=$socketPath",
        "--use-egl-surfaceless",
        "--use-gles",
      )
    val builder = ProcessBuilder(command)
    builder.redirectErrorStream(true)
    if (!ahbRegistrySocketPath.isNullOrBlank()) {
      builder.environment()["AHB_REGISTRY_SOCKET"] = ahbRegistrySocketPath
      File(ahbRegistrySocketPath).parentFile?.mkdirs()
    }
    val process =
      try {
        builder.start()
      } catch (error: IOException) {
        throw IOException("virgl_test_server start failed: ${error.message}", error)
      }
    Thread(
        {
          try {
            BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
              while (true) {
                val line = reader.readLine() ?: break
                onLine("[virgl] $line")
              }
            }
          } catch (_: Exception) {
            // Process exited or was torn down with the compose session.
          }
        },
        "pnix-virgl-log",
      )
      .apply {
        isDaemon = true
        start()
      }
    val deadline = System.currentTimeMillis() + VIRGL_READY_TIMEOUT_MS
    while (System.currentTimeMillis() < deadline) {
      if (File(socketPath).exists()) return process
      if (!process.isAlive) break
      Thread.sleep(25)
    }
    val exited = process.waitFor(100, TimeUnit.MILLISECONDS)
    runCatching { process.destroyForcibly() }
    throw IOException(
      if (exited) "virgl_test_server exited with code ${process.exitValue()} before opening vtest socket ($socketPath)"
      else "virgl_test_server did not open vtest socket within ${VIRGL_READY_TIMEOUT_MS} ms ($socketPath)",
    )
  }

  private companion object {
    const val TAG = "PnixGpu"
    const val VIRGL_READY_TIMEOUT_MS = 5_000L
  }
}
