@file:OptIn(ExperimentalLayoutApi::class)

package io.indusy55.pnixgene.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.app.CatalogUiState
import io.indusy55.pnixgene.bridge.BridgeStatus
import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.model.HealthReport
import io.indusy55.pnixgene.core.model.HealthSeverity
import io.indusy55.pnixgene.core.model.InstallErrorCode
import io.indusy55.pnixgene.core.model.InstallState
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.ui.Samples
import io.indusy55.pnixgene.ui.components.Eyebrow
import io.indusy55.pnixgene.ui.components.HeroSurface
import io.indusy55.pnixgene.ui.components.InstallProgressPanel
import io.indusy55.pnixgene.ui.components.MonogramBadge
import io.indusy55.pnixgene.ui.components.PnixCard
import io.indusy55.pnixgene.ui.components.PnixDivider
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.components.PnixLinearProgress
import io.indusy55.pnixgene.ui.components.PnixLogo
import io.indusy55.pnixgene.ui.components.PnixPillButton
import io.indusy55.pnixgene.ui.components.PrimaryButton
import io.indusy55.pnixgene.ui.components.ScreenHeader
import io.indusy55.pnixgene.ui.components.SecondaryButton
import io.indusy55.pnixgene.ui.components.SectionTitle
import io.indusy55.pnixgene.ui.components.StatusPill
import io.indusy55.pnixgene.ui.theme.MonoSmallStyle
import io.indusy55.pnixgene.ui.theme.PnixColors
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme

@Composable
fun OverviewScreen(
  environments: List<PnixEnvironment>,
  catalog: CatalogUiState,
  launchMode: LaunchMode,
  healthReports: Map<String, HealthReport>,
  bridgeStatus: BridgeStatus,
  installState: InstallState,
  installError: InstallErrorCode?,
  onInstall: () -> Unit,
  onOpenEnvironments: () -> Unit,
  onOpenTerminal: (String) -> Unit,
  onOpenWorkbench: (String) -> Unit,
  onOpenHealth: (String) -> Unit,
  onBrowseApps: () -> Unit,
  onOpenApp: (PnixEnvironment, DesktopEntry) -> Unit,
  onSetLaunchMode: (LaunchMode) -> Unit,
  modifier: Modifier = Modifier,
) {
  val environment = environments.firstOrNull()
  val showInstallPanel = installError != null || installState is InstallState.Running || installState is InstallState.Failed
  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(PnixColors.Ink)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .widthIn(max = 1080.dp)
          .align(Alignment.TopCenter)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp),
    ) {
      Spacer(Modifier.height(8.dp))
      OverviewTopBar()
      Spacer(Modifier.height(18.dp))

      HeroSurface {
        Column(modifier = Modifier.padding(22.dp)) {
          Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f)) {
              Eyebrow(stringResource(R.string.overview_eyebrow))
              Spacer(Modifier.height(12.dp))
              Text(
                text = stringResource(R.string.overview_title),
                style = MaterialTheme.typography.displaySmall,
                color = PnixColors.Text,
              )
              Spacer(Modifier.height(10.dp))
              Text(
                text = stringResource(R.string.overview_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = PnixColors.Muted,
              )
            }
            Spacer(Modifier.width(12.dp))
            PnixLogo(size = 64.dp)
          }
          Spacer(Modifier.height(20.dp))
          PnixDivider(color = PnixColors.Mint.copy(alpha = 0.16f))
          Spacer(Modifier.height(14.dp))
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HeroMetric(
              label = stringResource(R.string.overview_metric_base),
              value = stringResource(R.string.overview_metric_base_value),
              modifier = Modifier.weight(1f),
            )
            HeroMetric(
              label = stringResource(R.string.overview_metric_distro),
              value = stringResource(R.string.overview_metric_distro_value),
              modifier = Modifier.weight(1f),
            )
            HeroMetric(
              label = stringResource(R.string.overview_metric_display),
              value = stringResource(R.string.overview_metric_display_value),
              modifier = Modifier.weight(1f),
            )
          }
          Spacer(Modifier.height(20.dp))
          BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val narrow = maxWidth < 330.dp
            if (narrow) {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroActions(environment, onInstall, onOpenWorkbench, onOpenTerminal, Modifier.fillMaxWidth())
              }
            } else {
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                HeroActions(environment, onInstall, onOpenWorkbench, onOpenTerminal)
              }
            }
          }
        }
      }

      if (showInstallPanel) {
        Spacer(Modifier.height(16.dp))
        InstallProgressPanel(
          installState = installState,
          installError = installError,
          onRetry = onInstall,
          showCompleted = false,
        )
      }

      if (environment != null) {
        Spacer(Modifier.height(24.dp))
        SectionTitle(stringResource(R.string.overview_env_title))
        Spacer(Modifier.height(10.dp))
        EnvironmentOverviewCard(
          environment = environment,
          report = healthReports[environment.id],
          onOpenWorkbench = { onOpenWorkbench(environment.id) },
          onOpenTerminal = { onOpenTerminal(environment.id) },
          onOpenHealth = { onOpenHealth(environment.id) },
        )
      }

      Spacer(Modifier.height(24.dp))
      SectionTitle(stringResource(R.string.overview_launch_mode_title))
      Spacer(Modifier.height(10.dp))
      Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        LaunchModeCard(
          title = stringResource(R.string.overview_mode_single),
          body = stringResource(R.string.overview_mode_single_short),
          selected = launchMode == LaunchMode.SINGLE_APP,
          onClick = { onSetLaunchMode(LaunchMode.SINGLE_APP) },
          modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        LaunchModeCard(
          title = stringResource(R.string.overview_mode_multi),
          body = stringResource(R.string.overview_mode_multi_short),
          selected = launchMode == LaunchMode.MULTI_WINDOW,
          onClick = { onSetLaunchMode(LaunchMode.MULTI_WINDOW) },
          modifier = Modifier.weight(1f).fillMaxHeight(),
        )
      }

      Spacer(Modifier.height(24.dp))
      SectionTitle(
        text = stringResource(R.string.overview_apps_title),
        trailing = {
          PnixPillButton(
            text = stringResource(R.string.overview_apps_browse),
            onClick = onBrowseApps,
            icon = PnixIcons.ChevronRight,
          )
        },
      )
      Spacer(Modifier.height(10.dp))
      AppsOverviewCard(
        environment = environment,
        catalog = catalog,
        onBrowseApps = onBrowseApps,
        onOpenApp = onOpenApp,
      )

      Spacer(Modifier.height(24.dp))
      SectionTitle(stringResource(R.string.overview_bridge_title))
      Spacer(Modifier.height(10.dp))
      BridgeOverviewCard(bridgeStatus = bridgeStatus)

      Spacer(Modifier.height(24.dp))
      SectionTitle(stringResource(R.string.overview_stack_title))
      Spacer(Modifier.height(10.dp))
      RuntimeStackCard()

      Spacer(Modifier.height(28.dp))
    }
  }
}

@Composable
private fun OverviewTopBar() {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      PnixLogo(size = 34.dp)
      Spacer(Modifier.width(10.dp))
      Column {
        Text(
          text = stringResource(R.string.app_name),
          style = MaterialTheme.typography.titleLarge,
          color = PnixColors.Text,
        )
        Text(
          text = stringResource(R.string.badge_debian) + " · " + stringResource(R.string.badge_wayland),
          style = MonoSmallStyle,
          color = PnixColors.Muted,
        )
      }
    }
    StatusPill(
      text = stringResource(R.string.badge_rootless),
      color = PnixColors.Mint,
      icon = PnixIcons.Shield,
    )
  }
}

@Composable
private fun HeroMetric(label: String, value: String, modifier: Modifier = Modifier) {
  Column(modifier = modifier) {
    Text(text = label, style = MaterialTheme.typography.labelSmall, color = PnixColors.Mint.copy(alpha = 0.86f))
    Spacer(Modifier.height(4.dp))
    Text(text = value, style = MaterialTheme.typography.bodyMedium, color = PnixColors.Text)
  }
}

@Composable
private fun HeroActions(
  environment: PnixEnvironment?,
  onInstall: () -> Unit,
  onOpenWorkbench: (String) -> Unit,
  onOpenTerminal: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (environment == null) {
    PrimaryButton(
      text = stringResource(R.string.overview_empty_action),
      onClick = onInstall,
      icon = PnixIcons.Download,
      modifier = modifier,
    )
  } else {
    PrimaryButton(
      text = stringResource(R.string.overview_env_open_workbench),
      onClick = { onOpenWorkbench(environment.id) },
      icon = PnixIcons.Desktop,
      modifier = modifier,
    )
    SecondaryButton(
      text = stringResource(R.string.overview_env_open_terminal),
      onClick = { onOpenTerminal(environment.id) },
      icon = PnixIcons.Terminal,
      modifier = modifier,
    )
  }
}

@Composable
private fun EnvironmentOverviewCard(
  environment: PnixEnvironment,
  report: HealthReport?,
  onOpenWorkbench: () -> Unit,
  onOpenTerminal: () -> Unit,
  onOpenHealth: () -> Unit,
) {
  PnixCard(modifier = Modifier.fillMaxWidth(), borderColor = PnixColors.Debian.copy(alpha = 0.26f)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      MonogramBadge(
        name = "D",
        seed = environment.id,
        accentOverride = PnixColors.Debian,
        size = 50.dp,
      )
      Spacer(Modifier.width(14.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = environment.name,
          style = MaterialTheme.typography.titleLarge,
          color = PnixColors.Text,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
          text = stringResource(R.string.environment_detail_meta, environment.arch),
          style = MaterialTheme.typography.bodySmall,
          color = PnixColors.Muted,
        )
      }
      StatusPill(
        text = stringResource(R.string.overview_env_ready),
        color = PnixColors.Mint,
        icon = PnixIcons.Check,
      )
    }
    if (report != null) {
      Spacer(Modifier.height(16.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = stringResource(R.string.overview_env_health, report.score),
          style = MaterialTheme.typography.labelMedium,
          color = if (report.score >= 85) PnixColors.Mint else PnixColors.Amber,
        )
        Text(
          text =
            "${report.checks.count { it.severity == HealthSeverity.OK || it.severity == HealthSeverity.INFO }}/${report.checks.size}",
          style = MonoSmallStyle,
          color = PnixColors.Muted,
        )
      }
      Spacer(Modifier.height(8.dp))
      PnixLinearProgress(
        progress = report.score / 100f,
        color = if (report.score >= 85) PnixColors.Mint else PnixColors.Amber,
      )
    }
    Spacer(Modifier.height(16.dp))
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      PrimaryButton(
        text = stringResource(R.string.overview_env_open_workbench),
        onClick = onOpenWorkbench,
        icon = PnixIcons.Desktop,
      )
      SecondaryButton(
        text = stringResource(R.string.overview_env_open_terminal),
        onClick = onOpenTerminal,
        icon = PnixIcons.Terminal,
      )
      PnixPillButton(
        text = stringResource(R.string.overview_env_check_health),
        onClick = onOpenHealth,
        icon = PnixIcons.Build,
      )
    }
  }
}

@Composable
private fun LaunchModeCard(
  title: String,
  body: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  PnixCard(
    modifier = modifier,
    onClick = onClick,
    contentPadding = PaddingValues(14.dp),
    borderColor = if (selected) PnixColors.Mint.copy(alpha = 0.55f) else PnixColors.OutlineSoft,
    background = if (selected) PnixColors.Mint.copy(alpha = 0.08f) else PnixColors.Surface,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = if (selected) PnixColors.Mint else PnixColors.Text,
        modifier = Modifier.weight(1f),
      )
      RadioButton(selected = selected, onClick = null)
    }
    Spacer(Modifier.height(8.dp))
    Text(text = body, style = MaterialTheme.typography.bodySmall, color = PnixColors.Muted)
  }
}

@Composable
private fun AppsOverviewCard(
  environment: PnixEnvironment?,
  catalog: CatalogUiState,
  onBrowseApps: () -> Unit,
  onOpenApp: (PnixEnvironment, DesktopEntry) -> Unit,
) {
  PnixCard(modifier = Modifier.fillMaxWidth()) {
    if (environment != null && catalog.entries.isNotEmpty()) {
      Text(
        text = stringResource(R.string.overview_apps_count, catalog.entries.size),
        style = MaterialTheme.typography.bodyMedium,
        color = PnixColors.Muted,
      )
      Spacer(Modifier.height(12.dp))
      LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 2.dp),
      ) {
        items(catalog.entries.take(8), key = { it.id }) { entry ->
          QuickAppTile(entry = entry, onClick = { onOpenApp(environment, entry) })
        }
      }
    } else {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.overview_apps_none),
            style = MaterialTheme.typography.titleSmall,
            color = PnixColors.Text,
          )
          Spacer(Modifier.height(4.dp))
          Text(
            text = stringResource(R.string.overview_quick_empty),
            style = MaterialTheme.typography.bodySmall,
            color = PnixColors.Muted,
          )
        }
        Spacer(Modifier.width(12.dp))
        PnixPillButton(
          text = stringResource(R.string.overview_apps_browse),
          onClick = onBrowseApps,
          icon = PnixIcons.Apps,
        )
      }
    }
  }
}

@Composable
private fun QuickAppTile(entry: DesktopEntry, onClick: () -> Unit) {
  Column(
    modifier =
      Modifier
        .width(82.dp)
        .clip(RoundedCornerShape(16.dp))
        .clickable(onClick = onClick)
        .padding(vertical = 6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    MonogramBadge(name = entry.name, seed = entry.id, size = 52.dp)
    Spacer(Modifier.height(7.dp))
    Text(
      text = entry.name,
      style = MaterialTheme.typography.labelMedium,
      color = PnixColors.Text,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun BridgeOverviewCard(bridgeStatus: BridgeStatus) {
  PnixCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)) {
    BridgeStatusRow(
      icon = PnixIcons.Desktop,
      label = stringResource(R.string.overview_bridge_wayland),
      detail = stringResource(R.string.overview_bridge_wayland_value),
      pillText = stringResource(R.string.badge_wayland),
      pillColor = PnixColors.Cyan,
    )
    PnixDivider()
    BridgeStatusRow(
      icon = PnixIcons.Share,
      label = stringResource(R.string.overview_bridge_control),
      detail = null,
      pillText =
        stringResource(
          if (bridgeStatus.controlActive) R.string.overview_bridge_status_active
          else R.string.overview_bridge_status_idle,
        ),
      pillColor = if (bridgeStatus.controlActive) PnixColors.Mint else PnixColors.Faint,
    )
    PnixDivider()
    BridgeStatusRow(
      icon = PnixIcons.GraphicEq,
      label = stringResource(R.string.overview_bridge_audio),
      detail = bridgeStatus.audioError,
      pillText =
        stringResource(
          when {
            bridgeStatus.audioActive -> R.string.overview_bridge_status_active
            bridgeStatus.audioError != null -> R.string.overview_bridge_status_unavailable
            else -> R.string.overview_bridge_status_idle
          },
        ),
      pillColor =
        when {
          bridgeStatus.audioActive -> PnixColors.Mint
          bridgeStatus.audioError != null -> PnixColors.Coral
          else -> PnixColors.Faint
        },
    )
  }
}

@Composable
private fun BridgeStatusRow(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  label: String,
  detail: String?,
  pillText: String,
  pillColor: Color,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier =
        Modifier
          .size(36.dp)
          .clip(RoundedCornerShape(12.dp))
          .background(PnixColors.SurfaceRaised),
      contentAlignment = Alignment.Center,
    ) {
      Icon(imageVector = icon, contentDescription = null, tint = PnixColors.Cyan, modifier = Modifier.size(18.dp))
    }
    Spacer(Modifier.width(12.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(text = label, style = MaterialTheme.typography.bodyMedium, color = PnixColors.Text)
      if (!detail.isNullOrBlank()) {
        Text(
          text = detail,
          style = MaterialTheme.typography.bodySmall,
          color = PnixColors.Muted,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    Spacer(Modifier.width(8.dp))
    StatusPill(text = pillText, color = pillColor)
  }
}

@Composable
private fun RuntimeStackCard() {
  val rows =
    listOf(
      Triple(
        stringResource(R.string.overview_stack_runtime_label),
        stringResource(R.string.overview_stack_runtime_value),
        PnixColors.Mint,
      ),
      Triple(
        stringResource(R.string.overview_stack_display_label),
        stringResource(R.string.overview_stack_display_value),
        PnixColors.Cyan,
      ),
      Triple(
        stringResource(R.string.overview_stack_input_label),
        stringResource(R.string.overview_stack_input_value),
        PnixColors.Amber,
      ),
      Triple(
        stringResource(R.string.overview_stack_audio_label),
        stringResource(R.string.overview_stack_audio_value),
        PnixColors.Amber,
      ),
      Triple(
        stringResource(R.string.overview_stack_xdg_label),
        stringResource(R.string.overview_stack_xdg_value),
        PnixColors.Cyan,
      ),
    )
  PnixCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
    rows.forEachIndexed { index, (label, value, color) ->
      Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.Top,
      ) {
        Box(
          modifier =
            Modifier
              .padding(top = 5.dp)
              .size(8.dp)
              .clip(CircleShape)
              .background(color),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(text = label, style = MaterialTheme.typography.labelSmall, color = PnixColors.Muted)
          Spacer(Modifier.height(3.dp))
          Text(text = value, style = MaterialTheme.typography.bodyMedium, color = PnixColors.Text)
        }
      }
      if (index != rows.lastIndex) PnixDivider()
    }
  }
}

@Preview(name = "Phone", widthDp = 412, heightDp = 1100, showBackground = true)
@Preview(name = "Tablet", widthDp = 1100, heightDp = 900, showBackground = true)
@Composable
private fun OverviewScreenPreview() {
  PnixgeneTheme(darkTheme = true, dynamicColor = false) {
    OverviewScreen(
      environments = listOf(Samples.environment),
      catalog = CatalogUiState(envId = Samples.environment.id, entries = Samples.entries, hasScanned = true),
      launchMode = LaunchMode.SINGLE_APP,
      healthReports = mapOf(Samples.environment.id to Samples.health),
      bridgeStatus = BridgeStatus(controlActive = true, audioActive = true),
      installState = InstallState.Idle,
      installError = null,
      onInstall = {},
      onOpenEnvironments = {},
      onOpenTerminal = {},
      onOpenWorkbench = {},
      onOpenHealth = {},
      onBrowseApps = {},
      onOpenApp = { _, _ -> },
      onSetLaunchMode = {},
    )
  }
}

@Preview(name = "Light phone", widthDp = 412, heightDp = 1100, showBackground = true)
@Composable
private fun OverviewScreenLightPreview() {
  PnixgeneTheme(darkTheme = false, dynamicColor = false) {
    OverviewScreen(
      environments = listOf(Samples.environment),
      catalog = CatalogUiState(envId = Samples.environment.id, entries = Samples.entries, hasScanned = true),
      launchMode = LaunchMode.SINGLE_APP,
      healthReports = mapOf(Samples.environment.id to Samples.health),
      bridgeStatus = BridgeStatus(controlActive = true, audioActive = true),
      installState = InstallState.Idle,
      installError = null,
      onInstall = {},
      onOpenEnvironments = {},
      onOpenTerminal = {},
      onOpenWorkbench = {},
      onOpenHealth = {},
      onBrowseApps = {},
      onOpenApp = { _, _ -> },
      onSetLaunchMode = {},
    )
  }
}

@Preview(name = "Empty phone", widthDp = 412, heightDp = 900, showBackground = true)
@Composable
private fun OverviewScreenEmptyPreview() {
  PnixgeneTheme(darkTheme = true, dynamicColor = false) {
    OverviewScreen(
      environments = emptyList(),
      catalog = CatalogUiState(),
      launchMode = LaunchMode.SINGLE_APP,
      healthReports = emptyMap(),
      bridgeStatus = BridgeStatus(),
      installState = InstallState.Idle,
      installError = null,
      onInstall = {},
      onOpenEnvironments = {},
      onOpenTerminal = {},
      onOpenWorkbench = {},
      onOpenHealth = {},
      onBrowseApps = {},
      onOpenApp = { _, _ -> },
      onSetLaunchMode = {},
    )
  }
}
