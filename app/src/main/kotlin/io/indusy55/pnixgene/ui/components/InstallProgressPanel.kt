package io.indusy55.pnixgene.ui.components

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.core.model.InstallErrorCode
import io.indusy55.pnixgene.core.model.InstallStage
import io.indusy55.pnixgene.core.model.InstallState
import io.indusy55.pnixgene.ui.theme.PnixColors

fun installErrorText(context: Context, code: InstallErrorCode, detail: String? = null): String =
  when (code) {
    InstallErrorCode.NETWORK -> context.getString(R.string.install_error_network)
    InstallErrorCode.HTTP -> context.getString(R.string.install_error_http, detail ?: "?")
    InstallErrorCode.CHECKSUM -> context.getString(R.string.install_error_checksum)
    InstallErrorCode.EXTRACTION -> context.getString(R.string.install_error_extraction, detail.orEmpty())
    InstallErrorCode.VALIDATION -> context.getString(R.string.install_error_validation, detail.orEmpty())
    InstallErrorCode.STORAGE -> context.getString(R.string.install_error_storage)
    InstallErrorCode.UNSUPPORTED_ABI -> context.getString(R.string.install_error_unsupported_abi)
    InstallErrorCode.IO -> context.getString(R.string.install_error_io, detail.orEmpty())
    InstallErrorCode.BUSY -> context.getString(R.string.install_error_busy)
  }

@Composable
fun installStageText(stage: InstallStage): String =
  when (stage) {
    InstallStage.PREPARING -> stringResource(R.string.install_stage_preparing)
    InstallStage.DOWNLOADING -> stringResource(R.string.install_stage_downloading)
    InstallStage.VERIFYING -> stringResource(R.string.install_stage_verifying)
    InstallStage.EXTRACTING -> stringResource(R.string.install_stage_extracting)
    InstallStage.CONFIGURING -> stringResource(R.string.install_stage_configuring)
  }

@Composable
fun InstallProgressPanel(
  installState: InstallState,
  installError: InstallErrorCode?,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
  showCompleted: Boolean = true,
) {
  val context = androidx.compose.ui.platform.LocalContext.current
  when {
    installState is InstallState.Running -> {
      PnixCard(modifier = modifier.fillMaxWidth(), borderColor = PnixColors.Mint.copy(alpha = 0.34f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(
            modifier =
              Modifier
                .size(42.dp)
                .padding(0.dp),
            contentAlignment = Alignment.Center,
          ) {
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = PnixColors.Mint.copy(alpha = 0.14f),
              modifier = Modifier.size(42.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = PnixIcons.Download,
                  contentDescription = null,
                  tint = PnixColors.Mint,
                  modifier = Modifier.size(20.dp),
                )
              }
            }
          }
          Spacer(Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = stringResource(R.string.install_progress_title),
              style = MaterialTheme.typography.titleMedium,
              color = PnixColors.Text,
            )
            Spacer(Modifier.height(2.dp))
            Text(
              text = installStageText(installState.stage),
              style = MaterialTheme.typography.bodySmall,
              color = PnixColors.Muted,
            )
          }
        }
        Spacer(Modifier.height(16.dp))
        val determinate = installState.stage == InstallStage.DOWNLOADING || installState.stage == InstallStage.EXTRACTING
        PnixLinearProgress(progress = if (determinate) installState.progress else null)
        if (installState.stage == InstallStage.DOWNLOADING && installState.totalBytes > 0L) {
          Spacer(Modifier.height(10.dp))
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MonoLabel(
              text =
                stringResource(
                  R.string.install_progress_bytes,
                  rememberFormattedBytes(installState.downloadedBytes),
                  rememberFormattedBytes(installState.totalBytes),
                ),
              color = PnixColors.Muted,
            )
            MonoLabel(
              text = "${((installState.progress ?: 0f) * 100).toInt().coerceIn(0, 100)}%",
              color = PnixColors.Mint,
            )
          }
        }
        if (installState.stage == InstallStage.EXTRACTING) {
          Spacer(Modifier.height(10.dp))
          MonoLabel(
            text = stringResource(R.string.install_progress_entries, installState.extractedEntries),
            color = PnixColors.Muted,
          )
        }
      }
    }
    installError != null || installState is InstallState.Failed -> {
      val detail = (installState as? InstallState.Failed)?.detail
      val code = installError ?: (installState as? InstallState.Failed)?.code ?: InstallErrorCode.IO
      ErrorNotice(
        title = stringResource(R.string.install_progress_title),
        body = installErrorText(context, code, detail),
        actionText = stringResource(R.string.action_retry),
        onAction = onRetry,
        modifier = modifier,
      )
    }
    installState is InstallState.Completed && showCompleted -> {
      Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = PnixColors.Surface,
        contentColor = PnixColors.Text,
        border = BorderStroke(1.dp, PnixColors.Mint.copy(alpha = 0.36f)),
      ) {
        Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = PnixIcons.CheckCircle,
            contentDescription = null,
            tint = PnixColors.Mint,
            modifier = Modifier.size(26.dp),
          )
          Spacer(Modifier.width(12.dp))
          Column {
            Text(
              text = stringResource(R.string.install_complete_title),
              style = MaterialTheme.typography.titleMedium,
              color = PnixColors.Text,
            )
            Spacer(Modifier.height(2.dp))
            Text(
              text = stringResource(R.string.install_complete_body),
              style = MaterialTheme.typography.bodySmall,
              color = PnixColors.Muted,
            )
          }
        }
      }
    }
  }
}
