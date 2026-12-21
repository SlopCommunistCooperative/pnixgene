package io.indusy55.pnixgene.app

import android.content.SharedPreferences
import io.indusy55.pnixgene.core.model.DisplayResolution
import io.indusy55.pnixgene.core.model.DisplayScale
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.core.session.WindowSlots
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Thin SharedPreferences wrapper exposing observable settings used across the UI. */
class SettingsStore(private val prefs: SharedPreferences) {
  private val _launchMode =
    MutableStateFlow(
      runCatching { LaunchMode.valueOf(prefs.getString(KEY_LAUNCH_MODE, LaunchMode.SINGLE_APP.name).orEmpty()) }
        .getOrDefault(LaunchMode.SINGLE_APP),
    )
  val launchMode: StateFlow<LaunchMode> = _launchMode.asStateFlow()

  private val _audioEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUDIO_ENABLED, true))
  val audioEnabled: StateFlow<Boolean> = _audioEnabled.asStateFlow()

  private val _displayResolution =
    MutableStateFlow(
      DisplayResolution.fromStored(prefs.getString(KEY_DISPLAY_RESOLUTION, DisplayResolution.AUTO.name)),
    )
  val displayResolution: StateFlow<DisplayResolution> = _displayResolution.asStateFlow()

  private val _displayScale =
    MutableStateFlow(
      DisplayScale.fromStored(prefs.getString(KEY_DISPLAY_SCALE, DisplayScale.NORMAL.name)),
    )
  val displayScale: StateFlow<DisplayScale> = _displayScale.asStateFlow()

  fun setLaunchMode(mode: LaunchMode) {
    prefs.edit().putString(KEY_LAUNCH_MODE, mode.name).apply()
    _launchMode.value = mode
  }

  fun setAudioBridgeEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUDIO_ENABLED, enabled).apply()
    _audioEnabled.value = enabled
  }

  fun setDisplayResolution(resolution: DisplayResolution) {
    prefs.edit().putString(KEY_DISPLAY_RESOLUTION, resolution.name).apply()
    _displayResolution.value = resolution
  }

  fun setDisplayScale(scale: DisplayScale) {
    prefs.edit().putString(KEY_DISPLAY_SCALE, scale.name).apply()
    _displayScale.value = scale
  }

  /** Reserves the next multi-window slot (1..4) across all app processes. */
  @Synchronized
  fun allocateWindowSlot(): Int {
    val sequence = prefs.getLong(KEY_WINDOW_SEQUENCE, 0L)
    prefs.edit().putLong(KEY_WINDOW_SEQUENCE, sequence + 1L).commit()
    return WindowSlots.slotForLaunch(sequence)
  }

  private companion object {
    const val KEY_LAUNCH_MODE = "launch_mode"
    const val KEY_AUDIO_ENABLED = "audio_bridge_enabled"
    const val KEY_DISPLAY_RESOLUTION = "display_resolution"
    const val KEY_DISPLAY_SCALE = "display_scale"
    const val KEY_WINDOW_SEQUENCE = "multi_window_sequence"
  }
}
