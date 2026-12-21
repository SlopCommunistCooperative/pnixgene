package io.indusy55.pnixgene.core.session

import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.desktop.DesktopExec
import io.indusy55.pnixgene.core.desktop.ExecParseResult
import io.indusy55.pnixgene.core.model.LaunchError
import io.indusy55.pnixgene.core.model.LaunchErrorCode
import io.indusy55.pnixgene.core.model.LaunchMode

data class DesktopLaunchCommand(
  val argv: List<String>,
  val workDir: String,
)

object DesktopLaunchPlanner {
  fun plan(entry: DesktopEntry): Result<DesktopLaunchCommand> {
    val expansion =
      DesktopExec.expand(
        execLine = entry.exec,
        entryName = entry.name,
        entryIcon = entry.icon,
        entryPath = entry.sourcePath,
        fileArgs = emptyList(),
      )
    return when (expansion) {
      is ExecParseResult.Success ->
        Result.success(
          DesktopLaunchCommand(
            argv = adaptForPnixRoot(expansion.argv),
            workDir = entry.path?.takeIf { it.startsWith("/") } ?: "/root",
          ),
        )
      is ExecParseResult.Failure ->
        Result.failure(DesktopLaunchException(LaunchError(LaunchErrorCode.EXEC_INVALID, expansion.reason)))
    }
  }

  fun launchError(error: Throwable): LaunchError? = (error as? DesktopLaunchException)?.error

  // PRoot's fake-root user conflicts with Chromium's root/sandbox check on existing environments
  // installed before /etc/chromium.d/pnixgene existed. New environments also receive the drop-in.
  private val CHROMIUM_EXECUTABLES =
    setOf("chromium", "chromium-browser", "google-chrome", "google-chrome-stable", "chrome")

  internal fun adaptForPnixRoot(argv: List<String>): List<String> {
    if (argv.isEmpty()) return argv
    val executable = argv.first().substringAfterLast('/').lowercase()
    if (executable !in CHROMIUM_EXECUTABLES) return argv
    val required =
      buildList {
        if ("--no-sandbox" !in argv) add("--no-sandbox")
        if ("--disable-dev-shm-usage" !in argv) add("--disable-dev-shm-usage")
        if (argv.none { it == "--touch-events=enabled" || it.startsWith("--touch-events=") }) {
          add("--touch-events=enabled")
        }
      }
    if (required.isEmpty()) return argv
    return argv.toMutableList().apply { addAll(1, required) }
  }
}

class DesktopLaunchException(val error: LaunchError) : Exception(error.detail ?: error.code.name)

object WindowSlots {
  const val COUNT = 4

  /** Maps an unbounded launch counter to a 1-based window slot (1..COUNT). */
  fun slotForLaunch(launchCounter: Long): Int {
    val mod = Math.floorMod(launchCounter, COUNT.toLong()).toInt()
    return mod + 1
  }

  fun clamp(slot: Int): Int = Math.floorMod(slot - 1, COUNT) + 1
}

object LaunchIntents {
  const val EXTRA_ENV_ID = "io.indusy55.pnixgene.extra.ENV_ID"
  const val EXTRA_DESKTOP_ID = "io.indusy55.pnixgene.extra.DESKTOP_ID"
  const val EXTRA_SLOT = "io.indusy55.pnixgene.extra.WINDOW_SLOT"
  const val EXTRA_DISPLAY_RESOLUTION = "io.indusy55.pnixgene.extra.DISPLAY_RESOLUTION"
  const val EXTRA_DISPLAY_SCALE = "io.indusy55.pnixgene.extra.DISPLAY_SCALE"
  const val ACTION_LAUNCH_SHORTCUT = "io.indusy55.pnixgene.action.LAUNCH_SHORTCUT"
  const val EXTRA_SHORTCUT_ERROR = "io.indusy55.pnixgene.extra.SHORTCUT_ERROR"
}

object ShortcutIds {
  private const val MAX_ID_LENGTH = 100
  private val safe = Regex("[^a-zA-Z0-9._:-]")

  fun forDesktop(envId: String, desktopId: String): String {
    val raw = "pnix:${envId.sanitize()}:${desktopId.sanitize()}"
    if (raw.length <= MAX_ID_LENGTH) return raw
    val digest =
      java.security.MessageDigest.getInstance("SHA-256")
        .digest(raw.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    return "pnix:${envId.sanitize().take(24)}:${digest.take(64)}"
  }

  private fun String.sanitize(): String = replace(safe, "_")
}

/** Returns the next launch mode target intent kind; kept here for deterministic tests. */
enum class LaunchDestination {
  WORKBENCH,
  NEW_WINDOW,
}

fun destinationFor(mode: LaunchMode): LaunchDestination =
  when (mode) {
    LaunchMode.SINGLE_APP -> LaunchDestination.WORKBENCH
    LaunchMode.MULTI_WINDOW -> LaunchDestination.NEW_WINDOW
  }
