package io.indusy55.pnixgene.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayResolutionTest {
  @Test
  fun presetsExposeDimensionsAndLabels() {
    assertTrue(DisplayResolution.AUTO.isAuto)
    assertEquals("Auto", DisplayResolution.AUTO.label)
    assertFalse(DisplayResolution.HD.isAuto)
    assertEquals(1280, DisplayResolution.HD.width)
    assertEquals(720, DisplayResolution.HD.height)
    assertEquals("1280×720", DisplayResolution.HD.label)
    assertEquals("1920×1080", DisplayResolution.FHD.label)
    assertTrue(DisplayResolution.entries.size >= 6)
    assertEquals("1600×720 (20:9)", DisplayResolution.PHONE_HD.label)
    assertEquals(DisplayResolution.PHONE_HD.height * 20, DisplayResolution.PHONE_HD.width * 9)
    assertEquals(DisplayResolution.PHONE_FHD.height * 20, DisplayResolution.PHONE_FHD.width * 9)
  }

  @Test
  fun autoUsesViewportAndFixedPresetsRotateWithPortraitWindows() {
    assertEquals(720 to 1600, DisplayResolution.AUTO.orientedFor(720, 1600))
    assertEquals(1600 to 720, DisplayResolution.AUTO.orientedFor(1600, 720))
    assertEquals(1920 to 1080, DisplayResolution.FHD.orientedFor(1600, 720))
    assertEquals(1080 to 1920, DisplayResolution.FHD.orientedFor(720, 1600))
    assertEquals(720 to 1600, DisplayResolution.PHONE_HD.orientedFor(720, 1600))
    assertEquals(1600 to 720, DisplayResolution.PHONE_HD.orientedFor(1600, 720))
  }

  @Test
  fun storedNamesFallBackSafelyToAuto() {
    assertEquals(DisplayResolution.FHD, DisplayResolution.fromStored("FHD"))
    assertEquals(DisplayResolution.AUTO, DisplayResolution.fromStored(null))
    assertEquals(DisplayResolution.AUTO, DisplayResolution.fromStored("unknown-value"))
  }
}
