package io.indusy55.pnixgene.window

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
import io.indusy55.pnixgene.app.AppWindowViewModel
import io.indusy55.pnixgene.app.requestPeakDisplayRefresh
import io.indusy55.pnixgene.bridge.BridgeService
import io.indusy55.pnixgene.core.model.DisplayResolution
import io.indusy55.pnixgene.core.model.DisplayScale
import io.indusy55.pnixgene.core.session.LaunchIntents
import io.indusy55.pnixgene.ui.screens.AppWindowScreen
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Base Activity for the four multi-window slot processes. Each concrete subclass runs in its own
 * process (`:win1`..`:win4`) because WLDroid holds one native wlroots compositor per process.
 * Slot Activities are `singleTask`: reusing a slot delivers a new Intent, which switches the
 * compositor and guest process to the newly requested Desktop Entry app.
 */
open class AppWindowActivity : ComponentActivity() {
  protected open val slotNumber: Int = 1

  private val requestedTarget = MutableStateFlow<Pair<String, String>?>(null)
  private val requestedResolution = MutableStateFlow(DisplayResolution.AUTO)
  private val requestedScale = MutableStateFlow(DisplayScale.NORMAL)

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
    onBackPressedDispatcher.addCallback(
      this,
      object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
          moveTaskToBack(true)
        }
      },
    )
    requestedTarget.value = intent.extractTarget()
    requestedResolution.value = intent.extractResolution()
    requestedScale.value = intent.extractScale()
    setContent {
      PnixgeneTheme {
        val vm: AppWindowViewModel = viewModel { AppWindowViewModel(application) }
        val state by vm.state.collectAsStateWithLifecycle()
        val target by requestedTarget.collectAsStateWithLifecycle()
        val resolution by requestedResolution.collectAsStateWithLifecycle()
        val displayScale by requestedScale.collectAsStateWithLifecycle()
        LaunchedEffect(target) {
          target?.let { (envId, desktopId) -> vm.open(envId, desktopId) }
        }
        LaunchedEffect(state.entry?.name) {
          state.entry?.name?.let { name -> setTitle(name) }
        }
        AppWindowScreen(
          slotNumber = slotNumber,
          viewModel = vm,
          state = state,
          resolution = resolution,
          displayScale = displayScale,
          onClose = { finish() },
        )
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    val next = intent.extractTarget()
    if (next != null && next != requestedTarget.value) {
      SlotBrokerBridge.closeAll()
      requestedTarget.value = next
    }
    requestedResolution.value = intent.extractResolution()
    requestedScale.value = intent.extractScale()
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
    SlotBrokerBridge.closeAll()
    if (bridgeBound) {
      runCatching { unbindService(bridgeConnection) }
      bridgeBound = false
    }
    super.onDestroy()
  }

  private fun Intent.extractTarget(): Pair<String, String>? {
    val envId = getStringExtra(LaunchIntents.EXTRA_ENV_ID)?.takeIf { it.isNotBlank() } ?: return null
    val desktopId = getStringExtra(LaunchIntents.EXTRA_DESKTOP_ID)?.takeIf { it.isNotBlank() } ?: return null
    return envId to desktopId
  }

  private fun Intent.extractResolution(): DisplayResolution =
    DisplayResolution.fromStored(getStringExtra(LaunchIntents.EXTRA_DISPLAY_RESOLUTION))

  private fun Intent.extractScale(): DisplayScale =
    DisplayScale.fromStored(getStringExtra(LaunchIntents.EXTRA_DISPLAY_SCALE))
}

class WindowSlot1Activity : AppWindowActivity() {
  override val slotNumber: Int = 1
}

class WindowSlot2Activity : AppWindowActivity() {
  override val slotNumber: Int = 2
}

class WindowSlot3Activity : AppWindowActivity() {
  override val slotNumber: Int = 3
}

class WindowSlot4Activity : AppWindowActivity() {
  override val slotNumber: Int = 4
}
