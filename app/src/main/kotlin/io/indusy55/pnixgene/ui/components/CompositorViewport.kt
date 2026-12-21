package io.indusy55.pnixgene.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import io.indusy55.pnixgene.core.model.DisplayResolution
import kotlin.math.min

/**
 * Hosts a Wayland compositor surface.
 *
 * Auto mode fills the entire Android window. A fixed [DisplayResolution] lays the SurfaceView out
 * at the exact guest pixel size (so WLDroid's output and XWayland screen really use that
 * resolution) and scales/letterboxes the whole surface to fit the available Android window.
 * Pointer coordinates are transformed with the same matrix, keeping guest touch input aligned.
 */
@Composable
fun CompositorViewport(
  resolution: DisplayResolution,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  if (resolution.isAuto) {
    Box(modifier = modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
      content()
    }
    return
  }

  val targetWidth = resolution.width
  val targetHeight = resolution.height
  BoxWithConstraints(modifier = modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
    val viewWidth = constraints.maxWidth
    val viewHeight = constraints.maxHeight
    val fit = min(viewWidth.toFloat() / targetWidth, viewHeight.toFloat() / targetHeight)
    Box(
      modifier =
        Modifier
          .wrapContentSize(align = Alignment.Center, unbounded = true)
          .layout { measurable, _ ->
            val placeable = measurable.measure(Constraints.fixed(targetWidth, targetHeight))
            layout(targetWidth, targetHeight) { placeable.place(0, 0) }
          }
          .graphicsLayer {
            scaleX = fit
            scaleY = fit
            transformOrigin = TransformOrigin.Center
          },
    ) {
      content()
    }
  }
}
