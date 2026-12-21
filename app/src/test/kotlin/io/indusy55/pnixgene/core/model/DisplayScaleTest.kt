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
    assertEquals("2.25×", DisplayScale.LARGE_225.label)
    assertEquals("2.5×", DisplayScale.LARGE_25.label)
    assertEquals("2.75×", DisplayScale.LARGE_275.label)
    assertEquals(270, DisplayScale.LARGE_225.scale120)
    assertEquals(300, DisplayScale.LARGE_25.scale120)
    assertEquals(330, DisplayScale.LARGE_275.scale120)
  }

  @Test
  fun storedScaleFallsBackToNormal() {
    assertEquals(DisplayScale.LARGE_175, DisplayScale.fromStored("LARGE_175"))
    assertEquals(DisplayScale.NORMAL, DisplayScale.fromStored(null))
    assertEquals(DisplayScale.NORMAL, DisplayScale.fromStored("invalid"))
  }
}
