package io.indusy55.pnixgene.core.doctor

import io.indusy55.pnixgene.core.environment.EnvironmentInstaller
import io.indusy55.pnixgene.core.environment.RootfsBootstrap
import io.indusy55.pnixgene.core.model.HealthCheckId
import io.indusy55.pnixgene.core.model.HealthFinding
import io.indusy55.pnixgene.core.model.HealthReport
import io.indusy55.pnixgene.core.model.HealthSeverity
import java.io.File
import java.nio.file.Files

/**
 * Pure filesystem diagnostics for an installed Debian 13 rootfs plus host runtime binaries.
 * Findings carry identifiers/arguments instead of sentences so the UI can localize every message.
 */
class EnvironmentDoctor(
  private val rootfsDir: File,
  private val expectedBridgeToken: String? = null,
  private val prootBinary: File? = null,
  private val loaderBinary: File? = null,
  private val clock: () -> Long = { System.currentTimeMillis() },
  private val minFreeBytes: Long = 256L * 1024 * 1024,
) {
  fun inspect(): HealthReport {
    val checks =
      listOf(
        checkOsRelease(),
        checkCriticalFiles(),
        checkUsrMerge(),
        checkResolver(),
        checkHosts(),
        checkAptSources(),
        checkBridgeHelpers(),
        checkBridgeToken(),
        checkExecPermissions(),
        checkLink2SymlinkDir(),
        checkDpkgState(),
        checkXWayland(),
        checkAudioPackages(),
        checkProotRuntime(),
        checkStorage(),
      )
    return HealthReport(checks = checks, generatedAt = clock())
  }

  private fun checkOsRelease(): HealthFinding {
    val file = File(rootfsDir, "etc/os-release")
    if (!file.isFile) {
      return HealthFinding(HealthCheckId.OS_RELEASE, HealthSeverity.ERROR)
    }
    val fields = EnvironmentInstaller.parseOsRelease(file.readText())
    val id = fields["ID"]?.lowercase()
    val codename = fields["VERSION_CODENAME"]?.lowercase()
    val versionId = fields["VERSION_ID"]
    val valid = id == "debian" && (codename == "trixie" || versionId == "13")
    val pretty =
      fields["PRETTY_NAME"]
        ?: fields["VERSION"]
        ?: listOfNotNull(fields["ID"], fields["VERSION_ID"]).joinToString(" ").takeIf { it.isNotBlank() }
        ?: "Debian"
    return HealthFinding(
      id = HealthCheckId.OS_RELEASE,
      severity = if (valid) HealthSeverity.OK else HealthSeverity.ERROR,
      arg = pretty,
    )
  }

  private fun checkCriticalFiles(): HealthFinding {
    val required = CRITICAL_FILES.filterNot { relative -> File(rootfsDir, relative).isFile }
    return if (required.isEmpty()) {
      HealthFinding(HealthCheckId.CRITICAL_FILES, HealthSeverity.OK)
    } else {
      HealthFinding(HealthCheckId.CRITICAL_FILES, HealthSeverity.ERROR, arg = required.joinToString())
    }
  }

  private fun checkUsrMerge(): HealthFinding {
    val broken = usrMergePairs().filter { (linkName, target) ->
      File(rootfsDir, target).isDirectory && !isSymlinkTo(File(rootfsDir, linkName), target)
    }
    return if (broken.isEmpty()) {
      HealthFinding(HealthCheckId.USRMERGE_LINKS, HealthSeverity.OK)
    } else {
      HealthFinding(
        HealthCheckId.USRMERGE_LINKS,
        HealthSeverity.WARN,
        repairable = true,
        arg = broken.joinToString { (link, _) -> "/$link" },
      )
    }
  }

  private fun usrMergePairs(): List<Pair<String, String>> =
    listOf("bin" to "usr/bin", "lib" to "usr/lib", "sbin" to "usr/sbin")

  private fun isSymlinkTo(link: File, targetRelative: String): Boolean {
    if (!Files.isSymbolicLink(link.toPath())) return false
    return runCatching {
      Files.readSymbolicLink(link.toPath()).normalize().toString().replace('\\', '/') == targetRelative
    }.getOrDefault(false)
  }

  private fun checkResolver(): HealthFinding {
    val file = File(rootfsDir, "etc/resolv.conf")
    val servers =
      if (!file.isFile) {
        emptyList()
      } else {
        file
          .readLines()
          .map { it.trim() }
          .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith(";") }
          .mapNotNull { line ->
            val parts = line.split(Regex("\\s+"))
            if (parts.size >= 2 && parts[0] == "nameserver" && RootfsBootstrap.isIpLike(parts[1])) parts[1]
            else null
          }
          .distinct()
      }
    return if (servers.isNotEmpty()) {
      HealthFinding(HealthCheckId.RESOLVER, HealthSeverity.OK, arg = servers.joinToString(", "))
    } else {
      HealthFinding(HealthCheckId.RESOLVER, HealthSeverity.WARN, repairable = true)
    }
  }

  private fun checkHosts(): HealthFinding {
    val file = File(rootfsDir, "etc/hosts")
    val valid = file.isFile && file.readLines().any { line ->
      val tokens = line.trim().split(Regex("\\s+"))
      tokens.firstOrNull() == "127.0.0.1" && tokens.drop(1).any { it == "localhost" }
    }
    return HealthFinding(
      HealthCheckId.HOSTS,
      if (valid) HealthSeverity.OK else HealthSeverity.WARN,
      repairable = !valid,
    )
  }

  private fun checkAptSources(): HealthFinding {
    val files = mutableListOf<File>()
    File(rootfsDir, "etc/apt/sources.list").takeIf { it.isFile }?.let { files.add(it) }
    File(rootfsDir, "etc/apt/sources.list.d")
      .listFiles { file -> file.isFile && (file.name.endsWith(".list") || file.name.endsWith(".sources")) }
      ?.let { files.addAll(it) }
    val hasTrixie = files.any { file ->
      runCatching { file.readText() }.getOrDefault("").contains("trixie", ignoreCase = true)
    }
    val sandbox = File(rootfsDir, "etc/apt/apt.conf.d/99pnix-sandbox")
    val hasRootSandbox =
      sandbox.isFile && runCatching { sandbox.readText() }.getOrDefault("").contains("APT::Sandbox::User \"root\"")
    return if (hasTrixie && hasRootSandbox) {
      HealthFinding(HealthCheckId.APT_SOURCES, HealthSeverity.OK)
    } else {
      HealthFinding(HealthCheckId.APT_SOURCES, HealthSeverity.WARN, repairable = true)
    }
  }

  private fun checkBridgeHelpers(): HealthFinding {
    val missing =
      RootfsBootstrap.HELPER_NAMES.filterNot { name ->
        val file = File(rootfsDir, "usr/local/bin/$name")
        file.isFile && file.canExecute()
      }
    return if (missing.isEmpty()) {
      HealthFinding(HealthCheckId.BRIDGE_HELPERS, HealthSeverity.OK)
    } else {
      HealthFinding(
        HealthCheckId.BRIDGE_HELPERS,
        HealthSeverity.ERROR,
        repairable = true,
        arg = missing.joinToString(),
      )
    }
  }

  private fun checkBridgeToken(): HealthFinding {
    val file = File(rootfsDir, "etc/pnix/bridge.token")
    val token = file.takeIf { it.isFile }?.readText()?.trim().orEmpty()
    val longEnough = token.length >= 16 && token.none { it.isWhitespace() }
    val matches = expectedBridgeToken == null || token == expectedBridgeToken
    val valid = longEnough && matches
    return HealthFinding(
      HealthCheckId.BRIDGE_TOKEN,
      if (valid) HealthSeverity.OK else HealthSeverity.ERROR,
      repairable = !valid,
    )
  }

  private fun checkExecPermissions(): HealthFinding {
    val binaries = listOf("bin/sh", "usr/bin/env", "usr/bin/dpkg", "usr/bin/apt-get")
    val notExecutable = binaries.filter { relative ->
      val file = File(rootfsDir, relative)
      file.exists() && !file.canExecute()
    }
    return if (notExecutable.isEmpty()) {
      HealthFinding(HealthCheckId.EXEC_PERMISSIONS, HealthSeverity.OK)
    } else {
      HealthFinding(
        HealthCheckId.EXEC_PERMISSIONS,
        HealthSeverity.ERROR,
        repairable = true,
        arg = notExecutable.joinToString { "/$it" },
      )
    }
  }

  private fun checkLink2SymlinkDir(): HealthFinding {
    val dir = File(rootfsDir, ".l2s")
    return if (dir.isDirectory) {
      HealthFinding(HealthCheckId.LINK2SYMLINK_DIR, HealthSeverity.OK)
    } else {
      HealthFinding(HealthCheckId.LINK2SYMLINK_DIR, HealthSeverity.WARN, repairable = true)
    }
  }

  private fun checkDpkgState(): HealthFinding {
    val file = File(rootfsDir, "var/lib/dpkg/status")
    if (!file.isFile) {
      return HealthFinding(HealthCheckId.DPKG_STATE, HealthSeverity.WARN, repairable = false, arg = "0")
    }
    var problematic = 0
    val fields = mutableMapOf<String, String>()
    fun flush() {
      val status = fields["Status"] ?: return
      val tokens = status.trim().split(Regex("\\s+"))
      val installingNotDone = tokens.size >= 3 && tokens[0] == "install" && tokens[2] != "installed"
      if (installingNotDone || status.contains("reinstreq")) problematic++
    }
    file.forEachLine { line ->
      val trimmed = line.trim()
      when {
        trimmed.isEmpty() -> {
          flush()
          fields.clear()
        }
        !trimmed.startsWith(" ") && ':' in trimmed -> {
          val key = trimmed.substringBefore(':').trim()
          if (key == "Status") fields["Status"] = trimmed.substringAfter(':').trim()
        }
      }
    }
    flush()
    return if (problematic == 0) {
      HealthFinding(HealthCheckId.DPKG_STATE, HealthSeverity.OK)
    } else {
      HealthFinding(
        HealthCheckId.DPKG_STATE,
        HealthSeverity.WARN,
        repairable = false,
        arg = problematic.toString(),
      )
    }
  }

  private fun checkXWayland(): HealthFinding {
    val installed = listOf("usr/bin/Xwayland", "bin/Xwayland").any { relative ->
      val file = File(rootfsDir, relative)
      file.isFile && file.canExecute()
    }
    return if (installed) {
      HealthFinding(HealthCheckId.XWAYLAND, HealthSeverity.OK)
    } else {
      HealthFinding(HealthCheckId.XWAYLAND, HealthSeverity.INFO)
    }
  }

  private fun checkAudioPackages(): HealthFinding {
    val pulse = File(rootfsDir, "usr/bin/pulseaudio").isFile && File(rootfsDir, "usr/bin/pactl").isFile
    val pipewire = File(rootfsDir, "usr/bin/pipewire").isFile
    return if (pulse || pipewire) {
      HealthFinding(HealthCheckId.AUDIO_PACKAGES, HealthSeverity.OK)
    } else {
      HealthFinding(HealthCheckId.AUDIO_PACKAGES, HealthSeverity.INFO)
    }
  }

  private fun checkProotRuntime(): HealthFinding {
    val missing = mutableListOf<String>()
    if (prootBinary == null || !prootBinary.isFile || !prootBinary.canExecute()) {
      missing.add(prootBinary?.name ?: "libpnix-proot.so")
    }
    if (loaderBinary == null || !loaderBinary.isFile || !loaderBinary.canExecute()) {
      missing.add(loaderBinary?.name ?: "libpnix-loader.so")
    }
    return if (missing.isEmpty()) {
      HealthFinding(HealthCheckId.PROOT_RUNTIME, HealthSeverity.OK)
    } else {
      HealthFinding(
        HealthCheckId.PROOT_RUNTIME,
        HealthSeverity.ERROR,
        repairable = false,
        arg = missing.joinToString(),
      )
    }
  }

  private fun checkStorage(): HealthFinding {
    val usable = rootfsDir.usableSpace
    val low = usable in 1 until minFreeBytes
    return HealthFinding(
      HealthCheckId.STORAGE_SPACE,
      if (low) HealthSeverity.WARN else HealthSeverity.OK,
    )
  }

  companion object {
    val CRITICAL_FILES =
      listOf("bin/sh", "usr/bin/env", "usr/bin/dpkg", "usr/bin/apt-get", "var/lib/dpkg/status")
  }
}
