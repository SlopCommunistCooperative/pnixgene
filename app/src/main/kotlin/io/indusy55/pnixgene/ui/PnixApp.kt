package io.indusy55.pnixgene.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import io.indusy55.pnixgene.PnixgeneApp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.app.MainViewModel
import io.indusy55.pnixgene.app.PinResult
import io.indusy55.pnixgene.app.WaylandNative
import io.indusy55.pnixgene.app.WorkbenchViewModel
import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.core.model.LxcDebian13
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.deb.DebPackageActivity
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.screens.AppDetailScreen
import io.indusy55.pnixgene.ui.screens.AppWindowScreen
import io.indusy55.pnixgene.ui.screens.AppsScreen
import io.indusy55.pnixgene.ui.screens.EnvironmentDetailScreen
import io.indusy55.pnixgene.ui.screens.EnvironmentsScreen
import io.indusy55.pnixgene.ui.screens.OverviewScreen
import io.indusy55.pnixgene.ui.screens.SettingsScreen
import io.indusy55.pnixgene.ui.screens.TerminalScreen
import io.indusy55.pnixgene.ui.screens.WorkbenchScreen
import io.indusy55.pnixgene.ui.theme.PnixColors
import kotlinx.coroutines.launch

private data class TopLevelDestination(
  val key: NavKey,
  val labelRes: Int,
  val icon: ImageVector,
)

private val DEB_MIME_TYPES: Array<String> =
  arrayOf(
    "application/vnd.debian.binary-package",
    "application/x-deb",
    "application/x-debian-package",
    "application/octet-stream",
  )

private val topLevelDestinations =
  listOf(
    TopLevelDestination(OverviewKey, R.string.nav_overview, PnixIcons.Overview),
    TopLevelDestination(EnvironmentsKey, R.string.nav_environments, PnixIcons.Environments),
    TopLevelDestination(AppsKey, R.string.nav_apps, PnixIcons.Apps),
    TopLevelDestination(TerminalKey, R.string.nav_terminal, PnixIcons.Terminal),
    TopLevelDestination(SettingsKey, R.string.nav_settings, PnixIcons.Settings),
  )

@Composable
fun PnixgeneApp(vm: MainViewModel) {
  val context = LocalContext.current
  val appContext = context.applicationContext as PnixgeneApp
  val graph = remember(appContext) { appContext.graph }
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }
  val backStack = rememberNavBackStack(OverviewKey)

  val environments by vm.environments.collectAsStateWithLifecycle()
  val installState by vm.installState.collectAsStateWithLifecycle()
  val installError by vm.installError.collectAsStateWithLifecycle()
  val launchMode by vm.launchMode.collectAsStateWithLifecycle()
  val audioEnabled by vm.audioEnabled.collectAsStateWithLifecycle()
  val displayResolution by vm.displayResolution.collectAsStateWithLifecycle()
  val displayScale by vm.displayScale.collectAsStateWithLifecycle()
  val bridgeStatus by vm.bridgeStatus.collectAsStateWithLifecycle()
  val catalog by vm.catalogState.collectAsStateWithLifecycle()
  val healthReports by vm.healthReports.collectAsStateWithLifecycle()
  val terminalEnvId by vm.terminalEnvId.collectAsStateWithLifecycle()
  val packageTask by vm.packageTaskState.collectAsStateWithLifecycle()
  val launchRequest by vm.launchRequest.collectAsStateWithLifecycle()

  val currentKey = backStack.lastOrNull()
  val topLevelKeys = remember { topLevelDestinations.mapTo(mutableSetOf()) { it.key } }
  val selectedTop = backStack.lastOrNull { it in topLevelKeys } ?: OverviewKey
  // GUI Workbench is the only fullscreen destination; top-level screens such as Terminal keep
  // the app's NavigationSuite chrome so users can switch destinations directly.
  val showChrome = currentKey !is WorkbenchKey

  fun showMessage(text: String) {
    scope.launch {
      snackbarHostState.currentSnackbarData?.dismiss()
      snackbarHostState.showSnackbar(text)
    }
  }

  LaunchedEffect(vm) {
    vm.messages.collect { message ->
      snackbarHostState.currentSnackbarData?.dismiss()
      snackbarHostState.showSnackbar(userMessageText(context, message))
    }
  }

  LaunchedEffect(launchRequest) {
    val request = launchRequest ?: return@LaunchedEffect
    if (backStack.lastOrNull() !is WorkbenchKey) {
      backStack.add(WorkbenchKey(envId = request.envId, desktopId = request.desktopId))
    }
    vm.consumeLaunchRequest()
  }

  // Runtime permission state for the bridge settings and microphone source.
  var micGranted by remember { mutableStateOf(hasPermission(context, Manifest.permission.RECORD_AUDIO)) }
  var notificationsGranted by remember {
    mutableStateOf(
      Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        hasPermission(context, Manifest.permission.POST_NOTIFICATIONS),
    )
  }
  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner) {
    val observer =
      LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_RESUME) {
          micGranted = hasPermission(context, Manifest.permission.RECORD_AUDIO)
          notificationsGranted =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
              hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        }
      }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  val micPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      micGranted = granted
    }
  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      notificationsGranted = granted
    }
  var pendingDebEnvId by remember { mutableStateOf<String?>(null) }
  val debDocumentPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        runCatching {
          context.startActivity(DebPackageActivity.intentFor(context, uri, pendingDebEnvId))
        }.onFailure { error ->
          showMessage(error.message ?: error.javaClass.simpleName)
        }
      }
      pendingDebEnvId = null
    }

  val launchApp: (PnixEnvironment, DesktopEntry) -> Unit = { environment, entry ->
    when (launchMode) {
      LaunchMode.SINGLE_APP -> backStack.add(WorkbenchKey(envId = environment.id, desktopId = entry.id))
      LaunchMode.MULTI_WINDOW -> {
        val slot = graph.launchRouter.launchInNewWindow(environment.id, entry.id)
        if (slot == null) showMessage(context.getString(R.string.launch_window_failed))
      }
    }
  }

  val pinShortcut: (PnixEnvironment, DesktopEntry) -> Unit = { environment, entry ->
    when (val result = graph.shortcutManager.pin(environment, entry)) {
      PinResult.Requested -> showMessage(context.getString(R.string.apps_shortcut_requested, entry.name))
      PinResult.Unsupported -> showMessage(context.getString(R.string.apps_shortcut_unsupported))
      is PinResult.Failed -> showMessage(context.getString(R.string.apps_shortcut_failed, result.detail))
    }
  }

  // Keep Overview as the root of the single back stack so Navigation 3 sees a previous entry
  // and routes system/predictive back in-app instead of finishing MainActivity.
  val navigateTopLevel: (NavKey) -> Unit = { key ->
    val targetStack =
      when {
        key == OverviewKey -> listOf(OverviewKey)
        backStack.lastOrNull() == key && backStack.firstOrNull() == OverviewKey -> null
        else -> listOf(OverviewKey, key)
      }
    if (targetStack != null && backStack.toList() != targetStack) {
      backStack.clear()
      backStack.addAll(targetStack)
    }
  }

  val handleBack: () -> Unit = {
    if (backStack.size > 1) {
      backStack.removeLastOrNull()
    } else if (selectedTop != OverviewKey) {
      backStack.clear()
      backStack.add(OverviewKey)
    }
  }

  val provider = entryProvider<NavKey> {
    entry<OverviewKey> {
      OverviewScreen(
        environments = environments,
        catalog = catalog,
        launchMode = launchMode,
        healthReports = healthReports,
        bridgeStatus = bridgeStatus,
        installState = installState,
        installError = installError,
        onInstall = vm::installDebian13,
        onOpenEnvironments = { navigateTopLevel(EnvironmentsKey) },
        onOpenTerminal = { envId ->
          vm.selectTerminalEnvironment(envId)
          navigateTopLevel(TerminalKey)
        },
        onOpenWorkbench = { envId -> backStack.add(WorkbenchKey(envId = envId, desktopId = null)) },
        onOpenHealth = { envId -> backStack.add(EnvironmentDetailKey(envId)) },
        onBrowseApps = { navigateTopLevel(AppsKey) },
        onOpenApp = launchApp,
        onSetLaunchMode = vm::setLaunchMode,
      )
    }

    entry<EnvironmentsKey> {
      EnvironmentsScreen(
        environments = environments,
        healthReports = healthReports,
        installState = installState,
        installError = installError,
        selectedImage = LxcDebian13.selectForSupportedAbis(Build.SUPPORTED_ABIS.toList()),
        onInstall = vm::installDebian13,
        onOpenEnvironment = { envId -> backStack.add(EnvironmentDetailKey(envId)) },
      )
    }

    entry<EnvironmentDetailKey> { key ->
      val environment = environments.firstOrNull { it.id == key.envId }
      EnvironmentDetailScreen(
        environment = environment,
        report = healthReports[key.envId],
        packageTask = packageTask,
        onBack = handleBack,
        onOpenTerminal = {
          vm.selectTerminalEnvironment(key.envId)
          navigateTopLevel(TerminalKey)
        },
        onOpenWorkbench = { backStack.add(WorkbenchKey(envId = key.envId, desktopId = null)) },
        onRunHealthCheck = { vm.runHealthCheck(key.envId) },
        onRepair = { ids -> vm.repairEnvironment(key.envId, ids) },
        onRunDpkgRepair = { vm.runDpkgConfigure(key.envId) },
        onInstallDesktopPackages = { vm.startDesktopPackages(key.envId) },
        onInstallDeb = {
          pendingDebEnvId = key.envId
          debDocumentPicker.launch(DEB_MIME_TYPES)
        },
        onDismissPackageTask = vm::dismissPackageTask,
        onDelete = {
          if (environment != null) vm.deleteEnvironment(environment)
          navigateTopLevel(EnvironmentsKey)
        },
      )
    }

    entry<AppsKey> {
      AppsScreen(
        environments = environments,
        catalog = catalog,
        launchMode = launchMode,
        onSelectEnvironment = vm::selectCatalogEnvironment,
        onRescan = { vm.scanCatalog() },
        onOpenApp = launchApp,
        onOpenAppDetail = { envId, desktopId -> backStack.add(AppDetailKey(envId, desktopId)) },
        onInstallEnvironment = { navigateTopLevel(EnvironmentsKey) },
        onOpenEnvironmentTools = { envId -> backStack.add(EnvironmentDetailKey(envId)) },
      )
    }

    entry<AppDetailKey> { key ->
      val environment = environments.firstOrNull { it.id == key.envId }
      val entry = catalog.entries.firstOrNull { it.id == key.desktopId }
      AppDetailScreen(
        environment = environment,
        entry = entry,
        launchMode = launchMode,
        onBack = handleBack,
        onLaunch = {
          if (environment != null && entry != null) launchApp(environment, entry)
        },
        onPinShortcut = {
          if (environment != null && entry != null) pinShortcut(environment, entry)
        },
      )
    }

    entry<TerminalKey> {
      TerminalScreen(
        environments = environments,
        selectedEnvId = terminalEnvId,
        terminalManager = vm.terminalManager,
        onSelectEnvironment = vm::selectTerminalEnvironment,
        onInstall = { navigateTopLevel(EnvironmentsKey) },
        onBack = handleBack,
      )
    }

    entry<SettingsKey> {
      SettingsScreen(
        launchMode = launchMode,
        displayResolution = displayResolution,
        onSetDisplayResolution = vm::setDisplayResolution,
        displayScale = displayScale,
        onSetDisplayScale = vm::setDisplayScale,
        audioEnabled = audioEnabled,
        audioStatus = bridgeStatus,
        micGranted = micGranted,
        notificationsGranted = notificationsGranted,
        waylandAvailable = remember { WaylandNative.isAvailable() },
        onSetLaunchMode = vm::setLaunchMode,
        onSetAudioEnabled = vm::setAudioBridgeEnabled,
        onRequestMic = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
        onRequestNotifications = {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
          }
        },
      )
    }

    entry<WorkbenchKey> { key ->
      val workbenchViewModel: WorkbenchViewModel = viewModel { WorkbenchViewModel(appContext) }
      WorkbenchScreen(
        envId = key.envId,
        pendingDesktopId = key.desktopId,
        environments = environments,
        viewModel = workbenchViewModel,
        onBack = handleBack,
        onOpenApps = { navigateTopLevel(AppsKey) },
      )
    }
  }

  if (showChrome) {
    NavigationSuiteScaffold(
      navigationSuiteItems = {
        topLevelDestinations.forEach { destination ->
          item(
            selected = selectedTop == destination.key,
            onClick = { navigateTopLevel(destination.key) },
            icon = { Icon(imageVector = destination.icon, contentDescription = null) },
            label = {
              Text(
                text = stringResource(destination.labelRes),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
              )
            },
          )
        }
      },
    ) {
      Box(modifier = Modifier.fillMaxSize().background(PnixColors.Ink)) {
        NavDisplay(
          backStack = backStack,
          onBack = handleBack,
          entryProvider = provider,
          modifier = Modifier.fillMaxSize(),
        )
        SnackbarHost(
          hostState = snackbarHostState,
          modifier =
            Modifier
              .align(Alignment.BottomCenter)
              .navigationBarsPadding()
              .padding(16.dp),
        )
      }
    }
  } else {
    Box(modifier = Modifier.fillMaxSize().background(PnixColors.Ink)) {
      NavDisplay(
        backStack = backStack,
        onBack = handleBack,
        entryProvider = provider,
        modifier = Modifier.fillMaxSize(),
      )
      SnackbarHost(
        hostState = snackbarHostState,
        modifier =
          Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp),
      )
    }
  }
}

private fun hasPermission(context: android.content.Context, permission: String): Boolean =
  ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
