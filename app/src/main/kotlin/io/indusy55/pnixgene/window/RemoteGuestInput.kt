package io.indusy55.pnixgene.window

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.view.Surface
import io.indusy55.pnixgene.ui.components.GuestInputTransport

/**
 * Cross-process input transport for a secondary Wayland toplevel. All input and Surface
 * commands are sent over a Messenger to the slot compositor process; callbacks (IME show/hide,
 * attach failure, guest-side close) arrive on the UI thread.
 */
class RemoteGuestInput(private val windowId: Int) : GuestInputTransport {
  @Volatile private var service: Messenger? = null
  @Volatile private var connected = false

  var onAttachFailed: (() -> Unit)? = null
  var onClosed: (() -> Unit)? = null
  var onImeShow: (() -> Unit)? = null
  var onImeHide: (() -> Unit)? = null

  private val callbackMessenger =
    Messenger(
      Handler(Looper.getMainLooper()) { message ->
        when (message.what) {
          SlotBrokerMsg.CB_ATTACH_FAILED -> onAttachFailed?.invoke()
          SlotBrokerMsg.CB_CLOSE -> onClosed?.invoke()
          SlotBrokerMsg.CB_IME_SHOW -> onImeShow?.invoke()
          SlotBrokerMsg.CB_IME_HIDE -> onImeHide?.invoke()
        }
        true
      },
    )

  val isConnected: Boolean
    get() = connected

  fun connect(serviceMessenger: Messenger) {
    service = serviceMessenger
    connected = true
    runCatching {
      serviceMessenger.send(
        Message.obtain(null, SlotBrokerMsg.REGISTER).apply {
          arg1 = windowId
          replyTo = callbackMessenger
        },
      )
    }
  }

  fun disconnect() {
    connected = false
    service = null
  }

  fun attachSurface(surface: Surface) {
    send(
      Message.obtain(null, SlotBrokerMsg.ATTACH_SURFACE).apply {
        arg1 = windowId
        replyTo = callbackMessenger
        data = Bundle().apply { putParcelable("surface", surface) }
      },
    )
  }

  fun detachSurface() {
    send(Message.obtain(null, SlotBrokerMsg.DETACH_SURFACE).apply { arg1 = windowId })
  }

  fun resize(width: Int, height: Int) {
    if (width <= 0 || height <= 0) return
    send(
      Message.obtain(null, SlotBrokerMsg.RESIZE).apply {
        arg1 = windowId
        data = Bundle().apply {
          putInt("width", width)
          putInt("height", height)
        }
      },
    )
  }

  fun focus() {
    send(Message.obtain(null, SlotBrokerMsg.FOCUS).apply { arg1 = windowId })
  }

  fun closeWindow() {
    send(Message.obtain(null, SlotBrokerMsg.CLOSE_WINDOW).apply { arg1 = windowId })
  }

  override fun noteUserInteraction() {
    focus()
  }

  override fun sendTouch(id: Int, action: Int, x: Float, y: Float, time: Long) {
    send(
      Message.obtain(null, SlotBrokerMsg.TOUCH).apply {
        arg1 = windowId
        data = Bundle().apply {
          putInt("id", id)
          putInt("action", action)
          putFloat("x", x)
          putFloat("y", y)
          putLong("time", time)
        }
      },
    )
  }

  override fun sendPointerMotion(x: Float, y: Float, time: Long) {
    send(
      Message.obtain(null, SlotBrokerMsg.POINTER_MOTION).apply {
        arg1 = windowId
        data = Bundle().apply {
          putFloat("x", x)
          putFloat("y", y)
          putLong("time", time)
        }
      },
    )
  }

  override fun sendPointerButton(button: Int, action: Int, time: Long) {
    send(
      Message.obtain(null, SlotBrokerMsg.POINTER_BUTTON).apply {
        arg1 = windowId
        data = Bundle().apply {
          putInt("button", button)
          putInt("action", action)
          putLong("time", time)
        }
      },
    )
  }

  override fun sendPointerScroll(dx: Float, dy: Float, time: Long) {
    send(
      Message.obtain(null, SlotBrokerMsg.POINTER_SCROLL).apply {
        arg1 = windowId
        data = Bundle().apply {
          putFloat("dx", dx)
          putFloat("dy", dy)
          putLong("time", time)
        }
      },
    )
  }

  override fun sendKeyEvent(keyCode: Int, action: Int, time: Long) {
    send(
      Message.obtain(null, SlotBrokerMsg.KEY).apply {
        arg1 = windowId
        data = Bundle().apply {
          putInt("keyCode", keyCode)
          putInt("action", action)
          putLong("time", time)
        }
      },
    )
  }

  override fun commitText(text: String) {
    send(
      Message.obtain(null, SlotBrokerMsg.COMMIT_TEXT).apply {
        arg1 = windowId
        data = Bundle().apply { putString("text", text) }
      },
    )
  }

  override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) {
    send(
      Message.obtain(null, SlotBrokerMsg.DELETE_TEXT).apply {
        arg1 = windowId
        data = Bundle().apply {
          putInt("before", beforeLength)
          putInt("after", afterLength)
        }
      },
    )
  }

  override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) {
    deleteSurroundingText(beforeLength, afterLength)
  }

  override fun hasActiveTextInput(): Boolean = true

  override fun notifyImeShown() {
    send(Message.obtain(null, SlotBrokerMsg.IME_SHOWN).apply { arg1 = windowId })
  }

  override fun notifyImeHidden() {
    send(Message.obtain(null, SlotBrokerMsg.IME_HIDDEN).apply { arg1 = windowId })
  }

  private fun send(message: Message) {
    val target = service ?: return
    runCatching { target.send(message) }
  }
}
