package io.indusy55.pnixgene.shortcut

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import io.indusy55.pnixgene.PnixgeneApp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.core.session.LaunchIntents
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Resolves a pinned Desktop Entry shortcut against the currently installed environment. The
 * shortcut only contains environment and desktop IDs; the catalog is re-scanned on launch.
 */
class ShortcutLaunchActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val graph = (application as PnixgeneApp).graph
    val envId = intent.getStringExtra(LaunchIntents.EXTRA_ENV_ID)
    val desktopId = intent.getStringExtra(LaunchIntents.EXTRA_DESKTOP_ID)
    if (envId.isNullOrBlank() || desktopId.isNullOrBlank()) {
      failShortcut()
      return
    }
    lifecycleScope.launch {
      val resolved =
        withContext(Dispatchers.IO) {
          val environment = graph.loadEnvironment(envId) ?: return@withContext null
          val scan = graph.catalog.scan(File(environment.rootfsPath), Locale.getDefault())
          val entry = scan.entries.firstOrNull { it.id == desktopId } ?: return@withContext null
          entry
        }
      if (resolved == null) {
        failShortcut()
        return@launch
      }
      val mode = graph.settingsStore.launchMode.value
      val started =
        if (mode == LaunchMode.SINGLE_APP) {
          graph.launchRouter.launchWorkbenchFromShortcut(envId, desktopId)
        } else {
          graph.launchRouter.launchInNewWindow(envId, desktopId) != null
        }
      if (!started) {
        failShortcut()
      } else {
        finish()
      }
    }
  }

  private fun failShortcut() {
    Toast.makeText(this, R.string.shortcut_missing, Toast.LENGTH_LONG).show()
    finish()
  }
}
