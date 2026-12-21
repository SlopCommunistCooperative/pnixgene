package io.indusy55.pnixgene.app

import android.app.Application
import android.util.Log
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
import kotlinx.coroutines.CancellationException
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
  private var gpuJob: Job? = null
  @Volatile private var activeProcess: Process? = null
  @Volatile private var activeGpu: GuestGpuLaunch? = null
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
    gpuJob =
      viewModelScope.launch {
        var gpu: GuestGpuLaunch? = null
        try {
          gpu =
            withContext(Dispatchers.IO) {
              runCatching {
                  val bootstrap =
                    RootfsBootstrap(File(environment.rootfsPath), BootstrapConfig(bridgeToken = graph.bridgeToken))
                    bootstrap.applyAptSandbox()
                    bootstrap.applyBridge()
                    bootstrap.applyNetwork()
                }
                .onFailure { error ->
                  appendLog(processGen, "[bootstrap] ${error.message ?: error.javaClass.simpleName}")
                }
              graph.guestGpu.prepareLaunch(environment.id, environment.rootfsPath, endpoint) { line ->
                appendLog(processGen, line)
              }
            }
          if (processGeneration != processGen) {
            gpu.close()
            return@launch
          }
          activeGpu = gpu
          val guestEnv =
            ProotCommandBuilder.guestEnvironment(
              endpoint = endpoint,
              extra = mapOf("PNIX_DESKTOP_ID" to entry.id, "PNIX_DESKTOP_NAME" to entry.name),
            ) + gpu.guestEnv
          val (launchArgv, launchEnv) =
            GuestAudioSession.wrap(
              rootfsPath = environment.rootfsPath,
              argv = gpu.wrapArgv(planned.argv),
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
              extraBinds = gpu.extraBinds,
              tmpDirOverride = gpu.tmpDir,
              onLine = { line -> appendLog(processGen, line) },
              onExit = { code ->
                if (processGeneration == processGen) {
                  activeProcess = null
                  activeGpu?.let { launch -> runCatching { launch.close() } }
                  activeGpu = null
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
              runCatching { gpu.close() }
              if (activeGpu === gpu) activeGpu = null
              _state.update {
                it.copy(launching = false, active = false, launchError = outcome.error)
              }
            }
          }
        } catch (cancelled: CancellationException) {
          runCatching { gpu?.close() }
          throw cancelled
        } catch (error: Exception) {
          runCatching { gpu?.close() }
          if (activeGpu === gpu) activeGpu = null
          if (processGeneration == processGen) {
            _state.update {
              it.copy(
                launching = false,
                active = false,
                launchError = LaunchError(LaunchErrorCode.PROCESS_START_FAILED, error.message),
              )
            }
          }
        }
      }
  }

  private fun appendLog(generation: Long, line: String) {
    if (processGeneration == generation) {
      Log.i("PnixGuest", line.take(800))
      _state.update { current -> current.copy(logs = (current.logs + line).takeLast(MAX_LOGS)) }
    }
  }

  override fun onCleared() {
    stopActiveProcessLocked()
    super.onCleared()
  }

  private fun stopActiveProcessLocked() {
    processGeneration++
    gpuJob?.cancel()
    gpuJob = null
    activeProcess?.let { process -> runCatching { process.destroy() } }
    activeProcess = null
    activeGpu?.let { gpu -> runCatching { gpu.close() } }
    activeGpu = null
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
