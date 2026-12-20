package io.indusy55.pnixgene.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.core.model.HealthReport
import io.indusy55.pnixgene.core.model.InstallErrorCode
import io.indusy55.pnixgene.core.model.InstallState
import io.indusy55.pnixgene.core.model.LxcDebian13
import io.indusy55.pnixgene.core.model.LxcImage
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.ui.Samples
import io.indusy55.pnixgene.ui.components.InstallProgressPanel
import io.indusy55.pnixgene.ui.components.MonogramBadge
import io.indusy55.pnixgene.ui.components.PnixCard
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.components.PrimaryButton
import io.indusy55.pnixgene.ui.components.ScreenHeader
import io.indusy55.pnixgene.ui.components.SectionTitle
import io.indusy55.pnixgene.ui.components.StatusPill
import io.indusy55.pnixgene.ui.components.rememberFormattedBytes
import io.indusy55.pnixgene.ui.components.rememberFormattedDate
import io.indusy55.pnixgene.ui.theme.MonoSmallStyle
import io.indusy55.pnixgene.ui.theme.PnixColors
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme

@Composable
fun EnvironmentsScreen(
  environments: List<PnixEnvironment>,
  healthReports: Map<String, HealthReport>,
  installState: InstallState,
  installError: InstallErrorCode?,
  selectedImage: LxcImage?,
  onInstall: () -> Unit,
  onOpenEnvironment: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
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
      ScreenHeader(
        title = stringResource(R.string.environments_title),
        subtitle = stringResource(R.string.environments_subtitle),
      )
      Spacer(Modifier.height(18.dp))

      DebianInstallCard(selectedImage = selectedImage, onInstall = onInstall, installing = installState is InstallState.Running)

      val showPanel =
        installError != null ||
          installState is InstallState.Running ||
          installState is InstallState.Failed ||
          installState is InstallState.Completed
      if (showPanel) {
        Spacer(Modifier.height(14.dp))
        InstallProgressPanel(
          installState = installState,
          installError = installError,
          onRetry = onInstall,
          showCompleted = true,
        )
      }

      Spacer(Modifier.height(26.dp))
      SectionTitle(stringResource(R.string.environments_installed_title))
      Spacer(Modifier.height(10.dp))
      if (environments.isEmpty()) {
        PnixCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
          Text(
            text = stringResource(R.string.environments_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = PnixColors.Muted,
          )
        }
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          environments.forEach { environment ->
            EnvironmentRowCard(
              environment = environment,
              report = healthReports[environment.id],
              onClick = { onOpenEnvironment(environment.id) },
            )
          }
        }
      }
      Spacer(Modifier.height(28.dp))
    }
  }
}

@Composable
private fun DebianInstallCard(selectedImage: LxcImage?, onInstall: () -> Unit, installing: Boolean) {
  PnixCard(modifier = Modifier.fillMaxWidth(), borderColor = PnixColors.Debian.copy(alpha = 0.28f)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      MonogramBadge(
        name = "D",
        seed = "debian-trixie-lxc",
        accentOverride = PnixColors.Debian,
        size = 52.dp,
      )
      Spacer(Modifier.width(14.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = stringResource(R.string.install_card_title),
          style = MaterialTheme.typography.titleLarge,
          color = PnixColors.Text,
        )
        Spacer(Modifier.height(4.dp))
        if (selectedImage != null) {
          Text(
            text =
              stringResource(
                R.string.install_image_meta,
                selectedImage.snapshot,
                selectedImage.abi,
                rememberFormattedBytes(selectedImage.sizeBytes),
              ),
            style = MaterialTheme.typography.bodySmall,
            color = PnixColors.Muted,
          )
        } else {
          Text(
            text = stringResource(R.string.install_error_unsupported_abi),
            style = MaterialTheme.typography.bodySmall,
            color = PnixColors.Coral,
          )
        }
      }
    }
    Spacer(Modifier.height(14.dp))
    Text(
      text = stringResource(R.string.install_card_body),
      style = MaterialTheme.typography.bodyMedium,
      color = PnixColors.Muted,
    )
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = PnixIcons.Shield,
        contentDescription = null,
        tint = PnixColors.Mint,
        modifier = Modifier.size(15.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(
        text = stringResource(R.string.install_image_source),
        style = MonoSmallStyle,
        color = PnixColors.Muted,
      )
    }
    Spacer(Modifier.height(16.dp))
    PrimaryButton(
      text = stringResource(R.string.install_button),
      onClick = onInstall,
      enabled = !installing && selectedImage != null,
      icon = PnixIcons.Download,
    )
  }
}

@Composable
private fun EnvironmentRowCard(
  environment: PnixEnvironment,
  report: HealthReport?,
  onClick: () -> Unit,
) {
  PnixCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      MonogramBadge(
        name = "D",
        seed = environment.id,
        accentOverride = PnixColors.Debian,
        size = 48.dp,
      )
      Spacer(Modifier.width(14.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = environment.name,
          style = MaterialTheme.typography.titleMedium,
          color = PnixColors.Text,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
          text = stringResource(R.string.environment_card_meta, environment.arch),
          style = MaterialTheme.typography.bodySmall,
          color = PnixColors.Muted,
        )
        Spacer(Modifier.height(2.dp))
        Text(
          text =
            stringResource(
              R.string.environment_card_storage,
              rememberFormattedBytes(environment.sizeBytes),
              rememberFormattedDate(environment.createdAt),
            ),
          style = MonoSmallStyle,
          color = PnixColors.Faint,
        )
      }
      Spacer(Modifier.width(10.dp))
      Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (report != null) {
          StatusPill(
            text = stringResource(R.string.environment_card_health, report.score),
            color = if (report.score >= 85) PnixColors.Mint else PnixColors.Amber,
          )
        }
        Icon(
          imageVector = PnixIcons.ChevronRight,
          contentDescription = null,
          tint = PnixColors.Faint,
          modifier = Modifier.size(20.dp),
        )
      }
    }
  }
}

@Preview(name = "Phone", widthDp = 412, heightDp = 950, showBackground = true)
@Preview(name = "Tablet", widthDp = 1100, heightDp = 800, showBackground = true)
@Composable
private fun EnvironmentsScreenPreview() {
  PnixgeneTheme(darkTheme = true, dynamicColor = false) {
    EnvironmentsScreen(
      environments = listOf(Samples.environment),
      healthReports = mapOf(Samples.environment.id to Samples.health),
      installState = InstallState.Idle,
      installError = null,
      selectedImage = LxcDebian13.images.first(),
      onInstall = {},
      onOpenEnvironment = {},
    )
  }
}
