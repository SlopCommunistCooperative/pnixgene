package io.indusy55.pnixgene.app

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import io.indusy55.pnixgene.WorkbenchActivity
import io.indusy55.pnixgene.core.session.LaunchIntents
import io.indusy55.pnixgene.core.session.WindowSlots
import io.indusy55.pnixgene.window.WindowSlot1Activity
import io.indusy55.pnixgene.window.WindowSlot1ChildActivity
import io.indusy55.pnixgene.window.WindowSlot2Activity
import io.indusy55.pnixgene.window.WindowSlot2ChildActivity
import io.indusy55.pnixgene.window.WindowSlot3Activity
import io.indusy55.pnixgene.window.WindowSlot3ChildActivity
import io.indusy55.pnixgene.window.WindowSlot4Activity
import io.indusy55.pnixgene.window.WindowSlot4ChildActivity

/**
 * Routes desktop launches into separate Android Activities/tasks:
 * - single-app mode -> one dedicated [WorkbenchActivity] task;
 * - multi-window mode -> a free one of four independent slot-process tasks. A slot that is still
 *   present in Recents is never reused, so opening a new GUI window cannot destroy an existing one.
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

  /** Starts a new Android window/task for [desktopId]; returns the allocated 1-based slot or null. */
  fun launchInNewWindow(envId: String, desktopId: String): Int? {
    val occupied = occupiedSlots()
    val slot = (1..WindowSlots.COUNT).firstOrNull { it !in occupied } ?: return null
    return runCatching {
      context.startActivity(buildWindowIntent(envId, desktopId, slot))
      slot
    }.getOrNull()
  }

  /** Starts the single-app workbench as its own task/window, separate from MainActivity. */
  fun launchWorkbench(envId: String, desktopId: String? = null): Boolean =
    runCatching {
      val intent =
        Intent(context, WorkbenchActivity::class.java)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
          .putExtra(LaunchIntents.EXTRA_ENV_ID, envId)
      if (!desktopId.isNullOrBlank()) intent.putExtra(LaunchIntents.EXTRA_DESKTOP_ID, desktopId)
      context.startActivity(intent)
      true
    }.getOrDefault(false)

  fun launchWorkbenchFromShortcut(envId: String, desktopId: String): Boolean =
    launchWorkbench(envId, desktopId)

  private fun occupiedSlots(): Set<Int> {
    val manager = context.getSystemService(ActivityManager::class.java) ?: return emptySet()
    val tasks = runCatching { manager.appTasks }.getOrNull().orEmpty()
    val slotClasses =
      mapOf(
        WindowSlot1Activity::class.java.name to 1,
        WindowSlot1ChildActivity::class.java.name to 1,
        WindowSlot2Activity::class.java.name to 2,
        WindowSlot2ChildActivity::class.java.name to 2,
        WindowSlot3Activity::class.java.name to 3,
        WindowSlot3ChildActivity::class.java.name to 3,
        WindowSlot4Activity::class.java.name to 4,
        WindowSlot4ChildActivity::class.java.name to 4,
      )
    val occupied = mutableSetOf<Int>()
    for (task in tasks) {
      val info = runCatching { task.taskInfo }.getOrNull() ?: continue
      listOfNotNull(info.topActivity, info.baseActivity, info.origActivity).forEach { component ->
        slotClasses[component.className]?.let { occupied += it }
      }
    }
    return occupied
  }
}
