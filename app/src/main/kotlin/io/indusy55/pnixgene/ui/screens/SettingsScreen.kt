package io.indusy55.pnixgene.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.bridge.BridgeStatus
import io.indusy55.pnixgene.core.model.DisplayResolution
import io.indusy55.pnixgene.core.model.DisplayScale
import io.indusy55.pnixgene.core.gpu.GuestGpuPlanner
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.core.model.PnixVersions
import nu.shel.wldroid.virgl.GpuMode
import io.indusy55.pnixgene.ui.components.MonoLabel
import io.indusy55.pnixgene.ui.components.PnixCard
import io.indusy55.pnixgene.ui.components.PnixDivider
import io.indusy55.pnixgene.ui.components.PnixIcons
import io.indusy55.pnixgene.ui.components.PnixPillButton
import io.indusy55.pnixgene.ui.components.ScreenHeader
import io.indusy55.pnixgene.ui.components.StatusPill
import io.indusy55.pnixgene.ui.theme.MonoSmallStyle
import io.indusy55.pnixgene.ui.theme.PnixColors
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
  launchMode: LaunchMode,
  displayResolution: DisplayResolution = DisplayResolution.AUTO,
  onSetDisplayResolution: (DisplayResolution) -> Unit = {},
  displayScale: DisplayScale = DisplayScale.NORMAL,
  onSetDisplayScale: (DisplayScale) -> Unit = {},
  audioEnabled: Boolean,
  audioStatus: BridgeStatus,
  micGranted: Boolean,
  notificationsGranted: Boolean,
  waylandAvailable: Boolean,
  gpuMode: GpuMode = GpuMode.AUTO,
  hardwareDecodeEnabled: Boolean = true,
  onSetLaunchMode: (LaunchMode) -> Unit,
  onSetAudioEnabled: (Boolean) -> Unit,
  onSetGpuMode: (GpuMode) -> Unit = {},
  onSetHardwareDecodeEnabled: (Boolean) -> Unit = {},
  onRequestMic: () -> Unit,
  onRequestNotifications: () -> Unit,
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
          .widthIn(max = 960.dp)
          .align(Alignment.TopCenter)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp),
    ) {
      Spacer(Modifier.height(8.dp))
      ScreenHeader(
        title = stringResource(R.string.settings_title),
        subtitle = stringResource(R.string.settings_subtitle),
      )
      Spacer(Modifier.height(18.dp))

      PnixCard(modifier = Modifier.fillMaxWidth(), borderColor = PnixColors.Mint.copy(alpha = 0.22f)) {
        Text(
          text = stringResource(R.string.settings_launch_mode_title),
          style = MaterialTheme.typography.titleMedium,
          color = PnixColors.Text,
        )
        Spacer(Modifier.height(5.dp))
        Text(
          text = stringResource(R.string.settings_launch_mode_body),
          style = MaterialTheme.typography.bodyMedium,
          color = PnixColors.Muted,
        )
        Spacer(Modifier.height(14.dp))
        ModeOption(
          icon = PnixIcons.Desktop,
          title = stringResource(R.string.settings_mode_single_title),
          body = stringResource(R.string.settings_mode_single_body),
          selected = launchMode == LaunchMode.SINGLE_APP,
          onClick = { onSetLaunchMode(LaunchMode.SINGLE_APP) },
        )
        Spacer(Modifier.height(10.dp))
        ModeOption(
          icon = PnixIcons.Apps,
          title = stringResource(R.string.settings_mode_multi_title),
          body = stringResource(R.string.settings_mode_multi_body),
          selected = launchMode == LaunchMode.MULTI_WINDOW,
          onClick = { onSetLaunchMode(LaunchMode.MULTI_WINDOW) },
        )
      }

      Spacer(Modifier.height(16.dp))
      PnixCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeader(
          icon = PnixIcons.Desktop,
          color = PnixColors.Cyan,
          title = stringResource(R.string.settings_display_resolution_title),
          body = stringResource(R.string.settings_display_resolution_body),
        )
        Spacer(Modifier.height(14.dp))
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          DisplayResolution.entries.forEach { resolution ->
            PnixPillButton(
              text =
                if (resolution.isAuto) stringResource(R.string.display_resolution_auto)
                else resolution.label,
              onClick = { onSetDisplayResolution(resolution) },
              selected = displayResolution == resolution,
            )
          }
        }
        Spacer(Modifier.height(10.dp))
        Text(
          text =
            stringResource(
              R.string.settings_display_resolution_current,
              if (displayResolution.isAuto) stringResource(R.string.display_resolution_auto)
              else displayResolution.label,
            ),
          style = MonoSmallStyle,
          color = PnixColors.Muted,
        )
        Spacer(Modifier.height(14.dp))
        PnixDivider()
        Spacer(Modifier.height(14.dp))
        Text(
          text = stringResource(R.string.settings_display_scale_title),
          style = MaterialTheme.typography.titleSmall,
          color = PnixColors.Text,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = stringResource(R.string.settings_display_scale_body),
          style = MaterialTheme.typography.bodySmall,
          color = PnixColors.Muted,
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          DisplayScale.entries.forEach { scale ->
            PnixPillButton(
              text = scale.label,
              onClick = { onSetDisplayScale(scale) },
              selected = displayScale == scale,
            )
          }
        }
        Spacer(Modifier.height(10.dp))
        Text(
          text = stringResource(R.string.settings_display_scale_current, displayScale.label, displayScale.percent),
          style = MonoSmallStyle,
          color = PnixColors.Muted,
        )
      }

      Spacer(Modifier.height(16.dp))
      PnixCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeader(
          icon = PnixIcons.Desktop,
          color = PnixColors.Amber,
          title = stringResource(R.string.settings_gpu_title),
          body = stringResource(R.string.settings_gpu_body),
        )
        Spacer(Modifier.height(14.dp))
        Text(
          text = stringResource(R.string.settings_gpu_modes_label),
          style = MaterialTheme.typography.titleSmall,
          color = PnixColors.Text,
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          GuestGpuPlanner.selectableModes.forEach { mode ->
            PnixPillButton(
              text = stringResource(gpuModeLabelRes(mode)),
              onClick = { onSetGpuMode(mode) },
              selected = gpuMode == mode,
            )
          }
        }
        Spacer(Modifier.height(10.dp))
        Text(
          text =
            stringResource(
              when (gpuMode) {
                GpuMode.AUTO -> R.string.settings_gpu_mode_auto_desc
                GpuMode.VIRGL_GLES -> R.string.settings_gpu_mode_virgl_gles_desc
                GpuMode.VIRGL_ZINK -> R.string.settings_gpu_mode_virgl_zink_desc
                GpuMode.TURNIP_DIRECT -> R.string.settings_gpu_mode_turnip_desc
                GpuMode.SOFTWARE -> R.string.settings_gpu_mode_software_desc
                GpuMode.VENUS -> R.string.settings_gpu_mode_auto_desc
              },
            ),
          style = MaterialTheme.typography.bodySmall,
          color = PnixColors.Muted,
        )
      }

      Spacer(Modifier.height(16.dp))
      PnixCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeader(
          icon = PnixIcons.Play,
          color = PnixColors.Mint,
          title = stringResource(R.string.settings_video_title),
          body = stringResource(R.string.settings_video_body),
        )
        Spacer(Modifier.height(14.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = stringResource(R.string.settings_video_toggle),
              style = MaterialTheme.typography.titleSmall,
              color = PnixColors.Text,
            )
            Spacer(Modifier.height(3.dp))
            Text(
              text = stringResource(R.string.settings_video_port, audioStatus.videoPort),
              style = MonoSmallStyle,
              color = PnixColors.Muted,
            )
          }
          Spacer(Modifier.width(12.dp))
          Switch(
            checked = hardwareDecodeEnabled,
            onCheckedChange = onSetHardwareDecodeEnabled,
          )
        }
        Spacer(Modifier.height(10.dp))
        StatusPill(
          text =
            stringResource(
              when {
                !hardwareDecodeEnabled -> R.string.settings_video_status_disabled
                audioStatus.videoActive -> R.string.settings_video_status_active
                audioStatus.videoError != null -> R.string.settings_video_status_error
                else -> R.string.settings_video_status_stopped
              },
              audioStatus.videoError.orEmpty(),
            ),
          color =
            when {
              !hardwareDecodeEnabled -> PnixColors.Faint
              audioStatus.videoActive -> PnixColors.Mint
              audioStatus.videoError != null -> PnixColors.Coral
              else -> PnixColors.Faint
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
          text = stringResource(R.string.settings_video_hint),
          style = MaterialTheme.typography.bodySmall,
          color = PnixColors.Faint,
        )
      }

      Spacer(Modifier.height(16.dp))
      PnixCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeader(
          icon = PnixIcons.GraphicEq,
          color = PnixColors.Cyan,
          title = stringResource(R.string.settings_audio_title),
          body = stringResource(R.string.settings_audio_body),
        )
        Spacer(Modifier.height(14.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = stringResource(R.string.settings_audio_toggle),
              style = MaterialTheme.typography.titleSmall,
              color = PnixColors.Text,
            )
            Spacer(Modifier.height(3.dp))
            Text(
              text =
                stringResource(
                  R.string.settings_audio_ports,
                  audioStatus.playbackPort,
                  audioStatus.micPort,
                ),
              style = MonoSmallStyle,
              color = PnixColors.Muted,
            )
          }
          Spacer(Modifier.width(12.dp))
          Switch(
            checked = audioEnabled,
            onCheckedChange = onSetAudioEnabled,
          )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          StatusPill(
            text =
              stringResource(
                when {
                  audioStatus.audioActive -> R.string.settings_audio_status_active
                  audioStatus.audioError != null -> R.string.settings_audio_status_error
                  else -> R.string.settings_audio_status_stopped
                },
                audioStatus.audioError.orEmpty(),
              ),
            color =
              when {
                audioStatus.audioActive -> PnixColors.Mint
                audioStatus.audioError != null -> PnixColors.Coral
                else -> PnixColors.Faint
              },
          )
        }
        Spacer(Modifier.height(6.dp))
        Text(
          text = stringResource(R.string.settings_bridge_foreground_hint),
          style = MaterialTheme.typography.bodySmall,
          color = PnixColors.Faint,
        )
        Spacer(Modifier.height(12.dp))
        PnixDivider()
        Spacer(Modifier.height(12.dp))
        PermissionRow(
          title = stringResource(R.string.settings_mic_title),
          body = stringResource(R.string.settings_mic_body),
          granted = micGranted,
          grantedLabel = stringResource(R.string.settings_mic_granted),
          deniedLabel = stringResource(R.string.settings_mic_denied),
          requestLabel = stringResource(R.string.settings_mic_request),
          onRequest = onRequestMic,
        )
      }

      Spacer(Modifier.height(16.dp))
      PnixCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeader(
          icon = PnixIcons.Warning,
          color = PnixColors.Amber,
          title = stringResource(R.string.settings_notifications_title),
          body = stringResource(R.string.settings_notifications_body),
        )
        Spacer(Modifier.height(12.dp))
        PermissionRow(
          title = stringResource(R.string.settings_notifications_title),
          body = stringResource(R.string.settings_notifications_body),
          granted = notificationsGranted,
          grantedLabel = stringResource(R.string.settings_notifications_granted),
          deniedLabel = stringResource(R.string.settings_notifications_denied),
          requestLabel = stringResource(R.string.settings_notifications_request),
          onRequest = onRequestNotifications,
          showText = false,
        )
      }

      Spacer(Modifier.height(16.dp))
      PnixCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeader(
          icon = PnixIcons.Share,
          color = PnixColors.Mint,
          title = stringResource(R.string.settings_control_title),
          body = stringResource(R.string.settings_control_body),
        )
        Spacer(Modifier.height(12.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          StatusPill(
            text =
              stringResource(
                if (audioStatus.controlActive) R.string.settings_control_active
                else R.string.settings_control_stopped,
              ),
            color = if (audioStatus.controlActive) PnixColors.Mint else PnixColors.Faint,
          )
          MonoLabel(text = "127.0.0.1:${audioStatus.controlPort}", color = PnixColors.Muted)
        }
        Spacer(Modifier.height(8.dp))
        Text(
          text = stringResource(R.string.settings_control_port, audioStatus.controlPort),
          style = MonoSmallStyle,
          color = PnixColors.Faint,
        )
      }

      Spacer(Modifier.height(16.dp))
      PnixCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeader(
          icon = PnixIcons.Desktop,
          color = PnixColors.Cyan,
          title = stringResource(R.string.settings_wayland_title),
          body = stringResource(R.string.settings_wayland_body),
        )
        Spacer(Modifier.height(12.dp))
        StatusPill(
          text =
            stringResource(
              if (waylandAvailable) R.string.settings_wayland_available
              else R.string.settings_wayland_unavailable,
            ),
          color = if (waylandAvailable) PnixColors.Mint else PnixColors.Coral,
          icon = if (waylandAvailable) PnixIcons.CheckCircle else PnixIcons.Warning,
        )
      }

      Spacer(Modifier.height(16.dp))
      PnixCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeader(
          icon = PnixIcons.Terminal,
          color = PnixColors.Mint,
          title = stringResource(R.string.settings_runtime_title),
          body = stringResource(R.string.settings_runtime_body),
        )
        Spacer(Modifier.height(12.dp))
        PnixDivider()
        Spacer(Modifier.height(10.dp))
        Text(
          text = stringResource(R.string.settings_runtime_base),
          style = MonoSmallStyle,
          color = PnixColors.Muted,
        )
      }

      Spacer(Modifier.height(16.dp))
      PnixCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
        Text(
          text = stringResource(R.string.settings_about_title),
          style = MaterialTheme.typography.titleMedium,
          color = PnixColors.Text,
        )
        Spacer(Modifier.height(8.dp))
        Text(
          text = stringResource(R.string.settings_about_version, PnixVersions.APP_VERSION),
          style = MaterialTheme.typography.bodySmall,
          color = PnixColors.Muted,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = stringResource(R.string.settings_about_license),
          style = MaterialTheme.typography.bodySmall,
          color = PnixColors.Muted,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = stringResource(R.string.settings_about_oss),
          style = MaterialTheme.typography.bodySmall,
          color = PnixColors.Faint,
        )
      }
      Spacer(Modifier.height(28.dp))
    }
  }
}

private fun gpuModeLabelRes(mode: GpuMode): Int =
  when (mode) {
    GpuMode.AUTO -> R.string.settings_gpu_mode_auto
    GpuMode.VIRGL_GLES -> R.string.settings_gpu_mode_virgl_gles
    GpuMode.VIRGL_ZINK -> R.string.settings_gpu_mode_virgl_zink
    GpuMode.TURNIP_DIRECT -> R.string.settings_gpu_mode_turnip
    GpuMode.SOFTWARE -> R.string.settings_gpu_mode_software
    GpuMode.VENUS -> R.string.settings_gpu_mode_auto
  }

@Composable
private fun ModeOption(
  icon: ImageVector,
  title: String,
  body: String,
  selected: Boolean,
  onClick: () -> Unit,
) {
  PnixCard(
    modifier = Modifier.fillMaxWidth(),
    onClick = onClick,
    background =
      if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
      } else {
        MaterialTheme.colorScheme.surfaceContainerLow
      },
    borderColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(
        modifier =
          Modifier
            .size(36.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(
              if (selected) {
                MaterialTheme.colorScheme.primaryContainer
              } else {
                MaterialTheme.colorScheme.surfaceContainerHighest
              },
            ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint =
            if (selected) {
              MaterialTheme.colorScheme.onPrimaryContainer
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            },
          modifier = Modifier.size(18.dp),
        )
      }
      Spacer(Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = body,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Spacer(Modifier.width(10.dp))
      RadioButton(selected = selected, onClick = null)
    }
  }
}

@Composable
private fun SettingHeader(icon: ImageVector, color: Color, title: String, body: String) {
  Row(verticalAlignment = Alignment.Top) {
    Box(
      modifier =
        Modifier
          .size(40.dp)
          .clip(RoundedCornerShape(13.dp))
          .background(color.copy(alpha = 0.13f)),
      contentAlignment = Alignment.Center,
    ) {
      Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
    }
    Spacer(Modifier.width(12.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(text = title, style = MaterialTheme.typography.titleMedium, color = PnixColors.Text)
      Spacer(Modifier.height(4.dp))
      Text(text = body, style = MaterialTheme.typography.bodySmall, color = PnixColors.Muted)
    }
  }
}

@Composable
private fun PermissionRow(
  title: String,
  body: String,
  granted: Boolean,
  grantedLabel: String,
  deniedLabel: String,
  requestLabel: String,
  onRequest: () -> Unit,
  showText: Boolean = true,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (showText) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = title, style = MaterialTheme.typography.titleSmall, color = PnixColors.Text)
        Spacer(Modifier.height(3.dp))
        Text(text = body, style = MaterialTheme.typography.bodySmall, color = PnixColors.Muted)
      }
      Spacer(Modifier.width(12.dp))
    } else {
      Spacer(Modifier.weight(1f))
    }
    if (granted) {
      StatusPill(text = grantedLabel, color = PnixColors.Mint, icon = PnixIcons.Check)
    } else {
      PnixPillButton(text = requestLabel, onClick = onRequest, icon = PnixIcons.Shield)
    }
  }
}

@Preview(name = "Phone", widthDp = 412, heightDp = 1200, showBackground = true)
@Preview(name = "Tablet", widthDp = 1100, heightDp = 1000, showBackground = true)
@Composable
private fun SettingsScreenPreview() {
  PnixgeneTheme(darkTheme = true, dynamicColor = false) {
    SettingsScreen(
      launchMode = LaunchMode.SINGLE_APP,
      audioEnabled = true,
      audioStatus = BridgeStatus(controlActive = true, audioActive = true, videoActive = true),
      micGranted = true,
      gpuMode = GpuMode.AUTO,
      hardwareDecodeEnabled = true,
      notificationsGranted = false,
      waylandAvailable = true,
      onSetLaunchMode = {},
      onSetAudioEnabled = {},
      onRequestMic = {},
      onRequestNotifications = {},
    )
  }
}
