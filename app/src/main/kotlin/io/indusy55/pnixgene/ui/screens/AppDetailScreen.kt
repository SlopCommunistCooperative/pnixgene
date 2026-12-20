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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.ui.Samples
import io.indusy55.pnixgene.ui.categoryLabelRes
import io.indusy55.pnixgene.ui.components.EmptyStateCard
import io.indusy55.pnixgene.ui.components.Eyebrow
import io.indusy55.pnixgene.ui.components.InfoRow
import io.indusy55.pnixgene.ui.components.MonogramBadge
import io.indusy55.pnixgene.ui.components.PnixCard
import io.indusy55.pnixgene.ui.components.PnixDivider
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.components.PrimaryButton
import io.indusy55.pnixgene.ui.components.RoundIconButton
import io.indusy55.pnixgene.ui.components.SecondaryButton
import io.indusy55.pnixgene.ui.components.SectionTitle
import io.indusy55.pnixgene.ui.components.StatusPill
import io.indusy55.pnixgene.ui.launchModeLabelRes
import io.indusy55.pnixgene.ui.theme.PnixColors
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme

@Composable
fun AppDetailScreen(
  environment: PnixEnvironment?,
  entry: DesktopEntry?,
  launchMode: LaunchMode,
  onBack: () -> Unit,
  onLaunch: () -> Unit,
  onPinShortcut: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(PnixColors.Ink)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
  ) {
    if (environment == null || entry == null) {
      Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        RoundIconButton(
          icon = PnixIcons.ArrowBack,
          contentDescription = stringResource(R.string.cd_navigate_back),
          onClick = onBack,
        )
        Spacer(Modifier.height(18.dp))
        EmptyStateCard(
          icon = PnixIcons.Apps,
          title = stringResource(R.string.state_not_available),
          body = stringResource(R.string.apps_detail_missing),
        )
      }
    } else {
      Column(
        modifier =
          Modifier
            .fillMaxSize()
            .widthIn(max = 880.dp)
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
            Eyebrow(stringResource(R.string.apps_detail_eyebrow))
            Spacer(Modifier.height(3.dp))
            Text(
              text = entry.name,
              style = MaterialTheme.typography.headlineMedium,
              color = PnixColors.Text,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = environment.name,
              style = MaterialTheme.typography.bodySmall,
              color = PnixColors.Muted,
            )
          }
          Spacer(Modifier.width(8.dp))
          MonogramBadge(name = entry.name, seed = entry.id, size = 46.dp)
        }
        Spacer(Modifier.height(18.dp))

        PnixCard(modifier = Modifier.fillMaxWidth(), borderColor = PnixColors.Mint.copy(alpha = 0.22f)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            MonogramBadge(name = entry.name, seed = entry.id, size = 62.dp)
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = entry.name,
                style = MaterialTheme.typography.titleLarge,
                color = PnixColors.Text,
              )
              Spacer(Modifier.height(6.dp))
              StatusPill(
                text = stringResource(categoryLabelRes(entry.category)),
                color = categoryColor(entry.category),
              )
            }
          }
          Spacer(Modifier.height(14.dp))
          Text(
            text = entry.comment ?: stringResource(R.string.apps_detail_no_comment),
            style = MaterialTheme.typography.bodyMedium,
            color = PnixColors.Muted,
          )
          Spacer(Modifier.height(16.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            PrimaryButton(
              text = stringResource(R.string.apps_launch, stringResource(launchModeLabelRes(launchMode))),
              onClick = onLaunch,
              icon = PnixIcons.Play,
            )
            SecondaryButton(
              text = stringResource(R.string.apps_pin_shortcut),
              onClick = onPinShortcut,
              icon = PnixIcons.Pin,
            )
          }
        }

        Spacer(Modifier.height(18.dp))
        SectionTitle(stringResource(R.string.apps_detail_about))
        Spacer(Modifier.height(10.dp))
        PnixCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)) {
          InfoRow(
            label = stringResource(R.string.apps_detail_entry_id),
            value = entry.id,
            mono = true,
          )
          PnixDivider()
          InfoRow(
            label = stringResource(R.string.apps_detail_command),
            value = entry.exec,
            mono = true,
          )
          PnixDivider()
          InfoRow(
            label = stringResource(R.string.apps_detail_working_dir),
            value = entry.path ?: "/root",
            mono = true,
          )
          PnixDivider()
          InfoRow(
            label = stringResource(R.string.apps_detail_categories),
            value = entry.categories.joinToString(" · ").ifEmpty { "—" },
          )
          PnixDivider()
          InfoRow(
            label = stringResource(R.string.apps_detail_icon),
            value = entry.icon ?: "—",
          )
          PnixDivider()
          InfoRow(
            label = stringResource(R.string.apps_detail_terminal),
            value = stringResource(if (entry.terminal) R.string.state_yes else R.string.state_no),
          )
          PnixDivider()
          InfoRow(
            label = stringResource(R.string.apps_detail_source),
            value = entry.sourcePath,
            mono = true,
          )
        }

        Spacer(Modifier.height(18.dp))
        PnixCard(modifier = Modifier.fillMaxWidth(), background = PnixColors.SurfaceRaised) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill(
              text = stringResource(launchModeLabelRes(launchMode)),
              color = PnixColors.Mint,
            )
            Spacer(Modifier.width(10.dp))
            Text(
              text = stringResource(R.string.overview_launch_mode_title),
              style = MaterialTheme.typography.titleSmall,
              color = PnixColors.Text,
            )
          }
          Spacer(Modifier.height(8.dp))
          Text(
            text =
              stringResource(
                if (launchMode == LaunchMode.SINGLE_APP) R.string.settings_mode_single_body
                else R.string.settings_mode_multi_body,
              ),
            style = MaterialTheme.typography.bodySmall,
            color = PnixColors.Muted,
          )
        }
        Spacer(Modifier.height(28.dp))
      }
    }
  }
}

@Preview(name = "Phone", widthDp = 412, heightDp = 950, showBackground = true)
@Preview(name = "Tablet", widthDp = 1100, heightDp = 860, showBackground = true)
@Composable
private fun AppDetailScreenPreview() {
  PnixgeneTheme(darkTheme = true, dynamicColor = false) {
    AppDetailScreen(
      environment = Samples.environment,
      entry = Samples.entries.first(),
      launchMode = LaunchMode.MULTI_WINDOW,
      onBack = {},
      onLaunch = {},
      onPinShortcut = {},
    )
  }
}
