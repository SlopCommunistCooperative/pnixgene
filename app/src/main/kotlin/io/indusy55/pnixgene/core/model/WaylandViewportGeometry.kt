package io.indusy55.pnixgene.core.model

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Host geometry for a Wayland output.
 *
 * The SurfaceView is laid out at the output's native pixel size
 * ([modeWidth] x [modeHeight]) so the compositor buffer maps 1:1 to the Android Surface.
 * [viewScale] then scales that SurfaceView layer into the full window: Auto uses scale 1,
 * while fixed presets are scaled (up or down, as needed) and centered without stretching.
 * Touch events arrive in the unscaled SurfaceView coordinate space, so guest logical
 * coordinates are simply local pixels divided by the output scale.
 */
data class WaylandViewportGeometry(
  val modeWidth: Int,
  val modeHeight: Int,
  val displayWidth: Int,
  val displayHeight: Int,
  val left: Int,
  val top: Int,
  val viewScale: Float,
  val coordinateScaleX: Float,
  val coordinateScaleY: Float,
)

fun computeWaylandViewport(
  containerWidth: Int,
  containerHeight: Int,
  resolution: DisplayResolution,
  displayScale: DisplayScale,
): WaylandViewportGeometry {
  val width = containerWidth.coerceAtLeast(1)
  val height = containerHeight.coerceAtLeast(1)
  val (modeWidth, modeHeight) = resolution.orientedFor(width, height)
  val fit = min(width.toFloat() / modeWidth, height.toFloat() / modeHeight)
  val displayWidth = max(1, (modeWidth * fit).roundToInt())
  val displayHeight = max(1, (modeHeight * fit).roundToInt())
  val scale = displayScale.factor
  return WaylandViewportGeometry(
    modeWidth = modeWidth,
    modeHeight = modeHeight,
    displayWidth = displayWidth,
    displayHeight = displayHeight,
    left = (width - displayWidth) / 2,
    top = (height - displayHeight) / 2,
    viewScale = fit,
    coordinateScaleX = 1f / scale,
    coordinateScaleY = 1f / scale,
  )
}
