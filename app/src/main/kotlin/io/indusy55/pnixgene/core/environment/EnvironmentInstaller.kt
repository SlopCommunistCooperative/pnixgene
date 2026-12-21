package io.indusy55.pnixgene.core.environment

import io.indusy55.pnixgene.core.model.EnvironmentStatus
import io.indusy55.pnixgene.core.model.InstallErrorCode
import io.indusy55.pnixgene.core.model.InstallException
import io.indusy55.pnixgene.core.model.InstallStage
import io.indusy55.pnixgene.core.model.InstallState
import io.indusy55.pnixgene.core.model.LxcImage
import io.indusy55.pnixgene.core.model.PnixEnvironment
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

/**
 * End-to-end LXC Debian 13 environment installer:
 * download (resumable) -> SHA-256 verify -> secure extraction -> Pnixgene bootstrap -> store.
 */
class EnvironmentInstaller(
  private val store: EnvironmentStore,
  private val rootfsBaseDir: File,
  private val cacheDir: File,
  private val downloader: LxcDownloader = LxcDownloader(),
  private val extractor: RootfsExtractor = RootfsExtractor(),
  private val clock: () -> Long = { System.currentTimeMillis() },
  private val bootstrap: (File, BootstrapConfig) -> Unit = { dir, config ->
    RootfsBootstrap(dir, config).applyAll()
  },
  private val dnsServers: () -> List<String> = { BootstrapConfig.DEFAULT_DNS },
) {
  private val _state = MutableStateFlow<InstallState>(InstallState.Idle)
  val state: StateFlow<InstallState> = _state.asStateFlow()
  private val mutex = Mutex()

  fun clearFinishedState() {
    val current = _state.value
    if (current is InstallState.Completed || current is InstallState.Failed) {
      _state.value = InstallState.Idle
    }
  }

  /**
   * Installs a Debian 13 environment. Returns true when the environment reached READY.
   * Concurrent calls fail fast with [InstallErrorCode.BUSY].
   */
  suspend fun install(
    image: LxcImage,
    bridgeToken: String,
    name: String? = null,
  ): Boolean {
    if (!mutex.tryLock()) {
      _state.value = InstallState.Failed(InstallErrorCode.BUSY)
      return false
    }
    try {
      return doInstall(image, bridgeToken, name)
    } finally {
      mutex.unlock()
    }
  }

  private suspend fun doInstall(image: LxcImage, bridgeToken: String, requestedName: String?): Boolean {
    val envId = store.nextId()
    val envName = requestedName?.takeIf { it.isNotBlank() } ?: defaultName(envId)
    val rootfsDir = File(rootfsBaseDir, envId).absoluteFile
    var stage = InstallStage.PREPARING
    var environmentSaved = false

    suspend fun runStage(
      newStage: InstallStage,
      progress: Float? = null,
      downloadedBytes: Long = 0L,
      totalBytes: Long = 0L,
      entries: Int = 0,
    ) {
      stage = newStage
      _state.value =
        InstallState.Running(
          envId = envId,
          envName = envName,
          stage = newStage,
          progress = progress,
          downloadedBytes = downloadedBytes,
          totalBytes = totalBytes,
          extractedEntries = entries,
        )
    }

    try {
      runStage(InstallStage.PREPARING)
      rootfsBaseDir.mkdirs()
      cacheDir.mkdirs()
      if (rootfsDir.exists()) rootfsDir.deleteRecursively()

      val requiredFree = minOf(image.sizeBytes.coerceAtLeast(0L) * 2 + 256L * 1024 * 1024, 4L * 1024 * 1024 * 1024)
      if (rootfsBaseDir.usableSpace in 1 until requiredFree) {
        throw InstallException(InstallErrorCode.STORAGE)
      }

      runStage(InstallStage.DOWNLOADING, progress = 0f, totalBytes = image.sizeBytes)
      val tarball =
        File(cacheDir, "lxc-${image.id}-${image.snapshot.replace(':', '_')}.tar.xz").absoluteFile
      downloader.download(image, tarball) { downloaded, total ->
        val fraction = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else null
        _state.value =
          InstallState.Running(
            envId = envId,
            envName = envName,
            stage = InstallStage.DOWNLOADING,
            progress = fraction,
            downloadedBytes = downloaded,
            totalBytes = total,
          )
      }

      runStage(InstallStage.VERIFYING, progress = 1f)
      runStage(InstallStage.EXTRACTING, progress = 0f)
      rootfsDir.mkdirs()
      try {
        extractor.extract(tarball, rootfsDir) { entries, _ ->
          val fraction = (entries / 20_000f).coerceIn(0f, 0.99f)
          _state.value =
            InstallState.Running(
              envId = envId,
              envName = envName,
              stage = InstallStage.EXTRACTING,
              progress = fraction,
              extractedEntries = entries,
            )
        }
      } catch (e: IOException) {
        throw InstallException(InstallErrorCode.EXTRACTION, e.message, e)
      } catch (e: SecurityException) {
        throw InstallException(InstallErrorCode.EXTRACTION, e.message, e)
      }

      runStage(InstallStage.CONFIGURING)
      bootstrap(
        rootfsDir,
        BootstrapConfig(bridgeToken = bridgeToken, dnsServers = dnsServers()),
      )
      validateRootfs(rootfsDir)

      val now = clock()
      val environment =
        PnixEnvironment(
          id = envId,
          name = envName,
          arch = image.arch,
          rootfsPath = rootfsDir.absolutePath,
          imageUrl = image.url,
          imageSha256 = image.sha256,
          createdAt = now,
          sizeBytes = directorySize(rootfsDir),
          status = EnvironmentStatus.READY,
        )
      store.save(environment)
      environmentSaved = true
      _state.value = InstallState.Completed(envId = envId, envName = envName)
      return true
    } catch (e: InstallException) {
      cleanupFailed(rootfsDir, environmentSaved)
      _state.value = InstallState.Failed(code = e.code, detail = e.detail, envId = envId)
      return false
    } catch (e: IOException) {
      cleanupFailed(rootfsDir, environmentSaved)
      _state.value = InstallState.Failed(code = InstallErrorCode.IO, detail = e.message, envId = envId)
      return false
    } catch (e: Exception) {
      cleanupFailed(rootfsDir, environmentSaved)
      val code =
        when (stage) {
          InstallStage.EXTRACTING -> InstallErrorCode.EXTRACTION
          InstallStage.CONFIGURING -> InstallErrorCode.VALIDATION
          else -> InstallErrorCode.IO
        }
      _state.value = InstallState.Failed(code = code, detail = e.message, envId = envId)
      return false
    }
  }

  private fun cleanupFailed(rootfsDir: File, environmentSaved: Boolean) {
    if (!environmentSaved && rootfsDir.exists()) {
      runCatching { rootfsDir.deleteRecursively() }
    }
  }

  private fun validateRootfs(rootfsDir: File) {
    val osRelease = File(rootfsDir, "etc/os-release")
    if (!osRelease.isFile) {
      throw InstallException(InstallErrorCode.VALIDATION, "etc/os-release missing")
    }
    val fields = parseOsRelease(osRelease.readText())
    val id = fields["ID"]?.lowercase()
    val codename = fields["VERSION_CODENAME"]?.lowercase()
    val versionId = fields["VERSION_ID"]
    if (id != "debian" || (codename != "trixie" && versionId != "13")) {
      throw InstallException(
        InstallErrorCode.VALIDATION,
        "unexpected os-release: ID=$id VERSION_CODENAME=$codename VERSION_ID=$versionId",
      )
    }
    val required =
      listOf("bin/sh", "usr/bin/env", "usr/bin/dpkg", "usr/bin/apt-get", "var/lib/dpkg/status")
    val missing = required.filterNot { relative -> File(rootfsDir, relative).exists() }
    if (missing.isNotEmpty()) {
      throw InstallException(InstallErrorCode.VALIDATION, "missing ${missing.joinToString()}")
    }
  }

  companion object {
    fun parseOsRelease(text: String): Map<String, String> =
      text
        .lineSequence()
        .mapNotNull { line ->
          val trimmed = line.trim()
          if (trimmed.isEmpty() || trimmed.startsWith("#") || '=' !in trimmed) return@mapNotNull null
          val key = trimmed.substringBefore('=').trim()
          val rawValue = trimmed.substringAfter('=').trim()
          val value = rawValue.removeSurrounding("\"").removeSurrounding("'")
          key to value
        }
        .toMap()

    fun defaultName(envId: String): String {
      val suffix = envId.removePrefix("debian-13-").toIntOrNull() ?: return "Debian 13"
      return if (suffix >= 2) "Debian 13 · $suffix" else "Debian 13"
    }

    fun directorySize(rootfsDir: File): Long =
      rootfsDir.walkTopDown().filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }.sumOf { it.length() }
  }
}
