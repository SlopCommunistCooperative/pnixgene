package io.indusy55.pnixgene.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.core.deb.ImportedDeb
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.ui.components.PnixCard
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.components.PnixLinearProgress
import io.indusy55.pnixgene.ui.components.PnixPillButton
import io.indusy55.pnixgene.ui.components.PrimaryButton
import io.indusy55.pnixgene.ui.components.RoundIconButton
import io.indusy55.pnixgene.ui.components.SecondaryButton
import io.indusy55.pnixgene.ui.components.SectionTitle
import io.indusy55.pnixgene.ui.components.StatusPill
import io.indusy55.pnixgene.ui.theme.MonoSmallStyle
import io.indusy55.pnixgene.ui.theme.PnixColors
import java.util.Locale

enum class DebInstallPhase {
  LOADING,
  READY,
  INSTALLING,
  SUCCESS,
  FAILED,
}

data class DebInstallUiState(
  val phase: DebInstallPhase = DebInstallPhase.LOADING,
  val environments: List<PnixEnvironment> = emptyList(),
  val selectedEnvId: String? = null,
  val deb: ImportedDeb? = null,
  val errorDetail: String? = null,
  val lines: List<String> = emptyList(),
  val exitCode: Int? = null,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DebInstallScreen(
  state: DebInstallUiState,
  onSelectEnvironment: (String) -> Unit,
  onInstall: () -> Unit,
  onOpenApp: () -> Unit,
  onClose: () -> Unit,
) {
  val context = LocalContext.current
  val logScroll = rememberScrollState()
  androidx.compose.runtime.LaunchedEffect(state.lines.size) {
    logScroll.scrollTo(logScroll.maxValue)
  }
  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(PnixColors.Ink)
        .windowInsetsPadding(
          WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
        ),
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .widthIn(max = 760.dp)
          .align(Alignment.TopCenter)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 18.dp, vertical = 8.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        RoundIconButton(
          icon = PnixIcons.ArrowBack,
          contentDescription = stringResource(R.string.cd_navigate_back),
          onClick = onClose,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.deb_title),
            style = MaterialTheme.typography.headlineSmall,
            color = PnixColors.Text,
          )
          Text(
            text = stringResource(R.string.deb_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = PnixColors.Muted,
          )
        }
      }
      Spacer(Modifier.height(16.dp))

      PnixCard(modifier = Modifier.fillMaxWidth(), borderColor = PnixColors.Cyan.copy(alpha = 0.28f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = PnixColors.Cyan.copy(alpha = 0.13f),
            modifier = Modifier.size(42.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(PnixIcons.FolderOpen, contentDescription = null, tint = PnixColors.Cyan, modifier = Modifier.size(21.dp))
            }
          }
          Spacer(Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = state.deb?.displayName ?: stringResource(R.string.deb_reading),
              style = MaterialTheme.typography.titleMedium,
              color = PnixColors.Text,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            state.deb?.let { deb ->
              Text(
                text = deb.sizeBytes.asReadableSize(),
                style = MonoSmallStyle,
                color = PnixColors.Muted,
              )
            }
          }
          when (state.phase) {
            DebInstallPhase.LOADING, DebInstallPhase.INSTALLING -> CircularProgressIndicator(
              modifier = Modifier.size(20.dp),
              strokeWidth = 2.dp,
            )
            DebInstallPhase.SUCCESS -> StatusPill(
              text = stringResource(R.string.deb_installed),
              color = PnixColors.Mint,
              icon = PnixIcons.CheckCircle,
            )
            DebInstallPhase.FAILED -> StatusPill(
              text = stringResource(R.string.deb_failed),
              color = PnixColors.Coral,
              icon = PnixIcons.Warning,
            )
            DebInstallPhase.READY -> StatusPill(
              text = stringResource(R.string.deb_ready),
              color = PnixColors.Cyan,
              icon = PnixIcons.CheckCircle,
            )
          }
        }

        if (state.phase == DebInstallPhase.LOADING) {
          Spacer(Modifier.height(12.dp))
          PnixLinearProgress(progress = null)
        }

        if (state.errorDetail != null && state.phase != DebInstallPhase.INSTALLING) {
          Spacer(Modifier.height(12.dp))
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = PnixColors.Coral.copy(alpha = 0.1f),
            border = BorderStroke(1.dp, PnixColors.Coral.copy(alpha = 0.32f)),
          ) {
            Text(
              text = state.errorDetail,
              style = MonoSmallStyle,
              color = PnixColors.Coral,
              modifier = Modifier.fillMaxWidth().padding(12.dp),
            )
          }
        }

        if (state.phase == DebInstallPhase.READY || state.phase == DebInstallPhase.FAILED) {
          if (state.environments.isEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
              text = stringResource(R.string.deb_no_environment),
              style = MaterialTheme.typography.bodyMedium,
              color = PnixColors.Muted,
            )
            Spacer(Modifier.height(12.dp))
            PrimaryButton(
              text = stringResource(R.string.deb_open_app),
              onClick = onOpenApp,
              icon = PnixIcons.Apps,
            )
          } else {
            Spacer(Modifier.height(14.dp))
            Text(
              text = stringResource(R.string.deb_choose_environment),
              style = MaterialTheme.typography.titleSmall,
              color = PnixColors.Text,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              state.environments.forEach { environment ->
                PnixPillButton(
                  text = environment.name,
                  onClick = { onSelectEnvironment(environment.id) },
                  selected = environment.id == state.selectedEnvId,
                )
              }
            }
            Spacer(Modifier.height(14.dp))
            PrimaryButton(
              text =
                if (state.phase == DebInstallPhase.FAILED) stringResource(R.string.deb_retry_install)
                else stringResource(R.string.deb_install_action),
              onClick = onInstall,
              enabled = state.selectedEnvId != null && state.deb != null,
              icon = PnixIcons.Download,
            )
          }
        }

        if (state.phase == DebInstallPhase.SUCCESS) {
          Spacer(Modifier.height(12.dp))
          Text(
            text = stringResource(R.string.deb_success_body),
            style = MaterialTheme.typography.bodyMedium,
            color = PnixColors.Muted,
          )
          Spacer(Modifier.height(14.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(
              text = stringResource(R.string.deb_done),
              onClick = onClose,
              icon = PnixIcons.Check,
            )
            SecondaryButton(
              text = stringResource(R.string.deb_open_app),
              onClick = onOpenApp,
              icon = PnixIcons.Apps,
            )
          }
        }
      }

      if (state.lines.isNotEmpty() || state.phase == DebInstallPhase.INSTALLING) {
        Spacer(Modifier.height(18.dp))
        SectionTitle(stringResource(R.string.deb_log_title))
        Spacer(Modifier.height(8.dp))
        Surface(
          modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 360.dp),
          shape = RoundedCornerShape(14.dp),
          color = PnixColors.Surface.copy(alpha = 0.9f),
          border = BorderStroke(1.dp, PnixColors.OutlineSoft),
        ) {
          Text(
            text =
              if (state.lines.isEmpty()) stringResource(R.string.deb_installing)
              else state.lines.joinToString("\n"),
            style = MonoSmallStyle,
            color = PnixColors.Text.copy(alpha = 0.9f),
            modifier =
              Modifier
                .fillMaxWidth()
                .verticalScroll(logScroll)
                .padding(12.dp),
          )
        }
      }
      Spacer(Modifier.height(28.dp))
    }
  }
}

private fun Long.asReadableSize(): String {
  if (this < 1024) return "$this B"
  val units = arrayOf("KB", "MB", "GB")
  var value = this.toDouble()
  var index = -1
  while (value >= 1024.0 && index < units.lastIndex) {
    value /= 1024.0
    index++
  }
  return String.format(Locale.US, "%.1f %s", value, units[index])
}
