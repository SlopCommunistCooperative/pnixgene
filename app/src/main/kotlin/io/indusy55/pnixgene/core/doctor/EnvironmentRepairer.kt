package io.indusy55.pnixgene.core.doctor

import io.indusy55.pnixgene.core.environment.BootstrapConfig
import io.indusy55.pnixgene.core.environment.RootfsBootstrap
import io.indusy55.pnixgene.core.model.HealthCheckId
import io.indusy55.pnixgene.core.model.HealthReport
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption

data class RepairOutcome(
  val repaired: List<HealthCheckId>,
  val failed: List<Pair<HealthCheckId, String>>,
)

/**
 * Applies safe, local repairs to a Debian 13 rootfs. Package-level repairs such as
 * `dpkg --configure -a` run separately through PnixRoot because they require executing guest code.
 */
class EnvironmentRepairer(
  private val rootfsDir: File,
  private val expectedBridgeToken: String,
  private val dnsServers: List<String> = BootstrapConfig.DEFAULT_DNS,
  private val hostname: String = "pnixgene",
) {
  private val bootstrap =
    RootfsBootstrap(
      rootfsDir,
      BootstrapConfig(bridgeToken = expectedBridgeToken, dnsServers = dnsServers, hostname = hostname),
    )

  fun repairAll(report: HealthReport): RepairOutcome =
    repair(report.checks.filter { it.repairable }.mapTo(linkedSetOf()) { it.id })

  fun repair(ids: Set<HealthCheckId>): RepairOutcome {
    val repaired = mutableListOf<HealthCheckId>()
    val failed = mutableListOf<Pair<HealthCheckId, String>>()
    for (id in ids) {
      if (id !in ACTIONABLE) continue
      try {
        apply(id)
        repaired.add(id)
      } catch (error: Exception) {
        failed.add(id to (error.message ?: error.javaClass.simpleName))
      }
    }
    return RepairOutcome(repaired = repaired, failed = failed)
  }

  private fun apply(id: HealthCheckId) {
    when (id) {
      HealthCheckId.USRMERGE_LINKS -> repairUsrMerge()
      HealthCheckId.RESOLVER,
      HealthCheckId.HOSTS -> {
        bootstrap.ensureLayout()
        bootstrap.applyNetwork()
      }
      HealthCheckId.APT_SOURCES -> {
        bootstrap.ensureLayout()
        bootstrap.applyAptSources()
      }
      HealthCheckId.BRIDGE_HELPERS,
      HealthCheckId.BRIDGE_TOKEN -> {
        bootstrap.ensureLayout()
        bootstrap.applyBridge()
        bootstrap.applyProfile()
      }
      HealthCheckId.EXEC_PERMISSIONS -> repairExecPermissions()
      HealthCheckId.LINK2SYMLINK_DIR -> {
        val dir = File(rootfsDir, ".l2s")
        if (!dir.isDirectory && !dir.mkdirs()) {
          throw IOException("Could not create ${dir.absolutePath}")
        }
      }
      else -> Unit
    }
  }

  private fun repairExecPermissions() {
    val binaries = listOf("bin/sh", "usr/bin/env", "usr/bin/dpkg", "usr/bin/apt-get")
    for (relative in binaries) {
      val file = File(rootfsDir, relative)
      if (!file.exists()) continue
      file.setReadable(true, false)
      file.setExecutable(true, false)
      if (!file.canExecute()) throw IOException("Could not mark /$relative executable")
    }
  }

  private fun repairUsrMerge() {
    // Ensure the target directories exist before linking top-level names into /usr.
    for ((linkName, targetRel) in listOf("bin" to "usr/bin", "lib" to "usr/lib", "sbin" to "usr/sbin")) {
      val targetDir = File(rootfsDir, targetRel)
      val link = File(rootfsDir, linkName)
      if (!targetDir.isDirectory && !targetDir.mkdirs()) {
        throw IOException("Could not create /$targetRel")
      }
      if (Files.isSymbolicLink(link.toPath())) {
        val current = runCatching { Files.readSymbolicLink(link.toPath()).normalize().toString().replace('\\', '/') }.getOrNull()
        if (current == targetRel) continue
        if (!link.delete()) throw IOException("Could not replace symlink /$linkName")
      } else if (link.exists()) {
        if (link.isDirectory) {
          mergeDirectoryInto(link, targetDir)
          val remaining = link.listFiles()
          if (!remaining.isNullOrEmpty()) {
            throw IOException("Could not empty /$linkName while merging into /$targetRel")
          }
          if (!link.delete()) throw IOException("Could not remove /$linkName directory")
        } else {
          if (!link.delete()) throw IOException("Could not remove file /$linkName")
        }
      }
      Files.createSymbolicLink(link.toPath(), Paths.get(targetRel))
    }
  }

  private fun mergeDirectoryInto(sourceDir: File, destDir: File) {
    destDir.mkdirs()
    val children = sourceDir.listFiles() ?: return
    for (child in children) {
      val target = File(destDir, child.name)
      when {
        !target.exists() && !Files.isSymbolicLink(target.toPath()) -> movePath(child.toPath(), target.toPath())
        child.isDirectory && target.isDirectory && !Files.isSymbolicLink(child.toPath()) -> {
          mergeDirectoryInto(child, target)
          if (!child.deleteRecursively()) throw IOException("Could not remove merged directory ${child.path}")
        }
        else -> {
          val backup = uniqueBackupFile(target)
          movePath(target.toPath(), backup.toPath())
          movePath(child.toPath(), target.toPath())
        }
      }
    }
  }

  private fun movePath(source: Path, target: Path) {
    runCatching { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING) }.getOrElse { error ->
      throw IOException("Could not move $source to $target: ${error.message}", error)
    }
  }

  private fun uniqueBackupFile(file: File): File {
    var candidate = File(file.parentFile, "${file.name}.pnix-backup")
    var index = 2
    while (candidate.exists()) {
      candidate = File(file.parentFile, "${file.name}.pnix-backup-$index")
      index++
    }
    return candidate
  }

  companion object {
    private val ACTIONABLE =
      setOf(
        HealthCheckId.USRMERGE_LINKS,
        HealthCheckId.RESOLVER,
        HealthCheckId.HOSTS,
        HealthCheckId.APT_SOURCES,
        HealthCheckId.BRIDGE_HELPERS,
        HealthCheckId.BRIDGE_TOKEN,
        HealthCheckId.EXEC_PERMISSIONS,
        HealthCheckId.LINK2SYMLINK_DIR,
      )
  }
}
