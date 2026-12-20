package io.indusy55.pnixgene.core.environment

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermission
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream

/**
 * Streams LXC `rootfs.tar.xz` images into app-private storage.
 *
 * Security and Android-specific behavior:
 * - Rejects entries whose canonical path escapes the destination (zip-slip).
 * - Skips device nodes and FIFOs; PnixRoot binds Android's `/dev` instead.
 * - Rewrites absolute guest symlink targets to host-relative targets so Java/Android tooling
 *   cannot follow a rootfs symlink into the Android host filesystem. The guest-visible target is
 *   unchanged when resolved through PnixRoot.
 * - Resolves hard links (including forward references) inside the destination and falls back to
 *   copying only if the filesystem refuses `link(2)`.
 * - Keeps root-owned files owner-writable because PRoot fake-root does not grant DAC overrides.
 */
class RootfsExtractor {
  fun extract(
    archive: File,
    destDir: File,
    stripComponents: Int = 0,
    onProgress: (entriesExtracted: Int, bytesExtracted: Long) -> Unit = { _, _ -> },
  ) {
    destDir.mkdirs()
    val canonicalDest = destDir.canonicalFile
    var entries = 0
    var extractedBytes = 0L
    val deferredHardLinks = mutableListOf<Pair<File, File>>()

    FileInputStream(archive).use { fileInput ->
      BufferedInputStream(fileInput, 128 * 1024).use { buffered ->
        XZInputStream(buffered).use { xz ->
          TarArchiveInputStream(xz).use { tar ->
            val buffer = ByteArray(64 * 1024)
            var entry: TarArchiveEntry? = tar.nextEntry
            while (entry != null) {
              val relativeName = normalizeEntryName(entry.name, stripComponents)
              if (relativeName == null) {
                entry = tar.nextEntry
                continue
              }
              val outFile = safeChild(canonicalDest, relativeName)

              when {
                entry.isDirectory -> {
                  outFile.mkdirs()
                  applyPermissions(outFile, entry.mode, isDirectory = true)
                }
                entry.isSymbolicLink -> {
                  outFile.parentFile?.mkdirs()
                  if (outFile.exists() || Files.isSymbolicLink(outFile.toPath())) outFile.delete()
                  val rawTarget = entry.linkName ?: ""
                  if (rawTarget.isEmpty()) {
                    throw IOException("Symlink without target: ${entry.name}")
                  }
                  val target = relativeSymlinkTarget(relativeName, rawTarget)
                  Files.createSymbolicLink(outFile.toPath(), Paths.get(target))
                }
                entry.isLink -> {
                  val linkNameRaw = entry.linkName ?: ""
                  val linkRelative = normalizeEntryName(linkNameRaw, stripComponents)
                  if (linkRelative == null) {
                    throw IOException("Hard link with invalid target: ${entry.name} -> $linkNameRaw")
                  }
                  val linkTarget = safeChild(canonicalDest, linkRelative)
                  outFile.parentFile?.mkdirs()
                  deferredHardLinks.add(outFile to linkTarget)
                }
                entry.isCharacterDevice || entry.isBlockDevice || entry.isFIFO -> {
                  // Device nodes cannot be created from an unprivileged Android app.
                  // PnixRoot binds /dev, /proc and /sys from the host.
                }
                else -> {
                  outFile.parentFile?.mkdirs()
                  if (outFile.exists() && outFile.isDirectory) outFile.deleteRecursively()
                  FileOutputStream(outFile).use { output ->
                    var read: Int
                    while (true) {
                      read = tar.read(buffer)
                      if (read < 0) break
                      output.write(buffer, 0, read)
                      extractedBytes += read
                    }
                  }
                  applyPermissions(outFile, entry.mode, isDirectory = false)
                }
              }

              entries++
              if (entries % 100 == 0) onProgress(entries, extractedBytes)
              entry = tar.nextEntry
            }
          }
        }
      }
    }

    resolveHardLinks(deferredHardLinks)
    onProgress(entries, extractedBytes)
  }

  private fun resolveHardLinks(links: MutableList<Pair<File, File>>) {
    var pending = links
    while (pending.isNotEmpty()) {
      val unresolved = mutableListOf<Pair<File, File>>()
      var progressed = false
      for ((link, target) in pending) {
        if (!target.isFile) {
          unresolved.add(link to target)
          continue
        }
        link.parentFile?.mkdirs()
        if (link.exists()) link.delete()
        try {
          Files.createLink(link.toPath(), target.toPath())
        } catch (_: Exception) {
          target.copyTo(link, overwrite = true)
        }
        progressed = true
      }
      if (!progressed) {
        val missing = unresolved.joinToString { it.second.path }
        throw IOException("Hard link targets missing after extraction: $missing")
      }
      pending = unresolved
    }
  }

  private fun normalizeEntryName(rawName: String, stripComponents: Int): String? {
    var name = rawName.replace('\\', '/')
    while (name.startsWith("./")) name = name.substring(2)
    name = name.trimStart('/')
    if (name.isEmpty() || name == ".") return null
    val parts = name.split('/').filter { it.isNotEmpty() }
    val stripped = if (stripComponents > 0) parts.drop(stripComponents) else parts
    if (stripped.isEmpty()) return null
    if (stripped.any { it == ".." }) {
      throw SecurityException("Archive entry escapes destination: $rawName")
    }
    return stripped.joinToString("/")
  }

  private fun safeChild(canonicalDest: File, relative: String): File {
    val outFile = File(canonicalDest, relative).canonicalFile
    val destPath = canonicalDest.path
    if (outFile.path != destPath && !outFile.path.startsWith(destPath + File.separator)) {
      throw SecurityException("Archive entry escapes destination: $relative")
    }
    return outFile
  }

  /**
   * Converts an absolute guest symlink target (for example `/usr/bin/foo`) into a path relative
   * to the symlink parent. Within the guest both spellings resolve to the same file; on the host
   * only the relative spelling stays inside the rootfs directory.
   */
  internal fun relativeSymlinkTarget(entryRelativeName: String, rawTarget: String): String {
    if (!rawTarget.startsWith("/")) return rawTarget
    val targetSegments = mutableListOf<String>()
    for (segment in rawTarget.split('/')) {
      when (segment) {
        "", "." -> Unit
        ".." -> if (targetSegments.isNotEmpty()) targetSegments.removeAt(targetSegments.lastIndex)
        else -> targetSegments.add(segment)
      }
    }
    val parentPath = Paths.get(entryRelativeName).parent ?: Paths.get("")
    val targetPath: Path = Paths.get(targetSegments.joinToString("/"))
    val relative = parentPath.relativize(targetPath).toString()
    return if (relative.isEmpty()) "." else relative
  }

  private fun applyPermissions(file: File, mode: Int, isDirectory: Boolean) {
    val anyExec = (mode and 0b001_001_001) != 0
    file.setReadable(true, false)
    file.setWritable(true, true)
    if (isDirectory) {
      file.setExecutable(true, false)
    } else {
      file.setExecutable(anyExec, false)
    }
    // Keep POSIX permissions when the underlying filesystem supports them.
    runCatching {
      val perms = mutableSetOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
      if (isDirectory || anyExec) perms.add(PosixFilePermission.OWNER_EXECUTE)
      if (isDirectory) perms.add(PosixFilePermission.GROUP_EXECUTE)
      if (isDirectory || anyExec) perms.add(PosixFilePermission.OTHERS_EXECUTE)
      Files.setPosixFilePermissions(file.toPath(), perms)
    }
  }
}
