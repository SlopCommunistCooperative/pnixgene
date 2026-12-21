package io.indusy55.pnixgene.core.environment

import io.indusy55.pnixgene.core.doctor.EnvironmentDoctor
import io.indusy55.pnixgene.core.model.InstallErrorCode
import io.indusy55.pnixgene.core.model.InstallException
import io.indusy55.pnixgene.core.model.InstallStage
import io.indusy55.pnixgene.core.model.InstallState
import io.indusy55.pnixgene.core.model.LxcDebian13
import io.indusy55.pnixgene.core.model.LxcImage
import io.indusy55.pnixgene.core.model.PnixEnvironment
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.test.runTest
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream

class EnvironmentPipelineTest {
  @get:Rule val temp = TemporaryFolder()

  private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

  @Test
  fun lxcCatalogPinsDebian13ImagesForSupportedAbis() {
    assertEquals(2, LxcDebian13.images.size)
    for (image in LxcDebian13.images) {
      assertTrue(image.url.startsWith("https://images.linuxcontainers.org/images/debian/trixie/"))
      assertTrue(image.url.endsWith("/default/${LxcDebian13.SNAPSHOT}/rootfs.tar.xz"))
      assertEquals(64, image.sha256.length)
      assertTrue(image.sizeBytes > 80_000_000)
    }
    assertEquals("arm64", LxcDebian13.forAbi("arm64-v8a")?.arch)
    assertEquals("amd64", LxcDebian13.forAbi("x86_64")?.arch)
    assertNull(LxcDebian13.forAbi("armeabi-v7a"))
    assertEquals("amd64", LxcDebian13.selectForSupportedAbis(listOf("riscv64", "x86_64", "arm64-v8a"))?.arch)
    assertNull(LxcDebian13.selectForSupportedAbis(listOf("unknown")))
  }

  @Test
  fun environmentStoreRoundTripsAndGeneratesSequentialIds() {
    val store = EnvironmentStore(temp.newFolder("meta"))
    assertEquals("debian-13", store.nextId())
    val first = sampleEnvironment("debian-13", createdAt = 100)
    store.save(first)
    assertEquals("debian-13-2", store.nextId())
    val second = sampleEnvironment("debian-13-2", createdAt = 200, name = "Debian 13 · 2")
    store.save(second)
    assertEquals("debian-13-3", store.nextId())

    assertEquals(first, store.load("debian-13"))
    assertEquals(listOf("debian-13-2", "debian-13"), store.loadAll().map { it.id })
    assertNull(store.load("../escape"))
    store.remove("debian-13")
    assertNull(store.load("debian-13"))
    assertNotNull(store.load("debian-13-2"))
  }

  @Test
  fun downloaderResumesPartialFilesAndVerifiesSha256() = runTest {
    val payload = ByteArray(200_000) { index -> ((index * 31 + 7) % 256).toByte() }
    val image = testImage(payload)
    val transport = RangeTransport(payload)
    val downloader = LxcDownloader(transport)
    val destination = File(temp.root, "downloads/debian.tar.xz")
    destination.parentFile.mkdirs()
    val part = File(destination.path + ".part")
    part.writeBytes(payload.copyOfRange(0, 50_000))

    val progress = mutableListOf<Pair<Long, Long>>()
    val outcome = downloader.download(image, destination) { done, total -> progress.add(done to total) }
    assertEquals(listOf(50_000L), transport.requestedRanges)
    assertFalse(outcome.cached)
    assertEquals(payload.size.toLong(), outcome.bytesDownloaded)
    assertArrayEquals(payload, destination.readBytes())
    assertFalse(part.exists())
    assertTrue(progress.last().first == payload.size.toLong())

    val cached = downloader.download(image, destination)
    assertTrue(cached.cached)
    assertEquals(1, transport.requestedRanges.size)
  }

  @Test
  fun downloaderChecksumMismatchIsReportedAsChecksumCode() = runTest {
    val payload = ByteArray(10_000) { 42 }
    val image = testImage(payload).copy(sha256 = "0".repeat(64))
    val destination = File(temp.root, "corrupt.tar.xz")
    val result = runCatching { LxcDownloader(RangeTransport(payload)).download(image, destination) }
    val failure = result.exceptionOrNull()
    assertTrue(failure is InstallException)
    assertEquals(InstallErrorCode.CHECKSUM, (failure as InstallException).code)
    assertFalse(destination.exists())
    assertFalse(File(destination.path + ".part").exists())
  }

  @Test
  fun downloaderKeepsPartialDataAcrossNetworkFailures() = runTest {
    val payload = ByteArray(20_000) { 7 }
    val image = testImage(payload)
    val destination = File(temp.root, "interrupted.tar.xz")
    val failingTransport = HttpTransport { _, _ ->
      DownloadResponse(200, payload.size.toLong(), FailingInputStream(payload, failAfter = 4096))
    }
    val result = runCatching { LxcDownloader(failingTransport).download(image, destination) }
    val failure = result.exceptionOrNull()
    assertTrue(failure is InstallException)
    assertEquals(InstallErrorCode.NETWORK, (failure as InstallException).code)
    val part = File(destination.path + ".part")
    assertTrue(part.isFile)
    assertTrue(part.length() in 1..4096)

    val resumed = LxcDownloader(RangeTransport(payload)).download(image, destination)
    assertArrayEquals(payload, resumed.file.readBytes())
  }

  @Test
  fun extractorCreatesFilesLinksPermissionsAndRewritesAbsoluteSymlinks() {
    val archive = tarXz(
      listOf(
        TarSpec("./etc/", type = TarConstants.LF_DIR, mode = 493),
        TarSpec("./etc/os-release", content = "ID=debian\n".toByteArray()),
        TarSpec("./usr/", type = TarConstants.LF_DIR, mode = 493),
        TarSpec("./usr/bin/", type = TarConstants.LF_DIR, mode = 493),
        TarSpec("./usr/bin/tool", content = "#!/bin/sh\necho hi\n".toByteArray(), mode = 493),
        TarSpec("./usr/bin/tool-link", type = TarConstants.LF_LINK, linkTarget = "./usr/bin/tool"),
        TarSpec("./abs-link", type = TarConstants.LF_SYMLINK, linkTarget = "/usr/bin/tool"),
        TarSpec("./nested/", type = TarConstants.LF_DIR, mode = 493),
        TarSpec("./nested/rel-link", type = TarConstants.LF_SYMLINK, linkTarget = "../usr/bin/tool"),
        TarSpec("./usr/bin/forward-link", type = TarConstants.LF_LINK, linkTarget = "./usr/bin/later"),
        TarSpec("./usr/bin/later", content = "later".toByteArray(), mode = 420),
        TarSpec("./dev/", type = TarConstants.LF_DIR, mode = 493),
        TarSpec("./dev/null", type = TarConstants.LF_CHR, mode = 438),
      ),
    )
    val archiveFile = temp.newFile("rootfs.tar.xz").apply { writeBytes(archive) }
    val dest = temp.newFolder("rootfs")
    val progress = mutableListOf<Int>()
    RootfsExtractor().extract(archiveFile, dest, onProgress = { entries, _ -> progress.add(entries) })

    val tool = File(dest, "usr/bin/tool")
    assertTrue(tool.isFile)
    assertTrue("executable bit must be preserved", tool.canExecute())
    assertEquals("#!/bin/sh\necho hi\n", tool.readText())
    assertEquals("ID=debian\n", File(dest, "etc/os-release").readText())
    assertEquals("#!/bin/sh\necho hi\n", File(dest, "usr/bin/tool-link").readText())
    assertEquals("later", File(dest, "usr/bin/forward-link").readText())
    assertFalse("device nodes are skipped", File(dest, "dev/null").exists())

    val absLink = File(dest, "abs-link")
    assertTrue(Files.isSymbolicLink(absLink.toPath()))
    assertEquals("usr/bin/tool", Files.readSymbolicLink(absLink.toPath()).toString())
    assertEquals(tool.canonicalPath, absLink.canonicalPath)
    assertEquals("../usr/bin/tool", Files.readSymbolicLink(File(dest, "nested/rel-link").toPath()).toString())
    assertTrue(progress.isNotEmpty())
    assertTrue(progress.last() >= 9)
  }

  @Test
  fun extractorRejectsPathTraversalEntries() {
    val archiveFile = temp.newFile("evil.tar.xz").apply { writeBytes(tarXz(listOf(TarSpec("../escape.txt", content = "x".toByteArray())))) }
    val dest = temp.newFolder("evil-rootfs")
    assertThrows(SecurityException::class.java) { RootfsExtractor().extract(archiveFile, dest) }
    assertFalse(File(temp.root, "escape.txt").exists())
  }

  @Test
  fun bootstrapSanitizesDnsAndInstallsExecutableBridgeHelpers() {
    val rootfs = temp.newFolder("bootstrap-rootfs")
    val token = "0123456789abcdef0123456789abcdef"
    // Debian 13 LXC images ship /etc/resolv.conf as a dangling symlink into /run/systemd.
    File(rootfs, "etc").mkdirs()
    val resolvLink = File(rootfs, "etc/resolv.conf").toPath()
    Files.createSymbolicLink(resolvLink, File("../run/systemd/resolve/stub-resolv.conf").toPath())
    RootfsBootstrap(
      rootfs,
      BootstrapConfig(bridgeToken = token, dnsServers = listOf("1.1.1.1; touch /tmp/pwned", "9.9.9.9", "2001:4860:4860::8888")),
    ).applyAll()

    assertFalse("resolv.conf must be replaced with a regular file", Files.isSymbolicLink(resolvLink))
    val resolv = File(rootfs, "etc/resolv.conf").readText()
    assertTrue(resolv.contains("nameserver 9.9.9.9"))
    assertTrue(resolv.contains("nameserver 2001:4860:4860::8888"))
    assertFalse(resolv.contains("pwned"))
    assertTrue(File(rootfs, "etc/hosts").readText().contains("127.0.0.1 localhost"))
    assertTrue(File(rootfs, "etc/apt/sources.list.d/debian.sources").readText().contains("Suites: trixie trixie-updates"))
    assertFalse(File(rootfs, "etc/apt/sources.list").readText().contains("deb "))
    assertTrue(
      File(rootfs, "etc/apt/apt.conf.d/99pnix-sandbox").readText().contains("APT::Sandbox::User \"root\""),
    )
    assertEquals(token, File(rootfs, "etc/pnix/bridge.token").readText().trim())
    assertTrue(File(rootfs, ".l2s").isDirectory)
    for (helper in RootfsBootstrap.HELPER_NAMES) {
      val file = File(rootfs, "usr/local/bin/$helper")
      assertTrue("$helper missing", file.isFile)
      assertTrue("$helper must be executable", file.canExecute())
      assertFalse("$helper still contains template placeholder", file.readText().contains('§'))
    }
    assertTrue(File(rootfs, "usr/local/bin/xdg-open").readText().contains("pnix-ctl open"))
    val controlScript = File(rootfs, "usr/local/bin/pnix-ctl").readText()
    assertTrue(controlScript.contains("PORT=47615"))
    assertTrue(controlScript.contains("/dev/tcp/127.0.0.1/\$PORT"))
    assertTrue(File(rootfs, "usr/local/bin/pnix-bootstrap-desktop").readText().contains("xwayland"))
    val chromiumFlags = File(rootfs, "etc/chromium.d/pnixgene").readText()
    assertTrue(chromiumFlags.contains("--no-sandbox"))
    assertTrue(chromiumFlags.contains("--disable-dev-shm-usage"))
    assertTrue(chromiumFlags.contains("--touch-events=enabled"))
    assertTrue(chromiumFlags.contains("\$CHROMIUM_FLAGS"))

    assertThrows(IllegalArgumentException::class.java) {
      RootfsBootstrap(temp.newFolder("short-token-root"), BootstrapConfig(bridgeToken = "short")).applyAll()
    }
  }

  @Test
  fun installerEndToEndProducesHealthyDebianEnvironment() = runTest {
    val token = "fedcba9876543210fedcba9876543210"
    val archive = debianRootfsArchive()
    val image = testImage(archive)
    val store = EnvironmentStore(temp.newFolder("installer-meta"))
    val transport = RangeTransport(archive)
    val installer =
      EnvironmentInstaller(
        store = store,
        rootfsBaseDir = temp.newFolder("instances"),
        cacheDir = temp.newFolder("cache"),
        downloader = LxcDownloader(transport),
        clock = { 1_000L },
      )
    val ok = installer.install(image = image, bridgeToken = token)
    assertTrue(ok)
    val completed = installer.state.value as InstallState.Completed
    assertEquals("debian-13", completed.envId)
    assertEquals("Debian 13", completed.envName)

    val environment = store.load("debian-13")!!
    assertEquals("arm64", environment.arch)
    assertEquals(1_000L, environment.createdAt)
    assertTrue(File(environment.rootfsPath, "usr/local/bin/pnix-ctl").canExecute())
    assertTrue(File(environment.rootfsPath, "etc/resolv.conf").readText().contains("nameserver"))

    val proot = temp.newFile("libpnix-proot.so").apply { setExecutable(true) }
    val loader = temp.newFile("libpnix-loader.so").apply { setExecutable(true) }
    val report =
      EnvironmentDoctor(
        rootfsDir = File(environment.rootfsPath),
        expectedBridgeToken = token,
        prootBinary = proot,
        loaderBinary = loader,
      ).inspect()
    assertTrue("unexpected findings: ${report.checks}", report.checks.none { it.severity.name == "ERROR" || it.severity.name == "WARN" })
    assertEquals(100, report.score)
    assertEquals(0, report.repairableCount)

    // A second install uses a suffixed id and name; unsupported ABI is handled by the caller.
    assertEquals("Debian 13 · 2", EnvironmentInstaller.defaultName("debian-13-2"))
    assertEquals("Debian 13", EnvironmentInstaller.defaultName("debian-13"))
  }

  private fun sampleEnvironment(id: String, createdAt: Long, name: String = "Debian 13") =
    PnixEnvironment(
      id = id,
      name = name,
      arch = "arm64",
      rootfsPath = "/tmp/$id",
      imageUrl = "https://example.invalid/image.tar.xz",
      imageSha256 = "a".repeat(64),
      createdAt = createdAt,
      lastLaunchedAt = 150,
      sizeBytes = 1234,
    )

  private fun testImage(payload: ByteArray): LxcImage =
    LxcImage(
      id = "test-debian-13",
      arch = "arm64",
      abi = "arm64-v8a",
      snapshot = "test",
      url = "https://images.example.test/debian/trixie/arm64/default/test/rootfs.tar.xz",
      sha256 = sha256(payload),
      sizeBytes = payload.size.toLong(),
    )

  private fun debianRootfsArchive(): ByteArray {
    val osRelease =
      "PRETTY_NAME=\"Debian GNU/Linux 13 (trixie)\"\nID=debian\nVERSION_ID=\"13\"\nVERSION_CODENAME=trixie\n"
    return tarXz(
      listOf(
        TarSpec("./etc/", type = TarConstants.LF_DIR, mode = 493),
        TarSpec("./etc/os-release", content = osRelease.toByteArray()),
        TarSpec("./usr/", type = TarConstants.LF_DIR, mode = 493),
        TarSpec("./usr/bin/", type = TarConstants.LF_DIR, mode = 493),
        TarSpec("./usr/lib/", type = TarConstants.LF_DIR, mode = 493),
        TarSpec("./usr/sbin/", type = TarConstants.LF_DIR, mode = 493),
        TarSpec("./usr/bin/sh", content = "#!/bin/sh\n".toByteArray(), mode = 493),
        TarSpec("./usr/bin/env", content = "#!/bin/sh\n".toByteArray(), mode = 493),
        TarSpec("./usr/bin/dpkg", content = "#!/bin/sh\n".toByteArray(), mode = 493),
        TarSpec("./usr/bin/apt-get", content = "#!/bin/sh\n".toByteArray(), mode = 493),
        TarSpec("./var/lib/dpkg/status", content = "Package: base-files\nStatus: install ok installed\n".toByteArray()),
        TarSpec("./bin", type = TarConstants.LF_SYMLINK, linkTarget = "usr/bin"),
        TarSpec("./lib", type = TarConstants.LF_SYMLINK, linkTarget = "usr/lib"),
        TarSpec("./sbin", type = TarConstants.LF_SYMLINK, linkTarget = "usr/sbin"),
      ),
    )
  }

  private data class TarSpec(
    val name: String,
    val type: Byte = TarConstants.LF_NORMAL,
    val content: ByteArray = ByteArray(0),
    val mode: Int = 420,
    val linkTarget: String? = null,
  )

  private fun tarXz(specs: List<TarSpec>): ByteArray {
    val out = ByteArrayOutputStream()
    XZOutputStream(out, LZMA2Options()).use { xz ->
      TarArchiveOutputStream(xz).use { tar ->
        tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
        for (spec in specs) {
          val entry = TarArchiveEntry(spec.name, spec.type)
          entry.mode = spec.mode
          if (spec.linkTarget != null) entry.linkName = spec.linkTarget
          if (spec.type == TarConstants.LF_NORMAL) entry.size = spec.content.size.toLong()
          tar.putArchiveEntry(entry)
          if (spec.type == TarConstants.LF_NORMAL) tar.write(spec.content)
          tar.closeArchiveEntry()
        }
        tar.finish()
      }
    }
    return out.toByteArray()
  }

  private class RangeTransport(private val payload: ByteArray) : HttpTransport {
    val requestedRanges = mutableListOf<Long>()
    val urls = mutableListOf<String>()

    override fun open(url: String, rangeStart: Long?): DownloadResponse {
      urls.add(url)
      if (rangeStart != null) requestedRanges.add(rangeStart)
      val start = (rangeStart ?: 0L).toInt().coerceIn(0, payload.size)
      val slice = payload.copyOfRange(start, payload.size)
      return DownloadResponse(
        statusCode = if (rangeStart != null) 206 else 200,
        contentLength = slice.size.toLong(),
        body = ByteArrayInputStream(slice),
      )
    }
  }

  private class FailingInputStream(private val payload: ByteArray, private val failAfter: Int) : InputStream() {
    private var position = 0

    override fun read(): Int {
      if (position >= failAfter) throw IOException("simulated network failure")
      if (position >= payload.size) return -1
      return payload[position++].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
      if (position >= failAfter) throw IOException("simulated network failure")
      if (position >= payload.size) return -1
      val count = minOf(len, failAfter - position, payload.size - position)
      System.arraycopy(payload, position, b, off, count)
      position += count
      return count
    }
  }
}
