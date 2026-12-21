package io.indusy55.pnixgene.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalEmulatorTest {
  private fun TerminalEmulator.feedText(text: String) = feed(text.toByteArray(Charsets.UTF_8))

  @Test
  fun printsTextAndTracksCursor() {
    val emulator = TerminalEmulator(initialColumns = 20, initialRows = 5)
    emulator.feedText("hello")
    assertEquals("hello", emulator.screenText()[0])
    assertEquals(TerminalCursor(0, 5, true), emulator.cursorPosition())

    emulator.feedText("\r\nworld")
    assertEquals("world", emulator.screenText()[1])
    assertEquals(1, emulator.cursorPosition().row)
    assertEquals(5, emulator.cursorPosition().column)
  }

  @Test
  fun wrapsAtRightMarginAndScrollsIntoHistory() {
    val emulator = TerminalEmulator(initialColumns = 20, initialRows = 4)
    repeat(6) { index -> emulator.feedText("line$index\r\n") }
    emulator.feedText("last")
    val screen = emulator.screenText()
    assertTrue(screen.any { it == "last" })
    assertTrue(emulator.scrollbackText().isNotEmpty())
    assertTrue(emulator.scrollbackText().any { it.startsWith("line") })
  }

  @Test
  fun parsesSgrColorsAndAttributes() {
    val emulator = TerminalEmulator(initialColumns = 20, initialRows = 5)
    emulator.feedText("\u001b[1;31mR\u001b[0mN")
    val cells = emulator.snapshot(0).lines[0].cells
    assertEquals("R", cells[0].text)
    assertEquals(TerminalPalette.ANSI[1], cells[0].fg)
    assertTrue((cells[0].attrs and TerminalCell.BOLD) != 0)
    assertEquals("N", cells[1].text)
    assertEquals(TerminalCell.COLOR_DEFAULT, cells[1].fg)
    assertEquals(0, cells[1].attrs)
  }

  @Test
  fun parses256AndTrueColor() {
    val emulator = TerminalEmulator(initialColumns = 20, initialRows = 5)
    emulator.feedText("\u001b[38;5;196mA\u001b[48;2;1;2;3mB\u001b[38:2::4:5:6mC")
    val cells = emulator.snapshot(0).lines[0].cells
    assertEquals(TerminalPalette.index256(196), cells[0].fg)
    assertEquals(TerminalPalette.rgb(1, 2, 3), cells[1].bg)
    assertEquals(TerminalPalette.rgb(4, 5, 6), cells[2].fg)
  }

  @Test
  fun cursorMovementAndEraseSequencesWork() {
    val emulator = TerminalEmulator(initialColumns = 12, initialRows = 4)
    emulator.feedText("abcdef\u001b[3D\u001b[K")
    assertEquals("abc", emulator.screenText()[0])
    emulator.feedText("\u001b[2;1Hxyz\u001b[1;1H\u001b[2C\u001b[1@Q")
    assertEquals("abQc", emulator.screenText()[0])
    emulator.feedText("\u001b[2;2H\u001b[1P")
    assertEquals("xz", emulator.screenText()[1])
  }

  @Test
  fun scrollRegionKeepsTopAndBottomRowsStable() {
    val emulator = TerminalEmulator(initialColumns = 12, initialRows = 5)
    emulator.feedText("top\u001b[2;1Hrow2\u001b[3;1Hrow3\u001b[4;1Hbottom")
    emulator.feedText("\u001b[2;3r\u001b[3;1H\nnew")
    val screen = emulator.screenText()
    assertEquals("top", screen[0])
    assertEquals("row3", screen[1])
    assertEquals("new", screen[2])
    assertEquals("bottom", screen[3])
  }

  @Test
  fun alternateScreenRestoresMainBufferAndCursor() {
    val emulator = TerminalEmulator(initialColumns = 20, initialRows = 5)
    emulator.feedText("MAIN")
    val before = emulator.cursorPosition()
    emulator.feedText("\u001b[?1049hALT")
    assertTrue(emulator.isAlternateScreen())
    assertTrue(emulator.screenText().any { it.contains("ALT") })
    emulator.feedText("\u001b[?1049l")
    assertFalse(emulator.isAlternateScreen())
    assertTrue(emulator.screenText()[0].contains("MAIN"))
    assertFalse(emulator.screenText().any { it.contains("ALT") })
    assertEquals(before, emulator.cursorPosition())
  }

  @Test
  fun scrollbackSnapshotShowsHistoryAndClear3RemovesIt() {
    val emulator = TerminalEmulator(initialColumns = 20, initialRows = 3)
    repeat(8) { index -> emulator.feedText("row$index\r\n") }
    assertTrue(emulator.scrollbackText().isNotEmpty())
    val top = emulator.snapshot(scrollOffset = emulator.scrollbackText().size)
    assertTrue(top.lines.any { line -> lineText(line).contains("row0") })
    emulator.feedText("\u001b[3J")
    assertTrue(emulator.scrollbackText().isEmpty())
  }

  @Test
  fun wideCharactersUseTwoCells() {
    val emulator = TerminalEmulator(initialColumns = 20, initialRows = 5)
    emulator.feedText("你好")
    val cells = emulator.snapshot(0).lines[0].cells
    assertEquals("你", cells[0].text)
    assertEquals(2, cells[0].width)
    assertEquals(0, cells[1].width)
    assertEquals("好", cells[2].text)
    assertEquals(4, emulator.cursorPosition().column)
  }

  @Test
  fun reportsTitleCursorPositionAndModes() {
    val emulator = TerminalEmulator(initialColumns = 20, initialRows = 5)
    val responses = mutableListOf<String>()
    emulator.onResponse = { responses.add(it) }
    emulator.feedText("\u001b]0;Pnix Shell\u0007")
    assertEquals("Pnix Shell", emulator.title)
    emulator.feedText("\u001b[3;4H\u001b[6n\u001b[?1h\u001b[?2004h")
    assertEquals("\u001b[3;4R", responses.last())
    assertTrue(emulator.isApplicationCursorKeys())
    assertTrue(emulator.isBracketedPaste())
  }

  @Test
  fun resizeKeepsCursorInsideVisibleRows() {
    val emulator = TerminalEmulator(initialColumns = 20, initialRows = 6)
    repeat(6) { index -> emulator.feedText("r$index\r\n") }
    emulator.resize(30, 3)
    assertEquals(30, emulator.columns)
    assertEquals(TerminalEmulator.MIN_ROWS, emulator.rows)
    assertTrue(emulator.cursorPosition().row in 0 until emulator.rows)
    assertTrue(emulator.cursorPosition().column in 0..29)
  }

  @Test
  fun decSpecialGraphicsMappingAndResetWork() {
    val emulator = TerminalEmulator(initialColumns = 20, initialRows = 5)
    emulator.feedText("\u001b(0qq\u001b(Bq")
    val row = emulator.screenText()[0]
    assertEquals("──q", row)
    emulator.feedText("\u001b[31mX\u001b[0mY")
    val colored = emulator.snapshot(0).lines[0].cells[3]
    val reset = emulator.snapshot(0).lines[0].cells[4]
    assertEquals(TerminalPalette.ANSI[1], colored.fg)
    assertEquals(TerminalCell.COLOR_DEFAULT, reset.fg)
  }

  @Test
  fun unknownSequencesAndControlsDoNotBreakParsing() {
    val emulator = TerminalEmulator(initialColumns = 20, initialRows = 5)
    emulator.feedText("A\u001b[999;999mB\u001b[?9999hC\u001bPignored\u001b\\D")
    assertTrue(emulator.screenText()[0].contains("ABCD"))
    assertNull(emulator.screenText().firstOrNull { it.contains("ignored") && it.startsWith("ignored") })
  }

  private fun lineText(line: TerminalLine): String =
    buildString {
      for (cell in line.cells) {
        if (cell.width == 0) continue
        append(cell.text)
      }
    }
}
