package io.indusy55.pnixgene.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class WaylandViewportGeometryTest {
  @Test
  fun autoOutputMatchesContainerExactly() {
    val geometry = computeWaylandViewport(1600, 720, DisplayResolution.AUTO, DisplayScale.NORMAL)
    assertEquals(1600, geometry.modeWidth)
    assertEquals(720, geometry.modeHeight)
    assertEquals(1600, geometry.displayWidth)
    assertEquals(720, geometry.displayHeight)
    assertEquals(0, geometry.left)
    assertEquals(0, geometry.top)
    assertEquals(1f, geometry.viewScale, 0f)
    assertEquals(1f, geometry.coordinateScaleX, 0f)
    assertEquals(1f, geometry.coordinateScaleY, 0f)
  }

  @Test
  fun fourKScreenScales1080pOutputToFullScreenNotTopLeftQuarter() {
    val geometry = computeWaylandViewport(3840, 2160, DisplayResolution.FHD, DisplayScale.NORMAL)
    // Native compositor output is 1920x1080, SurfaceView is scaled 2x by the Android view layer.
    assertEquals(1920, geometry.modeWidth)
    assertEquals(1080, geometry.modeHeight)
    assertEquals(3840, geometry.displayWidth)
    assertEquals(2160, geometry.displayHeight)
    assertEquals(0, geometry.left)
    assertEquals(0, geometry.top)
    assertEquals(2f, geometry.viewScale, 0f)
  }

  @Test
  fun fixedResolutionIsCenteredWithLetterboxing() {
    val geometry = computeWaylandViewport(720, 1600, DisplayResolution.FHD, DisplayScale.NORMAL)
    assertEquals(1080, geometry.modeWidth)
    assertEquals(1920, geometry.modeHeight)
    // fit = 720/1080 = 0.666..., display = 720x1280, vertical letterbox = 160px top/bottom.
    assertEquals(720, geometry.displayWidth)
    assertEquals(1280, geometry.displayHeight)
    assertEquals(0, geometry.left)
    assertEquals(160, geometry.top)
    assertEquals(2f / 3f, geometry.viewScale, 0.0001f)
    assertEquals(1f, geometry.coordinateScaleX, 0f)
  }

  @Test
  fun twentyByNinePhonePresetMatchesLandscapeWindow() {
    val geometry = computeWaylandViewport(1600, 720, DisplayResolution.PHONE_HD, DisplayScale.NORMAL)
    assertEquals(1600, geometry.modeWidth)
    assertEquals(720, geometry.modeHeight)
    assertEquals(1600, geometry.displayWidth)
    assertEquals(720, geometry.displayHeight)

    val portrait = computeWaylandViewport(720, 1600, DisplayResolution.PHONE_HD, DisplayScale.NORMAL)
    assertEquals(720, portrait.modeWidth)
    assertEquals(1600, portrait.modeHeight)
    assertEquals(720, portrait.displayWidth)
    assertEquals(1600, portrait.displayHeight)
  }

  @Test
  fun displayScaleKeepsOutputResolutionButMapsTouchToLogicalCoords() {
    val large = computeWaylandViewport(1600, 720, DisplayResolution.AUTO, DisplayScale.LARGE)
    assertEquals(1600, large.modeWidth)
    assertEquals(720, large.modeHeight)
    // Guest logical width = 1600/1.25 = 1280; touching raw pixel x=800 hits logical x=640.
    assertEquals(0.8f, large.coordinateScaleX, 0.0001f)
    assertEquals(0.8f, large.coordinateScaleY, 0.0001f)
    assertEquals(640f, 800f * large.coordinateScaleX, 0.01f)
    assertEquals(460.8f, 576f * large.coordinateScaleY, 0.01f)
  }

  @Test
  fun fixedResolutionScalesLayerAndKeepsGuestInputIndependentOfFit() {
    val geometry = computeWaylandViewport(800, 600, DisplayResolution.HD, DisplayScale.LARGE)
    assertEquals(1280, geometry.modeWidth)
    assertEquals(720, geometry.modeHeight)
    // HD (1280x720) fit in 800x600 => scale 0.625, centered vertically by 75px.
    assertEquals(0.625f, geometry.viewScale, 0.0001f)
    assertEquals(800, geometry.displayWidth)
    assertEquals(450, geometry.displayHeight)
    assertEquals(0, geometry.left)
    assertEquals(75, geometry.top)
    // SurfaceView is laid out at 1280x720 and Android scales the layer by 0.625; the view
    // receives raw local pixels which map to logical guest coords by dividing by 1.25.
    assertEquals(0.8f, geometry.coordinateScaleX, 0.0001f)
  }
}
