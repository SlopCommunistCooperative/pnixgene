package io.indusy55.pnixgene.terminal

/** Logical terminal keys used by both hardware keyboards and the extra-keys toolbar. */
enum class TerminalKey {
  ESC,
  TAB,
  ENTER,
  BACKSPACE,
  UP,
  DOWN,
  LEFT,
  RIGHT,
  HOME,
  END,
  INSERT,
  DELETE,
  PAGE_UP,
  PAGE_DOWN,
  F1,
  F2,
  F3,
  F4,
  F5,
  F6,
  F7,
  F8,
  F9,
  F10,
  F11,
  F12,
}

/** Translates terminal keys and Ctrl/Alt modifiers into xterm/VT byte sequences. */
object TerminalKeyMapper {
  fun bytesFor(
    key: TerminalKey,
    applicationCursorKeys: Boolean,
    ctrl: Boolean = false,
    alt: Boolean = false,
  ): ByteArray {
    val modifier = 1 + (if (alt) 2 else 0) + (if (ctrl) 4 else 0)
    val sequence =
      when (key) {
        TerminalKey.ESC -> "\u001b"
        TerminalKey.TAB -> if (alt) "\u001b\t" else "\t"
        TerminalKey.ENTER -> if (alt) "\u001b\r" else "\r"
        TerminalKey.BACKSPACE -> {
          val base = if (ctrl) "\b" else "\u007f"
          if (alt) "\u001b$base" else base
        }
        TerminalKey.UP -> cursorSequence('A', applicationCursorKeys, modifier)
        TerminalKey.DOWN -> cursorSequence('B', applicationCursorKeys, modifier)
        TerminalKey.RIGHT -> cursorSequence('C', applicationCursorKeys, modifier)
        TerminalKey.LEFT -> cursorSequence('D', applicationCursorKeys, modifier)
        TerminalKey.HOME -> cursorSequence('H', applicationCursorKeys, modifier)
        TerminalKey.END -> cursorSequence('F', applicationCursorKeys, modifier)
        TerminalKey.INSERT -> tildeSequence(2, modifier)
        TerminalKey.DELETE -> tildeSequence(3, modifier)
        TerminalKey.PAGE_UP -> tildeSequence(5, modifier)
        TerminalKey.PAGE_DOWN -> tildeSequence(6, modifier)
        TerminalKey.F1 -> functionSequence("P", 11, modifier)
        TerminalKey.F2 -> functionSequence("Q", 12, modifier)
        TerminalKey.F3 -> functionSequence("R", 13, modifier)
        TerminalKey.F4 -> functionSequence("S", 14, modifier)
        TerminalKey.F5 -> tildeSequence(15, modifier)
        TerminalKey.F6 -> tildeSequence(17, modifier)
        TerminalKey.F7 -> tildeSequence(18, modifier)
        TerminalKey.F8 -> tildeSequence(19, modifier)
        TerminalKey.F9 -> tildeSequence(20, modifier)
        TerminalKey.F10 -> tildeSequence(21, modifier)
        TerminalKey.F11 -> tildeSequence(23, modifier)
        TerminalKey.F12 -> tildeSequence(24, modifier)
      }
    return sequence.toByteArray(Charsets.UTF_8)
  }

  private fun cursorSequence(final: Char, applicationCursorKeys: Boolean, modifier: Int): String {
    if (modifier > 1) return "\u001b[1;${modifier}$final"
    return if (applicationCursorKeys) "\u001bO$final" else "\u001b[$final"
  }

  private fun tildeSequence(number: Int, modifier: Int): String =
    if (modifier > 1) "\u001b[$number;${modifier}~" else "\u001b[$number~"

  private fun functionSequence(final: String, number: Int, modifier: Int): String =
    if (modifier > 1) "\u001b[1;${modifier}$final" else "\u001bO$final"

  /** Applies Ctrl/Alt to soft-keyboard text and encodes it as UTF-8 for the PTY. */
  fun applyTextModifiers(text: String, ctrl: Boolean = false, alt: Boolean = false): ByteArray {
    if (text.isEmpty()) return ByteArray(0)
    val builder = StringBuilder()
    if (alt) builder.append('\u001b')
    if (ctrl) {
      val first = text.codePointAt(0)
      val controlled = controlCode(first)
      if (controlled != null) {
        builder.append(controlled.toChar())
        val nextIndex = Character.charCount(first)
        if (nextIndex < text.length) builder.append(text, nextIndex, text.length)
      } else {
        builder.append(text)
      }
    } else {
      builder.append(text)
    }
    return builder.toString().toByteArray(Charsets.UTF_8)
  }

  private fun controlCode(codePoint: Int): Int? =
    when {
      codePoint == ' '.code -> 0
      codePoint == '?'.code -> 0x7F
      codePoint in '@'.code..'_'.code -> codePoint - 64
      codePoint in 'a'.code..'z'.code -> codePoint - 96
      codePoint == '`'.code -> 0
      else -> null
    }
}
