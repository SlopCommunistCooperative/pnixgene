package io.indusy55.pnixgene.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.indusy55.pnixgene.PnixgeneApp
import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.environment.BootstrapConfig
import io.indusy55.pnixgene.core.environment.RootfsBootstrap
import io.indusy55.pnixgene.core.model.LaunchError
import io.indusy55.pnixgene.core.model.LaunchErrorCode
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.core.runtime.ProotCommandBuilder
import io.indusy55.pnixgene.core.runtime.WaylandEndpoint
import io.indusy55.pnixgene.core.session.DesktopLaunchPlanner
import io.indusy55.pnixgene.core.session.GuestAudioSession
import io.indusy55.pnixgene.runtime.StartOutcome
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WindowTarget(
  val envId: String,
  val desktopId: String,
  val generation: Long,
)

data class AppWindowUiState(
  val target: WindowTarget? = null,
  val environment: PnixEnvironment? = null,
  val entry: DesktopEntry? = null,
  val loading: Boolean = true,
  val error: LaunchError? = null,
  val launchError: LaunchError? = null,
  val active: Boolean = false,
  val launching: Boolean = false,
  val exitCode: Int? = null,
  val logs: List<String> = emptyList(),
)

/**
 * State holder for one multi-window slot Activity. Every slot runs in its own Android process with
 * a single WLDroid compositor instance; switching the slot to another desktop app increments
 * [WindowTarget.generation], which recreates the compositor surface and guest process.
 */
class AppWindowViewModel(application: Application) : AndroidViewModel(application) {
  private val graph = (application as PnixgeneApp).graph

  private val _state = MutableStateFlow(AppWindowUiState())
  val state: StateFlow<AppWindowUiState> = _state.asStateFlow()

  private var loadJob: Job? = null
  private var activeProcess: Process? = null
  @Volatile private var processGeneration = 0L
  @Volatile private var launchedSessionToken = 0L
  private var nextGeneration = 0L

  fun open(envId: String, desktopId: String) {
    val current = _state.value.target
    if (current != null && current.envId == envId && current.desktopId == desktopId && _state.value.error == null) {
      // Same target delivered again (for example after a configuration change); keep the state.
      return
    }
    stopActiveProcessLocked()
    loadJob?.cancel()
    val generation = ++nextGeneration
    val target = WindowTarget(envId = envId, desktopId = desktopId, generation = generation)
    _state.value = AppWindowUiState(target = target, loading = true)
    loadJob =
      viewModelScope.launch {
        val loaded =
          withContext(Dispatchers.IO) {
            val environment = graph.loadEnvironment(envId)
            if (environment == null) {
              LoadedWindow(error = LaunchError(LaunchErrorCode.ENVIRONMENT_MISSING))
            } else {
              val result =
                runCatching {
                  graph.catalog.scan(File(environment.rootfsPath), Locale.getDefault()).entries
                }
              val entry = result.getOrNull()?.firstOrNull { it.id == desktopId }
              if (entry == null) {
                LoadedWindow(error = LaunchError(LaunchErrorCode.APP_MISSING))
              } else {
                runCatching {
                  graph.environmentStore.save(environment.copy(lastLaunchedAt = System.currentTimeMillis()))
                }
                LoadedWindow(environment = environment, entry = entry)
              }
            }
          }
        _state.update { state ->
          if (state.target != target) {
            state
          } else {
            state.copy(
              environment = loaded.environment,
              entry = loaded.entry,
              loading = false,
              error = loaded.error,
            )
          }
        }
      }
  }

  fun clearLaunchError() {
    _state.update { it.copy(launchError = null) }
  }

  /**
   * Called once per freshly started compositor surface. [sessionToken] is unique per surface
   * instance so configuration changes (which recreate the Surface and compositor) relaunch the
   * guest app against the new Wayland socket.
   */
  fun onEndpointReady(generation: Long, sessionToken: Long, endpoint: WaylandEndpoint) {
    val state = _state.value
    val target = state.target ?: return
    val environment = state.environment ?: return
    val entry = state.entry ?: return
    if (target.generation != generation) return
    if (launchedSessionToken == sessionToken) return
    launchedSessionToken = sessionToken

    val planned =
      DesktopLaunchPlanner.plan(entry).getOrElse { error ->
        val launchError =
          DesktopLaunchPlanner.launchError(error) ?: LaunchError(LaunchErrorCode.EXEC_INVALID, error.message)
        _state.update { it.copy(launchError = launchError) }
        return
      }
    stopActiveProcessLocked()
    val processGen = ++processGeneration
    _state.update { it.copy(launching = true, launchError = null, active = true, exitCode = null, logs = emptyList()) }
    val guestEnv =
      ProotCommandBuilder.guestEnvironment(
        endpoint = endpoint,
        extra = mapOf("PNIX_DESKTOP_ID" to entry.id, "PNIX_DESKTOP_NAME" to entry.name),
      )
    runCatching {
      RootfsBootstrap(File(environment.rootfsPath), BootstrapConfig(bridgeToken = graph.bridgeToken))
        .applyBridge()
    }
    val (launchArgv, launchEnv) =
      GuestAudioSession.wrap(
        rootfsPath = environment.rootfsPath,
        argv = planned.argv,
        guestEnv = guestEnv,
        enabled = graph.settingsStore.audioEnabled.value,
      )
    val outcome =
      graph.runtime.startProcess(
        envId = environment.id,
        rootfsPath = environment.rootfsPath,
        argv = launchArgv,
        workDir = planned.workDir,
        guestEnv = launchEnv,
        endpoint = endpoint,
        onLine = { line ->
          if (processGeneration == processGen) {
            _state.update { current -> current.copy(logs = (current.logs + line).takeLast(MAX_LOGS)) }
          }
        },
        onExit = { code ->
          if (processGeneration == processGen) {
            activeProcess = null
            _state.update { current ->
              current.copy(launching = false, active = false, exitCode = code)
            }
          }
        },
      )
    when (outcome) {
      is StartOutcome.Started -> {
        activeProcess = outcome.process
        _state.update { it.copy(launching = false) }
      }
      is StartOutcome.Failed -> {
        _state.update {
          it.copy(launching = false, active = false, launchError = outcome.error)
        }
      }
    }
  }

  override fun onCleared() {
    stopActiveProcessLocked()
    super.onCleared()
  }

  private fun stopActiveProcessLocked() {
    processGeneration++
    activeProcess?.let { process -> runCatching { process.destroy() } }
    activeProcess = null
  }

  private data class LoadedWindow(
    val environment: PnixEnvironment? = null,
    val entry: DesktopEntry? = null,
    val error: LaunchError? = null,
  )

  private companion object {
    const val MAX_LOGS = 160
  }
}
