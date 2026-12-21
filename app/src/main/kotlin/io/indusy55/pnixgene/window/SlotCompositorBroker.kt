package io.indusy55.pnixgene.window

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.view.Surface
import io.indusy55.pnixgene.app.WaylandNative
import io.indusy55.pnixgene.ui.components.WaylandImeRouter
import java.util.concurrent.ConcurrentHashMap
import nu.shel.wldroid.compositor.CompositorInput
import nu.shel.wldroid.compositor.CompositorServer

/** Message IDs between a cross-process secondary window and its slot compositor service. */
object SlotBrokerMsg {
  const val REGISTER = 1
  const val ATTACH_SURFACE = 2
  const val DETACH_SURFACE = 3
  const val RESIZE = 4
  const val TOUCH = 5
  const val POINTER_MOTION = 6
  const val POINTER_BUTTON = 7
  const val POINTER_SCROLL = 8
  const val KEY = 9
  const val COMMIT_TEXT = 10
  const val DELETE_TEXT = 11
  const val IME_SHOWN = 12
  const val IME_HIDDEN = 13
  const val CLOSE_WINDOW = 14
  const val FOCUS = 15

  const val CB_ATTACHED = 100
  const val CB_ATTACH_FAILED = 101
  const val CB_IME_SHOW = 102
  const val CB_IME_HIDE = 103
  const val CB_CLOSE = 104
}

/**
 * Process-local callback registry shared by the slot compositor service and the primary slot
 * Activity (they run in the same slot process). Secondary window clients live in separate
 * Android processes, so IME/close callbacks must be relayed over their Messenger.
 */
object SlotBrokerBridge {
  private val clients = ConcurrentHashMap<Int, Messenger>()

  fun register(windowId: Int, callback: Messenger) {
    clients[windowId] = callback
  }

  fun unregister(windowId: Int) {
    clients.remove(windowId)
    WaylandImeRouter.unregisterRemote(windowId)
  }

  fun clientsCallback(windowId: Int): Messenger? = clients[windowId]

  fun sendIme(windowId: Int, show: Boolean) {
    val callback = clients[windowId] ?: return
    runCatching {
      callback.send(Message.obtain(null, if (show) SlotBrokerMsg.CB_IME_SHOW else SlotBrokerMsg.CB_IME_HIDE))
    }
  }

  fun notifyClosed(windowId: Int) {
    val callback = clients.remove(windowId)
    WaylandImeRouter.unregisterRemote(windowId)
    if (callback != null) {
      runCatching { callback.send(Message.obtain(null, SlotBrokerMsg.CB_CLOSE)) }
    }
  }

  fun closeAll() {
    clients.keys.toList().forEach { notifyClosed(it) }
  }
}

/**
 * Broker service hosted in each slot process (`:win1`..`:win4`). It forwards Surface attach,
 * resize/detach, pointer/touch/key/IME input and callbacks between cross-process secondary
 * window Activities and the single native compositor that owns the slot.
 */
open class SlotCompositorService : Service() {
  private val nativeInput: CompositorInput by lazy { CompositorInput(CompositorServer()) }
  private val handler = Handler(Looper.getMainLooper()) { msg -> handleMessage(msg) }
  private val messenger = Messenger(handler)

  override fun onBind(intent: Intent?): IBinder = messenger.binder

  override fun onDestroy() {
    SlotBrokerBridge.closeAll()
    super.onDestroy()
  }

  private fun handleMessage(msg: Message): Boolean {
    val windowId = msg.arg1
    if (windowId <= 0) return true
    val data = msg.data
    when (msg.what) {
      SlotBrokerMsg.REGISTER -> {
        val callback = msg.replyTo
        if (callback != null) {
          SlotBrokerBridge.register(windowId, callback)
          WaylandImeRouter.registerRemote(windowId) { show -> SlotBrokerBridge.sendIme(windowId, show) }
        }
      }
      SlotBrokerMsg.ATTACH_SURFACE -> {
        @Suppress("DEPRECATION")
        val surface: Surface? = data?.getParcelable("surface")
        val ok = surface != null && WaylandNative.attachSecondaryWindow(windowId, surface)
        val callback = SlotBrokerBridge.clientsCallback(windowId) ?: msg.replyTo
        if (callback != null) {
          runCatching {
            callback.send(Message.obtain(null, if (ok) SlotBrokerMsg.CB_ATTACHED else SlotBrokerMsg.CB_ATTACH_FAILED))
          }
        }
      }
      SlotBrokerMsg.DETACH_SURFACE -> WaylandNative.detachSecondaryWindow(windowId)
      SlotBrokerMsg.RESIZE -> {
        val width = data?.getInt("width") ?: 0
        val height = data?.getInt("height") ?: 0
        if (width > 0 && height > 0) WaylandNative.resizeSecondaryWindow(windowId, width, height)
      }
      SlotBrokerMsg.TOUCH -> {
        WaylandImeRouter.setActive(windowId)
        val id = data?.getInt("id") ?: 0
        val action = data?.getInt("action") ?: 0
        val x = data?.getFloat("x") ?: 0f
        val y = data?.getFloat("y") ?: 0f
        val time = data?.getLong("time") ?: 0L
        WaylandNative.sendTouchForWindow(windowId, id, action, x, y, time)
      }
      SlotBrokerMsg.POINTER_MOTION -> {
        WaylandImeRouter.setActive(windowId)
        val x = data?.getFloat("x") ?: 0f
        val y = data?.getFloat("y") ?: 0f
        val time = data?.getLong("time") ?: 0L
        WaylandNative.sendPointerMotionForWindow(windowId, x, y, time)
      }
      SlotBrokerMsg.POINTER_BUTTON -> {
        WaylandImeRouter.setActive(windowId)
        val button = data?.getInt("button") ?: 0
        val action = data?.getInt("action") ?: 0
        val time = data?.getLong("time") ?: 0L
        WaylandNative.sendPointerButtonForWindow(windowId, button, action, time)
      }
      SlotBrokerMsg.POINTER_SCROLL -> {
        val dx = data?.getFloat("dx") ?: 0f
        val dy = data?.getFloat("dy") ?: 0f
        val time = data?.getLong("time") ?: 0L
        WaylandNative.sendPointerScrollForWindow(windowId, dx, dy, time)
      }
      SlotBrokerMsg.KEY -> {
        WaylandImeRouter.setActive(windowId)
        val keyCode = data?.getInt("keyCode") ?: 0
        val action = data?.getInt("action") ?: 0
        val time = data?.getLong("time") ?: 0L
        runCatching { nativeInput.sendKeyEvent(keyCode, action, time) }
      }
      SlotBrokerMsg.COMMIT_TEXT -> {
        val text = data?.getString("text").orEmpty()
        if (text.isNotEmpty()) runCatching { nativeInput.commitText(text) }
      }
      SlotBrokerMsg.DELETE_TEXT -> {
        val before = data?.getInt("before") ?: 0
        val after = data?.getInt("after") ?: 0
        runCatching { nativeInput.deleteSurroundingText(before, after) }
      }
      SlotBrokerMsg.IME_SHOWN -> runCatching { nativeInput.notifyImeShown() }
      SlotBrokerMsg.IME_HIDDEN -> runCatching { nativeInput.notifyImeHidden() }
      SlotBrokerMsg.FOCUS -> WaylandImeRouter.setActive(windowId)
      SlotBrokerMsg.CLOSE_WINDOW -> {
        WaylandNative.closeSecondaryWindow(windowId)
        SlotBrokerBridge.unregister(windowId)
      }
    }
    return true
  }
}

class WindowSlot1CompositorService : SlotCompositorService()

class WindowSlot2CompositorService : SlotCompositorService()

class WindowSlot3CompositorService : SlotCompositorService()

class WindowSlot4CompositorService : SlotCompositorService()
