package io.indusy55.pnixgene.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.indusy55.pnixgene.PnixgeneApp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.app.PreparedCompositor
import io.indusy55.pnixgene.app.WaylandNative
import io.indusy55.pnixgene.app.WorkbenchUiState
import io.indusy55.pnixgene.app.WorkbenchViewModel
import io.indusy55.pnixgene.bridge.BridgeService
import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.model.LaunchError
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.ui.components.ApplyImmersiveMode
import io.indusy55.pnixgene.ui.components.DisplaySafeArea
import io.indusy55.pnixgene.ui.components.DisplaySafeOverlay
import io.indusy55.pnixgene.ui.components.ErrorNotice
import io.indusy55.pnixgene.ui.components.Eyebrow
import io.indusy55.pnixgene.ui.components.MonogramBadge
import io.indusy55.pnixgene.ui.components.PnixCard
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.components.PnixLinearProgress
import io.indusy55.pnixgene.ui.components.PnixLogo
import io.indusy55.pnixgene.ui.components.PrimaryButton
import io.indusy55.pnixgene.ui.components.RoundIconButton
import io.indusy55.pnixgene.ui.components.SecondaryButton
import io.indusy55.pnixgene.ui.components.StatusPill
import io.indusy55.pnixgene.ui.components.WaylandCompositorSurface
import io.indusy55.pnixgene.ui.components.WaylandKeyboardController
import io.indusy55.pnixgene.ui.components.rememberCompositorSession
import io.indusy55.pnixgene.ui.launchErrorMessage
import io.indusy55.pnixgene.ui.theme.MonoSmallStyle
import io.indusy55.pnixgene.ui.theme.PnixColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import nu.shel.wldroid.compositor.CompositorState

/**
 * Single-app Wayland workbench: a real wlroots-backed compositor renders the active guest app's
 * windows into this Activity's SurfaceView. Android status/navigation bars are hidden so the
 * guest surface is never occluded; Android IME input is bridged through text-input-v3 by
 * [WaylandCompositorSurface]. Switching apps replaces the guest process in the same Activity.
 */
@Composable
fun WorkbenchScreen(
  envId: String,
  pendingDesktopId: String?,
  environments: List<PnixEnvironment>,
  viewModel: WorkbenchViewModel,
  onBack: () -> Unit,
  onOpenApps: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val graph = remember(context) { (context.applicationContext as PnixgeneApp).graph }
  val state by viewModel.state.collectAsStateWithLifecycle()
  var savedDesktopId by rememberSaveable { mutableStateOf(pendingDesktopId) }
  val nativeAvailable = remember { WaylandNative.isAvailable() }
  val environment =
    environments.firstOrNull { it.id == envId }
      ?: remember(envId) { graph.loadEnvironment(envId) }

  LaunchedEffect(envId) {
    viewModel.ensureEnvironment(envId, savedDesktopId)
  }
  LaunchedEffect(state.activeDesktopId) {
    state.activeDesktopId?.let { id -> if (savedDesktopId != id) savedDesktopId = id }
  }
  DisposableEffect(Unit) {
    onDispose { viewModel.closeWorkbench() }
  }

  var prepared by remember(envId, environment?.rootfsPath) { mutableStateOf<PreparedCompositor?>(null) }
  var prepareError by remember(envId) { mutableStateOf<String?>(null) }
  var prepareAttempt by rememberSaveable { mutableIntStateOf(0) }
  LaunchedEffect(envId, environment?.rootfsPath, prepareAttempt, nativeAvailable) {
    if (!nativeAvailable || environment == null) return@LaunchedEffect
    prepared = null
    prepareError = null
    runCatching {
      withContext(Dispatchers.IO) { graph.waylandBridge.prepare(environment, "workbench") }
    }
      .onSuccess { prepared = it }
      .onFailure { prepareError = it.message ?: it.javaClass.simpleName }
  }

  ApplyImmersiveMode(enabled = true)
  val ready = prepared
  if (nativeAvailable && environment != null && prepareError == null && ready != null) {
    // Full-bleed guest surface: Auto resolution equals the physical display pixels. Only the
    // Compose controls are padded away from cutouts/rounded corners inside the host.
    WorkbenchCompositorHost(
      prepared = ready,
      viewModel = viewModel,
      state = state,
      onOpenApps = onOpenApps,
      modifier = modifier.fillMaxSize(),
    )
  } else {
    DisplaySafeArea(modifier = modifier.fillMaxSize().background(PnixColors.Ink)) {
      when {
        !nativeAvailable ->
          WorkbenchFailureScreen(
            title = stringResource(R.string.workbench_error_title),
            body = stringResource(R.string.launch_error_wayland_abi),
            technical = stringResource(R.string.workbench_device_abi, WaylandNative.supportedAbiNote()),
            onBack = onBack,
            modifier = Modifier.fillMaxSize(),
          )
        environment == null ->
          WorkbenchFailureScreen(
            title = stringResource(R.string.workbench_error_title),
            body = stringResource(R.string.launch_error_env_missing),
            technical = null,
            onBack = onBack,
            modifier = Modifier.fillMaxSize(),
          )
        prepareError != null ->
          WorkbenchFailureScreen(
            title = stringResource(R.string.workbench_error_title),
            body = prepareError.orEmpty(),
            technical = null,
            onBack = onBack,
            onRetry = { prepareAttempt++ },
            modifier = Modifier.fillMaxSize(),
          )
        else -> WorkbenchPreparingScreen(onBack = onBack, modifier = Modifier.fillMaxSize())
      }
    }
  }
}

@Composable
private fun WorkbenchPreparingScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
  Box(
    modifier = modifier.fillMaxSize().background(PnixColors.Ink),
  ) {
    RoundIconButton(
      icon = PnixIcons.ArrowBack,
      contentDescription = stringResource(R.string.cd_navigate_back),
      onClick = onBack,
      modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
    )
    Column(
      modifier = Modifier.align(Alignment.Center).widthIn(max = 420.dp).padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      PnixLogo(size = 64.dp)
      Spacer(Modifier.height(18.dp))
      Eyebrow(stringResource(R.string.workbench_eyebrow), color = PnixColors.Cyan)
      Spacer(Modifier.height(8.dp))
      Text(
        text = stringResource(R.string.workbench_title),
        style = MaterialTheme.typography.headlineMedium,
        color = PnixColors.Text,
      )
      Spacer(Modifier.height(10.dp))
      Text(
        text = stringResource(R.string.workbench_preparing),
        style = MaterialTheme.typography.bodyMedium,
        color = PnixColors.Muted,
      )
      Spacer(Modifier.height(20.dp))
      PnixLinearProgress(progress = null)
      Spacer(Modifier.height(12.dp))
      Text(
        text = stringResource(R.string.workbench_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = PnixColors.Faint,
      )
    }
  }
}

@Composable
private fun WorkbenchFailureScreen(
  title: String,
  body: String,
  technical: String?,
  onBack: () -> Unit,
  onRetry: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier.fillMaxSize().background(PnixColors.Ink),
  ) {
    RoundIconButton(
      icon = PnixIcons.ArrowBack,
      contentDescription = stringResource(R.string.cd_navigate_back),
      onClick = onBack,
      modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
    )
    PnixCard(
      modifier = Modifier.align(Alignment.Center).widthIn(max = 460.dp).padding(20.dp),
      borderColor = PnixColors.Coral.copy(alpha = 0.32f),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        PnixLogo(size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column {
          Eyebrow(stringResource(R.string.workbench_title), color = PnixColors.Coral)
          Text(text = title, style = MaterialTheme.typography.titleLarge, color = PnixColors.Text)
        }
      }
      Spacer(Modifier.height(14.dp))
      Text(text = body, style = MaterialTheme.typography.bodyMedium, color = PnixColors.Muted)
      if (!technical.isNullOrBlank()) {
        Spacer(Modifier.height(10.dp))
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = PnixColors.Ink,
          border = BorderStroke(1.dp, PnixColors.OutlineSoft),
        ) {
          Text(
            text = technical,
            style = MonoSmallStyle,
            color = PnixColors.Text.copy(alpha = 0.85f),
            modifier = Modifier.fillMaxWidth().padding(12.dp),
          )
        }
      }
      Spacer(Modifier.height(16.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton(
          text = stringResource(R.string.workbench_back_to_apps),
          onClick = onBack,
          icon = PnixIcons.ArrowBack,
        )
        if (onRetry != null) {
          SecondaryButton(
            text = stringResource(R.string.action_retry),
            onClick = onRetry,
            icon = PnixIcons.Refresh,
          )
        }
      }
    }
  }
}

@Composable
private fun WorkbenchCompositorHost(
  prepared: PreparedCompositor,
  viewModel: WorkbenchViewModel,
  state: WorkbenchUiState,
  onOpenApps: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val graph = remember(context) { (context.applicationContext as PnixgeneApp).graph }
  var drawerOpen by rememberSaveable { mutableStateOf(false) }
  var showKeyboardAfterDrawer by remember { mutableStateOf(false) }
  var keyboardController by remember { mutableStateOf<WaylandKeyboardController?>(null) }
  var runtimeError by remember { mutableStateOf<String?>(null) }
  val displayResolution by graph.settingsStore.displayResolution.collectAsStateWithLifecycle()
  val displayScale by graph.settingsStore.displayScale.collectAsStateWithLifecycle()
  val session = rememberCompositorSession(prepared.config)
  val compositorState by session.state.collectAsStateWithLifecycle()

  BackHandler(enabled = !drawerOpen && keyboardController != null) {
    keyboardController?.sendBack()
  }

  val sessionActive = state.launching || (state.activeDesktopId != null && state.exitCode == null)
  DisposableEffect(sessionActive) {
    if (sessionActive) BridgeService.acquire(context)
    onDispose { if (sessionActive) BridgeService.release(context) }
  }

  LaunchedEffect(compositorState) {
    viewModel.onCompositorState(compositorState)
    if (compositorState == CompositorState.RUNNING) {
      graph.waylandBridge.endpointFor(session, prepared)?.let { endpoint ->
        viewModel.onEndpointReady(endpoint)
      }
    }
  }

  LaunchedEffect(drawerOpen, showKeyboardAfterDrawer) {
    if (!drawerOpen && showKeyboardAfterDrawer) {
      delay(180)
      keyboardController?.show()
      showKeyboardAfterDrawer = false
    }
  }

  Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
    val density = LocalDensity.current
    WaylandCompositorSurface(
      session = session,
      resolution = displayResolution,
      displayScale = displayScale,
      windowMode = WaylandNative.WINDOW_MODE_SINGLE_FLOATING,
      onClientCountChange = viewModel::onClientCount,
      onKeyboardControllerChange = { keyboardController = it },
      onRuntimeError = { runtimeError = it },
      modifier = Modifier.fillMaxSize(),
    )

    // Zero-visual-footprint edge gesture for the app switcher; no bar covers the guest app.
    var edgeDrag by remember { mutableStateOf(0f) }
    val edgeThreshold = with(density) { 48.dp.toPx() }
    Box(
      modifier =
        Modifier
          .align(Alignment.CenterStart)
          .fillMaxHeight()
          .width(18.dp)
          .pointerInput(Unit) {
            detectHorizontalDragGestures(
              onDragStart = { edgeDrag = 0f },
              onDragEnd = { edgeDrag = 0f },
              onDragCancel = { edgeDrag = 0f },
              onHorizontalDrag = { change, dragAmount ->
                change.consume()
                edgeDrag += dragAmount
                if (edgeDrag >= edgeThreshold) {
                  drawerOpen = true
                  edgeDrag = 0f
                }
              },
            )
          },
    )

    // No persistent floating controls: everything that could obscure or steal taps from the
    // guest lives in the left-edge drawer. Only transient launch/error cards sit above it.
    DisplaySafeOverlay(modifier = Modifier.fillMaxSize()) {
    if (runtimeError != null) {
      PnixCard(
        modifier = Modifier.align(Alignment.Center).widthIn(max = 360.dp).padding(20.dp),
        borderColor = PnixColors.Coral.copy(alpha = 0.34f),
      ) {
        Text(
          text = stringResource(R.string.workbench_error_title),
          style = MaterialTheme.typography.titleLarge,
          color = PnixColors.Text,
        )
        Spacer(Modifier.height(8.dp))
        Text(
          text = runtimeError.orEmpty(),
          style = MaterialTheme.typography.bodyMedium,
          color = PnixColors.Muted,
        )
        Spacer(Modifier.height(14.dp))
        SecondaryButton(
          text = stringResource(R.string.action_dismiss),
          onClick = { runtimeError = null },
        )
      }
    }

    val busy = state.launching || (state.pendingDesktopId != null && state.error == null)
    when {
      busy -> {
        Surface(
          modifier = Modifier.align(Alignment.Center),
          shape = RoundedCornerShape(20.dp),
          color = PnixColors.Ink.copy(alpha = 0.90f),
          contentColor = PnixColors.Text,
          border = BorderStroke(1.dp, PnixColors.Mint.copy(alpha = 0.3f)),
        ) {
          Column(
            modifier = Modifier.widthIn(max = 300.dp).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            PnixLogo(size = 42.dp)
            Spacer(Modifier.height(12.dp))
            Text(
              text =
                state.activeAppName?.let { stringResource(R.string.workbench_launching, it) }
                  ?: stringResource(R.string.workbench_starting),
              style = MaterialTheme.typography.titleSmall,
              color = PnixColors.Text,
            )
            Spacer(Modifier.height(12.dp))
            PnixLinearProgress(progress = null)
          }
        }
      }
      state.activeDesktopId == null && state.error == null -> {
        PnixCard(
          modifier = Modifier.align(Alignment.Center).widthIn(max = 360.dp).padding(20.dp),
          borderColor = PnixColors.Mint.copy(alpha = 0.26f),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            PnixLogo(size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column {
              Eyebrow(stringResource(R.string.workbench_eyebrow), color = PnixColors.Mint)
              Text(
                text = stringResource(R.string.workbench_no_app_title),
                style = MaterialTheme.typography.titleLarge,
                color = PnixColors.Text,
              )
            }
          }
          Spacer(Modifier.height(12.dp))
          Text(
            text = stringResource(R.string.workbench_no_app_body),
            style = MaterialTheme.typography.bodyMedium,
            color = PnixColors.Muted,
          )
          Spacer(Modifier.height(16.dp))
          PrimaryButton(
            text = stringResource(R.string.workbench_open_drawer),
            onClick = { drawerOpen = true },
            icon = PnixIcons.Apps,
          )
        }
      }
      state.activeDesktopId == null && state.error != null -> {
        PnixCard(
          modifier = Modifier.align(Alignment.Center).widthIn(max = 360.dp).padding(20.dp),
          borderColor = PnixColors.Coral.copy(alpha = 0.34f),
        ) {
          Text(
            text = stringResource(R.string.workbench_error_title),
            style = MaterialTheme.typography.titleLarge,
            color = PnixColors.Text,
          )
          Spacer(Modifier.height(8.dp))
          Text(
            text = launchErrorMessage(context, state.error),
            style = MaterialTheme.typography.bodyMedium,
            color = PnixColors.Muted,
          )
          Spacer(Modifier.height(16.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(
              text = stringResource(R.string.workbench_open_drawer),
              onClick = { drawerOpen = true },
              icon = PnixIcons.Apps,
            )
            SecondaryButton(
              text = stringResource(R.string.action_dismiss),
              onClick = { viewModel.clearError() },
            )
          }
        }
      }
      else -> {
        Column(
          modifier =
            Modifier
              .align(Alignment.BottomCenter)
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 12.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (state.error != null) {
            ErrorNotice(
              title = stringResource(R.string.state_error),
              body = launchErrorMessage(context, state.error),
              actionText = stringResource(R.string.action_dismiss),
              onAction = { viewModel.clearError() },
            )
          }
          val exitCode = state.exitCode
          if (exitCode != null && !state.launching) {
            Surface(
              shape = RoundedCornerShape(16.dp),
              color = PnixColors.Ink.copy(alpha = 0.86f),
              contentColor = PnixColors.Text,
              border = BorderStroke(1.dp, PnixColors.Outline.copy(alpha = 0.7f)),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = stringResource(R.string.workbench_app_exited, state.activeAppName.orEmpty(), exitCode),
                  style = MaterialTheme.typography.bodySmall,
                  color = PnixColors.Muted,
                  modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(10.dp))
                SecondaryButton(
                  text = stringResource(R.string.workbench_open_drawer),
                  onClick = { drawerOpen = true },
                  icon = PnixIcons.Apps,
                )
              }
            }
          }
        }
      }
    }
    }

    if (drawerOpen) {
      // In-window sheet instead of a Dialog: a separate dialog window would make Android
      // reveal the system status bar over the fullscreen guest.
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable { drawerOpen = false },
      )
      DisplaySafeOverlay(modifier = Modifier.fillMaxSize().imePadding()) {
        Surface(
          modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
          shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          contentColor = PnixColors.Text,
          border = BorderStroke(1.dp, PnixColors.OutlineSoft),
        ) {
          Column(modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp)) {
            WorkbenchAppDrawer(
              state = state,
              onSelect = { desktopId ->
                drawerOpen = false
                viewModel.openApp(desktopId)
              },
              onOpenApps = {
                drawerOpen = false
                onOpenApps()
              },
              onShowKeyboard = {
                drawerOpen = false
                showKeyboardAfterDrawer = true
              },
            )
          }
        }
      }
      BackHandler { drawerOpen = false }
    }
  }
}

@Composable
private fun WorkbenchAppDrawer(
  state: WorkbenchUiState,
  onSelect: (String) -> Unit,
  onOpenApps: () -> Unit,
  onShowKeyboard: () -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        RoundIconButton(
          icon = PnixIcons.ArrowBack,
          contentDescription = stringResource(R.string.workbench_back_to_apps),
          onClick = onOpenApps,
        )
        Spacer(Modifier.width(10.dp))
        Text(
          text = stringResource(R.string.workbench_open_drawer),
          style = MaterialTheme.typography.titleLarge,
          color = PnixColors.Text,
        )
      }
      StatusPill(
        text = stringResource(R.string.badge_wayland),
        color = PnixColors.Cyan,
      )
    }
    Spacer(Modifier.height(6.dp))
    Text(
      text = stringResource(R.string.workbench_no_app_body),
      style = MaterialTheme.typography.bodySmall,
      color = PnixColors.Muted,
    )
    Spacer(Modifier.height(12.dp))
    SecondaryButton(
      text = stringResource(R.string.terminal_toggle_keyboard),
      onClick = onShowKeyboard,
      icon = PnixIcons.Keyboard,
      modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(14.dp))
    when {
      !state.catalogLoaded -> {
        PnixLinearProgress(progress = null)
        Spacer(Modifier.height(24.dp))
      }
      state.entries.isEmpty() -> {
        Text(
          text = stringResource(R.string.apps_empty_body),
          style = MaterialTheme.typography.bodyMedium,
          color = PnixColors.Muted,
        )
        Spacer(Modifier.height(14.dp))
        SecondaryButton(
          text = stringResource(R.string.overview_apps_browse),
          onClick = onOpenApps,
          icon = PnixIcons.Apps,
        )
        Spacer(Modifier.height(24.dp))
      }
      else -> {
        LazyColumn(
          modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
          contentPadding = PaddingValues(bottom = 28.dp),
        ) {
          items(state.entries, key = { it.id }) { entry ->
            DrawerAppRow(
              entry = entry,
              active = entry.id == state.activeDesktopId,
              onClick = { onSelect(entry.id) },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun DrawerAppRow(
  entry: DesktopEntry,
  active: Boolean,
  onClick: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
    shape = RoundedCornerShape(16.dp),
    color = if (active) PnixColors.Mint.copy(alpha = 0.08f) else PnixColors.SurfaceRaised,
    contentColor = PnixColors.Text,
    border = BorderStroke(1.dp, if (active) PnixColors.Mint.copy(alpha = 0.45f) else PnixColors.OutlineSoft),
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      MonogramBadge(name = entry.name, seed = entry.id, size = 40.dp)
      Spacer(Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = entry.name,
          style = MaterialTheme.typography.titleSmall,
          color = if (active) PnixColors.Mint else PnixColors.Text,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (!entry.comment.isNullOrBlank()) {
          Text(
            text = entry.comment,
            style = MaterialTheme.typography.bodySmall,
            color = PnixColors.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      Spacer(Modifier.width(8.dp))
      if (active) {
        StatusPill(
          text = stringResource(R.string.overview_bridge_status_active),
          color = PnixColors.Mint,
          icon = PnixIcons.Check,
        )
      } else {
        Icon(
          imageVector = PnixIcons.Play,
          contentDescription = stringResource(R.string.action_launch),
          tint = PnixColors.Mint,
          modifier = Modifier.size(20.dp),
        )
      }
    }
  }
}
