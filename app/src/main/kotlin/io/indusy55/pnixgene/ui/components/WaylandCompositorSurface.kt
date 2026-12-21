package io.indusy55.pnixgene.ui.components

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.text.InputType
import android.view.Choreographer
import android.view.Display
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.indusy55.pnixgene.app.WaylandNative
import kotlin.math.abs
import kotlin.math.roundToInt
import io.indusy55.pnixgene.core.model.DisplayResolution
import io.indusy55.pnixgene.core.model.DisplayScale
import io.indusy55.pnixgene.core.model.computeWaylandViewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import nu.shel.wldroid.compositor.CompositorConfig
import nu.shel.wldroid.compositor.CompositorInput
import nu.shel.wldroid.compositor.CompositorSession
import nu.shel.wldroid.compositor.CompositorState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Creates and disposes a [CompositorSession] tied to a prepared compositor config. Stopping is
 * asynchronous so navigation away never blocks the main thread on GPU teardown.
 */
@Composable
fun rememberCompositorSession(config: CompositorConfig): CompositorSession {
  val session = remember(config) { CompositorSession(config) }
  DisposableEffect(session) {
    onDispose { session.stopAsync() }
  }
  return session
}

/** Controller for Android's soft keyboard; the GUI host never opens it on arbitrary taps. */
class WaylandKeyboardController internal constructor(
  private val showAction: () -> Unit,
  private val hideAction: () -> Unit,
  private val sendBackAction: () -> Unit,
) {
  fun show() = showAction()

  fun hide() = hideAction()

  fun sendBack() = sendBackAction()
}

/**
 * Routes text-input-v3 show/hide requests from the single native compositor to the
 * Android window that currently has input focus. Slot child windows live in the same
 * process as their parent compositor, so a process-wide registry is sufficient.
 */
object WaylandImeRouter {
  @Volatile var activeWindowId: Int = 0
    private set

  private val controllers = ConcurrentHashMap<Int, WaylandKeyboardController>()
  private val remoteActions = ConcurrentHashMap<Int, (Boolean) -> Unit>()

  fun setActive(windowId: Int) {
    activeWindowId = windowId
  }

  fun register(windowId: Int, controller: WaylandKeyboardController) {
    controllers[windowId] = controller
  }

  fun unregister(windowId: Int) {
    controllers.remove(windowId)
    if (activeWindowId == windowId) activeWindowId = 0
  }

  /** Registers the primary-process handler for a secondary window living in another process. */
  fun registerRemote(windowId: Int, action: (Boolean) -> Unit) {
    remoteActions[windowId] = action
  }

  fun unregisterRemote(windowId: Int) {
    remoteActions.remove(windowId)
  }

  private fun dispatch(show: Boolean) {
    val active = activeWindowId
    controllers[active]?.let { controller ->
      if (show) controller.show() else controller.hide()
      return
    }
    remoteActions[active]?.let { action ->
      action(show)
      return
    }
    if (active != 0) {
      controllers[0]?.let { controller ->
        if (show) controller.show() else controller.hide()
        return
      }
    }
    if (show) remoteActions[0]?.invoke(true) else remoteActions[0]?.invoke(false)
  }

  fun dispatchShow() = dispatch(true)

  fun dispatchHide() = dispatch(false)
}

/**
 * Window-scoped input sink used by [WaylandSurfaceView]. The primary window writes directly
 * to the local JNI compositor adapter; cross-process secondary windows send the same input
 * over a Messenger to the slot compositor process.
 */
interface GuestInputTransport {
  fun noteUserInteraction() {}
  fun sendTouch(id: Int, action: Int, x: Float, y: Float, time: Long)
  fun sendPointerMotion(x: Float, y: Float, time: Long)
  fun sendPointerButton(button: Int, action: Int, time: Long)
  fun sendPointerScroll(dx: Float, dy: Float, time: Long)
  fun sendKeyEvent(keyCode: Int, action: Int, time: Long)
  fun commitText(text: String)
  fun deleteSurroundingText(beforeLength: Int, afterLength: Int)
  fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int)
  fun hasActiveTextInput(): Boolean
  fun notifyImeShown()
  fun notifyImeHidden()
}

/** Direct in-process JNI transport for the primary compositor window. */
class LocalGuestInput(
  private val input: CompositorInput,
  private val activeWindowId: Int = 0,
) : GuestInputTransport {
  override fun noteUserInteraction() = WaylandImeRouter.setActive(activeWindowId)

  override fun sendTouch(id: Int, action: Int, x: Float, y: Float, time: Long) {
    input.sendTouchEvent(id, action, x, y, time)
  }

  override fun sendPointerMotion(x: Float, y: Float, time: Long) =
    input.sendPointerMotion(x, y, time)

  override fun sendPointerButton(button: Int, action: Int, time: Long) =
    input.sendPointerButton(button, action, time)

  override fun sendPointerScroll(dx: Float, dy: Float, time: Long) =
    input.sendPointerScroll(dx, dy, time)

  override fun sendKeyEvent(keyCode: Int, action: Int, time: Long) =
    input.sendKeyEvent(keyCode, action, time)

  override fun commitText(text: String) = input.commitText(text)

  override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) =
    input.deleteSurroundingText(beforeLength, afterLength)

  override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) =
    input.deleteSurroundingTextInCodePoints(beforeLength, afterLength)

  override fun hasActiveTextInput(): Boolean = input.hasActiveTextInput()

  override fun notifyImeShown() = input.notifyImeShown()

  override fun notifyImeHidden() = input.notifyImeHidden()
}

/**
 * Hosts a single WLDroid wlroots session in an Android SurfaceView.
 *
 * Resolution and scale are handled here rather than by scaling the Android view:
 * - Auto: the compositor output matches the exact safe viewport pixels/aspect.
 * - Fixed resolution: the SurfaceView is laid out at the fitted landscape or portrait display
 *   aspect with letterboxing, and the native output is resized to that logical resolution.
 * - Display scale: sent to the patched compositor as an output scale (1/120 precision), so
 *   Wayland clients receive fractional-scale / preferred-buffer-scale and reflow their UI
 *   instead of being pixel-scaled by Android.
 *
 * Touch, pointer, key and IME events are mapped into guest logical coordinates. Text input is
 * only shown when the guest requests it through text-input-v3, or when the user taps the
 * explicit keyboard button wired to [WaylandKeyboardController].
 */
@Composable
fun WaylandCompositorSurface(
  session: CompositorSession,
  resolution: DisplayResolution,
  displayScale: DisplayScale,
  windowMode: Int = WaylandNative.WINDOW_MODE_SINGLE_FLOATING,
  modifier: Modifier = Modifier,
  onClientCountChange: (Int) -> Unit = {},
  onKeyboardControllerChange: (WaylandKeyboardController?) -> Unit = {},
  onRuntimeError: (String) -> Unit = {},
) {
  val compositorState by session.state.collectAsStateWithLifecycle()
  val clientCount by session.clientCount.collectAsStateWithLifecycle()
  var host by remember { mutableStateOf<WaylandHostContainer?>(null) }
  val hostRef = remember { AtomicReference<WaylandHostContainer?>(null) }

  LaunchedEffect(session, compositorState) {
    if (compositorState == CompositorState.RUNNING) {
      while (isActive) {
        runCatching { session.refreshClientCount() }
        delay(750)
      }
    }
  }
  LaunchedEffect(clientCount) { onClientCountChange(clientCount) }

  val keyboardController =
    remember(session) {
      WaylandKeyboardController(
        showAction = { hostRef.get()?.showKeyboard(notifyNative = true) },
        hideAction = { hostRef.get()?.hideKeyboard(notifyNative = true) },
        sendBackAction = { hostRef.get()?.sendBackKey() },
      )
    }
  DisposableEffect(session) {
    WaylandImeRouter.register(0, keyboardController)
    onDispose { WaylandImeRouter.unregister(0) }
  }
  LaunchedEffect(host) {
    onKeyboardControllerChange(if (host != null) keyboardController else null)
  }

  AndroidView(
    factory = { context ->
      WaylandHostContainer(context, session, windowMode).also { container ->
        container.onRuntimeError = onRuntimeError
        container.updateConfig(resolution, displayScale)
        hostRef.set(container)
        host = container
      }
    },
    update = { container ->
      container.onRuntimeError = onRuntimeError
      container.updateConfig(resolution, displayScale)
    },
    onRelease = { container ->
      container.release()
      if (hostRef.compareAndSet(container, null)) host = null
    },
    modifier = modifier.fillMaxSize(),
  )

  // Keep one IME reader alive for the lifetime of the session (across pause/resume) so the
  // native read end is never closed and reopened mid-session.
  LaunchedEffect(session) {
    session.state.first { it == CompositorState.RUNNING }
    launchImePipeReader(session, hostRef)
  }
}

private suspend fun launchImePipeReader(
  session: CompositorSession,
  hostRef: AtomicReference<WaylandHostContainer?>,
) {
  val fd = session.input.getImePipeFd()
  if (fd < 0) return
  withContext(Dispatchers.IO) {
    val pfd = ParcelFileDescriptor.fromFd(fd)
    val pollFd =
      StructPollfd().apply {
        this.fd = pfd.fileDescriptor
        events = OsConstants.POLLIN.toShort()
      }
    val buffer = ByteArray(1)
    try {
      while (isActive) {
        try {
          pollFd.revents = 0
          val ready = Os.poll(arrayOf(pollFd), 250)
          if (ready <= 0) continue
          val revents = pollFd.revents.toInt()
          if ((revents and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL)) != 0) {
            break
          }
          if ((revents and OsConstants.POLLIN) == 0) continue
          val bytesRead = Os.read(pfd.fileDescriptor, buffer, 0, buffer.size)
          if (bytesRead <= 0) break
          val host = hostRef.get() ?: continue
          when (buffer[0].toInt().toChar()) {
            'S' -> host.post { WaylandImeRouter.dispatchShow() }
            'H' -> host.post { WaylandImeRouter.dispatchHide() }
          }
        } catch (e: ErrnoException) {
          if (e.errno == OsConstants.EAGAIN || e.errno == OsConstants.EINTR) continue
          break
        }
      }
    } finally {
      runCatching { pfd.close() }
    }
  }
}

private class WaylandHostContainer(
  context: Context,
  private val session: CompositorSession,
  private val windowMode: Int,
) : FrameLayout(context) {
  val surfaceView = WaylandSurfaceView(context, LocalGuestInput(session.input))
  var onRuntimeError: (String) -> Unit = {}

  private var resolution = DisplayResolution.AUTO
  private var outputScale = DisplayScale.NORMAL
  private var baseWidth = 0
  private var baseHeight = 0
  private var activeInputScale = 1f
  private var surfaceActive = false
  private var surface: Surface? = null
  private var startedOnCurrentSurface = false
  private var released = false
  private var appliedBaseWidth = -1
  private var appliedBaseHeight = -1
  private var appliedScale120 = -1

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) {
      WaylandImeRouter.setActive(0)
      surfaceView.requestFocus()
    }
  }

  private val displayManager = context.getSystemService(DisplayManager::class.java)
  private val choreographer = Choreographer.getInstance()
  private var attachedToWindow = false
  private var vsyncScheduled = false
  private var refreshProbeCounter = 0L
  private var appliedRefreshMhz = -1
  private var refreshErrorReported = false
  private var appliedWindowMode = -1

  private val displayListener =
    object : DisplayManager.DisplayListener {
      override fun onDisplayAdded(displayId: Int) = Unit

      override fun onDisplayRemoved(displayId: Int) = Unit

      override fun onDisplayChanged(displayId: Int) {
        if (displayId == Display.DEFAULT_DISPLAY) syncDisplayRefresh(force = true)
      }
    }

  private val vsyncCallback =
    Choreographer.FrameCallback { frameTimeNanos ->
      vsyncScheduled = false
      if (released || !attachedToWindow) return@FrameCallback
      val sessionState = session.state.value
      if (sessionState == CompositorState.RUNNING ||
        sessionState == CompositorState.PAUSED) {
        // Keep driving the compositor clock while paused: secondary guest windows in
        // multi-window mode keep rendering even when the primary Android window is hidden.
        WaylandNative.notifyVsync(frameTimeNanos)
        if (surfaceActive) {
          // Follow LTPO/refresh-mode changes made by the system while rendering.
          if (refreshProbeCounter++ % 30L == 0L || appliedRefreshMhz < 0) {
            syncDisplayRefresh()
          }
        }
      }
      scheduleVsync()
    }

  private fun scheduleVsync() {
    if (!vsyncScheduled && attachedToWindow && !released) {
      vsyncScheduled = true
      choreographer.postFrameCallback(vsyncCallback)
    }
  }

  private fun currentDisplayRefreshHz(): Float {
    val target = display ?: displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
    return target?.refreshRate?.takeIf { it.isFinite() && it >= 1f } ?: 60f
  }

  private fun syncDisplayRefresh(force: Boolean = false) {
    if (released) return
    val refreshHz = currentDisplayRefreshHz()
    val refreshMhz = (refreshHz * 1000f).roundToInt().coerceIn(1000, 240000)
    if (!force && appliedRefreshMhz >= 0 && abs(refreshMhz - appliedRefreshMhz) < 250) return
    if (refreshMhz == appliedRefreshMhz) return
    if (WaylandNative.applyRefreshRate(refreshHz)) {
      appliedRefreshMhz = refreshMhz
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val targetSurface = surface
        if (targetSurface != null && targetSurface.isValid) {
          runCatching {
            targetSurface.setFrameRate(refreshHz, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
          }
        }
      }
    } else if (!refreshErrorReported) {
      refreshErrorReported = true
      reportError(IllegalStateException("Wayland display refresh sync is unavailable"))
    }
  }

  private val surfaceCallback =
    object : SurfaceHolder.Callback {
      override fun surfaceCreated(holder: SurfaceHolder) {
        if (released) return
        surface = holder.surface
        surfaceActive = true
        startedOnCurrentSurface = false
        appliedBaseWidth = -1
        appliedBaseHeight = -1
        appliedScale120 = -1
        appliedRefreshMhz = -1
        activeInputScale = 1f
        refreshInputMapping()
        surfaceView.requestFocus()
        ensureStarted()
        // Choreographer callbacks stop while the Activity is backgrounded; restart the VSync
        // chain on the new Surface so the compositor receives frame events immediately.
        scheduleVsync()
      }

      override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // The output mode is controlled explicitly from display resolution/scale, never from
        // the Android SurfaceView buffer dimensions (which may be letterboxed).
        applyCompositorGeometry()
      }

      override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceActive = false
        surface = null
        startedOnCurrentSurface = false
        appliedBaseWidth = -1
        appliedBaseHeight = -1
        appliedScale120 = -1
        appliedRefreshMhz = -1
        val state = session.state.value
        if (state == CompositorState.RUNNING || state == CompositorState.PAUSED) {
          runCatching { session.pause() }
        }
      }
    }

  init {
    setBackgroundColor(Color.BLACK)
    // The SurfaceView can be laid out at a fixed native output size larger than this container
    // and scaled via view scale/translation; it must not be clipped to its raw layout bounds.
    clipChildren = false
    clipToPadding = false
    val lp =
      FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
        Gravity.TOP or Gravity.START,
      )
    addView(surfaceView, lp)
    surfaceView.holder.addCallback(surfaceCallback)
  }

  fun updateConfig(newResolution: DisplayResolution, newScale: DisplayScale) {
    if (released) return
    if (newResolution == resolution && newScale == outputScale) return
    resolution = newResolution
    outputScale = newScale
    if (width > 0 && height > 0) updateGeometry(width, height)
    requestLayout()
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    attachedToWindow = true
    displayManager?.registerDisplayListener(displayListener, null)
    scheduleVsync()
  }

  override fun onDetachedFromWindow() {
    attachedToWindow = false
    choreographer.removeFrameCallback(vsyncCallback)
    vsyncScheduled = false
    runCatching { displayManager?.unregisterDisplayListener(displayListener) }
    super.onDetachedFromWindow()
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val containerWidth = MeasureSpec.getSize(widthMeasureSpec)
    val containerHeight = MeasureSpec.getSize(heightMeasureSpec)
    if (containerWidth > 0 && containerHeight > 0) updateGeometry(containerWidth, containerHeight)
    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    if (surfaceActive && !startedOnCurrentSurface) ensureStarted()
  }

  override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
    super.onLayout(changed, left, top, right, bottom)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && width > 0 && height > 0) {
      // The left-edge swipe opens the in-app controls drawer. Reserve a narrow strip from the
      // system back gesture (which otherwise wins at x=0) while the rest of the screen keeps
      // normal Android back behavior.
      val strip = (20 * resources.displayMetrics.density).toInt().coerceIn(1, width)
      systemGestureExclusionRects = listOf(Rect(0, 0, strip, height))
    }
  }

  private fun updateGeometry(containerWidth: Int, containerHeight: Int) {
    if (containerWidth <= 0 || containerHeight <= 0) return
    val geometry = computeWaylandViewport(containerWidth, containerHeight, resolution, outputScale)

    val lp = surfaceView.layoutParams as FrameLayout.LayoutParams
    if (
      lp.width != geometry.modeWidth ||
        lp.height != geometry.modeHeight ||
        lp.leftMargin != 0 ||
        lp.topMargin != 0
    ) {
      // Lay the SurfaceView out at the compositor's native output size so its buffer maps 1:1
      // to the Android Surface. The view layer below performs fit-to-window scaling; relying on
      // SurfaceFlinger to rescale a mismatched buffer leaves fixed resolutions anchored in a
      // top-left quarter on high-resolution screens.
      lp.width = geometry.modeWidth
      lp.height = geometry.modeHeight
      lp.leftMargin = 0
      lp.topMargin = 0
      lp.gravity = Gravity.TOP or Gravity.START
    }
    surfaceView.pivotX = 0f
    surfaceView.pivotY = 0f
    surfaceView.scaleX = geometry.viewScale
    surfaceView.scaleY = geometry.viewScale
    surfaceView.translationX = geometry.left.toFloat()
    surfaceView.translationY = geometry.top.toFloat()

    baseWidth = geometry.modeWidth
    baseHeight = geometry.modeHeight
    refreshInputMapping()
    applyCompositorGeometry()
  }

  /**
   * View pixels -> guest logical Wayland coordinates. Use [activeInputScale] (the scale the
   * native compositor accepted) rather than the requested setting, so a failed scale request
   * never shifts touch input away from the visibly rendered UI.
   */
  private fun refreshInputMapping() {
    // MotionEvents reach the SurfaceView in its raw native-pixel coordinate space (Android
    // applies the inverse layer scale/translation), so only the output scale divides them.
    val factor = 1f / activeInputScale.coerceAtLeast(0.1f)
    surfaceView.coordinateScaleX = factor
    surfaceView.coordinateScaleY = factor
  }

  private fun reportError(error: Throwable) {
    val message = error.message ?: error.javaClass.simpleName
    post { onRuntimeError(message) }
  }

  private fun ensureStarted() {
    if (released || !surfaceActive) return
    val targetSurface = surface ?: return
    if (baseWidth <= 0 || baseHeight <= 0) return
    val state = session.state.value
    val justStarted =
      try {
        when (state) {
          CompositorState.PAUSED -> {
            session.resume(targetSurface)
            true
          }
          CompositorState.RUNNING -> false
          CompositorState.IDLE,
          CompositorState.STOPPED,
          CompositorState.ERROR -> {
            session.start(targetSurface)
            true
          }
          CompositorState.STARTING,
          CompositorState.STOPPING -> false
        }
      } catch (error: Throwable) {
        reportError(error)
        return
      }
    if (justStarted) {
      startedOnCurrentSurface = true
      appliedBaseWidth = -1
      appliedBaseHeight = -1
      appliedScale120 = -1
      appliedRefreshMhz = -1
      applyCompositorGeometry()
      scheduleVsync()
    } else if (startedOnCurrentSurface) {
      applyCompositorGeometry()
      scheduleVsync()
    }
  }

  private fun applyCompositorGeometry() {
    if (released || !surfaceActive || baseWidth <= 0 || baseHeight <= 0) return
    val state = session.state.value
    if (state != CompositorState.RUNNING && state != CompositorState.PAUSED) return
    runCatching {
        if (windowMode != appliedWindowMode) {
          if (WaylandNative.applyWindowMode(windowMode)) {
            appliedWindowMode = windowMode
          } else {
            reportError(IllegalStateException("Wayland window mode is unavailable"))
          }
        }
        if (baseWidth != appliedBaseWidth || baseHeight != appliedBaseHeight) {
          session.resizeOutput(baseWidth, baseHeight)
          appliedBaseWidth = baseWidth
          appliedBaseHeight = baseHeight
        }
        val scale120 = outputScale.scale120
        if (scale120 != appliedScale120) {
          appliedScale120 = scale120
          if (WaylandNative.applyOutputScale(outputScale.factor)) {
            activeInputScale = outputScale.factor
            refreshInputMapping()
          } else {
            reportError(IllegalStateException("Wayland output scale is unavailable"))
          }
        }
        syncDisplayRefresh(force = true)
      }
      .onFailure { reportError(it) }
  }

  fun showKeyboard(notifyNative: Boolean) = surfaceView.showKeyboard(notifyNative)

  fun hideKeyboard(notifyNative: Boolean) = surfaceView.hideKeyboard(notifyNative)

  fun sendBackKey() = surfaceView.sendBackKey()

  fun release() {
    released = true
    surfaceView.holder.removeCallback(surfaceCallback)
    surfaceActive = false
    surface = null
  }
}

class WaylandSurfaceView(
  context: Context,
  private val transport: GuestInputTransport,
) : SurfaceView(context) {

  private val forwardedTouchIds = mutableSetOf<Int>()
  private var activePointerButton = BTN_LEFT

  var coordinateScaleX = 1f
  var coordinateScaleY = 1f

  init {
    isFocusable = true
    isFocusableInTouchMode = true
    holder.setFormat(PixelFormat.OPAQUE)
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && w > 0 && h > 0) {
      // Remote desktops need touch input at the screen edges (window furniture, side bars):
      // ask the platform not to reserve back-gesture strips over the guest surface.
      runCatching { setSystemGestureExclusionRects(listOf(Rect(0, 0, w, h))) }
    }
  }

  /** Translates Android's back action into Escape for the focused guest window. */
  fun sendBackKey() {
    val now = SystemClock.uptimeMillis()
    transport.sendKeyEvent(KeyEvent.KEYCODE_ESCAPE, KeyEvent.ACTION_DOWN, now)
    transport.sendKeyEvent(KeyEvent.KEYCODE_ESCAPE, KeyEvent.ACTION_UP, now + 1)
  }

  private fun guestX(event: MotionEvent, pointerIndex: Int): Float =
    event.getX(pointerIndex) * coordinateScaleX

  private fun guestY(event: MotionEvent, pointerIndex: Int): Float =
    event.getY(pointerIndex) * coordinateScaleY

  private fun isPointerTool(event: MotionEvent): Boolean {
    val toolType = event.getToolType(0)
    if (toolType == MotionEvent.TOOL_TYPE_MOUSE) return true
    return (event.source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
  }

  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (isPointerTool(event)) {
      handlePointerEvent(event)
    } else {
      handleTouchEvent(event)
    }
    return true
  }

  private fun sendTouch(id: Int, action: Int, x: Float, y: Float, time: Long) =
    transport.sendTouch(id, action, x, y, time)

  private fun sendPointerMotion(x: Float, y: Float, time: Long) =
    transport.sendPointerMotion(x, y, time)

  private fun sendPointerButton(button: Int, action: Int, time: Long) =
    transport.sendPointerButton(button, action, time)

  private fun sendPointerScroll(dx: Float, dy: Float, time: Long) =
    transport.sendPointerScroll(dx, dy, time)

  private fun handleTouchEvent(event: MotionEvent) {
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN,
      MotionEvent.ACTION_POINTER_DOWN -> {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
          transport.noteUserInteraction()
          requestFocus()
        }
        val index = event.actionIndex
        val id = event.getPointerId(index)
        forwardedTouchIds.add(id)
        sendTouch(
          id,
          MotionEvent.ACTION_DOWN,
          guestX(event, index),
          guestY(event, index),
          event.eventTime,
        )
      }
      MotionEvent.ACTION_MOVE -> {
        for (index in 0 until event.pointerCount) {
          val id = event.getPointerId(index)
          if (id !in forwardedTouchIds) continue
          sendTouch(
            id,
            MotionEvent.ACTION_MOVE,
            guestX(event, index),
            guestY(event, index),
            event.eventTime,
          )
        }
      }
      MotionEvent.ACTION_UP,
      MotionEvent.ACTION_POINTER_UP -> {
        val index = event.actionIndex
        val id = event.getPointerId(index)
        if (forwardedTouchIds.remove(id)) {
          sendTouch(
            id,
            MotionEvent.ACTION_UP,
            guestX(event, index),
            guestY(event, index),
            event.eventTime,
          )
        }
      }
      MotionEvent.ACTION_CANCEL -> {
        val timestamp = event.eventTime
        for (id in forwardedTouchIds.toList()) {
          sendTouch(id, MotionEvent.ACTION_CANCEL, 0f, 0f, timestamp)
        }
        forwardedTouchIds.clear()
      }
    }
  }

  private fun handlePointerEvent(event: MotionEvent) {
    val x = guestX(event, 0)
    val y = guestY(event, 0)
    val time = event.eventTime
    // Always report pointer position first so hit testing uses the current location.
    sendPointerMotion(x, y, time)
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        transport.noteUserInteraction()
        activePointerButton = pointerButtonFromButtons(event.buttonState)
        requestFocus()
        sendPointerButton(activePointerButton, 0, time)
      }
      MotionEvent.ACTION_UP -> {
        val button = if (event.buttonState != 0) pointerButtonFromButtons(event.buttonState) else activePointerButton
        sendPointerButton(button, 1, time)
      }
      MotionEvent.ACTION_BUTTON_PRESS -> {
        activePointerButton = pointerButtonFromActionButton(event.actionButton)
        sendPointerButton(activePointerButton, 0, time)
      }
      MotionEvent.ACTION_BUTTON_RELEASE -> {
        sendPointerButton(activePointerButton, 1, time)
      }
      MotionEvent.ACTION_SCROLL -> {
        val hScroll = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
        val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        sendPointerScroll(hScroll, vScroll, time)
      }
      MotionEvent.ACTION_CANCEL -> {
        runCatching { sendPointerButton(activePointerButton, 1, time) }
      }
    }
  }

  override fun onGenericMotionEvent(event: MotionEvent): Boolean {
    if ((event.source and InputDevice.SOURCE_CLASS_POINTER) == 0) return super.onGenericMotionEvent(event)
    return when (event.actionMasked) {
      MotionEvent.ACTION_HOVER_MOVE,
      MotionEvent.ACTION_HOVER_ENTER -> {
        sendPointerMotion(guestX(event, 0), guestY(event, 0), event.eventTime)
        true
      }
      MotionEvent.ACTION_SCROLL -> {
        sendPointerMotion(guestX(event, 0), guestY(event, 0), event.eventTime)
        sendPointerScroll(
          event.getAxisValue(MotionEvent.AXIS_HSCROLL),
          event.getAxisValue(MotionEvent.AXIS_VSCROLL),
          event.eventTime,
        )
        true
      }
      else -> super.onGenericMotionEvent(event)
    }
  }

  override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
    if (event.isSystem || keyCode in SYSTEM_KEY_CODES) return super.onKeyDown(keyCode, event)
    return forwardKeyEvent(event, KeyEvent.ACTION_DOWN)
  }

  override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
    if (event.isSystem || keyCode in SYSTEM_KEY_CODES) return super.onKeyUp(keyCode, event)
    return forwardKeyEvent(event, KeyEvent.ACTION_UP)
  }

  private fun forwardKeyEvent(event: KeyEvent, action: Int): Boolean {
    transport.sendKeyEvent(event.keyCode, action, event.eventTime)
    return true
  }

  override fun onCheckIsTextEditor(): Boolean = true

  override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
    outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
    return object : BaseInputConnection(this, true) {
      override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        val str = text?.toString() ?: return false
        if (str == "\n" || str == "\r") return sendEnterKey()
        if (transport.hasActiveTextInput()) {
          transport.commitText(str)
          return true
        }
        val keyCharMap = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)
        val events = keyCharMap.getEvents(str.toCharArray())
        if (events != null) {
          for (keyEvent in events) {
            val action =
              when (keyEvent.action) {
                KeyEvent.ACTION_DOWN -> 0
                KeyEvent.ACTION_UP -> 1
                else -> continue
              }
            transport.sendKeyEvent(keyEvent.keyCode, action, keyEvent.eventTime)
          }
        } else {
          transport.commitText(str)
        }
        return true
      }

      override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        transport.deleteSurroundingText(beforeLength, afterLength)
        return true
      }

      override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        transport.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
        return true
      }

      override fun sendKeyEvent(event: KeyEvent): Boolean {
        val action =
          when (event.action) {
            KeyEvent.ACTION_DOWN -> 0
            KeyEvent.ACTION_UP -> 1
            else -> return true
          }
        transport.sendKeyEvent(event.keyCode, action, event.eventTime)
        return true
      }

      override fun performEditorAction(editorAction: Int): Boolean = sendEnterKey()

      private fun sendEnterKey(): Boolean {
        val now = SystemClock.uptimeMillis()
        transport.sendKeyEvent(KeyEvent.KEYCODE_ENTER, 0, now)
        transport.sendKeyEvent(KeyEvent.KEYCODE_ENTER, 1, now + 1)
        return true
      }
    }
  }

  fun showKeyboard(notifyNative: Boolean) {
    val imm = context.getSystemService(InputMethodManager::class.java) ?: return
    fun attempt(): Boolean {
      if (!isAttachedToWindow) return false
      if (!isFocused) requestFocus()
      imm.restartInput(this)
      return imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }
    val accepted = attempt()
    if (accepted) {
      if (notifyNative) runCatching { transport.notifyImeShown() }
      return
    }
    // First show after inbound focus change can be rejected by IMM until input connection is
    // restarted; retry once on the next loop without showing on arbitrary touches.
    post {
      if (attempt() && notifyNative) runCatching { transport.notifyImeShown() }
    }
  }

  fun hideKeyboard(notifyNative: Boolean) {
    val imm = context.getSystemService(InputMethodManager::class.java)
    imm?.hideSoftInputFromWindow(windowToken, 0)
    if (notifyNative) runCatching { transport.notifyImeHidden() }
  }

  companion object {
    private val SYSTEM_KEY_CODES =
      setOf(
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_HOME,
        KeyEvent.KEYCODE_APP_SWITCH,
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
      )

    private const val BTN_LEFT = 0x110
    private const val BTN_RIGHT = 0x111
    private const val BTN_MIDDLE = 0x112

    private fun pointerButtonFromButtons(buttons: Int): Int =
      when {
        (buttons and MotionEvent.BUTTON_SECONDARY) != 0 -> BTN_RIGHT
        (buttons and MotionEvent.BUTTON_TERTIARY) != 0 -> BTN_MIDDLE
        else -> BTN_LEFT
      }

    private fun pointerButtonFromActionButton(actionButton: Int): Int =
      when (actionButton) {
        MotionEvent.BUTTON_SECONDARY -> BTN_RIGHT
        MotionEvent.BUTTON_TERTIARY -> BTN_MIDDLE
        else -> BTN_LEFT
      }
  }
}
