package io.indusy55.pnixgene.core.doctor

import io.indusy55.pnixgene.core.environment.BootstrapConfig
import io.indusy55.pnixgene.core.environment.RootfsBootstrap
import io.indusy55.pnixgene.core.model.HealthCheckId
import io.indusy55.pnixgene.core.model.HealthFinding
import io.indusy55.pnixgene.core.model.HealthReport
import io.indusy55.pnixgene.core.model.HealthSeverity
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DoctorRepairTest {
  @get:Rule val temp = TemporaryFolder()

  private val token = "0123456789abcdef0123456789abcdef"

  private fun createHealthyRootfs(name: String = "rootfs"): File {
    val root = temp.newFolder(name)
    listOf("usr/bin", "usr/lib", "usr/sbin", "var/lib/dpkg").forEach { File(root, it).mkdirs() }
    writeExecutable(File(root, "usr/bin/sh"), "#!/bin/sh\n")
    writeExecutable(File(root, "usr/bin/env"), "#!/bin/sh\n")
    writeExecutable(File(root, "usr/bin/dpkg"), "#!/bin/sh\n")
    writeExecutable(File(root, "usr/bin/apt-get"), "#!/bin/sh\n")
    File(root, "etc").mkdirs()
    File(root, "etc/os-release").writeText(
      "PRETTY_NAME=\"Debian GNU/Linux 13 (trixie)\"\nID=debian\nVERSION_ID=\"13\"\nVERSION_CODENAME=trixie\n",
    )
    File(root, "var/lib/dpkg/status").writeText("Package: base-files\nStatus: install ok installed\n")
    Files.createSymbolicLink(File(root, "bin").toPath(), Paths.get("usr/bin"))
    Files.createSymbolicLink(File(root, "lib").toPath(), Paths.get("usr/lib"))
    Files.createSymbolicLink(File(root, "sbin").toPath(), Paths.get("usr/sbin"))
    RootfsBootstrap(root, BootstrapConfig(bridgeToken = token)).applyAll()
    return root
  }

  private fun writeExecutable(file: File, content: String) {
    file.parentFile.mkdirs()
    file.writeText(content)
    file.setExecutable(true, false)
  }

  private fun binaryFile(name: String): File =
    temp.newFile(name).apply {
      writeText("binary")
      setExecutable(true, false)
    }

  private fun EnvironmentDoctor.doctor(): HealthReport = inspect()

  private fun reportFor(
    root: File,
    expectedToken: String = token,
    proot: File? = binaryFile("proot-${System.nanoTime()}"),
    loader: File? = binaryFile("loader-${System.nanoTime()}"),
  ): HealthReport =
    EnvironmentDoctor(
      rootfsDir = root,
      expectedBridgeToken = expectedToken,
      prootBinary = proot,
      loaderBinary = loader,
    ).inspect()

  private fun HealthReport.finding(id: HealthCheckId): HealthFinding = checks.first { it.id == id }

  @Test
  fun healthyRootfsScoresPerfectAndHasNoRepairableFindings() {
    val root = createHealthyRootfs()
    val report = reportFor(root)
    assertTrue("unexpected problems: ${report.checks}", report.checks.none { it.severity == HealthSeverity.WARN || it.severity == HealthSeverity.ERROR })
    assertEquals(100, report.score)
    assertEquals(0, report.repairableCount)
    assertEquals(HealthSeverity.INFO, report.finding(HealthCheckId.XWAYLAND).severity)
    assertEquals(HealthSeverity.INFO, report.finding(HealthCheckId.AUDIO_PACKAGES).severity)
    assertEquals(HealthSeverity.OK, report.finding(HealthCheckId.OS_RELEASE).severity)
    assertTrue(report.finding(HealthCheckId.OS_RELEASE).arg!!.contains("Debian GNU/Linux 13"))
  }

  @Test
  fun doctorDetectsBreakageAndRepairerRestoresBridgeNetworkAndUsrMerge() {
    val root = createHealthyRootfs("broken-rootfs")
    // Break network, apt, helpers, token, l2s, permissions and usr-merge.
    File(root, "etc/resolv.conf").delete()
    File(root, "etc/hosts").writeText("")
    File(root, "etc/apt/sources.list.d/debian.sources").writeText("Types: deb\nURIs: http://example.invalid\nSuites: bookworm\n")
    File(root, "usr/local/bin/xdg-open").delete()
    File(root, "etc/pnix/bridge.token").writeText("out-of-sync")
    File(root, ".l2s").deleteRecursively()
    File(root, "usr/bin/dpkg").setExecutable(false, false)
    File(root, "bin").delete()
    File(root, "bin").mkdirs()
    File(root, "bin/extra-tool").writeText("extra")
    File(root, "var/lib/dpkg/status").writeText(
      "Package: base-files\nStatus: install ok installed\n\nPackage: broken\nStatus: install reinstreq half-configured\n",
    )

    val report = reportFor(root)
    assertEquals(HealthSeverity.WARN, report.finding(HealthCheckId.USRMERGE_LINKS).severity)
    assertTrue(report.finding(HealthCheckId.USRMERGE_LINKS).repairable)
    assertEquals(HealthSeverity.WARN, report.finding(HealthCheckId.RESOLVER).severity)
    assertEquals(HealthSeverity.WARN, report.finding(HealthCheckId.HOSTS).severity)
    assertEquals(HealthSeverity.WARN, report.finding(HealthCheckId.APT_SOURCES).severity)
    assertEquals(HealthSeverity.ERROR, report.finding(HealthCheckId.BRIDGE_HELPERS).severity)
    assertTrue(report.finding(HealthCheckId.BRIDGE_HELPERS).arg!!.contains("xdg-open"))
    assertEquals(HealthSeverity.ERROR, report.finding(HealthCheckId.BRIDGE_TOKEN).severity)
    assertEquals(HealthSeverity.ERROR, report.finding(HealthCheckId.EXEC_PERMISSIONS).severity)
    assertTrue(report.finding(HealthCheckId.EXEC_PERMISSIONS).arg!!.contains("/usr/bin/dpkg"))
    assertEquals(HealthSeverity.WARN, report.finding(HealthCheckId.LINK2SYMLINK_DIR).severity)
    assertEquals(HealthSeverity.WARN, report.finding(HealthCheckId.DPKG_STATE).severity)
    assertEquals("1", report.finding(HealthCheckId.DPKG_STATE).arg)
    assertFalse(report.finding(HealthCheckId.DPKG_STATE).repairable)
    assertTrue(report.score < 100)
    assertTrue(report.repairableCount >= 7)

    val outcome =
      EnvironmentRepairer(
        rootfsDir = root,
        expectedBridgeToken = token,
        dnsServers = listOf("9.9.9.9"),
      ).repairAll(report)
    assertTrue("repairs failed: ${outcome.failed}", outcome.failed.isEmpty())
    assertTrue(HealthCheckId.USRMERGE_LINKS in outcome.repaired)
    assertTrue(HealthCheckId.RESOLVER in outcome.repaired)
    assertTrue(HealthCheckId.BRIDGE_HELPERS in outcome.repaired)
    assertFalse(HealthCheckId.DPKG_STATE in outcome.repaired)

    assertTrue(File(root, "etc/resolv.conf").readText().contains("nameserver 9.9.9.9"))
    assertTrue(File(root, "etc/hosts").readText().contains("127.0.0.1 localhost"))
    assertTrue(File(root, "etc/apt/sources.list.d/debian.sources").readText().contains("trixie"))
    assertTrue(File(root, "etc/apt/apt.conf.d/99pnix-sandbox").readText().contains("APT::Sandbox::User \"root\""))
    assertTrue(File(root, "usr/local/bin/xdg-open").canExecute())
    assertEquals(token, File(root, "etc/pnix/bridge.token").readText().trim())
    assertTrue(File(root, ".l2s").isDirectory)
    assertTrue(File(root, "usr/bin/dpkg").canExecute())
    assertTrue("bin must become a symlink to usr/bin", Files.isSymbolicLink(File(root, "bin").toPath()))
    assertEquals("usr/bin", Files.readSymbolicLink(File(root, "bin").toPath()).toString())
    assertEquals("extra", File(root, "usr/bin/extra-tool").readText())

    // dpkg repair is executed through PnixRoot, not the filesystem-only repairer.
    File(root, "var/lib/dpkg/status").writeText("Package: base-files\nStatus: install ok installed\n")
    val repairedReport = reportFor(root)
    assertTrue("remaining issues: ${repairedReport.checks.filter { it.severity >= HealthSeverity.WARN }}", repairedReport.checks.none { it.severity == HealthSeverity.WARN || it.severity == HealthSeverity.ERROR })
    assertEquals(100, repairedReport.score)
  }

  @Test
  fun usrMergeRepairKeepsBackupOfConflictingFiles() {
    val root = temp.newFolder("conflict-rootfs")
    File(root, "usr/bin").mkdirs()
    File(root, "usr/bin/tool").writeText("old")
    File(root, "bin").mkdirs()
    File(root, "bin/tool").writeText("new")
    val outcome = EnvironmentRepairer(root, token).repair(setOf(HealthCheckId.USRMERGE_LINKS))
    assertTrue(outcome.failed.isEmpty())
    assertEquals(listOf(HealthCheckId.USRMERGE_LINKS), outcome.repaired)
    assertEquals("new", File(root, "usr/bin/tool").readText())
    assertEquals("old", File(root, "usr/bin/tool.pnix-backup").readText())
    assertTrue(Files.isSymbolicLink(File(root, "bin").toPath()))
  }

  @Test
  fun doctorReportsTokenMismatchMissingRuntimeAndBadIdentity() {
    val root = createHealthyRootfs("identity-rootfs")
    File(root, "etc/os-release").writeText("ID=ubuntu\nVERSION_ID=\"24.04\"\n")
    File(root, "usr/bin/apt-get").delete()
    val brokenProot = temp.newFile("not-executable-proot").apply { writeText("x"); setExecutable(false, false) }
    val report = reportFor(root, expectedToken = "another-token-0123456789abcdef", proot = brokenProot, loader = null)

    assertEquals(HealthSeverity.ERROR, report.finding(HealthCheckId.OS_RELEASE).severity)
    assertFalse(report.finding(HealthCheckId.OS_RELEASE).repairable)
    assertEquals(HealthSeverity.ERROR, report.finding(HealthCheckId.CRITICAL_FILES).severity)
    assertTrue(report.finding(HealthCheckId.CRITICAL_FILES).arg!!.contains("usr/bin/apt-get"))
    assertEquals(HealthSeverity.ERROR, report.finding(HealthCheckId.BRIDGE_TOKEN).severity)
    assertTrue(report.finding(HealthCheckId.BRIDGE_TOKEN).repairable)
    assertEquals(HealthSeverity.ERROR, report.finding(HealthCheckId.PROOT_RUNTIME).severity)
    assertFalse(report.finding(HealthCheckId.PROOT_RUNTIME).repairable)
    assertTrue(report.finding(HealthCheckId.PROOT_RUNTIME).arg!!.contains("not-executable-proot"))
  }
}
