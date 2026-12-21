package io.indusy55.pnixgene.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplaySafeInsetsTest {
  @Test
  fun cutoutAndRoundedCornersContributeIndependently() {
    val insets =
      computeDisplaySafeInsets(
        cutoutLeft = 44,
        cutoutTop = 0,
        cutoutRight = 0,
        cutoutBottom = 0,
        radiusTopLeft = 80,
        radiusTopRight = 90,
        radiusBottomRight = 70,
        radiusBottomLeft = 60,
      )
    assertEquals(44, insets.left)
    assertEquals(90, insets.top)
    assertEquals(0, insets.right)
    assertEquals(70, insets.bottom)
  }

  @Test
  fun largerCutoutWinsOverSmallerCornerRadius() {
    val insets =
      computeDisplaySafeInsets(
        cutoutLeft = 0,
        cutoutTop = 120,
        cutoutRight = 0,
        cutoutBottom = 24,
        radiusTopLeft = 32,
        radiusTopRight = 32,
        radiusBottomRight = 48,
        radiusBottomLeft = 48,
      )
    assertEquals(120, insets.top)
    assertEquals(48, insets.bottom)
  }

  @Test
  fun negativeValuesClampToZeroAndNoFeaturesProduceZeroInsets() {
    assertEquals(DisplaySafeInsets.Zero, computeDisplaySafeInsets(0, 0, 0, 0, 0, 0, 0, 0))
    val clamped = computeDisplaySafeInsets(-10, -5, -1, -2, -3, -4, -5, -6)
    assertEquals(DisplaySafeInsets.Zero, clamped)
  }
}
