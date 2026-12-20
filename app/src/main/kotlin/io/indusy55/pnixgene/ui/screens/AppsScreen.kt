@file:OptIn(ExperimentalLayoutApi::class)

package io.indusy55.pnixgene.ui.screens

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.app.CatalogUiState
import io.indusy55.pnixgene.core.desktop.AppCategory
import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.ui.Samples
import io.indusy55.pnixgene.ui.categoryLabelRes
import io.indusy55.pnixgene.ui.components.EmptyStateCard
import io.indusy55.pnixgene.ui.components.ErrorNotice
import io.indusy55.pnixgene.ui.components.MonogramBadge
import io.indusy55.pnixgene.ui.components.PnixCard
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.components.PnixLinearProgress
import io.indusy55.pnixgene.ui.components.PnixPillButton
import io.indusy55.pnixgene.ui.components.RoundIconButton
import io.indusy55.pnixgene.ui.components.ScreenHeader
import io.indusy55.pnixgene.ui.components.StatusPill
import io.indusy55.pnixgene.ui.theme.MonoSmallStyle
import io.indusy55.pnixgene.ui.theme.PnixColors
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme

@Composable
fun AppsScreen(
  environments: List<PnixEnvironment>,
  catalog: CatalogUiState,
  launchMode: LaunchMode,
  onSelectEnvironment: (String) -> Unit,
  onRescan: () -> Unit,
  onOpenApp: (PnixEnvironment, DesktopEntry) -> Unit,
  onOpenAppDetail: (String, String) -> Unit,
  onInstallEnvironment: () -> Unit,
  onOpenEnvironmentTools: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var query by rememberSaveable { mutableStateOf("") }
  var filterName by rememberSaveable { mutableStateOf<String?>(null) }
  val environment = environments.firstOrNull { it.id == catalog.envId } ?: environments.firstOrNull()
  val filtered =
    remember(catalog.entries, query, filterName) {
      val trimmed = query.trim()
      catalog.entries.filter { entry ->
        val matchesQuery =
          trimmed.isEmpty() ||
            entry.name.contains(trimmed, ignoreCase = true) ||
            entry.comment?.contains(trimmed, ignoreCase = true) == true ||
            entry.categories.any { it.contains(trimmed, ignoreCase = true) }
        val matchesCategory = filterName == null || entry.category.name == filterName
        matchesQuery && matchesCategory
      }
    }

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
          .widthIn(max = 1120.dp)
          .align(Alignment.TopCenter)
          .padding(horizontal = 20.dp),
    ) {
      Spacer(Modifier.height(8.dp))
      ScreenHeader(
        title = stringResource(R.string.apps_title),
        subtitle = stringResource(R.string.apps_subtitle),
        trailing = {
          RoundIconButton(
            icon = PnixIcons.Refresh,
            contentDescription = stringResource(R.string.action_rescan),
            onClick = onRescan,
            enabled = !catalog.scanning,
          )
        },
      )

      if (environments.isEmpty()) {
        Spacer(Modifier.height(18.dp))
        Column(
          modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          EmptyStateCard(
            icon = PnixIcons.Environments,
            title = stringResource(R.string.apps_no_env_title),
            body = stringResource(R.string.apps_no_env_body),
            actionText = stringResource(R.string.apps_no_env_action),
            onAction = onInstallEnvironment,
          )
          Spacer(Modifier.height(24.dp))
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
                selected = env.id == environment?.id,
                icon = if (env.id == environment?.id) PnixIcons.Check else null,
              )
            }
          }
        }

        if (catalog.entries.isEmpty()) {
          Spacer(Modifier.height(20.dp))
          when {
            catalog.scanning -> {
              PnixLinearProgress(progress = null)
              Spacer(Modifier.height(12.dp))
              Text(
                text = stringResource(R.string.apps_scanning),
                style = MaterialTheme.typography.bodyMedium,
                color = PnixColors.Muted,
              )
            }
            catalog.errorDetail != null -> {
              Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ErrorNotice(
                  title = stringResource(R.string.apps_scan_failed, catalog.errorDetail),
                  body = "",
                  actionText = stringResource(R.string.action_retry),
                  onAction = onRescan,
                )
                EmptyStateCard(
                  icon = PnixIcons.Apps,
                  title = stringResource(R.string.apps_empty_title),
                  body = stringResource(R.string.apps_empty_body),
                  actionText = stringResource(R.string.apps_empty_action),
                  onAction = { onOpenEnvironmentTools(catalog.envId ?: environment?.id.orEmpty()) },
                )
              }
            }
            else -> {
              EmptyStateCard(
                icon = PnixIcons.Apps,
                title = stringResource(R.string.apps_empty_title),
                body = stringResource(R.string.apps_empty_body),
                actionText = stringResource(R.string.apps_empty_action),
                onAction = { onOpenEnvironmentTools(catalog.envId ?: environment?.id.orEmpty()) },
              )
            }
          }
        } else {
          Spacer(Modifier.height(14.dp))
          AppSearchField(query = query, onQueryChange = { query = it })
          Spacer(Modifier.height(12.dp))
          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val filters = listOf<AppCategory?>(null) + AppCategory.entries
            items(filters, key = { it?.name ?: "ALL" }) { category ->
              PnixPillButton(
                text =
                  if (category == null) stringResource(R.string.apps_filter_all)
                  else stringResource(categoryLabelRes(category)),
                onClick = { filterName = category?.name },
                selected = filterName == category?.name,
              )
            }
          }
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = stringResource(R.string.apps_count, filtered.size),
              style = MaterialTheme.typography.labelMedium,
              color = PnixColors.Muted,
            )
            if (catalog.errorDetail != null) {
              Text(
                text = stringResource(R.string.apps_scan_failed, catalog.errorDetail),
                style = MaterialTheme.typography.bodySmall,
                color = PnixColors.Coral,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            } else if (catalog.scanning) {
              Text(
                text = stringResource(R.string.apps_scanning),
                style = MaterialTheme.typography.bodySmall,
                color = PnixColors.Faint,
              )
            }
          }
          Spacer(Modifier.height(10.dp))

          if (environment == null) {
            Text(
              text = stringResource(R.string.launch_error_env_missing),
              style = MaterialTheme.typography.bodyMedium,
              color = PnixColors.Coral,
            )
          } else if (filtered.isEmpty()) {
            Column(
              modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              if (catalog.errorDetail != null) {
                ErrorNotice(
                  title = stringResource(R.string.apps_scan_failed, catalog.errorDetail),
                  body = "",
                  actionText = stringResource(R.string.action_retry),
                  onAction = onRescan,
                )
              }
              EmptyStateCard(
                icon = PnixIcons.Search,
                title = stringResource(R.string.apps_empty_filter),
                body = "",
                actionText = stringResource(R.string.apps_clear_filters),
                onAction = {
                  query = ""
                  filterName = null
                },
              )
              Spacer(Modifier.height(24.dp))
            }
          } else {
            LazyVerticalGrid(
              columns = GridCells.Adaptive(minSize = 176.dp),
              modifier = Modifier.weight(1f).fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
              contentPadding = PaddingValues(bottom = 28.dp),
            ) {
              items(filtered, key = { it.id }) { entry ->
                AppGridCard(
                  entry = entry,
                  onOpenDetail = { onOpenAppDetail(environment.id, entry.id) },
                  onLaunch = { onOpenApp(environment, entry) },
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AppSearchField(query: String, onQueryChange: (String) -> Unit) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    color = PnixColors.Surface,
    border = BorderStroke(1.dp, PnixColors.OutlineSoft),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = PnixIcons.Search,
        contentDescription = null,
        tint = PnixColors.Muted,
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(10.dp))
      Box(modifier = Modifier.weight(1f)) {
        if (query.isEmpty()) {
          Text(
            text = stringResource(R.string.apps_search_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = PnixColors.Faint,
            modifier = Modifier.padding(vertical = 12.dp),
          )
        }
        BasicTextField(
          value = query,
          onValueChange = onQueryChange,
          singleLine = true,
          textStyle = MaterialTheme.typography.bodyMedium.copy(color = PnixColors.Text),
          cursorBrush = SolidColor(PnixColors.Mint),
          modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        )
      }
      if (query.isNotEmpty()) {
        Spacer(Modifier.width(6.dp))
        Box(
          modifier =
            Modifier
              .size(28.dp)
              .clip(CircleShape)
              .clickable { onQueryChange("") },
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = PnixIcons.Close,
            contentDescription = stringResource(R.string.action_clear),
            tint = PnixColors.Muted,
            modifier = Modifier.size(17.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun AppGridCard(
  entry: DesktopEntry,
  onOpenDetail: () -> Unit,
  onLaunch: () -> Unit,
) {
  PnixCard(modifier = Modifier.fillMaxWidth(), onClick = onOpenDetail, contentPadding = PaddingValues(14.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      MonogramBadge(name = entry.name, seed = entry.id, size = 46.dp)
      RoundIconButton(
        icon = PnixIcons.Play,
        contentDescription = stringResource(R.string.action_launch),
        onClick = onLaunch,
        tint = PnixColors.Mint,
        background = PnixColors.Mint.copy(alpha = 0.12f),
      )
    }
    Spacer(Modifier.height(12.dp))
    Text(
      text = entry.name,
      style = MaterialTheme.typography.titleMedium,
      color = PnixColors.Text,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(4.dp))
    Text(
      text = entry.comment ?: stringResource(R.string.apps_detail_no_comment),
      style = MaterialTheme.typography.bodySmall,
      color = PnixColors.Muted,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.heightIn(min = 36.dp),
    )
    Spacer(Modifier.height(10.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      StatusPill(
        text = stringResource(categoryLabelRes(entry.category)),
        color = categoryColor(entry.category),
      )
      Icon(
        imageVector = PnixIcons.ChevronRight,
        contentDescription = null,
        tint = PnixColors.Faint,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

fun categoryColor(category: AppCategory): Color =
  when (category) {
    AppCategory.INTERNET -> PnixColors.Cyan
    AppCategory.MEDIA_GRAPHICS -> PnixColors.Amber
    AppCategory.SYSTEM -> PnixColors.Mint
    AppCategory.UTILITIES -> Color(0xFFC59BFF)
    AppCategory.OTHER -> PnixColors.Muted
  }

@Preview(name = "Phone", widthDp = 412, heightDp = 900, showBackground = true)
@Preview(name = "Tablet", widthDp = 1100, heightDp = 820, showBackground = true)
@Composable
private fun AppsScreenPreview() {
  PnixgeneTheme {
    AppsScreen(
      environments = listOf(Samples.environment),
      catalog =
        CatalogUiState(
          envId = Samples.environment.id,
          entries = Samples.entries,
          hasScanned = true,
        ),
      launchMode = LaunchMode.SINGLE_APP,
      onSelectEnvironment = {},
      onRescan = {},
      onOpenApp = { _, _ -> },
      onOpenAppDetail = { _, _ -> },
      onInstallEnvironment = {},
      onOpenEnvironmentTools = {},
    )
  }
}

@Preview(name = "Empty phone", widthDp = 412, heightDp = 800, showBackground = true)
@Composable
private fun AppsScreenEmptyPreview() {
  PnixgeneTheme {
    AppsScreen(
      environments = listOf(Samples.environment),
      catalog = CatalogUiState(envId = Samples.environment.id, hasScanned = true),
      launchMode = LaunchMode.SINGLE_APP,
      onSelectEnvironment = {},
      onRescan = {},
      onOpenApp = { _, _ -> },
      onOpenAppDetail = { _, _ -> },
      onInstallEnvironment = {},
      onOpenEnvironmentTools = {},
    )
  }
}
