package io.indusy55.pnixgene.app

import android.content.SharedPreferences
import io.indusy55.pnixgene.core.model.DisplayResolution
import io.indusy55.pnixgene.core.model.DisplayScale
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.core.session.WindowSlots
import kotlinx.coroutines.flow.MutableStateFlow
import nu.shel.wldroid.virgl.GpuMode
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

  private val _gpuMode =
    MutableStateFlow(
      runCatching { GpuMode.valueOf(prefs.getString(KEY_GPU_MODE, GpuMode.AUTO.name).orEmpty()) }
        .getOrDefault(GpuMode.AUTO),
    )
  val gpuMode: StateFlow<GpuMode> = _gpuMode.asStateFlow()

  private val _hardwareDecodeEnabled = MutableStateFlow(prefs.getBoolean(KEY_HARDWARE_DECODE, true))
  val hardwareDecodeEnabled: StateFlow<Boolean> = _hardwareDecodeEnabled.asStateFlow()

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

  fun setGpuMode(mode: GpuMode) {
    prefs.edit().putString(KEY_GPU_MODE, mode.name).apply()
    _gpuMode.value = mode
  }

  fun setHardwareDecodeEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_HARDWARE_DECODE, enabled).apply()
    _hardwareDecodeEnabled.value = enabled
  }

  private companion object {
    const val KEY_LAUNCH_MODE = "launch_mode"
    const val KEY_AUDIO_ENABLED = "audio_bridge_enabled"
    const val KEY_DISPLAY_RESOLUTION = "display_resolution"
    const val KEY_DISPLAY_SCALE = "display_scale"
    const val KEY_GPU_MODE = "gpu_mode"
    const val KEY_HARDWARE_DECODE = "hardware_decode_enabled"
  }
}
