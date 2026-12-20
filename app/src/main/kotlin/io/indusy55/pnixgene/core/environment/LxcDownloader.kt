package io.indusy55.pnixgene.core.environment

import io.indusy55.pnixgene.core.model.InstallErrorCode
import io.indusy55.pnixgene.core.model.InstallException
import io.indusy55.pnixgene.core.model.LxcImage
import io.indusy55.pnixgene.core.model.PnixVersions
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class DownloadResponse(
  val statusCode: Int,
  val contentLength: Long,
  val body: InputStream,
)

fun interface HttpTransport {
  fun open(url: String, rangeStart: Long?): DownloadResponse
}

/** HttpURLConnection transport tuned for large immutable LXC image downloads. */
class UrlConnectionTransport : HttpTransport {
  override fun open(url: String, rangeStart: Long?): DownloadResponse {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 20_000
    connection.readTimeout = 30_000
    connection.instanceFollowRedirects = true
    connection.requestMethod = "GET"
    connection.setRequestProperty("User-Agent", "Pnixgene/${PnixVersions.APP_VERSION} (Android; LXC rootfs)")
    connection.setRequestProperty("Accept", "application/x-xz, application/octet-stream;q=0.9, */*;q=0.1")
    connection.setRequestProperty("Accept-Encoding", "identity")
    if (rangeStart != null) {
      connection.setRequestProperty("Range", "bytes=$rangeStart-")
    }
    val status = connection.responseCode
    val rawBody =
      if (status in 200..299) {
        connection.inputStream
      } else {
        connection.errorStream ?: ByteArrayInputStream(ByteArray(0))
      }
    val body =
      object : FilterInputStream(rawBody) {
        override fun close() {
          try {
            super.close()
          } finally {
            connection.disconnect()
          }
        }
      }
    return DownloadResponse(statusCode = status, contentLength = connection.contentLengthLong, body = body)
  }
}

object Sha256Hasher {
  fun hash(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    FileInputStream(file).use { input ->
      val buffer = ByteArray(64 * 1024)
      while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
      }
    }
    return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
  }
}

data class DownloadOutcome(
  val file: File,
  val cached: Boolean,
  val bytesDownloaded: Long,
)

/**
 * Resumable downloader for LXC image tarballs. Partial data is kept as `<file>.part` across
 * network failures and cancelled installs so the next attempt continues with an HTTP Range request.
 */
class LxcDownloader(
  private val transport: HttpTransport = UrlConnectionTransport(),
  private val hasher: (File) -> String = { file -> Sha256Hasher.hash(file) },
  private val bufferSize: Int = 64 * 1024,
) {
  suspend fun download(
    image: LxcImage,
    destination: File,
    onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
  ): DownloadOutcome {
    destination.parentFile?.mkdirs()
    if (destination.isFile) {
      if (hasher(destination).equals(image.sha256, ignoreCase = true)) {
        onProgress(image.sizeBytes, image.sizeBytes)
        return DownloadOutcome(destination, cached = true, bytesDownloaded = image.sizeBytes)
      }
      destination.delete()
    }

    val part = File(destination.path + ".part")
    if (part.isFile && image.sizeBytes > 0 && part.length() > image.sizeBytes) {
      part.delete()
    }
    var existing = if (part.isFile) part.length() else 0L
    if (existing > 0 && image.sizeBytes > 0 && existing == image.sizeBytes) {
      // A previous run completed the transfer but stopped before verification.
      verifyAndPromote(part, destination, image)
      onProgress(image.sizeBytes, image.sizeBytes)
      return DownloadOutcome(destination, cached = false, bytesDownloaded = image.sizeBytes)
    }

    var lastFailure: Exception? = null
    var attempt = 0
    while (attempt < 2) {
      attempt++
      var response: DownloadResponse? = null
      try {
        val requestedRange = existing.takeIf { it > 0 }
        response = transport.open(image.url, requestedRange)
        val status = response.statusCode
        if (status == 416 && existing > 0) {
          // Server thinks the range is already complete; restart cleanly.
          part.delete()
          existing = 0L
          continue
        }
        if (status != 200 && status != 206) {
          throw InstallException(InstallErrorCode.HTTP, "HTTP $status")
        }
        val append = status == 206 && existing > 0
        if (!append) existing = 0L

        val total =
          when {
            append && response.contentLength > 0 -> existing + response.contentLength
            image.sizeBytes > 0 -> image.sizeBytes
            response.contentLength > 0 -> response.contentLength
            else -> -1L
          }
        onProgress(existing, total)

        RandomAccessFile(part, "rw").use { out ->
          out.setLength(existing)
          out.seek(existing)
          response.body.use { input ->
            val buffer = ByteArray(bufferSize)
            var downloaded = existing
            var lastReported = downloaded
            while (true) {
              currentCoroutineContext().ensureActive()
              val read = input.read(buffer)
              if (read < 0) break
              out.write(buffer, 0, read)
              downloaded += read
              if (downloaded - lastReported >= 256 * 1024 || downloaded == total) {
                onProgress(downloaded, total)
                lastReported = downloaded
              }
            }
            onProgress(downloaded, total)
          }
        }
        verifyAndPromote(part, destination, image)
        val size = destination.length()
        return DownloadOutcome(destination, cached = false, bytesDownloaded = size)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (install: InstallException) {
        if (install.code == InstallErrorCode.HTTP && attempt == 1 && existing > 0) {
          part.delete()
          existing = 0L
          lastFailure = install
          continue
        }
        throw install
      } catch (io: IOException) {
        lastFailure = io
        // Keep the partial file for resume.
        throw InstallException(InstallErrorCode.NETWORK, io.message, io)
      } finally {
        runCatching { response?.body?.close() }
      }
    }
    throw InstallException(InstallErrorCode.NETWORK, lastFailure?.message, lastFailure)
  }

  private fun verifyAndPromote(part: File, destination: File, image: LxcImage) {
    if (!part.isFile) {
      throw InstallException(InstallErrorCode.IO, "download file missing")
    }
    if (image.sizeBytes > 0 && part.length() != image.sizeBytes) {
      val actual = part.length()
      part.delete()
      throw InstallException(
        InstallErrorCode.CHECKSUM,
        "size mismatch: expected ${image.sizeBytes}, got $actual",
      )
    }
    val digest = hasher(part)
    if (!digest.equals(image.sha256, ignoreCase = true)) {
      part.delete()
      throw InstallException(
        InstallErrorCode.CHECKSUM,
        "sha256 mismatch: expected ${image.sha256}, got $digest",
      )
    }
    if (destination.exists()) destination.delete()
    if (!part.renameTo(destination)) {
      runCatching {
        part.copyTo(destination, overwrite = true)
        part.delete()
      }.getOrElse { error ->
        destination.delete()
        throw InstallException(InstallErrorCode.IO, error.message, error)
      }
    }
  }
}
