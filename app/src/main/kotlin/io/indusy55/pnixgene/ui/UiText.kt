package io.indusy55.pnixgene.ui

import android.content.Context
import androidx.compose.runtime.Composable
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.app.PackageTask
import io.indusy55.pnixgene.app.UserMessage
import io.indusy55.pnixgene.core.desktop.AppCategory
import io.indusy55.pnixgene.core.model.HealthCheckId
import io.indusy55.pnixgene.core.model.HealthFinding
import io.indusy55.pnixgene.core.model.HealthSeverity
import io.indusy55.pnixgene.core.model.LaunchError
import io.indusy55.pnixgene.core.model.LaunchErrorCode
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.ui.theme.PnixColors

fun launchErrorMessage(context: Context, error: LaunchError): String =
  when (error.code) {
    LaunchErrorCode.RUNTIME_MISSING -> context.getString(R.string.launch_error_runtime_missing)
    LaunchErrorCode.ENVIRONMENT_MISSING -> context.getString(R.string.launch_error_env_missing)
    LaunchErrorCode.EXEC_INVALID ->
      appendDetail(context.getString(R.string.launch_error_exec_invalid), error.detail)
    LaunchErrorCode.PROCESS_START_FAILED ->
      context.getString(R.string.launch_error_process_failed, error.detail.orEmpty())
    LaunchErrorCode.WAYLAND_UNAVAILABLE ->
      context.getString(R.string.launch_error_wayland_unavailable, error.detail ?: "unknown")
    LaunchErrorCode.WAYLAND_ABI -> context.getString(R.string.launch_error_wayland_abi)
    LaunchErrorCode.APP_MISSING -> context.getString(R.string.launch_error_app_missing)
    LaunchErrorCode.BRIDGE_TOKEN -> context.getString(R.string.launch_error_bridge_token)
  }

private fun appendDetail(message: String, detail: String?): String =
  if (detail.isNullOrBlank()) message else "$message ($detail)"

fun userMessageText(context: Context, message: UserMessage): String =
  when (message) {
    is UserMessage.EnvironmentRemoved -> context.getString(R.string.environment_removed, message.name)
    is UserMessage.RepairFinished ->
      if (message.failed.isEmpty()) {
        context.getString(R.string.environment_detail_repair_success, message.repaired)
      } else {
        context.getString(R.string.environment_detail_repair_failed, message.failed.joinToString("; "))
      }
    is UserMessage.PackageTaskFinished -> {
      when {
        message.error != null -> launchErrorMessage(context, message.error)
        message.task == PackageTask.DESKTOP_PACKAGES && message.exitCode == 0 ->
          context.getString(R.string.environment_detail_bootstrap_success)
        message.task == PackageTask.DESKTOP_PACKAGES ->
          context.getString(R.string.environment_detail_bootstrap_failed, message.exitCode, "")
        message.exitCode == 0 -> context.getString(R.string.environment_detail_repair_success, 1)
        else ->
          context.getString(
            R.string.environment_detail_repair_failed,
            "dpkg --configure -a (exit ${message.exitCode})",
          )
      }
    }
  }

fun launchModeLabelRes(mode: LaunchMode): Int =
  if (mode == LaunchMode.SINGLE_APP) R.string.overview_mode_single else R.string.overview_mode_multi

fun categoryLabelRes(category: AppCategory): Int =
  when (category) {
    AppCategory.INTERNET -> R.string.apps_filter_internet
    AppCategory.MEDIA_GRAPHICS -> R.string.apps_filter_media
    AppCategory.SYSTEM -> R.string.apps_filter_system
    AppCategory.UTILITIES -> R.string.apps_filter_utilities
    AppCategory.OTHER -> R.string.apps_filter_other
  }

fun healthTitleRes(id: HealthCheckId): Int =
  when (id) {
    HealthCheckId.OS_RELEASE -> R.string.health_os_release_title
    HealthCheckId.CRITICAL_FILES -> R.string.health_critical_files_title
    HealthCheckId.USRMERGE_LINKS -> R.string.health_usrmerge_title
    HealthCheckId.RESOLVER -> R.string.health_resolver_title
    HealthCheckId.HOSTS -> R.string.health_hosts_title
    HealthCheckId.APT_SOURCES -> R.string.health_apt_sources_title
    HealthCheckId.BRIDGE_HELPERS -> R.string.health_bridge_helpers_title
    HealthCheckId.BRIDGE_TOKEN -> R.string.health_bridge_token_title
    HealthCheckId.EXEC_PERMISSIONS -> R.string.health_permissions_title
    HealthCheckId.LINK2SYMLINK_DIR -> R.string.health_l2s_title
    HealthCheckId.DPKG_STATE -> R.string.health_dpkg_title
    HealthCheckId.XWAYLAND -> R.string.health_xwayland_title
    HealthCheckId.AUDIO_PACKAGES -> R.string.health_audio_title
    HealthCheckId.PROOT_RUNTIME -> R.string.health_proot_title
    HealthCheckId.STORAGE_SPACE -> R.string.health_storage_title
  }

fun healthDescription(context: Context, finding: HealthFinding): String {
  val arg = finding.arg.orEmpty()
  val ok = finding.severity == HealthSeverity.OK
  val info = finding.severity == HealthSeverity.INFO
  return when (finding.id) {
    HealthCheckId.OS_RELEASE ->
      if (ok) context.getString(R.string.health_os_release_ok, arg)
      else context.getString(R.string.health_os_release_bad)
    HealthCheckId.CRITICAL_FILES ->
      if (ok) context.getString(R.string.health_critical_files_ok)
      else context.getString(R.string.health_critical_files_bad, arg)
    HealthCheckId.USRMERGE_LINKS ->
      context.getString(if (ok) R.string.health_usrmerge_ok else R.string.health_usrmerge_bad)
    HealthCheckId.RESOLVER ->
      if (ok) context.getString(R.string.health_resolver_ok, arg)
      else context.getString(R.string.health_resolver_bad)
    HealthCheckId.HOSTS ->
      context.getString(if (ok) R.string.health_hosts_ok else R.string.health_hosts_bad)
    HealthCheckId.APT_SOURCES ->
      context.getString(if (ok) R.string.health_apt_sources_ok else R.string.health_apt_sources_bad)
    HealthCheckId.BRIDGE_HELPERS ->
      if (ok) context.getString(R.string.health_bridge_helpers_ok)
      else context.getString(R.string.health_bridge_helpers_bad, arg)
    HealthCheckId.BRIDGE_TOKEN ->
      context.getString(if (ok) R.string.health_bridge_token_ok else R.string.health_bridge_token_bad)
    HealthCheckId.EXEC_PERMISSIONS ->
      if (ok) context.getString(R.string.health_permissions_ok)
      else context.getString(R.string.health_permissions_bad, arg)
    HealthCheckId.LINK2SYMLINK_DIR ->
      context.getString(if (ok) R.string.health_l2s_ok else R.string.health_l2s_bad)
    HealthCheckId.DPKG_STATE ->
      if (ok) context.getString(R.string.health_dpkg_ok)
      else context.getString(R.string.health_dpkg_bad, arg.ifBlank { "0" })
    HealthCheckId.XWAYLAND ->
      context.getString(if (info) R.string.health_xwayland_info else R.string.health_xwayland_ok)
    HealthCheckId.AUDIO_PACKAGES ->
      context.getString(if (info) R.string.health_audio_info else R.string.health_audio_ok)
    HealthCheckId.PROOT_RUNTIME ->
      if (ok) context.getString(R.string.health_proot_ok)
      else context.getString(R.string.health_proot_bad, arg)
    HealthCheckId.STORAGE_SPACE ->
      context.getString(if (ok) R.string.health_storage_ok else R.string.health_storage_bad)
  }
}

fun healthSeverityLabelRes(severity: HealthSeverity): Int =
  when (severity) {
    HealthSeverity.OK -> R.string.health_severity_ok
    HealthSeverity.INFO -> R.string.health_severity_info
    HealthSeverity.WARN -> R.string.health_severity_warn
    HealthSeverity.ERROR -> R.string.health_severity_error
  }

@Composable
fun healthSeverityColor(severity: HealthSeverity) =
  when (severity) {
    HealthSeverity.OK -> PnixColors.Mint
    HealthSeverity.INFO -> PnixColors.Cyan
    HealthSeverity.WARN -> PnixColors.Amber
    HealthSeverity.ERROR -> PnixColors.Coral
  }
