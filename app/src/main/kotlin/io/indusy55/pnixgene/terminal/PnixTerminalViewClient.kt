package io.indusy55.pnixgene.terminal

import android.content.Context
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient

/** Host-side client for the vendored Termux [TerminalView]. */
class PnixTerminalViewClient(
  context: Context,
  private val readCtrl: () -> Boolean,
  private val readAlt: () -> Boolean,
  private val onTextScale: (Float) -> Unit,
) : TerminalViewClient {
  private val appContext = context.applicationContext
  private val logTag = "PnixTerminalView"
  private var scaleAccumulator = 1f

  @Volatile var terminalView: TerminalView? = null

  fun showKeyboard() {
    val view = terminalView ?: return
    view.requestFocus()
    val imm = appContext.getSystemService(InputMethodManager::class.java)
    imm?.restartInput(view)
    imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
  }

  override fun onScale(scale: Float): Float {
    scaleAccumulator *= scale
    if (scaleAccumulator >= 1.15f || scaleAccumulator <= 0.87f) {
      onTextScale(if (scaleAccumulator > 1f) 1.08f else 0.92f)
      scaleAccumulator = 1f
    }
    return 1f
  }

  override fun onSingleTapUp(e: MotionEvent) {
    showKeyboard()
  }

  override fun shouldBackButtonBeMappedToEscape(): Boolean = false

  override fun shouldEnforceCharBasedInput(): Boolean = false

  override fun shouldUseCtrlSpaceWorkaround(): Boolean = false

  override fun isTerminalViewSelected(): Boolean = true

  override fun copyModeChanged(copyMode: Boolean) = Unit

  override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean = false

  override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false

  override fun onLongPress(event: MotionEvent): Boolean = false

  override fun readControlKey(): Boolean = readCtrl()

  override fun readAltKey(): Boolean = readAlt()

  override fun readShiftKey(): Boolean = false

  override fun readFnKey(): Boolean = false

  override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean = false

  override fun onEmulatorSet() = Unit

  override fun logError(tag: String, message: String) {
    Log.e(tag, message)
  }

  override fun logWarn(tag: String, message: String) {
    Log.w(tag, message)
  }

  override fun logInfo(tag: String, message: String) {
    Log.i(tag, message)
  }

  override fun logDebug(tag: String, message: String) {
    Log.d(tag, message)
  }

  override fun logVerbose(tag: String, message: String) {
    Log.v(tag, message)
  }

  override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) {
    Log.e(tag, message, e)
  }

  override fun logStackTrace(tag: String, e: Exception) {
    Log.e(tag, "Terminal view error", e)
  }
}
