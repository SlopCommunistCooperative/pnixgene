package io.indusy55.pnixgene.runtime

import android.content.Context
import io.indusy55.pnixgene.core.model.LaunchError
import io.indusy55.pnixgene.core.model.LaunchErrorCode
import io.indusy55.pnixgene.core.runtime.PnixBind
import io.indusy55.pnixgene.core.runtime.ProotCommandBuilder
import io.indusy55.pnixgene.core.runtime.ProotInvocation
import io.indusy55.pnixgene.core.runtime.ProotSessionDirs
import io.indusy55.pnixgene.core.runtime.WaylandEndpoint
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ProcessResult(
  val exitCode: Int,
  val error: LaunchError? = null,
)

sealed interface StartOutcome {
  data class Started(val process: Process) : StartOutcome

  data class Failed(val error: LaunchError) : StartOutcome
}

/**
 * Host-side PnixRoot (PRoot fork) process launcher. Executables are resolved from Android's
 * nativeLibraryDir, the only app-private location Android permits executing on API 29+.
 */
class PnixRuntime(private val context: Context) {
  val nativeLibDir: File = File(context.applicationInfo.nativeLibraryDir)
  val prootBinary: File = File(nativeLibDir, "libpnix-proot.so")
  val loaderBinary: File = File(nativeLibDir, "libpnix-loader.so")
  val xwaylandHelperBinary: File = File(nativeLibDir, "libpnix-xwayland.so")
  private val sessionCacheRoot = File(context.cacheDir, "pnix-sessions")
  private val sessionCounter = AtomicLong(0)

  fun runtimeAvailable(): Boolean =
    prootBinary.isFile && prootBinary.canExecute() && loaderBinary.isFile && loaderBinary.canExecute()

  fun createInvocation(
    envId: String,
    rootfsPath: String,
    argv: List<String>,
    workDir: String = ProotCommandBuilder.DEFAULT_WORKDIR,
    guestEnv: Map<String, String> = emptyMap(),
    endpoint: WaylandEndpoint? = null,
    extraBinds: List<PnixBind> = emptyList(),
    tmpDirOverride: File? = null,
  ): ProotInvocation {
    val dirs = newSessionDirs(envId, tmpDirOverride)
    val binds =
      buildList {
        if (endpoint != null) add(PnixBind(endpoint.runtimeDir, endpoint.guestRuntimeDir))
        addAll(extraBinds)
      }
    return ProotCommandBuilder.build(
      prootBinary = prootBinary.absolutePath,
      loaderPath = loaderBinary.absolutePath,
      rootfsPath = rootfsPath,
      dirs =
        ProotSessionDirs(
          prootTmpDir = dirs.prootTmpDir.absolutePath,
          shmDir = dirs.shmDir.absolutePath,
          tmpDir = dirs.tmpDir.absolutePath,
          x11Dir = endpoint?.x11HostDir,
        ),
      guestCommand = argv,
      guestEnv = guestEnv,
      extraBinds = binds,
      workDir = workDir,
      fakeRoot = true,
      link2Symlink = true,
    )
  }

  suspend fun runStreaming(
    envId: String,
    rootfsPath: String,
    argv: List<String>,
    workDir: String = ProotCommandBuilder.DEFAULT_WORKDIR,
    guestEnv: Map<String, String> = emptyMap(),
    endpoint: WaylandEndpoint? = null,
    extraBinds: List<PnixBind> = emptyList(),
    onProcessStart: (Process) -> Unit = {},
    onLine: (String) -> Unit,
  ): ProcessResult = withContext(Dispatchers.IO) {
    val preflight = preflight(envId, rootfsPath)
    if (preflight != null) return@withContext ProcessResult(-1, preflight)
    val invocation =
      createInvocation(
        envId = envId,
        rootfsPath = rootfsPath,
        argv = argv,
        workDir = workDir,
        guestEnv = guestEnv,
        endpoint = endpoint,
        extraBinds = extraBinds,
      )
    val process =
      try {
        startProcessBuilder(invocation)
      } catch (error: IOException) {
        return@withContext ProcessResult(-1, LaunchError(LaunchErrorCode.PROCESS_START_FAILED, error.message))
      }
    onProcessStart(process)
    try {
      BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
        while (true) {
          val line = reader.readLine() ?: break
          onLine(line)
        }
      }
      val code = process.waitFor()
      ProcessResult(code, null)
    } catch (error: IOException) {
      runCatching { process.destroy() }
      ProcessResult(-1, LaunchError(LaunchErrorCode.PROCESS_START_FAILED, error.message))
    }
  }

  fun startProcess(
    envId: String,
    rootfsPath: String,
    argv: List<String>,
    workDir: String = ProotCommandBuilder.DEFAULT_WORKDIR,
    guestEnv: Map<String, String> = emptyMap(),
    endpoint: WaylandEndpoint? = null,
    extraBinds: List<PnixBind> = emptyList(),
    tmpDirOverride: File? = null,
    onLine: (String) -> Unit = {},
    onExit: (Int) -> Unit = {},
  ): StartOutcome {
    preflight(envId, rootfsPath)?.let { return StartOutcome.Failed(it) }
    val invocation =
      createInvocation(
        envId = envId,
        rootfsPath = rootfsPath,
        argv = argv,
        workDir = workDir,
        guestEnv = guestEnv,
        endpoint = endpoint,
        extraBinds = extraBinds,
        tmpDirOverride = tmpDirOverride,
      )
    val process =
      try {
        startProcessBuilder(invocation)
      } catch (error: IOException) {
        return StartOutcome.Failed(LaunchError(LaunchErrorCode.PROCESS_START_FAILED, error.message))
      }
    Thread(
        {
          try {
            BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
              while (true) {
                val line = reader.readLine() ?: break
                onLine(line)
              }
            }
            onExit(process.waitFor())
          } catch (_: Exception) {
            runCatching { onExit(process.exitValue()) }
          }
        },
        "pnix-guest-${envId.take(16)}",
      )
      .apply {
        isDaemon = true
        start()
      }
    return StartOutcome.Started(process)
  }

  private fun preflight(envId: String, rootfsPath: String): LaunchError? {
    if (!runtimeAvailable()) return LaunchError(LaunchErrorCode.RUNTIME_MISSING)
    if (!File(rootfsPath, "etc/os-release").isFile) return LaunchError(LaunchErrorCode.ENVIRONMENT_MISSING)
    return null
  }

  private fun startProcessBuilder(invocation: ProotInvocation): Process {
    val builder = ProcessBuilder(invocation.argv)
    builder.environment().clear()
    builder.environment().putAll(invocation.environment)
    builder.redirectErrorStream(true)
    return builder.start()
  }

  private data class SessionDirs(
    val prootTmpDir: File,
    val shmDir: File,
    val tmpDir: File,
  )

  private fun newSessionDirs(envId: String, tmpDirOverride: File? = null): SessionDirs {
    val safeEnv = envId.replace(Regex("[^a-z0-9-]"), "-").take(32).ifEmpty { "env" }
    val index = sessionCounter.incrementAndGet()
    val sessionDir = File(sessionCacheRoot, "$safeEnv/${System.currentTimeMillis()}-$index").absoluteFile
    val tmpDir = tmpDirOverride?.absoluteFile ?: File(sessionDir, "tmp")
    val dirs = SessionDirs(File(sessionDir, "proot-tmp"), File(sessionDir, "shm"), tmpDir)
    dirs.prootTmpDir.mkdirs()
    dirs.shmDir.mkdirs()
    dirs.tmpDir.mkdirs()
    return dirs
  }
}
