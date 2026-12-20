@file:OptIn(ExperimentalLayoutApi::class)

package io.indusy55.pnixgene.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.app.TerminalEntry
import io.indusy55.pnixgene.app.TerminalUiState
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.ui.Samples
import io.indusy55.pnixgene.ui.components.EmptyStateCard
import io.indusy55.pnixgene.ui.components.PnixDivider
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.components.PnixPillButton
import io.indusy55.pnixgene.ui.components.RoundIconButton
import io.indusy55.pnixgene.ui.components.ScreenHeader
import io.indusy55.pnixgene.ui.components.StatusPill
import io.indusy55.pnixgene.ui.launchErrorMessage
import io.indusy55.pnixgene.ui.theme.MonoSmallStyle
import io.indusy55.pnixgene.ui.theme.MonoStyle
import io.indusy55.pnixgene.ui.theme.PnixColors
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme

private data class QuickCommand(val labelRes: Int, val commandRes: Int)

private val quickCommands =
  listOf(
    QuickCommand(R.string.terminal_quick_os, R.string.terminal_cmd_os),
    QuickCommand(R.string.terminal_quick_kernel, R.string.terminal_cmd_kernel),
    QuickCommand(R.string.terminal_quick_disk, R.string.terminal_cmd_disk),
    QuickCommand(R.string.terminal_quick_packages, R.string.terminal_cmd_packages),
    QuickCommand(R.string.terminal_quick_id, R.string.terminal_cmd_id),
  )

@Composable
fun TerminalScreen(
  environments: List<PnixEnvironment>,
  terminal: TerminalUiState,
  onSelectEnvironment: (String) -> Unit,
  onRunCommand: (String) -> Unit,
  onStopCommand: () -> Unit,
  onClear: () -> Unit,
  onInstall: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var command by rememberSaveable { mutableStateOf("") }
  val environment = environments.firstOrNull { it.id == terminal.envId } ?: environments.firstOrNull()

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(PnixColors.Ink)
        .imePadding()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .widthIn(max = 1080.dp)
          .align(Alignment.TopCenter)
          .padding(horizontal = 20.dp),
    ) {
      Spacer(Modifier.height(8.dp))
      ScreenHeader(
        title = stringResource(R.string.terminal_title),
        subtitle = stringResource(R.string.terminal_subtitle),
        trailing = {
          RoundIconButton(
            icon = PnixIcons.Delete,
            contentDescription = stringResource(R.string.terminal_clear_scrollback),
            onClick = onClear,
            enabled = !terminal.running && terminal.entries.isNotEmpty(),
          )
        },
      )

      if (environment == null) {
        Spacer(Modifier.height(20.dp))
        Column(
          modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        ) {
          EmptyStateCard(
            icon = PnixIcons.Terminal,
            title = stringResource(R.string.terminal_no_env_title),
            body = stringResource(R.string.terminal_no_env_body),
            actionText = stringResource(R.string.terminal_no_env_action),
            onAction = onInstall,
          )
        }
      } else {
        if (environments.size > 1) {
          Spacer(Modifier.height(14.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            environments.forEach { env ->
              PnixPillButton(
                text = env.name,
                onClick = { onSelectEnvironment(env.id) },
                selected = env.id == environment.id,
                icon = if (env.id == environment.id) PnixIcons.Check else null,
              )
            }
          }
        }
        Spacer(Modifier.height(14.dp))

        Surface(
          modifier = Modifier.fillMaxWidth().weight(1f),
          shape = RoundedCornerShape(22.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          contentColor = PnixColors.Text,
          border = BorderStroke(1.dp, PnixColors.Outline),
        ) {
          Column(modifier = Modifier.fillMaxSize()) {
            Row(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .background(PnixColors.Surface)
                  .padding(horizontal = 14.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(9.dp).background(PnixColors.Coral, CircleShape))
                Box(Modifier.size(9.dp).background(PnixColors.Amber, CircleShape))
                Box(Modifier.size(9.dp).background(PnixColors.Mint, CircleShape))
              }
              Spacer(Modifier.width(12.dp))
              Text(
                text = "root@${environment.id}",
                style = MonoSmallStyle,
                color = PnixColors.Mint,
                modifier = Modifier.weight(1f),
              )
              StatusPill(
                text =
                  stringResource(
                    if (terminal.running) R.string.terminal_running_indicator
                    else R.string.terminal_idle_indicator,
                    environment.name,
                  ),
                color = if (terminal.running) PnixColors.Amber else PnixColors.Mint,
              )
            }
            PnixDivider(color = PnixColors.Outline)
            val scrollState = rememberScrollState()
            LaunchedEffect(terminal.entries.size) {
              scrollState.animateScrollTo(scrollState.maxValue)
            }
            Column(
              modifier =
                Modifier
                  .weight(1f)
                  .fillMaxWidth()
                  .verticalScroll(scrollState)
                  .padding(horizontal = 14.dp, vertical = 12.dp),
              verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
              val entries =
                terminal.entries.ifEmpty {
                  listOf(TerminalEntry.Welcome(environment.name))
                }
              entries.forEach { entry -> TerminalEntryRow(entry) }
              if (terminal.running) {
                Text(
                  text = "▍ ${terminal.activeCommand.orEmpty()}",
                  style = MonoSmallStyle,
                  color = PnixColors.Faint,
                )
              }
            }
            PnixDivider(color = PnixColors.Outline)
            LazyRow(
              modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              items(quickCommands, key = { it.commandRes }) { quick ->
                val commandText = stringResource(quick.commandRes)
                PnixPillButton(
                  text = stringResource(quick.labelRes),
                  onClick = { onRunCommand(commandText) },
                  enabled = !terminal.running,
                )
              }
            }
            PnixDivider(color = PnixColors.Outline)
            Row(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                color = PnixColors.Surface,
                border = BorderStroke(1.dp, PnixColors.OutlineSoft),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = "$",
                    style = MonoStyle,
                    color = PnixColors.Mint,
                  )
                  Spacer(Modifier.width(8.dp))
                  Box(modifier = Modifier.weight(1f)) {
                    if (command.isEmpty()) {
                      Text(
                        text = stringResource(R.string.terminal_placeholder),
                        style = MonoSmallStyle,
                        color = PnixColors.Faint,
                        modifier = Modifier.padding(vertical = 12.dp),
                      )
                    }
                    BasicTextField(
                      value = command,
                      onValueChange = { command = it },
                      enabled = !terminal.running,
                      singleLine = true,
                      textStyle = MonoStyle.copy(color = PnixColors.Text),
                      cursorBrush = SolidColor(PnixColors.Mint),
                      keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                      keyboardActions =
                        KeyboardActions(
                          onSend = {
                            val trimmed = command.trim()
                            if (trimmed.isNotEmpty() && !terminal.running) {
                              onRunCommand(trimmed)
                              command = ""
                            }
                          },
                        ),
                      modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    )
                  }
                }
              }
              Spacer(Modifier.width(10.dp))
              if (terminal.running) {
                RoundIconButton(
                  icon = PnixIcons.Stop,
                  contentDescription = stringResource(R.string.action_stop),
                  onClick = onStopCommand,
                  tint = PnixColors.Coral,
                  background = PnixColors.Coral.copy(alpha = 0.14f),
                )
              } else {
                RoundIconButton(
                  icon = PnixIcons.Play,
                  contentDescription = stringResource(R.string.action_run),
                  onClick = {
                    val trimmed = command.trim()
                    if (trimmed.isNotEmpty()) {
                      onRunCommand(trimmed)
                      command = ""
                    }
                  },
                  tint = PnixColors.Mint,
                  background = PnixColors.Mint.copy(alpha = 0.13f),
                )
              }
            }
          }
        }
        Spacer(Modifier.height(14.dp))
      }
    }
  }
}

@Composable
private fun TerminalEntryRow(entry: TerminalEntry) {
  val context = LocalContext.current
  when (entry) {
    is TerminalEntry.Welcome ->
      Text(
        text = stringResource(R.string.terminal_welcome, entry.envName),
        style = MonoSmallStyle,
        color = PnixColors.Muted,
      )
    is TerminalEntry.Command ->
      Text(
        text = stringResource(R.string.terminal_started, entry.text),
        style = MonoStyle,
        color = PnixColors.Mint,
      )
    is TerminalEntry.Output ->
      Text(
        text = entry.text,
        style = MonoSmallStyle,
        color = PnixColors.Text.copy(alpha = 0.90f),
      )
    is TerminalEntry.Exit ->
      Text(
        text = stringResource(R.string.terminal_exit_code, entry.code),
        style = MonoSmallStyle,
        color = if (entry.code == 0) PnixColors.Muted else PnixColors.Amber,
      )
    is TerminalEntry.Failure ->
      Text(
        text = stringResource(R.string.terminal_process_error, launchErrorMessage(context, entry.error)),
        style = MonoSmallStyle,
        color = PnixColors.Coral,
      )
  }
}

@Preview(name = "Phone", widthDp = 412, heightDp = 900, showBackground = true)
@Preview(name = "Tablet", widthDp = 1100, heightDp = 820, showBackground = true)
@Composable
private fun TerminalScreenPreview() {
  PnixgeneTheme(darkTheme = true, dynamicColor = false) {
    TerminalScreen(
      environments = listOf(Samples.environment),
      terminal =
        TerminalUiState(
          envId = Samples.environment.id,
          entries =
            listOf(
              TerminalEntry.Welcome(Samples.environment.name),
              TerminalEntry.Command("cat /etc/os-release"),
              TerminalEntry.Output("PRETTY_NAME=\"Debian GNU/Linux 13 (trixie)\""),
              TerminalEntry.Output("VERSION_CODENAME=trixie"),
              TerminalEntry.Output("VERSION_ID=\"13\""),
              TerminalEntry.Exit(0),
            ),
        ),
      onSelectEnvironment = {},
      onRunCommand = {},
      onStopCommand = {},
      onClear = {},
      onInstall = {},
    )
  }
}
