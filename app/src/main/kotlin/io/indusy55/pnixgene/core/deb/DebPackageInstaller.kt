package io.indusy55.pnixgene.core.deb

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.core.runtime.ProotCommandBuilder
import io.indusy55.pnixgene.runtime.PnixRuntime
import io.indusy55.pnixgene.runtime.StartOutcome
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ImportedDeb(
  val file: File,
  val displayName: String,
  val sizeBytes: Long,
)

/** Pure .deb validation and install-command helpers, kept testable without Android runtime. */
object DebPackageFormat {
  val AR_MAGIC: ByteArray = "!<arch>\n".toByteArray(Charsets.US_ASCII)
  const val MAX_IMPORT_BYTES: Long = 2L * 1024 * 1024 * 1024

  fun hasDebHeader(header: ByteArray): Boolean =
    header.size >= AR_MAGIC.size &&
      AR_MAGIC.indices.all { header[it] == AR_MAGIC[it] }

  fun sanitizeFileName(raw: String?): String {
    val base = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\').trim()
    val withoutSuffix = base.removeSuffix(".deb").removeSuffix(".DEB")
    val cleaned = withoutSuffix.replace(Regex("[^A-Za-z0-9._+-]"), "_").trim('_').take(96)
    return "${cleaned.ifEmpty { "package" }}.deb"
  }

  fun guestPathFor(installName: String): String = "/root/.pnix/import/$installName"

  /**
   * Installs a local Debian package and resolves its repository dependencies. APT handles the
   * local .deb path and noninteractive dpkg options keep configuration files without prompting.
   */
  fun installScript(guestDebPath: String): String =
    """
    set -o pipefail
    export DEBIAN_FRONTEND=noninteractive
    export DEBCONF_NONINTERACTIVE_SEEN=true
    dpkg --configure -a || true
    apt-get -o Acquire::http::Timeout=20 -o Acquire::https::Timeout=20 -o Acquire::Retries=2 update || true
    apt-get -o Acquire::http::Timeout=20 -o Acquire::https::Timeout=20 -o Acquire::Retries=2 \
      -o Dpkg::Options::=--force-confold \
      install -y --no-install-recommends ${ProotCommandBuilder.shellQuote(guestDebPath)}
    status=${'$'}?
    dpkg --configure -a || true
    exit ${'$'}status
    """
      .trimIndent()
}

class DebPackageInstaller(
  private val context: Context,
  private val runtime: PnixRuntime,
) {
  private val importDir = File(context.cacheDir, "deb-import")

  /** Copies a content/file URI into app-private cache and verifies the ar archive signature. */
  suspend fun import(uri: Uri): Result<ImportedDeb> = withContext(Dispatchers.IO) {
    runCatching {
      importDir.mkdirs()
      val displayName = queryDisplayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "package.deb"
      val target = File(importDir, "${System.currentTimeMillis()}-${DebPackageFormat.sanitizeFileName(displayName)}")
      val input = openInput(uri) ?: error("Cannot open the selected package")
      val size = input.use { source ->
        target.outputStream().use { output ->
          val buffer = ByteArray(64 * 1024)
          var total = 0L
          while (true) {
            val read = source.read(buffer)
            if (read < 0) break
            total += read
            if (total > DebPackageFormat.MAX_IMPORT_BYTES) {
              error("Package is larger than the 2 GiB import limit")
            }
            output.write(buffer, 0, read)
          }
          total
        }
      }
      try {
        val header = ByteArray(8)
        val read = FileInputStream(target).use { stream -> stream.read(header) }
        if (read < 8 || !DebPackageFormat.hasDebHeader(header)) {
          error("Not a Debian package: missing ar archive header (!<arch>)")
        }
        ImportedDeb(file = target, displayName = displayName, sizeBytes = size)
      } catch (error: Throwable) {
        target.delete()
        throw error
      }
    }
  }

  /**
   * Copies [deb] into the environment rootfs and starts the noninteractive APT install task.
   * The imported cache file is deleted when the task exits.
   */
  fun install(
    environment: PnixEnvironment,
    deb: ImportedDeb,
    onLine: (String) -> Unit,
    onExit: (Int) -> Unit,
  ): StartOutcome {
    val installName = "${System.currentTimeMillis()}-${DebPackageFormat.sanitizeFileName(deb.displayName)}"
    val guestRel = ".pnix/import/$installName"
    val hostTarget = File(environment.rootfsPath, "root/$guestRel")
    try {
      hostTarget.parentFile?.mkdirs()
      deb.file.copyTo(hostTarget, overwrite = true)
    } catch (error: Throwable) {
      return StartOutcome.Failed(
        io.indusy55.pnixgene.core.model.LaunchError(
          io.indusy55.pnixgene.core.model.LaunchErrorCode.PROCESS_START_FAILED,
          error.message ?: error.javaClass.simpleName,
        ),
      )
    }
    val outcome =
      runtime.startProcess(
        envId = environment.id,
        rootfsPath = environment.rootfsPath,
        argv = listOf("/bin/bash", "-lc", DebPackageFormat.installScript(DebPackageFormat.guestPathFor(installName))),
        workDir = ProotCommandBuilder.DEFAULT_WORKDIR,
        guestEnv =
          ProotCommandBuilder.guestEnvironment(
            endpoint = null,
            extra = mapOf("DEBIAN_FRONTEND" to "noninteractive"),
          ),
        onLine = onLine,
        onExit = { code ->
          runCatching { hostTarget.delete() }
          onExit(code)
        },
      )
    if (outcome !is StartOutcome.Started) {
      runCatching { hostTarget.delete() }
    }
    return outcome
  }

  fun discard(deb: ImportedDeb?) {
    deb?.file?.let { runCatching { it.delete() } }
  }

  private fun openInput(uri: Uri): InputStream? {
    return if (uri.scheme == "file") {
      uri.path?.let { path -> runCatching { FileInputStream(path) }.getOrNull() }
    } else {
      runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
    }
  }

  private fun queryDisplayName(uri: Uri): String? {
    if (uri.scheme == "content") {
      runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
          if (cursor.moveToFirst()) {
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) return cursor.getString(index)
          }
        }
      }
    }
    return uri.lastPathSegment?.substringAfterLast('/')
  }
}
