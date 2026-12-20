package io.indusy55.pnixgene.ui

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object OverviewKey : NavKey

@Serializable data object EnvironmentsKey : NavKey

@Serializable data object AppsKey : NavKey

@Serializable data object TerminalKey : NavKey

@Serializable data object SettingsKey : NavKey

@Serializable data class EnvironmentDetailKey(val envId: String) : NavKey

@Serializable data class AppDetailKey(val envId: String, val desktopId: String) : NavKey

@Serializable data class WorkbenchKey(val envId: String, val desktopId: String? = null) : NavKey
