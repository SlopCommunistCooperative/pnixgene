@file:OptIn(ExperimentalLayoutApi::class)

package io.indusy55.pnixgene.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.terminal.TerminalKey
import io.indusy55.pnixgene.terminal.TerminalSession
import io.indusy55.pnixgene.terminal.TerminalSessionManager
import io.indusy55.pnixgene.terminal.TerminalSessionState
import io.indusy55.pnixgene.terminal.TerminalView
import io.indusy55.pnixgene.ui.components.EmptyStateCard
import io.indusy55.pnixgene.ui.components.PnixDivider
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.components.PnixPillButton
import io.indusy55.pnixgene.ui.components.RoundIconButton
import io.indusy55.pnixgene.ui.theme.MonoSmallStyle
import io.indusy55.pnixgene.ui.theme.MonoStyle
import io.indusy55.pnixgene.ui.theme.PnixColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Real interactive terminal backed by a PTY session and a VT100/xterm emulator. The shell keeps
 * running while navigating away from this tab; switching environments reattaches their session.
 */
@Composable
fun TerminalScreen(
  environments: List<PnixEnvironment>,
  selectedEnvId: String?,
  terminalManager: TerminalSessionManager,
  onSelectEnvironment: (String) -> Unit,
  onInstall: () -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val chosenEnv =
    environments.firstOrNull { it.id == selectedEnvId } ?: environments.firstOrNull()

  var session by remember { mutableStateOf(chosenEnv?.let { terminalManager.existing(it.id) }) }
  var starting by remember { mutableStateOf(chosenEnv != null && session == null) }
  var sessionError by remember { mutableStateOf<String?>(null) }
  var terminalView by remember { mutableStateOf<TerminalView?>(null) }
  val ctrlActive = remember { mutableStateOf(false) }
  val altActive = remember { mutableStateOf(false) }

  LaunchedEffect(chosenEnv?.id) {
    val environment = chosenEnv ?: run {
      session = null
      starting = false
      sessionError = null
      return@LaunchedEffect
    }
    val existing = terminalManager.existing(environment.id)
    if (existing != null) {
      session = existing
      sessionError = null
      starting = false
      return@LaunchedEffect
    }
    session = null
    sessionError = null
    starting = true
    val created =
      withContext(Dispatchers.IO) {
        runCatching { terminalManager.ensureSession(environment) }
      }
    created
      .onSuccess { started ->
        session = started
        sessionError = null
      }
      .onFailure { error ->
        session = null
        sessionError = error.message ?: error.javaClass.simpleName
      }
    starting = false
  }

  val stateFlow: StateFlow<TerminalSessionState?> =
    remember(session) { session?.state ?: MutableStateFlow(null) }
  val sessionState by stateFlow.collectAsStateWithLifecycle()

  val restartShell: () -> Unit = {
    val environment = chosenEnv
    if (environment != null) {
      scope.launch {
        starting = true
        sessionError = null
        ctrlActive.value = false
        altActive.value = false
        terminalView?.clearModifiers()
        val restarted =
          withContext(Dispatchers.IO) {
            runCatching { terminalManager.restartSession(environment) }
          }
        restarted
          .onSuccess { started ->
            session = started
            sessionError = null
          }
          .onFailure { error ->
            session = null
            sessionError = error.message ?: error.javaClass.simpleName
          }
        starting = false
      }
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      terminalView?.bindSession(null)
      terminalView = null
    }
  }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(PnixColors.Ink)
        .imePadding()
        .windowInsetsPadding(
          WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
        ),
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      TerminalTopBar(
        environment = chosenEnv,
        state = sessionState,
        starting = starting,
        onBack = onBack,
        onRestart = restartShell,
        restartEnabled = chosenEnv != null && !starting,
        onKeyboard = { terminalView?.focusAndShowKeyboard() },
      )

      if (chosenEnv == null) {
        Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopCenter) {
          EmptyStateCard(
            icon = PnixIcons.Terminal,
            title = stringResource(R.string.terminal_no_env_title),
            body = stringResource(R.string.terminal_no_env_body),
            actionText = stringResource(R.string.terminal_no_env_action),
            onAction = onInstall,
          )
        }
        return@Column
      }

      if (environments.size > 1) {
        FlowRow(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          environments.forEach { env ->
            PnixPillButton(
              text = env.name,
              onClick = { onSelectEnvironment(env.id) },
              selected = env.id == chosenEnv.id,
              icon = if (env.id == chosenEnv.id) PnixIcons.Check else null,
            )
          }
        }
      }

      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .weight(1f)
            .padding(horizontal = 8.dp, vertical = 4.dp),
      ) {
        Surface(
          modifier = Modifier.fillMaxSize(),
          shape = RoundedCornerShape(14.dp),
          color = androidx.compose.ui.graphics.Color(0xFF0B1014),
          contentColor = PnixColors.Text,
          border = BorderStroke(1.dp, PnixColors.Outline),
        ) {
          Box(modifier = Modifier.fillMaxSize()) {
            when {
              starting -> {
                Row(
                  modifier = Modifier.align(Alignment.Center),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                  Text(
                    text = stringResource(R.string.terminal_starting_shell),
                    style = MonoSmallStyle,
                    color = PnixColors.Muted,
                  )
                }
              }
              sessionError != null -> {
                androidx.compose.material3.Text(
                  text = sessionError.orEmpty(),
                  style = MonoSmallStyle,
                  color = PnixColors.Coral,
                  modifier = Modifier.align(Alignment.Center).padding(16.dp),
                )
              }
              session != null -> {
                val activeSession = session
                AndroidView(
                  factory = { ctx ->
                    TerminalView(ctx).also { view ->
                      view.onModifiersChanged = { ctrl, alt ->
                        ctrlActive.value = ctrl
                        altActive.value = alt
                      }
                      terminalView = view
                      view.bindSession(activeSession)
                    }
                  },
                  update = { view -> view.bindSession(activeSession) },
                  modifier = Modifier.fillMaxSize(),
                )
              }
            }

            val exited = sessionState
            if (session != null && exited != null && !exited.running && exited.error == null) {
              Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp),
                shape = RoundedCornerShape(10.dp),
                color = PnixColors.Surface.copy(alpha = 0.94f),
                contentColor = PnixColors.Text,
                border = BorderStroke(1.dp, PnixColors.OutlineSoft),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text =
                      stringResource(
                        R.string.terminal_shell_exited,
                        exited.exitCode ?: -1,
                      ),
                    style = MonoSmallStyle,
                    color = PnixColors.Muted,
                  )
                  Text(
                    text = stringResource(R.string.terminal_restart),
                    style = MonoSmallStyle,
                    color = PnixColors.Mint,
                    fontWeight = FontWeight.Medium,
                    modifier =
                      Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { restartShell() }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                  )
                }
              }
            }
          }
        }
      }

      PnixDivider(color = PnixColors.Outline)
      ExtraKeysBar(
        view = terminalView,
        ctrlActive = ctrlActive.value,
        altActive = altActive.value,
        onPaste = { pasteClipboard(context, terminalView) },
      )
    }
  }
}

@Composable
private fun TerminalTopBar(
  environment: PnixEnvironment?,
  state: TerminalSessionState?,
  starting: Boolean,
  onBack: () -> Unit,
  onRestart: () -> Unit,
  restartEnabled: Boolean,
  onKeyboard: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    RoundIconButton(
      icon = PnixIcons.ArrowBack,
      contentDescription = stringResource(R.string.cd_navigate_back),
      onClick = onBack,
    )
    Spacer(Modifier.width(10.dp))
    Column(modifier = Modifier.weight(1f)) {
      val title =
        state?.title?.takeIf { it.isNotBlank() }
          ?: stringResource(R.string.terminal_title)
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = PnixColors.Text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      val subtitle =
        when {
          environment == null -> stringResource(R.string.terminal_subtitle)
          starting -> stringResource(R.string.terminal_starting_shell)
          state?.running == true -> "${environment.name} · ${state.columns}×${state.rows}"
          state?.exitCode != null -> stringResource(R.string.terminal_shell_exited, state.exitCode)
          else -> environment.name
        }
      Text(
        text = subtitle,
        style = MonoSmallStyle,
        color = PnixColors.Muted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
    RoundIconButton(
      icon = PnixIcons.Refresh,
      contentDescription = stringResource(R.string.terminal_restart),
      onClick = onRestart,
      enabled = restartEnabled,
      tint = PnixColors.Mint,
      background = PnixColors.Mint.copy(alpha = 0.12f),
    )
    Spacer(Modifier.width(8.dp))
    RoundIconButton(
      icon = PnixIcons.Keyboard,
      contentDescription = stringResource(R.string.terminal_toggle_keyboard),
      onClick = onKeyboard,
      tint = PnixColors.Cyan,
      background = PnixColors.Cyan.copy(alpha = 0.12f),
    )
  }
}

private data class ExtraKey(
  val label: String,
  val key: TerminalKey?,
  val modifier: Boolean = false,
  val altModifier: Boolean = false,
  val ctrlC: Boolean = false,
  val paste: Boolean = false,
)

@Composable
private fun ExtraKeysBar(
  view: TerminalView?,
  ctrlActive: Boolean,
  altActive: Boolean,
  onPaste: () -> Unit,
) {
  val keys =
    listOf(
      ExtraKey(stringResource(R.string.terminal_key_esc), TerminalKey.ESC),
      ExtraKey(stringResource(R.string.terminal_key_ctrl), null, modifier = true),
      ExtraKey(stringResource(R.string.terminal_key_alt), null, altModifier = true),
      ExtraKey(stringResource(R.string.terminal_key_tab), TerminalKey.TAB),
      ExtraKey(stringResource(R.string.terminal_key_ctrl_c), null, ctrlC = true),
      ExtraKey("↑", TerminalKey.UP),
      ExtraKey("↓", TerminalKey.DOWN),
      ExtraKey("←", TerminalKey.LEFT),
      ExtraKey("→", TerminalKey.RIGHT),
      ExtraKey(stringResource(R.string.terminal_key_home), TerminalKey.HOME),
      ExtraKey(stringResource(R.string.terminal_key_end), TerminalKey.END),
      ExtraKey(stringResource(R.string.terminal_key_pgup), TerminalKey.PAGE_UP),
      ExtraKey(stringResource(R.string.terminal_key_pgdn), TerminalKey.PAGE_DOWN),
      ExtraKey(stringResource(R.string.terminal_key_paste), null, paste = true),
    )
  LazyRow(
    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow),
    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    items(keys, key = { it.label + it.key?.name }) { item ->
      val active =
        (item.modifier && ctrlActive) || (item.altModifier && altActive)
      Surface(
        shape = RoundedCornerShape(7.dp),
        color = if (active) PnixColors.Mint.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (active) PnixColors.Mint else PnixColors.Text,
        border = BorderStroke(1.dp, if (active) PnixColors.Mint.copy(alpha = 0.55f) else PnixColors.OutlineSoft),
        modifier =
          Modifier
            .clip(RoundedCornerShape(7.dp))
            .clickable(enabled = view != null) {
              if (item.modifier) {
                view?.toggleCtrl()
              } else if (item.altModifier) {
                view?.toggleAlt()
              } else if (item.ctrlC) {
                view?.sendCtrlC()
              } else if (item.paste) {
                onPaste()
              } else if (item.key != null) {
                view?.sendExtraKey(item.key)
              }
            },
      ) {
        Text(
          text = item.label,
          style = MonoSmallStyle,
          fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          maxLines = 1,
        )
      }
    }
  }
}

private fun pasteClipboard(context: Context, view: TerminalView?) {
  if (view == null) return
  val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
  val clip = clipboard.primaryClip ?: return
  if (clip.itemCount <= 0) return
  val text = clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
  if (text.isNotEmpty()) view.pasteText(text)
}
