package io.indusy55.pnixgene.ui.components

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.RoundedCorner
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.indusy55.pnixgene.core.model.DisplaySafeInsets
import io.indusy55.pnixgene.core.model.computeDisplaySafeInsets

/**
 * Hides Android's status/navigation bars for fullscreen GUI apps and enters display-cutout safe
 * layout so the guest surface is never covered by system bars. Bars stay hidden across focus
 * changes; users can swipe from an edge to reveal transient system bars without losing the app.
 */
@Composable
fun ApplyImmersiveMode(enabled: Boolean) {
  val view = LocalView.current
  val activity = remember(view) { view.context.findActivity() } ?: return
  val window = activity.window

  DisposableEffect(window, enabled) {
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    fun setCutoutMode(mode: Int) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val attrs = window.attributes
        if (attrs.layoutInDisplayCutoutMode != mode) {
          attrs.layoutInDisplayCutoutMode = mode
          window.attributes = attrs
        }
      }
    }

    fun hideSystemBars() {
      WindowCompat.setDecorFitsSystemWindows(window, false)
      setCutoutMode(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS)
      controller.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    fun restoreSystemBars() {
      controller.show(WindowInsetsCompat.Type.systemBars())
      setCutoutMode(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES)
    }

    if (enabled) hideSystemBars() else restoreSystemBars()

    val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
      if (hasFocus) {
        if (enabled) hideSystemBars() else restoreSystemBars()
      }
    }
    view.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
    onDispose {
      view.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
      if (enabled) restoreSystemBars()
    }
  }
}

private tailrec fun Context.findActivity(): ComponentActivity? =
  when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }

/** Converts Android window insets into display-cutout + rounded-corner safe insets. */
fun windowInsetsToSafeInsets(insets: WindowInsets): DisplaySafeInsets {
  val cutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) insets.displayCutout else null
  var topLeft = 0
  var topRight = 0
  var bottomRight = 0
  var bottomLeft = 0
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    topLeft = insets.roundedCornerRadius(RoundedCorner.POSITION_TOP_LEFT)
    topRight = insets.roundedCornerRadius(RoundedCorner.POSITION_TOP_RIGHT)
    bottomRight = insets.roundedCornerRadius(RoundedCorner.POSITION_BOTTOM_RIGHT)
    bottomLeft = insets.roundedCornerRadius(RoundedCorner.POSITION_BOTTOM_LEFT)
  }
  return computeDisplaySafeInsets(
    cutoutLeft = cutout?.safeInsetLeft ?: 0,
    cutoutTop = cutout?.safeInsetTop ?: 0,
    cutoutRight = cutout?.safeInsetRight ?: 0,
    cutoutBottom = cutout?.safeInsetBottom ?: 0,
    radiusTopLeft = topLeft,
    radiusTopRight = topRight,
    radiusBottomRight = bottomRight,
    radiusBottomLeft = bottomLeft,
  )
}

private fun WindowInsets.roundedCornerRadius(position: Int): Int {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0
  return getRoundedCorner(position)?.radius ?: 0
}

/**
 * Insets [content] by display cutouts and rounded-corner radii. Used in immersive GUI hosts
 * where Android's status/navigation bars are hidden, so WindowInsets.safeDrawing no longer
 * exposes the physical display corners.
 */
@Composable
fun DisplaySafeArea(
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.() -> Unit,
) {
  val state = remember { mutableStateOf(DisplaySafeInsets.Zero) }
  val insets = state.value
  val density = LocalDensity.current
  val innerPadding =
    with(density) {
      PaddingValues(
        start = insets.left.toDp(),
        top = insets.top.toDp(),
        end = insets.right.toDp(),
        bottom = insets.bottom.toDp(),
      )
    }

  Box(modifier = modifier) {
    AndroidView(
      factory = { context -> SafeInsetsProbe(context, state) },
      modifier = Modifier.align(Alignment.TopStart).size(1.dp),
    )
    Box(modifier = Modifier.fillMaxSize().padding(innerPadding), content = content)
  }
}

/**
 * Full-bleed GUI hosts keep the guest surface behind the entire window (Auto = screen pixels)
 * while only app controls/overlays are padded away from cutouts and rounded corners.
 */
@Composable
fun DisplaySafeOverlay(
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.() -> Unit,
) {
  val state = remember { mutableStateOf(DisplaySafeInsets.Zero) }
  val insets = state.value
  val density = LocalDensity.current
  val innerPadding =
    with(density) {
      PaddingValues(
        start = insets.left.toDp(),
        top = insets.top.toDp(),
        end = insets.right.toDp(),
        bottom = insets.bottom.toDp(),
      )
    }
  Box(modifier = modifier) {
    AndroidView(
      factory = { context -> SafeInsetsProbe(context, state) },
      modifier = Modifier.align(Alignment.TopStart).size(1.dp),
    )
    Box(modifier = Modifier.fillMaxSize().padding(innerPadding), content = content)
  }
}

private class SafeInsetsProbe(
  context: Context,
  private val state: androidx.compose.runtime.MutableState<DisplaySafeInsets>,
) : View(context) {
  init {
    setWillNotDraw(true)
    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    isFocusable = false
    isClickable = false
  }

  private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { updateFromRoot() }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    requestApplyInsets()
    viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
    post { updateFromRoot() }
  }

  override fun onDetachedFromWindow() {
    viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
    super.onDetachedFromWindow()
  }

  override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
    state.value = windowInsetsToSafeInsets(insets)
    return insets
  }

  private fun updateFromRoot() {
    rootWindowInsets?.let { state.value = windowInsetsToSafeInsets(it) }
  }
}
