package io.indusy55.pnixgene.core.model

data class DisplaySafeInsets(
  val left: Int = 0,
  val top: Int = 0,
  val right: Int = 0,
  val bottom: Int = 0,
) {
  companion object {
    val Zero = DisplaySafeInsets()
  }
}

/**
 * Combines display-cutout safe insets with the safe area needed to keep UI inside rounded display
 * corners. Top/bottom corner radii require a top/bottom inset of at least the largest corner
 * radius: below that line the full display width is visible, including at the left/right edges.
 */
fun computeDisplaySafeInsets(
  cutoutLeft: Int,
  cutoutTop: Int,
  cutoutRight: Int,
  cutoutBottom: Int,
  radiusTopLeft: Int,
  radiusTopRight: Int,
  radiusBottomRight: Int,
  radiusBottomLeft: Int,
): DisplaySafeInsets {
  fun nonNegative(value: Int) = value.coerceAtLeast(0)
  val topCorner = maxOf(nonNegative(radiusTopLeft), nonNegative(radiusTopRight))
  val bottomCorner = maxOf(nonNegative(radiusBottomRight), nonNegative(radiusBottomLeft))
  return DisplaySafeInsets(
    left = nonNegative(cutoutLeft),
    top = maxOf(nonNegative(cutoutTop), topCorner),
    right = nonNegative(cutoutRight),
    bottom = maxOf(nonNegative(cutoutBottom), bottomCorner),
  )
}
