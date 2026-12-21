package io.indusy55.pnixgene.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.system.Os
import android.system.OsConstants
import android.util.Log
import android.widget.Toast
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.core.runtime.ProotCommandBuilder
import io.indusy55.pnixgene.core.runtime.ProotInvocation
import io.indusy55.pnixgene.runtime.PnixRuntime
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class TerminalSessionState(
  val envId: String,
  val running: Boolean = true,
  val exitCode: Int? = null,
  val error: String? = null,
  val title: String = "",
  val columns: Int = 80,
  val rows: Int = 24,
  val bellCount: Long = 0,
)

/**
 * One interactive shell backed by Termux's terminal-emulator and terminal-view libraries.
 * [TerminalSession] starts PnixRoot through the Termux JNI PTY layer when the attached
 * [TerminalView] first measures its font cell grid, then handles PTY I/O and emulation.
 */
class ManagedTerminalSession internal constructor(
  context: Context,
  val envId: String,
  val environmentName: String,
  invocation: ProotInvocation,
  transcriptRows: Int = 2000,
) : TerminalSessionClient {
  private val appContext = context.applicationContext
  private val logTag = "PnixTerminal"

  private val _state = MutableStateFlow(TerminalSessionState(envId = envId))
  val state: StateFlow<TerminalSessionState> = _state.asStateFlow()

  @Volatile private var attachedView: WeakReference<TerminalView>? = null

  val session: TerminalSession =
    TerminalSession(
      invocation.argv.first(),
      "/",
      invocation.argv.toTypedArray(),
      invocation.environment.toSortedMap().map { (key, value) -> "$key=$value" }.toTypedArray(),
      transcriptRows,
      this,
    ).also { it.mSessionName = environmentName }

  fun attachView(view: TerminalView?) {
    attachedView = view?.let { WeakReference(it) }
  }

  private fun refreshGrid(changed: TerminalSession, current: TerminalSessionState): TerminalSessionState {
    val emulator = changed.getEmulator()
    return current.copy(
      title = changed.getTitle()?.takeIf { it.isNotBlank() } ?: current.title,
      columns = emulator?.columns ?: current.columns,
      rows = emulator?.rows ?: current.rows,
    )
  }

  override fun onTextChanged(changedSession: TerminalSession) {
    _state.update { current ->
      refreshGrid(changedSession, current).copy(
        running = current.exitCode == null && changedSession.isRunning,
      )
    }
    attachedView?.get()?.onScreenUpdated()
  }

  override fun onTitleChanged(changedSession: TerminalSession) {
    _state.update { current ->
      current.copy(title = changedSession.getTitle()?.takeIf { it.isNotBlank() } ?: current.title)
    }
  }

  override fun onSessionFinished(finishedSession: TerminalSession) {
    _state.update { current ->
      refreshGrid(finishedSession, current).copy(
        running = false,
        exitCode = finishedSession.getExitStatus(),
      )
    }
    attachedView?.get()?.onScreenUpdated()
  }

  override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
    runCatching {
      val clipboard = appContext.getSystemService(ClipboardManager::class.java)
      clipboard?.setPrimaryClip(ClipData.newPlainText(appContext.getString(R.string.app_name), text))
      Toast.makeText(appContext, R.string.terminal_screen_copied, Toast.LENGTH_SHORT).show()
    }
  }

  override fun onPasteTextFromClipboard(session: TerminalSession?) {
    if (session == null) return
    val clipboard = appContext.getSystemService(ClipboardManager::class.java) ?: return
    val text =
      clipboard.primaryClip
        ?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)
        ?.coerceToText(appContext)
        ?.toString()
        .orEmpty()
    if (text.isEmpty()) return
    val emulator = session.getEmulator()
    if (emulator != null) {
      emulator.paste(text)
    } else {
      session.write(text.toByteArray(Charsets.UTF_8), 0, text.toByteArray(Charsets.UTF_8).size)
    }
  }

  override fun onBell(session: TerminalSession) {
    _state.update { it.copy(bellCount = it.bellCount + 1) }
  }

  override fun onColorsChanged(session: TerminalSession) {
    attachedView?.get()?.invalidate()
  }

  override fun onTerminalCursorStateChange(state: Boolean) = Unit

  override fun setTerminalShellPid(session: TerminalSession, pid: Int) {
    _state.update { it.copy(running = pid > 0) }
  }

  override fun getTerminalCursorStyle(): Int = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE

  override fun logError(tag: String, message: String) {
    Log.e(tag, message)
  }

  override fun logWarn(tag: String, message: String) {
    Log.w(tag, message)
  }

  override fun logInfo(tag: String, message: String) {
    Log.i(tag, message)
  }

  override fun logDebug(tag: String, message: String) {
    Log.d(tag, message)
  }

  override fun logVerbose(tag: String, message: String) {
    Log.v(tag, message)
  }

  override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) {
    Log.e(tag, message, e)
  }

  override fun logStackTrace(tag: String, e: Exception) {
    Log.e(tag, "Terminal error", e)
  }

  override fun hasLogLevelDebug(): Boolean = Log.isLoggable(logTag, Log.DEBUG)

  override fun hasLogLevelVerbose(): Boolean = Log.isLoggable(logTag, Log.VERBOSE)

  /** Kills the PTY session process group and releases Termux's reader/writer threads. */
  fun close() {
    attachView(null)
    val pid = session.getPid()
    if (pid > 0 && session.isRunning) {
      runCatching { Os.kill(-pid, OsConstants.SIGHUP) }
      runCatching { Os.kill(-pid, OsConstants.SIGKILL) }
    }
    runCatching { session.finishIfRunning() }
  }
}

/**
 * App-scoped terminal session registry. A [ManagedTerminalSession] keeps its shell alive across
 * navigation while each environment gets at most one Termux emulator session.
 */
class TerminalSessionManager(private val context: Context, private val runtime: PnixRuntime) {
  private val lock = Any()
  private val sessions = LinkedHashMap<String, ManagedTerminalSession>()

  fun existing(envId: String): ManagedTerminalSession? = synchronized(lock) { sessions[envId] }

  fun ensureSession(environment: PnixEnvironment): ManagedTerminalSession {
    synchronized(lock) {
      sessions[environment.id]?.let { return it }
      val invocation =
        runtime.createInvocation(
          envId = environment.id,
          rootfsPath = environment.rootfsPath,
          argv = listOf("/bin/bash", "-i"),
          workDir = ProotCommandBuilder.DEFAULT_WORKDIR,
          guestEnv =
            ProotCommandBuilder.guestEnvironment(
              endpoint = null,
              extra =
                mapOf(
                  "TERM" to "xterm-256color",
                  "COLORTERM" to "truecolor",
                  "TERM_PROGRAM" to "pnixgene",
                  "PNIX_TERMINAL" to "1",
                ),
            ),
        )
      val created =
        ManagedTerminalSession(
          context = context.applicationContext,
          envId = environment.id,
          environmentName = environment.name,
          invocation = invocation,
        )
      sessions[environment.id] = created
      return created
    }
  }

  fun restartSession(environment: PnixEnvironment): ManagedTerminalSession {
    synchronized(lock) {
      sessions.remove(environment.id)?.close()
    }
    return ensureSession(environment)
  }

  fun closeSession(envId: String) {
    synchronized(lock) {
      sessions.remove(envId)?.close()
    }
  }

  fun closeAll() {
    synchronized(lock) {
      sessions.values.forEach { it.close() }
      sessions.clear()
    }
  }
}
