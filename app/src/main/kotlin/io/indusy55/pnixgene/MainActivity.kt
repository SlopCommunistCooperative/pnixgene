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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.indusy55.pnixgene.app.MainViewModel
import io.indusy55.pnixgene.app.requestPeakDisplayRefresh
import io.indusy55.pnixgene.bridge.BridgeService
import io.indusy55.pnixgene.core.session.LaunchIntents
import io.indusy55.pnixgene.ui.PnixgeneApp
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
  private val externalLaunch = MutableStateFlow<Pair<String, String?>?>(null)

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
    // System Back from the launcher host backgrounds its task instead of finishing it, so the
    // main program stays available in Recents alongside any GUI app windows.
    onBackPressedDispatcher.addCallback(
      this,
      object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
          moveTaskToBack(true)
        }
      },
    )
    if (savedInstanceState == null) {
      externalLaunch.value = intent.extractLaunch()
    }
    setContent {
      PnixgeneTheme {
        val vm: MainViewModel = viewModel { MainViewModel(application) }
        val launch by externalLaunch.collectAsStateWithLifecycle()
        LaunchedEffect(launch) {
          launch?.let { (envId, desktopId) ->
            vm.submitLaunchRequest(envId, desktopId)
            externalLaunch.value = null
          }
        }
        PnixgeneApp(vm = vm)
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    intent.extractLaunch()?.let { externalLaunch.value = it }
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

  private fun Intent.extractLaunch(): Pair<String, String?>? {
    val envId = getStringExtra(LaunchIntents.EXTRA_ENV_ID)?.takeIf { it.isNotBlank() } ?: return null
    val desktopId = getStringExtra(LaunchIntents.EXTRA_DESKTOP_ID)?.takeIf { it.isNotBlank() }
    return envId to desktopId
  }
}
