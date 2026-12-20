package io.indusy55.pnixgene.core.environment

import io.indusy55.pnixgene.core.model.EnvironmentStatus
import io.indusy55.pnixgene.core.model.PnixEnvironment
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties

/**
 * Small durable metadata store for installed environments. One Properties file per environment
 * lives under [dir]; writes are atomic (temp file + rename).
 */
class EnvironmentStore(private val dir: File) {
  private val idPattern = Regex("^[a-z0-9][a-z0-9-]{0,63}$")

  fun loadAll(): List<PnixEnvironment> {
    val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".properties") } ?: return emptyList()
    return files
      .mapNotNull { file -> runCatching { readFile(file) }.getOrNull() }
      .sortedByDescending { it.createdAt }
  }

  fun load(id: String): PnixEnvironment? {
    val file = fileFor(id) ?: return null
    if (!file.isFile) return null
    return runCatching { readFile(file) }.getOrNull()
  }

  fun save(environment: PnixEnvironment) {
    val file = fileFor(environment.id) ?: error("Invalid environment id: ${environment.id}")
    dir.mkdirs()
    val props = Properties()
    props.setProperty(KEY_ID, environment.id)
    props.setProperty(KEY_NAME, environment.name)
    props.setProperty(KEY_DISTRO, environment.distroId)
    props.setProperty(KEY_RELEASE, environment.releaseName)
    props.setProperty(KEY_ARCH, environment.arch)
    props.setProperty(KEY_ROOTFS, environment.rootfsPath)
    props.setProperty(KEY_IMAGE_URL, environment.imageUrl)
    props.setProperty(KEY_IMAGE_SHA256, environment.imageSha256)
    props.setProperty(KEY_CREATED_AT, environment.createdAt.toString())
    environment.lastLaunchedAt?.let { props.setProperty(KEY_LAST_LAUNCHED, it.toString()) }
    props.setProperty(KEY_SIZE_BYTES, environment.sizeBytes.toString())
    props.setProperty(KEY_STATUS, environment.status.name)

    val tmp = File(dir, "${environment.id}.properties.tmp")
    FileOutputStream(tmp).use { output -> props.store(output, "Pnixgene environment metadata") }
    val target = fileFor(environment.id) ?: error("Invalid environment id")
    if (!tmp.renameTo(target)) {
      tmp.copyTo(target, overwrite = true)
      tmp.delete()
    }
  }

  fun remove(id: String) {
    fileFor(id)?.delete()
  }

  fun nextId(prefix: String = "debian-13"): String {
    val existing = loadAll().mapTo(mutableSetOf()) { it.id }
    if (prefix !in existing) return prefix
    var index = 2
    while ("$prefix-$index" in existing) index++
    return "$prefix-$index"
  }

  private fun fileFor(id: String): File? {
    if (!idPattern.matches(id)) return null
    return File(dir, "$id.properties")
  }

  private fun readFile(file: File): PnixEnvironment? {
    val props = Properties()
    FileInputStream(file).use { input -> props.load(input) }
    val id = props.getProperty(KEY_ID) ?: return null
    val name = props.getProperty(KEY_NAME) ?: return null
    val arch = props.getProperty(KEY_ARCH) ?: return null
    val rootfsPath = props.getProperty(KEY_ROOTFS) ?: return null
    return PnixEnvironment(
      id = id,
      name = name,
      distroId = props.getProperty(KEY_DISTRO, "debian-13"),
      releaseName = props.getProperty(KEY_RELEASE, "trixie"),
      arch = arch,
      rootfsPath = rootfsPath,
      imageUrl = props.getProperty(KEY_IMAGE_URL, ""),
      imageSha256 = props.getProperty(KEY_IMAGE_SHA256, ""),
      createdAt = props.getProperty(KEY_CREATED_AT)?.toLongOrNull() ?: file.lastModified(),
      lastLaunchedAt = props.getProperty(KEY_LAST_LAUNCHED)?.toLongOrNull(),
      sizeBytes = props.getProperty(KEY_SIZE_BYTES)?.toLongOrNull() ?: 0L,
      status =
        runCatching { EnvironmentStatus.valueOf(props.getProperty(KEY_STATUS, "READY")) }
          .getOrDefault(EnvironmentStatus.READY),
    )
  }

  private companion object {
    const val KEY_ID = "id"
    const val KEY_NAME = "name"
    const val KEY_DISTRO = "distro"
    const val KEY_RELEASE = "release"
    const val KEY_ARCH = "arch"
    const val KEY_ROOTFS = "rootfs"
    const val KEY_IMAGE_URL = "imageUrl"
    const val KEY_IMAGE_SHA256 = "imageSha256"
    const val KEY_CREATED_AT = "createdAt"
    const val KEY_LAST_LAUNCHED = "lastLaunchedAt"
    const val KEY_SIZE_BYTES = "sizeBytes"
    const val KEY_STATUS = "status"
  }
}
