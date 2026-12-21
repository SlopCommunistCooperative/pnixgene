package io.indusy55.pnixgene.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import io.indusy55.pnixgene.MainActivity
import io.indusy55.pnixgene.core.session.LaunchIntents
import io.indusy55.pnixgene.core.session.WindowSlots
import io.indusy55.pnixgene.window.WindowSlot1Activity
import io.indusy55.pnixgene.window.WindowSlot2Activity
import io.indusy55.pnixgene.window.WindowSlot3Activity
import io.indusy55.pnixgene.window.WindowSlot4Activity

/**
 * Routes desktop launches either into the single-app Wayland workbench hosted by [MainActivity] or
 * into one of four dedicated multi-window slot processes. Slots are reused round-robin; each slot
 * Activity is `singleTask` so reusing it swaps the guest app inside that Android window.
 */
class LaunchRouter(private val context: Context, private val graph: AppGraph) {
  fun windowClassForSlot(slot: Int): Class<out Activity> =
    when (WindowSlots.clamp(slot)) {
      1 -> WindowSlot1Activity::class.java
      2 -> WindowSlot2Activity::class.java
      3 -> WindowSlot3Activity::class.java
      else -> WindowSlot4Activity::class.java
    }

  fun buildWindowIntent(envId: String, desktopId: String, slot: Int): Intent =
    Intent(context, windowClassForSlot(slot))
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      .putExtra(LaunchIntents.EXTRA_ENV_ID, envId)
      .putExtra(LaunchIntents.EXTRA_DESKTOP_ID, desktopId)
      .putExtra(LaunchIntents.EXTRA_SLOT, WindowSlots.clamp(slot))
      .putExtra(
        LaunchIntents.EXTRA_DISPLAY_RESOLUTION,
        graph.settingsStore.displayResolution.value.name,
      )
      .putExtra(
        LaunchIntents.EXTRA_DISPLAY_SCALE,
        graph.settingsStore.displayScale.value.name,
      )

  /** Starts a new Android window for [desktopId]; returns the allocated 1-based slot or null. */
  fun launchInNewWindow(envId: String, desktopId: String): Int? {
    val slot = graph.settingsStore.allocateWindowSlot()
    return runCatching {
      context.startActivity(buildWindowIntent(envId, desktopId, slot))
      slot
    }.getOrNull()
  }

  fun launchWorkbenchFromShortcut(envId: String, desktopId: String): Boolean =
    runCatching {
      val intent =
        Intent(context, MainActivity::class.java)
          .addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
              Intent.FLAG_ACTIVITY_CLEAR_TOP or
              Intent.FLAG_ACTIVITY_SINGLE_TOP,
          )
          .putExtra(LaunchIntents.EXTRA_ENV_ID, envId)
          .putExtra(LaunchIntents.EXTRA_DESKTOP_ID, desktopId)
      context.startActivity(intent)
      true
    }.getOrDefault(false)
}
