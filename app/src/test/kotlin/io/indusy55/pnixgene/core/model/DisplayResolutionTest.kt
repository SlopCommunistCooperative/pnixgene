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
  }

  @Test
  fun storedNamesFallBackSafelyToAuto() {
    assertEquals(DisplayResolution.FHD, DisplayResolution.fromStored("FHD"))
    assertEquals(DisplayResolution.AUTO, DisplayResolution.fromStored(null))
    assertEquals(DisplayResolution.AUTO, DisplayResolution.fromStored("unknown-value"))
  }
}
