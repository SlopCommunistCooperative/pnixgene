package io.indusy55.pnixgene.app

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.indusy55.pnixgene.PnixgeneApp
import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.doctor.EnvironmentDoctor
import io.indusy55.pnixgene.core.doctor.EnvironmentRepairer
import io.indusy55.pnixgene.core.environment.BootstrapConfig
import io.indusy55.pnixgene.core.environment.RootfsBootstrap
import io.indusy55.pnixgene.core.model.HealthCheckId
import io.indusy55.pnixgene.core.model.HealthReport
import io.indusy55.pnixgene.core.model.InstallErrorCode
import io.indusy55.pnixgene.core.model.InstallState
import io.indusy55.pnixgene.core.model.LaunchError
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.core.model.LxcDebian13
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.core.runtime.ProotCommandBuilder
import io.indusy55.pnixgene.bridge.BridgeStatus
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface TerminalEntry {
  data class Welcome(val envName: String) : TerminalEntry

  data class Command(val text: String) : TerminalEntry

  data class Output(val text: String) : TerminalEntry

  data class Exit(val code: Int) : TerminalEntry

  data class Failure(val error: LaunchError) : TerminalEntry
}

data class TerminalUiState(
  val envId: String? = null,
  val entries: List<TerminalEntry> = emptyList(),
  val running: Boolean = false,
  val activeCommand: String? = null,
)

data class CatalogUiState(
  val envId: String? = null,
  val entries: List<DesktopEntry> = emptyList(),
  val scanning: Boolean = false,
  val hasScanned: Boolean = false,
  val errorDetail: String? = null,
)

enum class PackageTask {
  DESKTOP_PACKAGES,
  DPKG_CONFIGURE,
}

data class PackageTaskState(
  val envId: String,
  val task: PackageTask,
  val running: Boolean,
  val lines: List<String> = emptyList(),
  val exitCode: Int? = null,
  val error: LaunchError? = null,
)

data class LaunchRequest(
  val envId: String,
  val desktopId: String? = null,
  val nonce: Long = 0L,
)

sealed interface UserMessage {
  data class EnvironmentRemoved(val name: String) : UserMessage

  data class RepairFinished(val repaired: Int, val failed: List<String>) : UserMessage

  data class PackageTaskFinished(
    val task: PackageTask,
    val exitCode: Int,
    val error: LaunchError?,
  ) : UserMessage
}

/**
 * App-level state holder for the main process: environments, install pipeline, Desktop Entry
 * catalog, health reports, terminal command runner and package bootstrap tasks.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {
  private val graph = (application as PnixgeneApp).graph

  private val _environments = MutableStateFlow(graph.environmentStore.loadAll())
  val environments: StateFlow<List<PnixEnvironment>> = _environments.asStateFlow()

  val installState: StateFlow<InstallState> = graph.installer.state
  private val _installError = MutableStateFlow<InstallErrorCode?>(null)
  val installError: StateFlow<InstallErrorCode?> = _installError.asStateFlow()

  val launchMode: StateFlow<LaunchMode> = graph.settingsStore.launchMode
  val audioEnabled: StateFlow<Boolean> = graph.settingsStore.audioEnabled
  val bridgeStatus: StateFlow<BridgeStatus> = graph.bridgeRuntime.status

  private val _catalogState = MutableStateFlow(CatalogUiState())
  val catalogState: StateFlow<CatalogUiState> = _catalogState.asStateFlow()

  private val _healthReports = MutableStateFlow<Map<String, HealthReport>>(emptyMap())
  val healthReports: StateFlow<Map<String, HealthReport>> = _healthReports.asStateFlow()

  private val _terminalState = MutableStateFlow(TerminalUiState())
  val terminalState: StateFlow<TerminalUiState> = _terminalState.asStateFlow()

  private val _packageTaskState = MutableStateFlow<PackageTaskState?>(null)
  val packageTaskState: StateFlow<PackageTaskState?> = _packageTaskState.asStateFlow()

  private val _messages = MutableSharedFlow<UserMessage>(extraBufferCapacity = 12)
  val messages: SharedFlow<UserMessage> = _messages.asSharedFlow()

  private val _launchRequest = MutableStateFlow<LaunchRequest?>(null)
  val launchRequest: StateFlow<LaunchRequest?> = _launchRequest.asStateFlow()
  private var launchNonce = 0L

  private var installJob: Job? = null
  private var scanJob: Job? = null
  private var terminalJob: Job? = null
  private var packageTaskJob: Job? = null

  @Volatile private var activeTerminalProcess: Process? = null

  init {
    syncManagedRuntimeFiles()
    val first = _environments.value.firstOrNull()
    if (first != null) {
      selectTerminalEnvironment(first.id)
      scanCatalog(first.id)
      runHealthCheck(first.id)
    }
  }

  /** Re-deploys managed bridge helpers after an app update without touching user data. */
  private fun syncManagedRuntimeFiles() {
    val environments = _environments.value
    if (environments.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
      environments.forEach { environment ->
        runCatching {
          val bootstrap =
            RootfsBootstrap(
              File(environment.rootfsPath),
              BootstrapConfig(bridgeToken = graph.bridgeToken, dnsServers = graph.dnsServers),
            )
          bootstrap.applyBridge()
          bootstrap.applyProfile()
        }
      }
    }
  }

  fun installDebian13() {
    if (installJob?.isActive == true) return
    val image = LxcDebian13.selectForSupportedAbis(Build.SUPPORTED_ABIS.toList())
    if (image == null) {
      _installError.value = InstallErrorCode.UNSUPPORTED_ABI
      return
    }
    _installError.value = null
    graph.installer.clearFinishedState()
    installJob =
      viewModelScope.launch {
        val installed =
          withContext(Dispatchers.IO) {
            graph.installer.install(image = image, bridgeToken = graph.bridgeToken)
          }
        refreshEnvironments()
        if (installed) {
          val env = _environments.value.firstOrNull()
          if (env != null) {
            scanCatalog(env.id)
            runHealthCheck(env.id)
          }
        }
      }
  }

  fun clearInstallError() {
    _installError.value = null
    graph.installer.clearFinishedState()
  }

  fun deleteEnvironment(environment: PnixEnvironment) {
    viewModelScope.launch {
      withContext(Dispatchers.IO) {
        runCatching { File(environment.rootfsPath).deleteRecursively() }
        graph.environmentStore.remove(environment.id)
      }
      _healthReports.update { it - environment.id }
      refreshEnvironments()
      _messages.tryEmit(UserMessage.EnvironmentRemoved(environment.name))
    }
  }

  fun selectCatalogEnvironment(envId: String) {
    scanCatalog(envId)
  }

  fun scanCatalog(envId: String? = _catalogState.value.envId) {
    val targetId = envId ?: _environments.value.firstOrNull()?.id
    if (targetId == null) {
      _catalogState.value = CatalogUiState()
      return
    }
    val environment = findEnvironment(targetId)
    if (environment == null) {
      _catalogState.value = CatalogUiState()
      return
    }
    scanJob?.cancel()
    val keepEntries = _catalogState.value.entries.takeIf { _catalogState.value.envId == targetId } ?: emptyList()
    _catalogState.value = CatalogUiState(envId = targetId, entries = keepEntries, scanning = true)
    scanJob =
      viewModelScope.launch {
        runCatching {
          withContext(Dispatchers.IO) {
            graph.catalog.scan(File(environment.rootfsPath), Locale.getDefault())
          }
        }.onSuccess { result ->
          _catalogState.value =
            CatalogUiState(
              envId = targetId,
              entries = result.entries,
              scanning = false,
              hasScanned = true,
            )
        }.onFailure { error ->
          _catalogState.value =
            CatalogUiState(
              envId = targetId,
              scanning = false,
              hasScanned = true,
              errorDetail = error.message ?: error.javaClass.simpleName,
            )
        }
      }
  }

  fun selectTerminalEnvironment(envId: String) {
    val environment = findEnvironment(envId) ?: return
    if (_terminalState.value.running) return
    _terminalState.value =
      TerminalUiState(
        envId = envId,
        entries = listOf(TerminalEntry.Welcome(environment.name)),
      )
  }

  fun runTerminalCommand(rawCommand: String) {
    val command = rawCommand.trim()
    if (command.isEmpty() || _terminalState.value.running) return
    val envId = _terminalState.value.envId ?: return
    val environment = findEnvironment(envId) ?: return
    _terminalState.update {
      it.copy(
        running = true,
        activeCommand = command,
        entries = (it.entries + TerminalEntry.Command(command)).takeLast(MAX_TERMINAL_ENTRIES),
      )
    }
    terminalJob =
      viewModelScope.launch {
        val result =
          graph.runtime.runStreaming(
            envId = environment.id,
            rootfsPath = environment.rootfsPath,
            argv = listOf("/bin/bash", "-lc", command),
            guestEnv = ProotCommandBuilder.guestEnvironment(null),
            onProcessStart = { process -> activeTerminalProcess = process },
            onLine = { line ->
              _terminalState.update { current ->
                current.copy(
                  entries = (current.entries + TerminalEntry.Output(line)).takeLast(MAX_TERMINAL_ENTRIES),
                )
              }
            },
          )
        activeTerminalProcess = null
        _terminalState.update { current ->
          val tail =
            buildList {
              addAll(current.entries)
              if (result.error != null) add(TerminalEntry.Failure(result.error)) else add(TerminalEntry.Exit(result.exitCode))
            }.takeLast(MAX_TERMINAL_ENTRIES)
          current.copy(running = false, activeCommand = null, entries = tail)
        }
      }
  }

  fun stopTerminalCommand() {
    activeTerminalProcess?.let { process -> runCatching { process.destroy() } }
  }

  fun clearTerminal() {
    if (_terminalState.value.running) return
    val envId = _terminalState.value.envId ?: return
    val environment = findEnvironment(envId) ?: return
    _terminalState.value = TerminalUiState(envId = envId, entries = listOf(TerminalEntry.Welcome(environment.name)))
  }

  fun runHealthCheck(envId: String) {
    viewModelScope.launch {
      val environment = findEnvironment(envId) ?: return@launch
      val report = inspectEnvironment(environment)
      _healthReports.update { it + (envId to report) }
    }
  }

  fun repairEnvironment(envId: String, ids: Set<HealthCheckId>? = null) {
    viewModelScope.launch {
      val environment = findEnvironment(envId) ?: return@launch
      val report = _healthReports.value[envId] ?: inspectEnvironment(environment)
      val targets = ids ?: report.checks.filter { it.repairable }.map { it.id }.toSet()
      val outcome =
        withContext(Dispatchers.IO) {
          EnvironmentRepairer(
            rootfsDir = File(environment.rootfsPath),
            expectedBridgeToken = graph.bridgeToken,
            dnsServers = graph.dnsServers,
          ).repair(targets)
        }
      val refreshed = inspectEnvironment(environment)
      _healthReports.update { it + (envId to refreshed) }
      _messages.tryEmit(
        UserMessage.RepairFinished(
          repaired = outcome.repaired.size,
          failed = outcome.failed.map { (id, message) -> "$id: $message" },
        ),
      )
    }
  }

  fun startDesktopPackages(envId: String) {
    startPackageTask(envId, PackageTask.DESKTOP_PACKAGES)
  }

  fun runDpkgConfigure(envId: String) {
    startPackageTask(envId, PackageTask.DPKG_CONFIGURE)
  }

  fun dismissPackageTask() {
    if (_packageTaskState.value?.running == true) return
    _packageTaskState.value = null
  }

  private fun startPackageTask(envId: String, task: PackageTask) {
    if (packageTaskJob?.isActive == true) return
    val environment = findEnvironment(envId) ?: return
    _packageTaskState.value = PackageTaskState(envId = envId, task = task, running = true)
    val argv =
      when (task) {
        PackageTask.DESKTOP_PACKAGES -> listOf("/usr/local/bin/pnix-bootstrap-desktop")
        PackageTask.DPKG_CONFIGURE -> listOf("/usr/bin/dpkg", "--configure", "-a")
      }
    packageTaskJob =
      viewModelScope.launch {
        val result =
          graph.runtime.runStreaming(
            envId = environment.id,
            rootfsPath = environment.rootfsPath,
            argv = argv,
            guestEnv = ProotCommandBuilder.guestEnvironment(null),
            onLine = { line ->
              _packageTaskState.update { current ->
                if (current != null && current.envId == envId) {
                  current.copy(lines = (current.lines + line).takeLast(MAX_TASK_LINES))
                } else {
                  current
                }
              }
            },
          )
        _packageTaskState.update { current ->
          if (current != null && current.envId == envId) {
            current.copy(running = false, exitCode = result.exitCode, error = result.error)
          } else {
            current
          }
        }
        if (result.error == null && result.exitCode == 0) {
          if (task == PackageTask.DESKTOP_PACKAGES) scanCatalog(envId)
          runHealthCheck(envId)
        }
        _messages.tryEmit(
          UserMessage.PackageTaskFinished(task = task, exitCode = result.exitCode, error = result.error),
        )
      }
  }

  fun setLaunchMode(mode: LaunchMode) {
    graph.settingsStore.setLaunchMode(mode)
  }

  /** Queues an external launch (pinned shortcut or notification intent) for the main navigation. */
  fun submitLaunchRequest(envId: String, desktopId: String?) {
    _launchRequest.value = LaunchRequest(envId = envId, desktopId = desktopId, nonce = ++launchNonce)
  }

  fun consumeLaunchRequest() {
    _launchRequest.value = null
  }

  fun setAudioBridgeEnabled(enabled: Boolean) {
    graph.settingsStore.setAudioBridgeEnabled(enabled)
    graph.bridgeRuntime.syncAudio()
  }

  private fun refreshEnvironments() {
    val loaded = graph.environmentStore.loadAll()
    _environments.value = loaded
    val catalogEnv = _catalogState.value.envId
    if (catalogEnv == null || loaded.none { it.id == catalogEnv }) {
      val next = loaded.firstOrNull()?.id
      if (next != null) scanCatalog(next) else _catalogState.value = CatalogUiState()
    }
    val terminalEnv = _terminalState.value.envId
    if (terminalEnv == null || loaded.none { it.id == terminalEnv }) {
      val next = loaded.firstOrNull()?.id
      if (next != null) {
        selectTerminalEnvironment(next)
      } else {
        _terminalState.value = TerminalUiState()
      }
    }
  }

  private fun findEnvironment(id: String): PnixEnvironment? =
    _environments.value.firstOrNull { it.id == id } ?: graph.loadEnvironment(id)

  private suspend fun inspectEnvironment(environment: PnixEnvironment): HealthReport =
    withContext(Dispatchers.IO) {
      EnvironmentDoctor(
        rootfsDir = File(environment.rootfsPath),
        expectedBridgeToken = graph.bridgeToken,
        prootBinary = graph.runtime.prootBinary,
        loaderBinary = graph.runtime.loaderBinary,
      ).inspect()
    }

  private companion object {
    const val MAX_TERMINAL_ENTRIES = 500
    const val MAX_TASK_LINES = 400
  }
}
