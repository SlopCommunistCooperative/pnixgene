package io.indusy55.pnixgene.core.model

import kotlin.math.roundToInt

enum class LaunchMode {
  SINGLE_APP,
  MULTI_WINDOW,
}

enum class EnvironmentStatus {
  READY,
  ERROR,
}

data class PnixEnvironment(
  val id: String,
  val name: String,
  val distroId: String = LxcDebian13.DISTRO_ID,
  val releaseName: String = LxcDebian13.RELEASE,
  val arch: String,
  val rootfsPath: String,
  val imageUrl: String,
  val imageSha256: String,
  val createdAt: Long,
  val lastLaunchedAt: Long? = null,
  val sizeBytes: Long = 0L,
  val status: EnvironmentStatus = EnvironmentStatus.READY,
)

/** Pinned metadata for the Debian 13 (Trixie) LXC images. */
data class LxcImage(
  val id: String,
  val arch: String,
  val abi: String,
  val snapshot: String,
  val url: String,
  val sha256: String,
  val sizeBytes: Long,
)

object LxcDebian13 {
  const val DISTRO_ID = "debian-13"
  const val RELEASE = "trixie"
  const val DISPLAY_NAME = "Debian 13 (Trixie)"
  const val ARCH_ARM64 = "arm64"
  const val ARCH_AMD64 = "amd64"
  const val SNAPSHOT = "20261218_05:24"
  const val ARM64_SHA256 = "10c05f2f4778f4735adda1e3d82a8e36f8e50cf75754a75d08b268f3f20b22b1"
  const val AMD64_SHA256 = "f4c97680b1535420e0af2fb0d50124344af699f7e09e271f28e47735f3e90e14"
  const val ARM64_SIZE_BYTES = 90_378_444L
  const val AMD64_SIZE_BYTES = 93_270_232L

  val images: List<LxcImage> =
    listOf(
      LxcImage(
        id = "lxc-debian-13-arm64",
        arch = ARCH_ARM64,
        abi = "arm64-v8a",
        snapshot = SNAPSHOT,
        url = "https://images.linuxcontainers.org/images/debian/trixie/arm64/default/$SNAPSHOT/rootfs.tar.xz",
        sha256 = ARM64_SHA256,
        sizeBytes = ARM64_SIZE_BYTES,
      ),
      LxcImage(
        id = "lxc-debian-13-amd64",
        arch = ARCH_AMD64,
        abi = "x86_64",
        snapshot = SNAPSHOT,
        url = "https://images.linuxcontainers.org/images/debian/trixie/amd64/default/$SNAPSHOT/rootfs.tar.xz",
        sha256 = AMD64_SHA256,
        sizeBytes = AMD64_SIZE_BYTES,
      ),
    )

  fun forAbi(abi: String): LxcImage? = images.firstOrNull { it.abi == abi }

  fun selectForSupportedAbis(abis: List<String>): LxcImage? =
    abis.firstNotNullOfOrNull { abi -> forAbi(abi) }
}

enum class InstallStage {
  PREPARING,
  DOWNLOADING,
  VERIFYING,
  EXTRACTING,
  CONFIGURING,
}

enum class InstallErrorCode {
  NETWORK,
  HTTP,
  CHECKSUM,
  EXTRACTION,
  VALIDATION,
  STORAGE,
  UNSUPPORTED_ABI,
  IO,
  BUSY,
}

sealed interface InstallState {
  data object Idle : InstallState

  data class Running(
    val envId: String,
    val envName: String,
    val stage: InstallStage,
    val progress: Float? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val extractedEntries: Int = 0,
  ) : InstallState

  data class Completed(val envId: String, val envName: String) : InstallState

  data class Failed(
    val code: InstallErrorCode,
    val detail: String? = null,
    val envId: String? = null,
  ) : InstallState
}

class InstallException(
  val code: InstallErrorCode,
  val detail: String? = null,
  cause: Throwable? = null,
) : Exception(detail ?: code.name, cause)

enum class HealthSeverity {
  OK,
  INFO,
  WARN,
  ERROR,
}

enum class HealthCheckId {
  OS_RELEASE,
  CRITICAL_FILES,
  USRMERGE_LINKS,
  RESOLVER,
  HOSTS,
  APT_SOURCES,
  BRIDGE_HELPERS,
  BRIDGE_TOKEN,
  EXEC_PERMISSIONS,
  LINK2SYMLINK_DIR,
  DPKG_STATE,
  XWAYLAND,
  AUDIO_PACKAGES,
  PROOT_RUNTIME,
  STORAGE_SPACE,
}

data class HealthFinding(
  val id: HealthCheckId,
  val severity: HealthSeverity,
  val repairable: Boolean = false,
  val arg: String? = null,
)

data class HealthReport(
  val checks: List<HealthFinding>,
  val generatedAt: Long,
) {
  val score: Int
    get() {
      if (checks.isEmpty()) return 100
      val sum =
        checks.sumOf { finding ->
          when (finding.severity) {
            HealthSeverity.OK -> 1.0
            HealthSeverity.INFO -> 1.0
            HealthSeverity.WARN -> 0.5
            HealthSeverity.ERROR -> 0.0
          }
        }
      return (100.0 * sum / checks.size).roundToInt().coerceIn(0, 100)
    }

  val repairableCount: Int
    get() = checks.count { it.repairable }
}

enum class LaunchErrorCode {
  RUNTIME_MISSING,
  ENVIRONMENT_MISSING,
  EXEC_INVALID,
  PROCESS_START_FAILED,
  WAYLAND_UNAVAILABLE,
  WAYLAND_ABI,
  APP_MISSING,
  BRIDGE_TOKEN,
}

data class LaunchError(
  val code: LaunchErrorCode,
  val detail: String? = null,
)

object PnixVersions {
  const val APP_VERSION = "1.0.0"
  const val PROOT_BASE = "5.5.0"
  const val WLDROID = "0.0.5"
  const val WLRoots = "0.19"
}
