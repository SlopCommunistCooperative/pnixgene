@file:OptIn(ExperimentalLayoutApi::class)

package io.indusy55.pnixgene.ui.screens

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.app.PackageTask
import io.indusy55.pnixgene.app.PackageTaskState
import io.indusy55.pnixgene.core.model.HealthCheckId
import io.indusy55.pnixgene.core.model.HealthFinding
import io.indusy55.pnixgene.core.model.HealthReport
import io.indusy55.pnixgene.core.model.HealthSeverity
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.ui.Samples
import io.indusy55.pnixgene.ui.components.EmptyStateCard
import io.indusy55.pnixgene.ui.components.ErrorNotice
import io.indusy55.pnixgene.ui.components.Eyebrow
import io.indusy55.pnixgene.ui.components.MonogramBadge
import io.indusy55.pnixgene.ui.components.PnixCard
import io.indusy55.pnixgene.ui.components.PnixDivider
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.components.PnixLinearProgress
import io.indusy55.pnixgene.ui.components.PnixPillButton
import io.indusy55.pnixgene.ui.components.PrimaryButton
import io.indusy55.pnixgene.ui.components.RoundIconButton
import io.indusy55.pnixgene.ui.components.SecondaryButton
import io.indusy55.pnixgene.ui.components.SectionTitle
import io.indusy55.pnixgene.ui.components.StatusPill
import io.indusy55.pnixgene.ui.healthDescription
import io.indusy55.pnixgene.ui.healthSeverityColor
import io.indusy55.pnixgene.ui.healthSeverityLabelRes
import io.indusy55.pnixgene.ui.healthTitleRes
import io.indusy55.pnixgene.ui.launchErrorMessage
import io.indusy55.pnixgene.ui.theme.MonoSmallStyle
import io.indusy55.pnixgene.ui.theme.PnixColors
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme

@Composable
fun EnvironmentDetailScreen(
  environment: PnixEnvironment?,
  report: HealthReport?,
  packageTask: PackageTaskState?,
  onBack: () -> Unit,
  onOpenTerminal: () -> Unit,
  onOpenWorkbench: () -> Unit,
  onRunHealthCheck: () -> Unit,
  onRepair: (Set<HealthCheckId>?) -> Unit,
  onRunDpkgRepair: () -> Unit,
  onInstallDesktopPackages: () -> Unit,
  onInstallDeb: () -> Unit = {},
  onDismissPackageTask: () -> Unit,
  onDelete: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var confirmDelete by rememberSaveable { mutableStateOf(false) }
  val envId = environment?.id
  LaunchedEffect(envId) {
    if (envId != null) onRunHealthCheck()
  }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(PnixColors.Ink)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
  ) {
    if (environment == null) {
      Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        RoundIconButton(
          icon = PnixIcons.ArrowBack,
          contentDescription = stringResource(R.string.cd_navigate_back),
          onClick = onBack,
        )
        Spacer(Modifier.height(18.dp))
        EmptyStateCard(
          icon = PnixIcons.Warning,
          title = stringResource(R.string.state_not_available),
          body = stringResource(R.string.launch_error_env_missing),
        )
      }
    } else {
      val task = packageTask?.takeIf { it.envId == environment.id }
      val taskRunning = task?.running == true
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
        Row(verticalAlignment = Alignment.CenterVertically) {
          RoundIconButton(
            icon = PnixIcons.ArrowBack,
            contentDescription = stringResource(R.string.cd_navigate_back),
            onClick = onBack,
          )
          Spacer(Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            Eyebrow(stringResource(R.string.environment_detail_eyebrow))
            Spacer(Modifier.height(3.dp))
            Text(
              text = environment.name,
              style = MaterialTheme.typography.headlineMedium,
              color = PnixColors.Text,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = stringResource(R.string.environment_detail_meta, environment.arch),
              style = MaterialTheme.typography.bodySmall,
              color = PnixColors.Muted,
            )
          }
          Spacer(Modifier.width(8.dp))
          MonogramBadge(
            name = "D",
            seed = environment.id,
            accentOverride = PnixColors.Debian,
            size = 46.dp,
          )
        }
        Spacer(Modifier.height(18.dp))

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          PrimaryButton(
            text = stringResource(R.string.environment_detail_open_workbench),
            onClick = onOpenWorkbench,
            icon = PnixIcons.Desktop,
          )
          SecondaryButton(
            text = stringResource(R.string.environment_detail_open_terminal),
            onClick = onOpenTerminal,
            icon = PnixIcons.Terminal,
          )
        }

        if (task != null) {
          Spacer(Modifier.height(16.dp))
          PackageTaskPanel(
            task = task,
            onDismiss = onDismissPackageTask,
          )
        }

        Spacer(Modifier.height(22.dp))
        PnixCard(modifier = Modifier.fillMaxWidth()) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
              modifier =
                Modifier
                  .size(42.dp)
                  .clip(RoundedCornerShape(14.dp))
                  .background(PnixColors.Cyan.copy(alpha = 0.13f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = PnixIcons.FolderOpen,
                contentDescription = null,
                tint = PnixColors.Cyan,
                modifier = Modifier.size(20.dp),
              )
            }
            Spacer(Modifier.width(12.dp))
            Text(
              text = stringResource(R.string.environment_detail_bootstrap_title),
              style = MaterialTheme.typography.titleMedium,
              color = PnixColors.Text,
              modifier = Modifier.weight(1f),
            )
          }
          Spacer(Modifier.height(10.dp))
          Text(
            text = stringResource(R.string.environment_detail_bootstrap_body),
            style = MaterialTheme.typography.bodyMedium,
            color = PnixColors.Muted,
          )
          Spacer(Modifier.height(14.dp))
          PrimaryButton(
            text = stringResource(R.string.environment_detail_bootstrap_action),
            onClick = onInstallDesktopPackages,
            enabled = !taskRunning,
            icon = PnixIcons.Download,
          )
        }

        Spacer(Modifier.height(16.dp))
        PnixCard(modifier = Modifier.fillMaxWidth(), borderColor = PnixColors.Cyan.copy(alpha = 0.2f)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
              modifier =
                Modifier
                  .size(38.dp)
                  .clip(RoundedCornerShape(12.dp))
                  .background(PnixColors.Cyan.copy(alpha = 0.13f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = PnixIcons.FolderOpen,
                contentDescription = null,
                tint = PnixColors.Cyan,
                modifier = Modifier.size(20.dp),
              )
            }
            Spacer(Modifier.width(12.dp))
            Text(
              text = stringResource(R.string.environment_detail_deb_title),
              style = MaterialTheme.typography.titleMedium,
              color = PnixColors.Text,
              modifier = Modifier.weight(1f),
            )
          }
          Spacer(Modifier.height(10.dp))
          Text(
            text = stringResource(R.string.environment_detail_deb_body),
            style = MaterialTheme.typography.bodyMedium,
            color = PnixColors.Muted,
          )
          Spacer(Modifier.height(14.dp))
          SecondaryButton(
            text = stringResource(R.string.environment_detail_deb_action),
            onClick = onInstallDeb,
            enabled = !taskRunning,
            icon = PnixIcons.Download,
          )
        }

        Spacer(Modifier.height(24.dp))
        SectionTitle(stringResource(R.string.environment_detail_health_title))
        Spacer(Modifier.height(10.dp))
        HealthPanel(
          report = report,
          taskRunning = taskRunning,
          onRepair = onRepair,
          onRunHealthCheck = onRunHealthCheck,
          onRunDpkgRepair = onRunDpkgRepair,
        )

        Spacer(Modifier.height(24.dp))
        SectionTitle(stringResource(R.string.environment_detail_danger_title))
        Spacer(Modifier.height(10.dp))
        PnixCard(modifier = Modifier.fillMaxWidth(), borderColor = PnixColors.Coral.copy(alpha = 0.24f)) {
          Text(
            text = stringResource(R.string.environment_detail_danger_body),
            style = MaterialTheme.typography.bodyMedium,
            color = PnixColors.Muted,
          )
          Spacer(Modifier.height(14.dp))
          SecondaryButton(
            text = stringResource(R.string.environment_detail_delete),
            onClick = { confirmDelete = true },
            icon = PnixIcons.Delete,
            contentColor = PnixColors.Coral,
            enabled = !taskRunning,
          )
        }
        Spacer(Modifier.height(28.dp))
      }

      if (confirmDelete) {
        AlertDialog(
          onDismissRequest = { confirmDelete = false },
          title = { Text(stringResource(R.string.environment_remove_title, environment.name)) },
          text = { Text(stringResource(R.string.environment_remove_body)) },
          confirmButton = {
            TextButton(
              onClick = {
                confirmDelete = false
                onDelete()
              },
              colors =
                ButtonDefaults.textButtonColors(
                  contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
              Text(stringResource(R.string.action_remove))
            }
          },
          dismissButton = {
            TextButton(onClick = { confirmDelete = false }) {
              Text(stringResource(R.string.action_cancel))
            }
          },
        )
      }
    }
  }
}

@Composable
private fun PackageTaskPanel(task: PackageTaskState, onDismiss: () -> Unit) {
  val context = LocalContext.current
  val logScroll = rememberScrollState()
  LaunchedEffect(task.lines.size) {
    logScroll.scrollTo(logScroll.maxValue)
  }
  val titleRes =
    if (task.task == PackageTask.DESKTOP_PACKAGES) R.string.environment_detail_bootstrap_title
    else R.string.environment_detail_task_dpkg_title
  val subtitle =
    when {
      task.running && task.task == PackageTask.DESKTOP_PACKAGES ->
        stringResource(R.string.environment_detail_bootstrap_running)
      task.running -> stringResource(R.string.environment_detail_task_running)
      task.error != null -> launchErrorMessage(context, task.error)
      else -> stringResource(R.string.terminal_exit_code, task.exitCode ?: -1)
    }
  PnixCard(
    modifier = Modifier.fillMaxWidth(),
    borderColor = PnixColors.Cyan.copy(alpha = 0.32f),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(
        modifier =
          Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(PnixColors.Cyan.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = if (task.running) PnixIcons.Refresh else PnixIcons.Terminal,
          contentDescription = null,
          tint = PnixColors.Cyan,
          modifier = Modifier.size(19.dp),
        )
      }
      Spacer(Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = stringResource(titleRes),
          style = MaterialTheme.typography.titleMedium,
          color = PnixColors.Text,
        )
        Spacer(Modifier.height(2.dp))
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = if (task.error != null) PnixColors.Coral else PnixColors.Muted,
        )
      }
      if (!task.running) {
        PnixPillButton(
          text = stringResource(R.string.action_dismiss),
          onClick = onDismiss,
          icon = PnixIcons.Close,
        )
      }
    }
    Spacer(Modifier.height(12.dp))
    if (task.running) {
      PnixLinearProgress(progress = null, color = PnixColors.Cyan)
      Spacer(Modifier.height(12.dp))
    }
    if (task.error != null) {
      ErrorNotice(
        title = stringResource(R.string.state_error),
        body = launchErrorMessage(context, task.error),
      )
      Spacer(Modifier.height(10.dp))
    }
    Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(14.dp),
      color = PnixColors.Ink,
      contentColor = PnixColors.Text,
    ) {
      Column(
        modifier =
          Modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
            .verticalScroll(logScroll)
            .padding(12.dp),
      ) {
        if (task.lines.isEmpty()) {
          Text(
            text = stringResource(R.string.state_loading),
            style = MonoSmallStyle,
            color = PnixColors.Faint,
          )
        } else {
          task.lines.takeLast(80).forEach { line ->
            Text(text = line, style = MonoSmallStyle, color = PnixColors.Text.copy(alpha = 0.88f))
          }
        }
      }
    }
  }
}

@Composable
private fun HealthPanel(
  report: HealthReport?,
  taskRunning: Boolean,
  onRepair: (Set<HealthCheckId>?) -> Unit,
  onRunHealthCheck: () -> Unit,
  onRunDpkgRepair: () -> Unit,
) {
  val context = LocalContext.current
  if (report == null) {
    PnixCard(modifier = Modifier.fillMaxWidth()) {
      Text(
        text = stringResource(R.string.state_loading),
        style = MaterialTheme.typography.bodyMedium,
        color = PnixColors.Muted,
      )
      Spacer(Modifier.height(10.dp))
      PnixLinearProgress(progress = null)
    }
    return
  }
  val scoreColor = if (report.score >= 85) PnixColors.Mint else PnixColors.Amber
  val dpkgNeedsRepair =
    report.checks.any { it.id == HealthCheckId.DPKG_STATE && it.severity == HealthSeverity.WARN }
  PnixCard(modifier = Modifier.fillMaxWidth()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = stringResource(R.string.environment_detail_health_score, report.score),
          style = MaterialTheme.typography.titleMedium,
          color = scoreColor,
        )
        Spacer(Modifier.height(3.dp))
        Text(
          text =
            if (report.repairableCount > 0) {
              stringResource(R.string.environment_detail_health_issues, report.repairableCount)
            } else {
              stringResource(R.string.environment_detail_health_ok)
            },
          style = MaterialTheme.typography.bodySmall,
          color = PnixColors.Muted,
        )
      }
      StatusPill(
        text = "${report.score}%",
        color = scoreColor,
        icon = PnixIcons.Shield,
      )
    }
    Spacer(Modifier.height(12.dp))
    PnixLinearProgress(progress = report.score / 100f, color = scoreColor)
    FlowRow(
      modifier = Modifier.padding(top = 14.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      if (report.repairableCount > 0) {
        PrimaryButton(
          text = stringResource(R.string.action_repair_all),
          onClick = { onRepair(null) },
          icon = PnixIcons.Build,
          enabled = !taskRunning,
        )
      }
      SecondaryButton(
        text = stringResource(R.string.environment_detail_health_recheck),
        onClick = onRunHealthCheck,
        icon = PnixIcons.Refresh,
      )
      if (dpkgNeedsRepair) {
        SecondaryButton(
          text = stringResource(R.string.environment_detail_repair_dpkg_action),
          onClick = onRunDpkgRepair,
          icon = PnixIcons.Build,
          enabled = !taskRunning,
        )
      }
    }
    if (dpkgNeedsRepair) {
      Spacer(Modifier.height(10.dp))
      Text(
        text = stringResource(R.string.environment_detail_repair_dpkg),
        style = MaterialTheme.typography.bodySmall,
        color = PnixColors.Amber,
      )
    }
    Spacer(Modifier.height(14.dp))
    PnixDivider()
    Spacer(Modifier.height(4.dp))
    report.checks.forEachIndexed { index, finding ->
      HealthFindingRow(
        finding = finding,
        repairingDisabled = taskRunning,
        onRepair = { onRepair(setOf(finding.id)) },
      )
      if (index != report.checks.lastIndex) PnixDivider()
    }
  }
}

@Composable
private fun HealthFindingRow(
  finding: HealthFinding,
  repairingDisabled: Boolean,
  onRepair: () -> Unit,
) {
  val context = LocalContext.current
  val color = healthSeverityColor(finding.severity)
  val icon: ImageVector =
    when (finding.severity) {
      HealthSeverity.OK -> PnixIcons.CheckCircle
      HealthSeverity.INFO -> PnixIcons.Info
      HealthSeverity.WARN -> PnixIcons.Warning
      HealthSeverity.ERROR -> PnixIcons.Error
    }
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Box(
      modifier =
        Modifier
          .padding(top = 1.dp)
          .size(28.dp)
          .clip(CircleShape)
          .background(color.copy(alpha = 0.12f)),
      contentAlignment = Alignment.Center,
    ) {
      Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
    }
    Spacer(Modifier.width(11.dp))
    Column(modifier = Modifier.weight(1f)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = stringResource(healthTitleRes(finding.id)),
          style = MaterialTheme.typography.titleSmall,
          color = PnixColors.Text,
          modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        StatusPill(
          text = stringResource(healthSeverityLabelRes(finding.severity)),
          color = color,
        )
      }
      Spacer(Modifier.height(4.dp))
      Text(
        text = healthDescription(context, finding),
        style = MaterialTheme.typography.bodySmall,
        color = PnixColors.Muted,
      )
      if (finding.repairable) {
        Spacer(Modifier.height(8.dp))
        PnixPillButton(
          text = stringResource(R.string.action_repair),
          onClick = onRepair,
          icon = PnixIcons.Build,
          enabled = !repairingDisabled,
        )
      }
    }
  }
}

@Preview(name = "Phone", widthDp = 412, heightDp = 1200, showBackground = true)
@Preview(name = "Tablet", widthDp = 1100, heightDp = 1000, showBackground = true)
@Composable
private fun EnvironmentDetailPreview() {
  PnixgeneTheme(darkTheme = true, dynamicColor = false) {
    EnvironmentDetailScreen(
      environment = Samples.environment,
      report = Samples.health,
      packageTask = null,
      onInstallDeb = {},
      onBack = {},
      onOpenTerminal = {},
      onOpenWorkbench = {},
      onRunHealthCheck = {},
      onRepair = {},
      onRunDpkgRepair = {},
      onInstallDesktopPackages = {},
      onDismissPackageTask = {},
      onDelete = {},
    )
  }
}
