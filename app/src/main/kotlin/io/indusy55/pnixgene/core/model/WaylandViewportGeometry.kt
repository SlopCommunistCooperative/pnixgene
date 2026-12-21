package io.indusy55.pnixgene.core.model

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure host geometry for the Wayland output. The SurfaceView is laid out at [viewWidth] x
 * [viewHeight] inside the container with letterboxing offsets [left]/[top]; [modeWidth] x
 * [modeHeight] is the physical output mode sent to wlroots, and input coordinates are multiplied
 * by [coordinateScaleX]/[coordinateScaleY] to become guest logical coordinates
 * (physical output / output scale).
 */
data class WaylandViewportGeometry(
  val modeWidth: Int,
  val modeHeight: Int,
  val viewWidth: Int,
  val viewHeight: Int,
  val left: Int,
  val top: Int,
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
  val viewWidth = max(1, (modeWidth * fit).roundToInt())
  val viewHeight = max(1, (modeHeight * fit).roundToInt())
  val scale = displayScale.factor
  return WaylandViewportGeometry(
    modeWidth = modeWidth,
    modeHeight = modeHeight,
    viewWidth = viewWidth,
    viewHeight = viewHeight,
    left = (width - viewWidth) / 2,
    top = (height - viewHeight) / 2,
    coordinateScaleX = modeWidth / (viewWidth * scale),
    coordinateScaleY = modeHeight / (viewHeight * scale),
  )
}
