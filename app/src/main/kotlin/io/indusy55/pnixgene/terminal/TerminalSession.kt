package io.indusy55.pnixgene.terminal

import android.os.Handler
import android.os.Looper
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.core.runtime.ProotCommandBuilder
import io.indusy55.pnixgene.core.runtime.ProotInvocation
import io.indusy55.pnixgene.runtime.PnixRuntime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
 * One interactive shell session backed by a real PTY master fd, an [TerminalEmulator] and a
 * PnixRoot/PRoot child process attached to the PTY slave as its controlling terminal.
 */
class TerminalSession(
  val envId: String,
  val environmentName: String,
  private val invocation: ProotInvocation,
  initialRows: Int = 24,
  initialColumns: Int = 80,
) {
  val emulator = TerminalEmulator(initialColumns, initialRows)

  private val _state =
    MutableStateFlow(
      TerminalSessionState(
        envId = envId,
        columns = emulator.columns,
        rows = emulator.rows,
      ),
    )
  val state: StateFlow<TerminalSessionState> = _state.asStateFlow()

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val input = Channel<ByteArray>(Channel.UNLIMITED)
  private val mainHandler = Handler(Looper.getMainLooper())
  private val redrawListeners = CopyOnWriteArrayList<() -> Unit>()
  private val redrawScheduled = AtomicBoolean(false)
  private val closing = AtomicBoolean(false)
  private val readFinished = AtomicBoolean(false)
  private val waitFinished = AtomicBoolean(false)
  private val masterClosed = AtomicBoolean(false)

  @Volatile private var masterFd: Int = -1
  @Volatile private var childPid: Int = -1

  init {
    start()
  }

  private fun start() {
    if (!PnixPty.available) {
      fail("libpnix-pty native bridge is unavailable for ${android.os.Build.SUPPORTED_ABIS.joinToString()}")
      return
    }
    val envArray =
      invocation.environment
        .toSortedMap()
        .map { (key, value) -> "$key=$value" }
        .toTypedArray()
    val outPid = IntArray(1)
    val fd =
      runCatching {
        PnixPty.createProcess(
          invocation.argv.toTypedArray(),
          envArray,
          rows = emulator.rows,
          columns = emulator.columns,
          outPid = outPid,
        )
      }
        .getOrDefault(-1)
    if (fd < 0 || outPid[0] <= 0) {
      fail("Could not create PTY for /bin/bash inside $environmentName")
      return
    }
    masterFd = fd
    childPid = outPid[0]
    emulator.onResponse = { response ->
      input.trySend(response.toByteArray(Charsets.UTF_8))
    }
    emulator.onTitleChanged = { title ->
      _state.update { it.copy(title = title) }
    }
    emulator.onBell = {
      _state.update { it.copy(bellCount = it.bellCount + 1) }
    }
    scope.launch { writerLoop() }
    scope.launch { readerLoop() }
    scope.launch { waitLoop() }
  }

  private fun fail(message: String) {
    _state.update { it.copy(running = false, error = message) }
    notifyRedraw()
  }

  private suspend fun writerLoop() {
    try {
      for (chunk in input) {
        val fd = masterFd
        if (fd < 0) break
        var offset = 0
        while (offset < chunk.size) {
          val written = PnixPty.writeFd(fd, chunk, offset, chunk.size - offset)
          if (written <= 0) return
          offset += written
        }
      }
    } catch (_: Throwable) {
      // Session is shutting down or the slave disappeared.
    }
  }

  private suspend fun readerLoop() {
    val buffer = ByteArray(16 * 1024)
    try {
      while (!closing.get()) {
        val fd = masterFd
        if (fd < 0) break
        val count = PnixPty.readFd(fd, buffer, 0, buffer.size)
        if (count <= 0) break
        emulator.feed(buffer, count)
        notifyRedraw()
      }
    } catch (_: Throwable) {
      // PTY closed.
    } finally {
      readFinished.set(true)
      maybeCloseMaster()
    }
  }

  private suspend fun waitLoop() {
    val pid = childPid
    if (pid <= 0) return
    val code = runCatching { PnixPty.waitForPid(pid) }.getOrDefault(-1)
    waitFinished.set(true)
    if (!closing.get()) {
      _state.update { current ->
        if (current.exitCode == null) current.copy(running = false, exitCode = code) else current
      }
      notifyRedraw()
    }
    maybeCloseMaster()
  }

  private fun maybeCloseMaster(force: Boolean = false) {
    if (!force && (!readFinished.get() || !waitFinished.get())) return
    closeMaster()
  }

  private fun closeMaster() {
    if (!masterClosed.compareAndSet(false, true)) return
    val fd = masterFd
    masterFd = -1
    if (fd >= 0) runCatching { PnixPty.closeFd(fd) }
  }

  fun addRedrawListener(listener: () -> Unit) {
    redrawListeners.addIfAbsent(listener)
  }

  fun removeRedrawListener(listener: () -> Unit) {
    redrawListeners.remove(listener)
  }

  private fun notifyRedraw() {
    if (redrawListeners.isEmpty()) return
    if (!redrawScheduled.compareAndSet(false, true)) return
    mainHandler.post {
      redrawScheduled.set(false)
      for (listener in redrawListeners) {
        runCatching { listener.invoke() }
      }
    }
  }

  fun sendText(text: String, ctrl: Boolean = false, alt: Boolean = false) {
    if (text.isEmpty()) return
    val bytes = TerminalKeyMapper.applyTextModifiers(text, ctrl, alt)
    input.trySend(bytes)
  }

  fun sendKey(key: TerminalKey, ctrl: Boolean = false, alt: Boolean = false) {
    val bytes = TerminalKeyMapper.bytesFor(key, emulator.isApplicationCursorKeys(), ctrl, alt)
    input.trySend(bytes)
  }

  fun sendControl(code: Char) {
    input.trySend(byteArrayOf(code.code.toByte()))
  }

  fun sendBytes(bytes: ByteArray) {
    if (bytes.isNotEmpty()) input.trySend(bytes)
  }

  /** Pastes text using bracketed-paste markers when the running application requested them. */
  fun paste(text: String) {
    if (text.isEmpty()) return
    val payload =
      if (emulator.isBracketedPaste()) "\u001b[200~$text\u001b[201~" else text
    input.trySend(payload.toByteArray(Charsets.UTF_8))
  }

  fun resize(columns: Int, rows: Int) {
    val clampedColumns = columns.coerceIn(TerminalEmulator.MIN_COLUMNS, TerminalEmulator.MAX_COLUMNS)
    val clampedRows = rows.coerceIn(TerminalEmulator.MIN_ROWS, TerminalEmulator.MAX_ROWS)
    if (clampedColumns == emulator.columns && clampedRows == emulator.rows) return
    emulator.resize(clampedColumns, clampedRows)
    val fd = masterFd
    if (fd >= 0) runCatching { PnixPty.resize(fd, emulator.rows, emulator.columns) }
    _state.update { it.copy(columns = emulator.columns, rows = emulator.rows) }
    notifyRedraw()
  }

  /**
   * Requests a clean terminal hangup. SIGHUP is sent to the session's process group, followed by
   * SIGKILL if the child does not exit; the master fd is closed by the read/wait loops.
   */
  fun close() {
    if (!closing.compareAndSet(false, true)) return
    input.close()
    val pid = childPid
    if (pid > 0) {
      runCatching { PnixPty.signalPid(pid, SIGNAL_SIGHUP) }
      scope.launch {
        delay(700)
        runCatching { PnixPty.signalPid(pid, SIGNAL_SIGKILL) }
        delay(300)
        maybeCloseMaster(force = true)
      }
    } else {
      closeMaster()
    }
  }

  private companion object {
    const val SIGNAL_SIGHUP = 1
    const val SIGNAL_SIGKILL = 9
  }
}

/**
 * App-scoped interactive terminal session registry. Sessions stay alive while the user navigates
 * away from the Terminal tab and are reattached when they return. Each environment gets its own
 * bash session; restarting replaces it cleanly.
 */
class TerminalSessionManager(private val runtime: PnixRuntime) {
  private val lock = Any()
  private val sessions = LinkedHashMap<String, TerminalSession>()

  fun existing(envId: String): TerminalSession? = synchronized(lock) { sessions[envId] }

  /**
   * Ensures one live shell session for [environment]. Must be called off the main thread because
   * it forks the PnixRoot child process.
   */
  fun ensureSession(
    environment: PnixEnvironment,
    initialRows: Int = 24,
    initialColumns: Int = 80,
  ): TerminalSession {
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
      val session =
        TerminalSession(
          envId = environment.id,
          environmentName = environment.name,
          invocation = invocation,
          initialRows = initialRows,
          initialColumns = initialColumns,
        )
      sessions[environment.id] = session
      return session
    }
  }

  fun restartSession(
    environment: PnixEnvironment,
    initialRows: Int = 24,
    initialColumns: Int = 80,
  ): TerminalSession {
    synchronized(lock) {
      sessions.remove(environment.id)?.close()
      return ensureSession(environment, initialRows, initialColumns)
    }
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
