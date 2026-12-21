package io.indusy55.pnixgene.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class WaylandViewportGeometryTest {
  @Test
  fun autoOutputMatchesContainerExactly() {
    val geometry = computeWaylandViewport(1600, 720, DisplayResolution.AUTO, DisplayScale.NORMAL)
    assertEquals(1600, geometry.modeWidth)
    assertEquals(720, geometry.modeHeight)
    assertEquals(1600, geometry.viewWidth)
    assertEquals(720, geometry.viewHeight)
    assertEquals(0, geometry.left)
    assertEquals(0, geometry.top)
    assertEquals(1f, geometry.coordinateScaleX, 0f)
    assertEquals(1f, geometry.coordinateScaleY, 0f)
  }

  @Test
  fun fixedResolutionIsLetterboxedWithoutStretching() {
    // 720x1600 portrait viewport, PHONE_HD rotates to 720x1600; FHD rotates to 1080x1920.
    val geometry = computeWaylandViewport(720, 1600, DisplayResolution.FHD, DisplayScale.NORMAL)
    assertEquals(1080, geometry.modeWidth)
    assertEquals(1920, geometry.modeHeight)
    // fit = 720/1080 = 0.666..., view = 720x1280, vertical letterbox = 160px top/bottom.
    assertEquals(720, geometry.viewWidth)
    assertEquals(1280, geometry.viewHeight)
    assertEquals(0, geometry.left)
    assertEquals(160, geometry.top)
    assertEquals(1.5f, geometry.coordinateScaleX, 0.0001f)
    assertEquals(1.5f, geometry.coordinateScaleY, 0.0001f)
  }

  @Test
  fun twentyByNinePhonePresetMatchesLandscapeWindow() {
    val geometry = computeWaylandViewport(1600, 720, DisplayResolution.PHONE_HD, DisplayScale.NORMAL)
    assertEquals(1600, geometry.modeWidth)
    assertEquals(720, geometry.modeHeight)
    assertEquals(1600, geometry.viewWidth)
    assertEquals(720, geometry.viewHeight)
    assertEquals(0, geometry.left)
    assertEquals(0, geometry.top)

    val portrait = computeWaylandViewport(720, 1600, DisplayResolution.PHONE_HD, DisplayScale.NORMAL)
    assertEquals(720, portrait.modeWidth)
    assertEquals(1600, portrait.modeHeight)
    assertEquals(720, portrait.viewWidth)
    assertEquals(1600, portrait.viewHeight)
  }

  @Test
  fun displayScaleKeepsOutputResolutionButMapsTouchesToLogicalCoords() {
    val normal = computeWaylandViewport(1600, 720, DisplayResolution.AUTO, DisplayScale.NORMAL)
    val large = computeWaylandViewport(1600, 720, DisplayResolution.AUTO, DisplayScale.LARGE)
    // Wayland output remains 1600x720 physical; preferred buffer scale changes to 1.25x.
    assertEquals(normal.modeWidth, large.modeWidth)
    assertEquals(normal.modeHeight, large.modeHeight)
    // Guest logical width = 1600/1.25 = 1280; tapping view pixel x=800 hits logical x=640.
    assertEquals(0.8f, large.coordinateScaleX, 0.0001f)
    assertEquals(0.8f, large.coordinateScaleY, 0.0001f)
    assertEquals(800f * large.coordinateScaleX, 640f, 0.01f)
    assertEquals(576f * large.coordinateScaleY, 460.8f, 0.01f)
  }

  @Test
  fun fixedResolutionWithFractionalScaleMapsFitAndScaleTogether() {
    val geometry = computeWaylandViewport(800, 600, DisplayResolution.HD, DisplayScale.LARGE)
    // HD (1280x720) fit in 800x600 => scale 0.625, view 800x450, top margin 75.
    assertEquals(800, geometry.viewWidth)
    assertEquals(450, geometry.viewHeight)
    assertEquals(0, geometry.left)
    assertEquals(75, geometry.top)
    // A 1px view movement = 1.6 physical guest px / 1.25 scale = 1.28 logical px.
    assertEquals(1.6f / 1.25f, geometry.coordinateScaleX, 0.0001f)
  }
}
