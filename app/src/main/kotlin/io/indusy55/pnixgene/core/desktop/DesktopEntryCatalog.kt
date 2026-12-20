package io.indusy55.pnixgene.core.desktop

import java.io.File
import java.text.Collator
import java.util.Locale

data class DesktopScanResult(
  val entries: List<DesktopEntry>,
  val filesScanned: Int,
)

/**
 * Scans freedesktop.org application directories inside a Debian rootfs. User directories override
 * local directories which override `/usr/share/applications`, matching the Desktop Entry spec.
 */
class DesktopEntryCatalog(private val parser: DesktopEntryParser = DesktopEntryParser()) {
  fun scan(
    rootfsDir: File,
    locale: Locale = Locale.getDefault(),
    includeNoDisplay: Boolean = false,
  ): DesktopScanResult {
    val locales = DesktopEntryParser.localesFor(locale)
    val seenIds = mutableSetOf<String>()
    val entries = mutableListOf<DesktopEntry>()
    var filesScanned = 0

    for (dir in applicationDirectories(rootfsDir)) {
      if (!dir.isDirectory) continue
      val files =
        dir
          .walkTopDown()
          .maxDepth(2)
          .filter { file -> file.isFile && file.name.endsWith(".desktop") }
          .sortedBy { it.absolutePath }
          .toList()
      for (file in files) {
        val id = idFor(dir, file)
        // A higher-priority entry, even a Hidden one, must suppress lower-priority duplicates.
        if (!seenIds.add(id)) continue
        filesScanned++
        val entry = runCatching {
          parser.parse(
            text = file.readText(Charsets.UTF_8),
            id = id,
            sourcePath = file.absolutePath,
            preferredLocales = locales,
          )
        }.getOrNull() ?: continue
        if (entry.noDisplay && !includeNoDisplay) continue
        if (entry.tryExec != null && !binaryExists(rootfsDir, entry.tryExec)) continue
        entries.add(entry)
      }
    }

    val collator =
      Collator.getInstance(locale).apply {
        strength = Collator.PRIMARY
      }
    entries.sortWith { left, right ->
      val byName = collator.compare(left.name, right.name)
      if (byName != 0) byName else left.id.compareTo(right.id)
    }
    return DesktopScanResult(entries = entries, filesScanned = filesScanned)
  }

  private fun applicationDirectories(rootfsDir: File): List<File> {
    val userDirs = mutableListOf<File>()
    File(rootfsDir, "root/.local/share/applications").let { if (it.isDirectory) userDirs.add(it) }
    File(rootfsDir, "home")
      .listFiles()
      ?.filter { it.isDirectory }
      ?.sortedBy { it.name }
      ?.forEach { home ->
        val dir = File(home, ".local/share/applications")
        if (dir.isDirectory) userDirs.add(dir)
      }
    return userDirs +
      listOf(
        File(rootfsDir, "usr/local/share/applications"),
        File(rootfsDir, "usr/share/applications"),
      )
  }

  private fun idFor(appsDir: File, file: File): String {
    val relative = file.relativeTo(appsDir).path.replace(File.separatorChar, '/')
    return relative.removeSuffix(".desktop").replace('/', '-')
  }

  private fun binaryExists(rootfsDir: File, tryExec: String): Boolean {
    if (tryExec.startsWith("/")) {
      val relative = tryExec.trimStart('/')
      val candidate = File(rootfsDir, relative).canonicalFile
      val root = rootfsDir.canonicalFile
      if (!candidate.path.startsWith(root.path + File.separator)) return false
      return candidate.isFile
    }
    if ('/' in tryExec) return false
    return listOf("usr/local/bin", "usr/bin", "bin", "usr/sbin", "sbin").any { dir ->
      File(rootfsDir, "$dir/$tryExec").isFile
    }
  }
}
