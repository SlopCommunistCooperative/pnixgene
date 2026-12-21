package io.indusy55.pnixgene.window

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.os.Bundle
import android.os.IBinder
import android.os.Messenger
import android.view.Surface
import android.view.SurfaceHolder
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.indusy55.pnixgene.PnixgeneApp
import io.indusy55.pnixgene.app.requestPeakDisplayRefresh
import io.indusy55.pnixgene.core.session.WindowSlots
import io.indusy55.pnixgene.ui.components.WaylandSurfaceView

/**
 * Routes additional guest toplevels (for example Chromium's "New window") into independent
 * Android Activities/tasks living in their own client process. Each child binds to the slot's
 * compositor broker service, so the primary window's compositor keeps running while the child
 * window is an independent task in Recents.
 */
object SecondaryWindowRegistry {
  const val EXTRA_WINDOW_ID = "io.indusy55.pnixgene.extra.GUEST_WINDOW_ID"

  fun launch(context: Context, slotNumber: Int, windowId: Int) {
    if (windowId <= 0) return
    val target =
      when (WindowSlots.clamp(slotNumber)) {
        1 -> WindowSlot1ChildActivity::class.java
        2 -> WindowSlot2ChildActivity::class.java
        3 -> WindowSlot3ChildActivity::class.java
        else -> WindowSlot4ChildActivity::class.java
      }
    val intent =
      Intent(context, target)
        .addFlags(
          Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
            Intent.FLAG_ACTIVITY_MULTIPLE_TASK,
        )
        .putExtra(EXTRA_WINDOW_ID, windowId)
    runCatching { context.startActivity(intent) }
  }

  fun serviceClassForSlot(slot: Int): Class<out Service> =
    when (WindowSlots.clamp(slot)) {
      1 -> WindowSlot1CompositorService::class.java
      2 -> WindowSlot2CompositorService::class.java
      3 -> WindowSlot3CompositorService::class.java
      else -> WindowSlot4CompositorService::class.java
    }
}

open class SecondaryGuestWindowActivity : ComponentActivity() {
  protected open val slotNumber: Int = 1

  private var windowId: Int = 0
  private var guestView: WaylandSurfaceView? = null
  private var input: RemoteGuestInput? = null
  private var currentSurface: Surface? = null
  private var surfaceAttached = false
  private var serviceBound = false

  private val connection =
    object : ServiceConnection {
      override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
        if (service == null) return
        input?.connect(Messenger(service))
        attachSurfaceIfPossible()
      }

      override fun onServiceDisconnected(name: ComponentName?) {
        input?.disconnect()
        surfaceAttached = false
      }
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    requestPeakDisplayRefresh()
    onBackPressedDispatcher.addCallback(
      this,
      object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
          val view = guestView
          if (view != null) {
            view.sendBackKey()
          } else {
            moveTaskToBack(true)
          }
        }
      },
    )
    windowId = intent.getIntExtra(SecondaryWindowRegistry.EXTRA_WINDOW_ID, -1)
    if (windowId <= 0) {
      finish()
      return
    }
    val graph = (application as PnixgeneApp).graph
    val transport = RemoteGuestInput(windowId)
    input = transport
    val scaleFactor = graph.settingsStore.displayScale.value.factor
    val view =
      WaylandSurfaceView(this, transport).apply {
        coordinateScaleX = 1f / scaleFactor
        coordinateScaleY = 1f / scaleFactor
      }
    guestView = view
    transport.onAttachFailed = { finish() }
    transport.onClosed = { finish() }
    transport.onImeShow = { view.showKeyboard(notifyNative = false) }
    transport.onImeHide = { view.hideKeyboard(notifyNative = false) }

    val root =
      FrameLayout(this).apply {
        setBackgroundColor(Color.BLACK)
        addView(
          view,
          FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
      }
    setContentView(root)

    view.holder.addCallback(
      object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
          currentSurface = holder.surface
          attachSurfaceIfPossible()
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
          if (surfaceAttached && width > 0 && height > 0) {
            input?.resize(width, height)
          }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
          currentSurface = null
          if (surfaceAttached) {
            input?.detachSurface()
            surfaceAttached = false
          }
        }
      },
    )

    WindowCompat.setDecorFitsSystemWindows(window, false)
    WindowInsetsControllerCompat(window, root).apply {
      hide(WindowInsetsCompat.Type.systemBars())
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
    view.requestFocus()
  }

  override fun onStart() {
    super.onStart()
    if (!serviceBound) {
      serviceBound =
        runCatching {
          bindService(
            Intent(this, SecondaryWindowRegistry.serviceClassForSlot(slotNumber)),
            connection,
            BIND_AUTO_CREATE,
          )
        }.getOrDefault(false)
    }
  }

  private fun attachSurfaceIfPossible() {
    if (surfaceAttached) return
    val surface = currentSurface ?: return
    val transport = input ?: return
    if (!transport.isConnected || !surface.isValid) return
    transport.attachSurface(surface)
    surfaceAttached = true
    val w = guestView?.width ?: 0
    val h = guestView?.height ?: 0
    if (w > 0 && h > 0) transport.resize(w, h)
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus && windowId > 0) {
      input?.focus()
      guestView?.requestFocus()
    }
  }

  override fun onDestroy() {
    if (surfaceAttached) {
      input?.detachSurface()
      surfaceAttached = false
    }
    input?.closeWindow()
    input?.disconnect()
    if (serviceBound) {
      runCatching { unbindService(connection) }
      serviceBound = false
    }
    guestView = null
    input = null
    currentSurface = null
    super.onDestroy()
  }
}

class WindowSlot1ChildActivity : SecondaryGuestWindowActivity() {
  override val slotNumber: Int = 1
}

class WindowSlot2ChildActivity : SecondaryGuestWindowActivity() {
  override val slotNumber: Int = 2
}

class WindowSlot3ChildActivity : SecondaryGuestWindowActivity() {
  override val slotNumber: Int = 3
}

class WindowSlot4ChildActivity : SecondaryGuestWindowActivity() {
  override val slotNumber: Int = 4
}
