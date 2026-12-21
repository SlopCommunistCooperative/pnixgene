package io.indusy55.pnixgene.app

import android.app.Activity
import android.hardware.display.DisplayManager
import android.view.Display

/**
 * Asks WindowManager/SurfaceFlinger to run this window at the panel's peak refresh rate
 * (subject to user/system refresh-rate caps). The Wayland host follows the active display
 * mode through DisplayManager + Choreographer VSync.
 */
fun Activity.requestPeakDisplayRefresh() {
  val manager = getSystemService(DisplayManager::class.java) ?: return
  val display = manager.getDisplay(Display.DEFAULT_DISPLAY) ?: return
  val peakHz =
    display.supportedModes.maxOfOrNull { it.refreshRate }
      ?: display.refreshRate
  if (peakHz.isFinite() && peakHz > 1f) {
    val attrs = window.attributes
    attrs.preferredRefreshRate = peakHz
    window.attributes = attrs
  }
}
