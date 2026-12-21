package io.indusy55.pnixgene.terminal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalKeyMapperTest {
  private fun key(key: TerminalKey, appCursor: Boolean = false, ctrl: Boolean = false, alt: Boolean = false): String =
    String(TerminalKeyMapper.bytesFor(key, appCursor, ctrl, alt), Charsets.UTF_8)

  @Test
  fun arrowsUseNormalAndApplicationCursorSequences() {
    assertEquals("\u001b[A", key(TerminalKey.UP))
    assertEquals("\u001bOA", key(TerminalKey.UP, appCursor = true))
    assertEquals("\u001b[D", key(TerminalKey.LEFT))
    assertEquals("\u001bOD", key(TerminalKey.LEFT, appCursor = true))
  }

  @Test
  fun modifiedNavigationKeysUseXtermModifierParameters() {
    assertEquals("\u001b[1;5C", key(TerminalKey.RIGHT, ctrl = true))
    assertEquals("\u001b[1;3D", key(TerminalKey.LEFT, alt = true))
    assertEquals("\u001b[1;7A", key(TerminalKey.UP, ctrl = true, alt = true))
    assertEquals("\u001b[5;5~", key(TerminalKey.PAGE_UP, ctrl = true))
    assertEquals("\u001b[3;3~", key(TerminalKey.DELETE, alt = true))
  }

  @Test
  fun functionKeysAndBasicKeysMapToStandardSequences() {
    assertEquals("\u001bOP", key(TerminalKey.F1))
    assertEquals("\u001b[15~", key(TerminalKey.F5))
    assertEquals("\u001b[24~", key(TerminalKey.F12))
    assertEquals("\t", key(TerminalKey.TAB))
    assertEquals("\r", key(TerminalKey.ENTER))
    assertEquals("\u007f", key(TerminalKey.BACKSPACE))
    assertEquals("\u001b", key(TerminalKey.ESC))
  }

  @Test
  fun textModifiersApplyCtrlAndAlt() {
    assertArrayEquals(byteArrayOf(0x03), TerminalKeyMapper.applyTextModifiers("c", ctrl = true))
    assertArrayEquals(byteArrayOf(0x1B, 'x'.code.toByte()), TerminalKeyMapper.applyTextModifiers("x", alt = true))
    assertArrayEquals(byteArrayOf(0x7F), TerminalKeyMapper.applyTextModifiers("?", ctrl = true))
    assertArrayEquals(
      "\u001b\u0003".toByteArray(Charsets.UTF_8),
      TerminalKeyMapper.applyTextModifiers("c", ctrl = true, alt = true),
    )
    assertEquals("你好", String(TerminalKeyMapper.applyTextModifiers("你好"), Charsets.UTF_8))
  }
}
