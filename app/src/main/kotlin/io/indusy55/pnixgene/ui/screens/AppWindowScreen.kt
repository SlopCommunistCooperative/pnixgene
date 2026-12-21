package io.indusy55.pnixgene.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import io.indusy55.pnixgene.app.AppWindowUiState
import io.indusy55.pnixgene.app.AppWindowViewModel
import io.indusy55.pnixgene.app.PreparedCompositor
import io.indusy55.pnixgene.app.WaylandNative
import io.indusy55.pnixgene.bridge.BridgeService
import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.model.DisplayResolution
import io.indusy55.pnixgene.core.model.DisplayScale
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.ui.components.ApplyImmersiveMode
import io.indusy55.pnixgene.ui.components.DisplaySafeArea
import io.indusy55.pnixgene.ui.components.DisplaySafeOverlay
import io.indusy55.pnixgene.ui.components.ErrorNotice
import io.indusy55.pnixgene.ui.components.Eyebrow
import io.indusy55.pnixgene.ui.components.PnixCard
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.components.PnixLinearProgress
import io.indusy55.pnixgene.ui.components.PnixLogo
import io.indusy55.pnixgene.ui.components.PrimaryButton
import io.indusy55.pnixgene.ui.components.RoundIconButton
import io.indusy55.pnixgene.ui.components.SecondaryButton
import io.indusy55.pnixgene.ui.components.WaylandCompositorSurface
import io.indusy55.pnixgene.ui.components.WaylandKeyboardController
import io.indusy55.pnixgene.ui.components.rememberCompositorSession
import io.indusy55.pnixgene.ui.launchErrorMessage
import io.indusy55.pnixgene.ui.theme.MonoSmallStyle
import io.indusy55.pnixgene.ui.theme.PnixColors
import io.indusy55.pnixgene.window.GuestKeepAliveService
import io.indusy55.pnixgene.window.SecondaryWindowRegistry
import io.indusy55.pnixgene.window.SlotBrokerBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import nu.shel.wldroid.compositor.CompositorState

/**
 * One Android window of multi-window mode. The Activity runs in its own slot process holding a
 * single wlroots Wayland compositor; the guest app's windows are composited into this window's
 * SurfaceView and receive IME/keyboard/pointer input through text-input-v3 and the Wayland seat.
 */
@Composable
fun AppWindowScreen(
  slotNumber: Int,
  viewModel: AppWindowViewModel,
  state: AppWindowUiState,
  resolution: DisplayResolution = DisplayResolution.AUTO,
  displayScale: DisplayScale = DisplayScale.NORMAL,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val graph = remember(context) { (context.applicationContext as PnixgeneApp).graph }
  val nativeAvailable = remember { WaylandNative.isAvailable() }
  val target = state.target
  val environment = state.environment
  val entry = state.entry

  var prepared by remember(target?.generation) { mutableStateOf<PreparedCompositor?>(null) }
  var prepareError by remember(target?.generation) { mutableStateOf<String?>(null) }
  var prepareAttempt by rememberSaveable(target?.generation) { mutableIntStateOf(0) }

  LaunchedEffect(target?.generation, environment?.rootfsPath, entry?.id, prepareAttempt, nativeAvailable) {
    if (!nativeAvailable || target == null || environment == null || entry == null) return@LaunchedEffect
    prepared = null
    prepareError = null
    runCatching {
      withContext(Dispatchers.IO) {
        graph.waylandBridge.prepare(
          environment,
          "slot$slotNumber-g${target.generation}-a$prepareAttempt",
        )
      }
    }
      .onSuccess { prepared = it }
      .onFailure { prepareError = it.message ?: it.javaClass.simpleName }
  }

  ApplyImmersiveMode(enabled = true)
  val ready = prepared
  if (
    nativeAvailable &&
      target != null &&
      !state.loading &&
      environment != null &&
      entry != null &&
      prepareError == null &&
      ready != null
  ) {
    AppWindowCompositorHost(
      prepared = ready,
      slotNumber = slotNumber,
      generation = target.generation,
      entry = entry,
      viewModel = viewModel,
      state = state,
      resolution = resolution,
      displayScale = displayScale,
      onClose = onClose,
      modifier = modifier.fillMaxSize(),
    )
  } else {
    DisplaySafeArea(modifier = modifier.fillMaxSize().background(Color.Black)) {
      when {
        !nativeAvailable ->
          WindowErrorScaffold(
            title = stringResource(R.string.window_error_title),
            body = stringResource(R.string.launch_error_wayland_abi),
            technical = stringResource(R.string.workbench_device_abi, WaylandNative.supportedAbiNote()),
            primaryText = stringResource(R.string.window_close),
            onPrimary = onClose,
            secondaryText = null,
            onSecondary = null,
          )
        target == null || state.loading ->
          WindowLoadingScaffold(
            slotNumber = slotNumber,
            title =
              stringResource(
                R.string.window_starting_title,
                entry?.name ?: target?.desktopId ?: stringResource(R.string.workbench_title),
              ),
            body = stringResource(R.string.window_preparing),
            onClose = onClose,
          )
        environment == null || entry == null ->
          WindowErrorScaffold(
            title = stringResource(R.string.window_error_title),
            body =
              launchErrorMessage(
                context,
                state.error ?: io.indusy55.pnixgene.core.model.LaunchError(
                  io.indusy55.pnixgene.core.model.LaunchErrorCode.APP_MISSING,
                ),
              ),
            technical = null,
            primaryText = stringResource(R.string.action_retry),
            onPrimary = { viewModel.open(target.envId, target.desktopId) },
            secondaryText = stringResource(R.string.window_close),
            onSecondary = onClose,
          )
        prepareError != null ->
          WindowErrorScaffold(
            title = stringResource(R.string.window_error_title),
            body = prepareError.orEmpty(),
            technical = null,
            primaryText = stringResource(R.string.action_retry),
            onPrimary = { prepareAttempt++ },
            secondaryText = stringResource(R.string.window_close),
            onSecondary = onClose,
          )
        else ->
          WindowLoadingScaffold(
            slotNumber = slotNumber,
            title = stringResource(R.string.window_starting_title, entry?.name.orEmpty()),
            body = stringResource(R.string.window_preparing),
            onClose = onClose,
          )
      }
    }
  }
}

@Composable
private fun WindowLoadingScaffold(
  slotNumber: Int,
  title: String,
  body: String,
  onClose: () -> Unit,
) {
  Box(
    modifier = Modifier.fillMaxSize().background(PnixColors.Ink),
  ) {
    RoundIconButton(
      icon = PnixIcons.Close,
      contentDescription = stringResource(R.string.window_close),
      onClick = onClose,
      tint = PnixColors.Coral,
      modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
    )
    Column(
      modifier = Modifier.align(Alignment.Center).widthIn(max = 420.dp).padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      PnixLogo(size = 60.dp)
      Spacer(Modifier.height(16.dp))
      Eyebrow(stringResource(R.string.window_slot_badge, slotNumber), color = PnixColors.Cyan)
      Spacer(Modifier.height(8.dp))
      Text(
        text = title,
        style = MaterialTheme.typography.headlineMedium,
        color = PnixColors.Text,
      )
      Spacer(Modifier.height(8.dp))
      Text(
        text = body,
        style = MaterialTheme.typography.bodyMedium,
        color = PnixColors.Muted,
      )
      Spacer(Modifier.height(20.dp))
      PnixLinearProgress(progress = null)
    }
  }
}

@Composable
private fun WindowErrorScaffold(
  title: String,
  body: String,
  technical: String?,
  primaryText: String,
  onPrimary: () -> Unit,
  secondaryText: String?,
  onSecondary: (() -> Unit)?,
) {
  Box(
    modifier = Modifier.fillMaxSize().background(PnixColors.Ink),
  ) {
    PnixCard(
      modifier = Modifier.align(Alignment.Center).widthIn(max = 460.dp).padding(20.dp),
      borderColor = PnixColors.Coral.copy(alpha = 0.34f),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        PnixLogo(size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column {
          Eyebrow(stringResource(R.string.badge_wayland), color = PnixColors.Coral)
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
        PrimaryButton(text = primaryText, onClick = onPrimary, icon = PnixIcons.Refresh)
        if (secondaryText != null && onSecondary != null) {
          SecondaryButton(text = secondaryText, onClick = onSecondary, icon = PnixIcons.Close)
        }
      }
    }
  }
}

@Composable
private fun AppWindowCompositorHost(
  prepared: PreparedCompositor,
  slotNumber: Int,
  generation: Long,
  entry: DesktopEntry,
  viewModel: AppWindowViewModel,
  state: AppWindowUiState,
  resolution: DisplayResolution,
  displayScale: DisplayScale,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val graph = remember(context) { (context.applicationContext as PnixgeneApp).graph }
  var keyboardController by remember { mutableStateOf<WaylandKeyboardController?>(null) }
  var runtimeError by remember { mutableStateOf<String?>(null) }
  var controlsOpen by rememberSaveable { mutableStateOf(false) }
  var showKeyboardAfterControls by remember { mutableStateOf(false) }
  val session = rememberCompositorSession(prepared.config)
  val compositorState by session.state.collectAsStateWithLifecycle()
  val sessionToken = remember(prepared) { System.nanoTime() }

  BackHandler(enabled = !controlsOpen && keyboardController != null) {
    keyboardController?.sendBack()
  }

  val sessionActive = state.active || state.launching
  DisposableEffect(sessionActive, slotNumber) {
    if (sessionActive) {
      BridgeService.acquire(context)
      GuestKeepAliveService.start(context, slotNumber)
    }
    onDispose {
      if (sessionActive) {
        BridgeService.release(context)
        GuestKeepAliveService.stop(context, slotNumber)
      }
    }
  }

  LaunchedEffect(compositorState) {
    if (compositorState == CompositorState.RUNNING) {
      graph.waylandBridge.endpointFor(session, prepared)?.let { endpoint ->
        viewModel.onEndpointReady(generation, sessionToken, endpoint)
      }
    }
  }
  LaunchedEffect(compositorState, slotNumber) {
    if (compositorState != CompositorState.RUNNING) return@LaunchedEffect
    while (isActive) {
      val event = WaylandNative.pollWindowEvent()
      if (event == null) {
        delay(100)
        continue
      }
      val (kind, windowId) = event
      when (kind) {
        "OPEN" -> SecondaryWindowRegistry.launch(context, slotNumber, windowId)
        "CLOSE" -> SlotBrokerBridge.notifyClosed(windowId)
      }
    }
  }
  LaunchedEffect(controlsOpen, showKeyboardAfterControls) {
    if (!controlsOpen && showKeyboardAfterControls) {
      delay(180)
      keyboardController?.show()
      showKeyboardAfterControls = false
    }
  }

  Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
    val density = LocalDensity.current
    WaylandCompositorSurface(
      session = session,
      resolution = resolution,
      displayScale = displayScale,
      windowMode = WaylandNative.WINDOW_MODE_MULTI_WINDOW,
      onKeyboardControllerChange = { keyboardController = it },
      onRuntimeError = { runtimeError = it },
      modifier = Modifier.fillMaxSize(),
    )

    // Zero-visual-footprint edge gesture; keyboard/close controls live in the sheet so no
    // persistent floating button can cover guest content or steal taps.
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
                  controlsOpen = true
                  edgeDrag = 0f
                }
              },
            )
          },
    )

    DisplaySafeOverlay(modifier = Modifier.fillMaxSize()) {
    if (state.launching) {
      Surface(
        modifier = Modifier.align(Alignment.Center),
        shape = RoundedCornerShape(18.dp),
        color = PnixColors.Ink.copy(alpha = 0.90f),
        contentColor = PnixColors.Text,
        border = BorderStroke(1.dp, PnixColors.Mint.copy(alpha = 0.3f)),
      ) {
        Column(
          modifier = Modifier.widthIn(max = 300.dp).padding(18.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(
            text = stringResource(R.string.workbench_launching, entry.name),
            style = MaterialTheme.typography.titleSmall,
            color = PnixColors.Text,
          )
          Spacer(Modifier.height(10.dp))
          PnixLinearProgress(progress = null)
        }
      }
    }

    Column(
      modifier =
        Modifier
          .align(Alignment.BottomCenter)
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (runtimeError != null) {
        ErrorNotice(
          title = stringResource(R.string.window_error_title),
          body = runtimeError.orEmpty(),
          actionText = stringResource(R.string.action_dismiss),
          onAction = { runtimeError = null },
        )
      }
      val launchError = state.launchError
      if (launchError != null) {
        ErrorNotice(
          title = stringResource(R.string.state_error),
          body = launchErrorMessage(context, launchError),
          actionText = stringResource(R.string.action_dismiss),
          onAction = { viewModel.clearLaunchError() },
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
          Text(
            text = stringResource(R.string.workbench_app_exited, entry.name, exitCode),
            style = MaterialTheme.typography.bodySmall,
            color = PnixColors.Muted,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          )
        }
      }
    }
    }

    if (controlsOpen) {
      // Stay inside the Activity window so Android never reveals status/navigation bars above
      // the fullscreen guest when the controls sheet is visible.
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable { controlsOpen = false },
      )
      DisplaySafeOverlay(modifier = Modifier.fillMaxSize().imePadding()) {
        Surface(
          modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
          shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          contentColor = PnixColors.Text,
          border = BorderStroke(1.dp, PnixColors.OutlineSoft),
        ) {
          Column(modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 20.dp)) {
            Text(
              text = entry.name,
              style = MaterialTheme.typography.titleLarge,
              color = PnixColors.Text,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
              text = stringResource(R.string.window_slot_badge, slotNumber),
              style = MonoSmallStyle,
              color = PnixColors.Muted,
            )
            Spacer(Modifier.height(16.dp))
            PrimaryButton(
              text = stringResource(R.string.terminal_toggle_keyboard),
              onClick = {
                controlsOpen = false
                showKeyboardAfterControls = true
              },
              icon = PnixIcons.Keyboard,
              modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            SecondaryButton(
              text = stringResource(R.string.window_close),
              onClick = {
                controlsOpen = false
                onClose()
              },
              icon = PnixIcons.Close,
              modifier = Modifier.fillMaxWidth(),
              contentColor = PnixColors.Coral,
            )
          }
        }
      }
      BackHandler { controlsOpen = false }
    }
  }
}
