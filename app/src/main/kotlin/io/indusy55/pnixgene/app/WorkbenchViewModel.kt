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
import nu.shel.wldroid.compositor.CompositorState

data class WorkbenchUiState(
  val envId: String? = null,
  val rootfsPath: String? = null,
  val entries: List<DesktopEntry> = emptyList(),
  val catalogLoaded: Boolean = false,
  val compositorState: CompositorState = CompositorState.IDLE,
  val clientCount: Int = 0,
  val endpoint: WaylandEndpoint? = null,
  val pendingDesktopId: String? = null,
  val activeDesktopId: String? = null,
  val activeAppName: String? = null,
  val launching: Boolean = false,
  val error: LaunchError? = null,
  val logs: List<String> = emptyList(),
  val exitCode: Int? = null,
)

/**
 * Drives the single-app Wayland workbench hosted inside MainActivity: one wlroots compositor
 * instance renders all windows of the active guest app into a single Compose Activity. Switching
 * apps replaces the guest process while keeping the compositor alive.
 */
class WorkbenchViewModel(application: Application) : AndroidViewModel(application) {
  private val graph = (application as PnixgeneApp).graph

  private val _state = MutableStateFlow(WorkbenchUiState())
  val state: StateFlow<WorkbenchUiState> = _state.asStateFlow()

  private var catalogJob: Job? = null
  private var gpuJob: Job? = null
  @Volatile private var activeProcess: Process? = null
  @Volatile private var activeGpu: GuestGpuLaunch? = null
  @Volatile private var processGeneration = 0L

  /**
   * Idempotent entry point for the workbench composition. Keeps an in-progress session (and the
   * user's app choice) across configuration changes, but reinitializes after [closeWorkbench].
   */
  fun ensureEnvironment(envId: String, initialDesktopId: String? = null) {
    if (_state.value.envId != envId) {
      setEnvironment(envId, initialDesktopId)
    }
  }

  fun setEnvironment(envId: String, pendingDesktopId: String? = null) {
    val current = _state.value
    if (current.envId != envId) {
      stopActiveProcessLocked()
      catalogJob?.cancel()
      _state.value = WorkbenchUiState(envId = envId, pendingDesktopId = pendingDesktopId)
      loadCatalog(envId)
      return
    }
    if (pendingDesktopId != null) {
      _state.update { it.copy(pendingDesktopId = pendingDesktopId, error = null) }
      launchPendingIfReady()
    }
  }

  fun onCompositorState(state: CompositorState) {
    _state.update { it.copy(compositorState = state) }
    if (state == CompositorState.ERROR) {
      _state.update {
        it.copy(error = LaunchError(LaunchErrorCode.WAYLAND_UNAVAILABLE, "compositor reported ERROR"))
      }
    }
  }

  fun onClientCount(count: Int) {
    _state.update { it.copy(clientCount = count) }
  }

  fun onEndpointReady(endpoint: WaylandEndpoint) {
    _state.update { it.copy(endpoint = endpoint) }
    launchPendingIfReady()
  }

  /** Requests a guest app. Once the compositor endpoint and catalog are ready it starts. */
  fun openApp(desktopId: String) {
    _state.update { it.copy(pendingDesktopId = desktopId, error = null) }
    launchPendingIfReady()
  }

  fun stopActiveApp() {
    stopActiveProcessLocked()
    _state.update {
      it.copy(activeDesktopId = null, activeAppName = null, launching = false, exitCode = null)
    }
  }

  fun clearError() {
    _state.update { it.copy(error = null) }
  }

  /** Called when the workbench leaves composition. Stops the guest process for the next visit. */
  fun closeWorkbench() {
    stopActiveProcessLocked()
    catalogJob?.cancel()
    _state.value = WorkbenchUiState()
  }

  override fun onCleared() {
    stopActiveProcessLocked()
    super.onCleared()
  }

  private fun loadCatalog(envId: String) {
    catalogJob =
      viewModelScope.launch {
        val environment = graph.loadEnvironment(envId)
        if (environment == null) {
          _state.update {
            if (it.envId == envId) {
              it.copy(catalogLoaded = true, error = LaunchError(LaunchErrorCode.ENVIRONMENT_MISSING))
            } else {
              it
            }
          }
          return@launch
        }
        val entries =
          runCatching {
            withContext(Dispatchers.IO) {
              graph.catalog.scan(File(environment.rootfsPath), Locale.getDefault()).entries
            }
          }.getOrDefault(emptyList())
        _state.update {
          if (it.envId == envId) {
            it.copy(
              rootfsPath = environment.rootfsPath,
              entries = entries,
              catalogLoaded = true,
            )
          } else {
            it
          }
        }
        launchPendingIfReady()
      }
  }

  private fun launchPendingIfReady() {
    val current = _state.value
    val desktopId = current.pendingDesktopId ?: return
    val endpoint = current.endpoint ?: return
    if (current.launching) return
    val envId = current.envId ?: return
    if (!current.catalogLoaded) return
    val entry = current.entries.firstOrNull { it.id == desktopId }
    if (entry == null) {
      _state.update {
        if (it.pendingDesktopId == desktopId) {
          it.copy(pendingDesktopId = null, error = LaunchError(LaunchErrorCode.APP_MISSING))
        } else {
          it
        }
      }
      return
    }
    launchDesktop(envId, entry, endpoint)
  }

  private fun launchDesktop(envId: String, entry: DesktopEntry, endpoint: WaylandEndpoint) {
    val planned =
      DesktopLaunchPlanner.plan(entry).getOrElse { error ->
        val launchError =
          DesktopLaunchPlanner.launchError(error) ?: LaunchError(LaunchErrorCode.EXEC_INVALID, error.message)
        _state.update { it.copy(pendingDesktopId = null, error = launchError) }
        return
      }
    stopActiveProcessLocked()
    val generation = ++processGeneration
    _state.update {
      it.copy(
        pendingDesktopId = null,
        launching = true,
        error = null,
        activeDesktopId = entry.id,
        activeAppName = entry.name,
        logs = emptyList(),
        exitCode = null,
      )
    }
    val rootfsPath = _state.value.rootfsPath ?: graph.loadEnvironment(envId)?.rootfsPath ?: ""
    gpuJob =
      viewModelScope.launch {
        var gpu: GuestGpuLaunch? = null
        try {
          gpu =
            withContext(Dispatchers.IO) {
              if (rootfsPath.isNotBlank()) {
                runCatching {
                    val bootstrap =
                      RootfsBootstrap(File(rootfsPath), BootstrapConfig(bridgeToken = graph.bridgeToken))
                    bootstrap.applyAptSandbox()
                    bootstrap.applyBridge()
                    bootstrap.applyNetwork()
                  }
                  .onFailure { error ->
                    appendLog(generation, "[bootstrap] ${error.message ?: error.javaClass.simpleName}")
                  }
              }
              graph.guestGpu.prepareLaunch(envId, rootfsPath, endpoint) { line ->
                appendLog(generation, line)
              }
            }
          if (processGeneration != generation) {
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
              rootfsPath = rootfsPath,
              argv = gpu.wrapArgv(planned.argv),
              guestEnv = guestEnv,
              enabled = graph.settingsStore.audioEnabled.value,
            )
          val outcome =
            graph.runtime.startProcess(
              envId = envId,
              rootfsPath = rootfsPath,
              argv = launchArgv,
              workDir = planned.workDir,
              guestEnv = launchEnv,
              endpoint = endpoint,
              extraBinds = gpu.extraBinds,
              tmpDirOverride = gpu.tmpDir,
              onLine = { line -> appendLog(generation, line) },
              onExit = { code ->
                if (processGeneration == generation) {
                  activeProcess = null
                  activeGpu?.let { launch -> runCatching { launch.close() } }
                  activeGpu = null
                  _state.update { state ->
                    if (state.activeDesktopId == entry.id) {
                      state.copy(launching = false, exitCode = code)
                    } else {
                      state
                    }
                  }
                }
              },
            )
          when (outcome) {
            is StartOutcome.Started -> {
              activeProcess = outcome.process
              _state.update {
                if (it.activeDesktopId == entry.id) it.copy(launching = false, error = null) else it
              }
              if (_state.value.pendingDesktopId != null) launchPendingIfReady()
            }
            is StartOutcome.Failed -> {
              runCatching { gpu.close() }
              if (activeGpu === gpu) activeGpu = null
              _state.update {
                if (it.activeDesktopId == entry.id) {
                  it.copy(launching = false, activeDesktopId = null, activeAppName = null, error = outcome.error)
                } else {
                  it
                }
              }
            }
          }
        } catch (cancelled: CancellationException) {
          runCatching { gpu?.close() }
          throw cancelled
        } catch (error: Exception) {
          runCatching { gpu?.close() }
          if (activeGpu === gpu) activeGpu = null
          if (processGeneration == generation) {
            _state.update {
              if (it.activeDesktopId == entry.id) {
                it.copy(
                  launching = false,
                  activeDesktopId = null,
                  activeAppName = null,
                  error = LaunchError(LaunchErrorCode.PROCESS_START_FAILED, error.message),
                )
              } else {
                it
              }
            }
          }
        }
      }
  }

  private fun appendLog(generation: Long, line: String) {
    if (processGeneration == generation) {
      Log.i("PnixGuest", line.take(800))
      _state.update { state ->
        state.copy(logs = (state.logs + line).takeLast(MAX_LOGS))
      }
    }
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

  private companion object {
    const val MAX_LOGS = 200
  }
}
