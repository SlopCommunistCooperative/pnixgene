package io.indusy55.pnixgene.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayScaleTest {
  @Test
  fun scalesExposeLabelsPercentAndNative120ths() {
    assertEquals("1×", DisplayScale.NORMAL.label)
    assertEquals(100, DisplayScale.NORMAL.percent)
    assertEquals(120, DisplayScale.NORMAL.scale120)
    assertEquals("1.25×", DisplayScale.LARGE.label)
    assertEquals(125, DisplayScale.LARGE.percent)
    assertEquals(150, DisplayScale.LARGE.scale120)
    assertEquals(50, DisplayScale.HALF.percent)
    assertEquals(360, DisplayScale.TRIPLE.scale120)
  }

  @Test
  fun storedScaleFallsBackToNormal() {
    assertEquals(DisplayScale.LARGE_175, DisplayScale.fromStored("LARGE_175"))
    assertEquals(DisplayScale.NORMAL, DisplayScale.fromStored(null))
    assertEquals(DisplayScale.NORMAL, DisplayScale.fromStored("invalid"))
  }
}
