package io.indusy55.pnixgene

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import io.indusy55.pnixgene.app.WorkbenchViewModel
import io.indusy55.pnixgene.app.requestPeakDisplayRefresh
import io.indusy55.pnixgene.bridge.BridgeService
import io.indusy55.pnixgene.core.session.LaunchIntents
import io.indusy55.pnixgene.ui.screens.WorkbenchScreen
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme

/**
 * Single-app Wayland desktop. Runs as its own Android Activity/task, separate from
 * [MainActivity], so launching a Linux GUI from the launcher adds an independent window/task
 * to Recents instead of replacing the launcher UI. System Back backgrounds this task and keeps
 * the guest process alive; the task is destroyed only when removed from Recents.
 */
class WorkbenchActivity : ComponentActivity() {
  private var launchRequest by mutableStateOf<Pair<String, String?>?>(null)

  private var bridgeBound = false
  private val bridgeConnection =
    object : ServiceConnection {
      override fun onServiceConnected(name: ComponentName?, service: IBinder?) = Unit

      override fun onServiceDisconnected(name: ComponentName?) = Unit
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    requestPeakDisplayRefresh()
    launchRequest = intent.extractRequest()
    onBackPressedDispatcher.addCallback(
      this,
      object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
          moveTaskToBack(true)
        }
      },
    )
    if (launchRequest == null) {
      finish()
      return
    }
    setContent {
      PnixgeneTheme {
        val request = launchRequest
        if (request != null) {
          val vm: WorkbenchViewModel = viewModel { WorkbenchViewModel(application) }
          key(request.first, request.second) {
            val envs =
              remember(request.first) {
                listOfNotNull((application as PnixgeneApp).graph.loadEnvironment(request.first))
              }
            WorkbenchScreen(
              envId = request.first,
              pendingDesktopId = request.second,
              environments = envs,
              viewModel = vm,
              onBack = { moveTaskToBack(true) },
              onOpenApps = { moveTaskToBack(true) },
            )
          }
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    intent.extractRequest()?.let { launchRequest = it }
  }

  override fun onStart() {
    super.onStart()
    if (!bridgeBound) {
      bridgeBound =
        runCatching {
          bindService(Intent(this, BridgeService::class.java), bridgeConnection, BIND_AUTO_CREATE)
        }.getOrDefault(false)
    }
  }

  override fun onDestroy() {
    if (bridgeBound) {
      runCatching { unbindService(bridgeConnection) }
      bridgeBound = false
    }
    super.onDestroy()
  }

  private fun Intent.extractRequest(): Pair<String, String?>? {
    val envId = getStringExtra(LaunchIntents.EXTRA_ENV_ID)?.takeIf { it.isNotBlank() } ?: return null
    val desktopId = getStringExtra(LaunchIntents.EXTRA_DESKTOP_ID)?.takeIf { it.isNotBlank() }
    return envId to desktopId
  }
}
