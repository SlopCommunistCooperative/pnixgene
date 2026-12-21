package io.indusy55.pnixgene.terminal

import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/** A single terminal grid cell. [width] is 2 for a wide leading cell and 0 for its continuation. */
data class TerminalCell(
  val text: String = " ",
  val width: Int = 1,
  val fg: Int = COLOR_DEFAULT,
  val bg: Int = COLOR_DEFAULT,
  val attrs: Int = 0,
) {
  companion object {
    const val COLOR_DEFAULT = -1
    const val BOLD = 1
    const val DIM = 2
    const val ITALIC = 4
    const val UNDERLINE = 8
    const val BLINK = 16
    const val INVERSE = 32
    const val HIDDEN = 64
    const val STRIKE = 128

    val BLANK = TerminalCell()
  }
}

data class TerminalLine(
  val cells: Array<TerminalCell>,
  var wrapped: Boolean = false,
)

data class TerminalCursor(
  val row: Int,
  val column: Int,
  val visible: Boolean,
)

data class TerminalRenderSnapshot(
  val columns: Int,
  val rows: Int,
  val lines: List<TerminalLine>,
  val cursorRow: Int,
  val cursorColumn: Int,
  val cursorVisible: Boolean,
  val title: String,
  val scrollOffset: Int,
  val maxScrollOffset: Int,
  val applicationCursorKeys: Boolean,
  val bracketedPaste: Boolean,
)

object TerminalPalette {
  const val DEFAULT_FG: Int = 0xFFE6EDF3.toInt()
  const val DEFAULT_BG: Int = 0xFF0B1014.toInt()
  const val CURSOR: Int = 0xFF7EE787.toInt()
  const val SELECTION: Int = 0x554CC2FF

  val ANSI: IntArray =
    intArrayOf(
      0xFF161B22.toInt(),
      0xFFE06C75.toInt(),
      0xFF98C379.toInt(),
      0xFFE5C07B.toInt(),
      0xFF61AFEF.toInt(),
      0xFFC678DD.toInt(),
      0xFF56B6C2.toInt(),
      0xFFD0D7DE.toInt(),
      0xFF5C6370.toInt(),
      0xFFFF7B86.toInt(),
      0xFFB5E890.toInt(),
      0xFFFFD68A.toInt(),
      0xFF82C7FF.toInt(),
      0xFFDDA0EE.toInt(),
      0xFF7FDBCA.toInt(),
      0xFFFFFFFF.toInt(),
    )

  fun index256(index: Int): Int {
    val clamped = index.coerceIn(0, 255)
    if (clamped < 16) return ANSI[clamped]
    if (clamped < 232) {
      val n = clamped - 16
      val r = n / 36
      val g = (n % 36) / 6
      val b = n % 6
      return rgb(r * 51, g * 51, b * 51)
    }
    val level = 8 + (clamped - 232) * 10
    return rgb(level, level, level)
  }

  fun rgb(r: Int, g: Int, b: Int): Int =
    0xFF000000.toInt() or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
}

/**
 * VT100/xterm-compatible terminal emulator used by the interactive Pnixgene shell.
 *
 * Pure Kotlin with no Android dependencies: parsing, grid updates, scrollback, resize and cursor
 * state are directly unit-testable on the JVM. It implements the sequences needed by bash/readline,
 * less, top/htop, vim, nano and 256-color/true-color TUI programs.
 */
class TerminalEmulator(
  initialColumns: Int = 80,
  initialRows: Int = 24,
  private val maxScrollback: Int = 2000,
) {
  var columns: Int = initialColumns.coerceIn(MIN_COLUMNS, MAX_COLUMNS)
    private set
  var rows: Int = initialRows.coerceIn(MIN_ROWS, MAX_ROWS)
    private set

  var title: String = ""
    private set
  var bellCount: Long = 0
    private set
  var revision: Long = 0
    private set

  var onResponse: ((String) -> Unit)? = null
  var onBell: (() -> Unit)? = null
  var onTitleChanged: ((String) -> Unit)? = null

  private var penFg = TerminalCell.COLOR_DEFAULT
  private var penBg = TerminalCell.COLOR_DEFAULT
  private var penAttrs = 0
  private var autowrap = true
  private var originMode = false
  private var insertMode = false
  private var cursorVisible = true
  private var applicationCursorKeys = false
  private var bracketedPaste = false
  private var newlineMode = false
  private var altActive = false
  private var activeCharset = 0
  private val charsetG = charArrayOf('B', 'B')
  private var tabStops = BooleanArray(columns) { it % 8 == 0 }
  private var lastPrinted = " "

  private val mainBuffer = Buffer(columns, rows)
  private val altBuffer = Buffer(columns, rows)
  private val history = ArrayDeque<TerminalLine>()

  private var buffer: Buffer = mainBuffer

  // Parser state.
  private var state = STATE_GROUND
  private val csiBuffer = StringBuilder()
  private val escIntermediate = StringBuilder()
  private val oscBytes = ByteArrayOutputStream()
  private var utf8Remaining = 0
  private var utf8CodePoint = 0
  private var utf8Minimum = 0

  private data class SavedCursor(
    val row: Int,
    val column: Int,
    val fg: Int,
    val bg: Int,
    val attrs: Int,
    val originMode: Boolean,
    val autowrap: Boolean,
    val charsets: CharArray,
    val activeCharset: Int,
  )

  private class Buffer(val columns: Int, val rows: Int) {
    var lines: Array<TerminalLine> = Array(rows) { TerminalLine(Array(columns) { TerminalCell.BLANK }) }
    var cursorRow: Int = 0
    var cursorColumn: Int = 0
    var pendingWrap: Boolean = false
    var saved: SavedCursor? = null
  }

  @Synchronized
  fun feed(bytes: ByteArray, length: Int = bytes.size) {
    val count = min(length, bytes.size)
    for (index in 0 until count) {
      processByte(bytes[index].toInt() and 0xFF)
    }
    revision++
  }

  @Synchronized
  fun reset() {
    penFg = TerminalCell.COLOR_DEFAULT
    penBg = TerminalCell.COLOR_DEFAULT
    penAttrs = 0
    autowrap = true
    originMode = false
    insertMode = false
    cursorVisible = true
    applicationCursorKeys = false
    bracketedPaste = false
    newlineMode = false
    activeCharset = 0
    charsetG[0] = 'B'
    charsetG[1] = 'B'
    lastPrinted = " "
    altActive = false
    buffer = mainBuffer
    mainBuffer.lines = Array(rows) { blankLine(columns) }
    mainBuffer.cursorRow = 0
    mainBuffer.cursorColumn = 0
    mainBuffer.pendingWrap = false
    mainBuffer.saved = null
    altBuffer.lines = Array(rows) { blankLine(columns) }
    altBuffer.cursorRow = 0
    altBuffer.cursorColumn = 0
    altBuffer.pendingWrap = false
    altBuffer.saved = null
    tabStops = BooleanArray(columns) { it % 8 == 0 }
    scrollTop = 0
    scrollBottom = rows - 1
    history.clear()
    state = STATE_GROUND
    csiBuffer.setLength(0)
    oscBytes.reset()
    utf8Remaining = 0
    revision++
  }

  private var scrollTop = 0
  private var scrollBottom = rows - 1

  @Synchronized
  fun resize(newColumns: Int, newRows: Int) {
    val targetColumns = newColumns.coerceIn(MIN_COLUMNS, MAX_COLUMNS)
    val targetRows = newRows.coerceIn(MIN_ROWS, MAX_ROWS)
    if (targetColumns == columns && targetRows == rows) return

    resizeBuffer(mainBuffer, targetColumns, targetRows, linesToHistory = true)
    resizeBuffer(altBuffer, targetColumns, targetRows, linesToHistory = false)

    // Keep scrollback lines aligned with the new column count.
    if (targetColumns != columns) {
      val resizedHistory = ArrayDeque<TerminalLine>(history.size)
      for (line in history) resizedHistory.addLast(resizeLine(line, targetColumns))
      history.clear()
      history.addAll(resizedHistory)
    }

    columns = targetColumns
    rows = targetRows
    scrollTop = 0
    scrollBottom = rows - 1
    tabStops = BooleanArray(columns) { it % 8 == 0 }
    buffer.pendingWrap = false
    mainBuffer.pendingWrap = false
    altBuffer.pendingWrap = false
    mainBuffer.cursorRow = mainBuffer.cursorRow.coerceIn(0, rows - 1)
    mainBuffer.cursorColumn = mainBuffer.cursorColumn.coerceIn(0, columns - 1)
    altBuffer.cursorRow = altBuffer.cursorRow.coerceIn(0, rows - 1)
    altBuffer.cursorColumn = altBuffer.cursorColumn.coerceIn(0, columns - 1)
    revision++
  }

  private fun resizeBuffer(
    target: Buffer,
    newColumns: Int,
    newRows: Int,
    linesToHistory: Boolean,
  ) {
    var lines = target.lines.map { resizeLine(it, newColumns) }.toMutableList()
    var cursorRow = target.cursorRow
    var cursorColumn = target.cursorColumn.coerceIn(0, newColumns - 1)
    val oldRows = lines.size

    if (newRows < oldRows) {
      // Keep the cursor visible by pushing lines above it into scrollback when needed.
      var removeTop = max(0, cursorRow - (newRows - 1))
      removeTop = min(removeTop, lines.size - newRows)
      if (removeTop > 0) {
        repeat(removeTop) {
          val removed = lines.removeAt(0)
          if (linesToHistory && !altActive && target === mainBuffer) {
            history.addLast(removed)
            while (history.size > maxScrollback) history.removeFirst()
          }
        }
        cursorRow -= removeTop
      }
      while (lines.size > newRows) lines.removeAt(lines.size - 1)
    } else if (newRows > oldRows) {
      repeat(newRows - oldRows) { lines.add(blankLine(newColumns)) }
    }

    // Wide cells at the right edge must not be left without their continuation.
    for (i in lines.indices) {
      val cells = lines[i].cells
      if (cells.isNotEmpty() && cells.last().width == 2) {
        cells[cells.lastIndex] =
          TerminalCell(" ", 1, TerminalCell.COLOR_DEFAULT, TerminalCell.COLOR_DEFAULT, 0)
      }
    }

    target.lines = lines.toTypedArray()
    target.cursorRow = cursorRow.coerceIn(0, newRows - 1)
    target.cursorColumn = cursorColumn.coerceIn(0, newColumns - 1)
    target.pendingWrap = false
  }

  private fun resizeLine(line: TerminalLine, newColumns: Int): TerminalLine {
    val source = line.cells
    if (source.size == newColumns) return line
    val cells = Array(newColumns) { index ->
      val cell = if (index < source.size) source[index] else TerminalCell.BLANK
      if (cell.width == 0 && index == 0) TerminalCell.BLANK else cell
    }
    if (newColumns > 0 && cells.last().width == 2) {
      cells[cells.lastIndex] = TerminalCell.BLANK
    }
    return TerminalLine(cells = cells, wrapped = line.wrapped)
  }

  @Synchronized
  fun snapshot(scrollOffset: Int = 0): TerminalRenderSnapshot {
    val maxOffset = if (altActive) 0 else history.size
    val clamped = scrollOffset.coerceIn(0, maxOffset)
    val visible = ArrayList<TerminalLine>(rows)
    if (altActive) {
      visible.addAll(buffer.lines.take(rows))
    } else {
      val start = max(0, history.size - clamped)
      val historyList = if (history.isEmpty()) emptyList() else history.toList()
      for (displayRow in 0 until rows) {
        val virtualIndex = start + displayRow
        if (virtualIndex < historyList.size) {
          visible.add(historyList[virtualIndex])
        } else {
          val screenIndex = virtualIndex - historyList.size
          visible.add(
            if (screenIndex in buffer.lines.indices) buffer.lines[screenIndex]
            else blankLine(columns),
          )
        }
      }
    }
    return TerminalRenderSnapshot(
      columns = columns,
      rows = rows,
      lines = visible,
      cursorRow = buffer.cursorRow,
      cursorColumn = buffer.cursorColumn,
      cursorVisible = cursorVisible && clamped == 0,
      title = title,
      scrollOffset = clamped,
      maxScrollOffset = maxOffset,
      applicationCursorKeys = applicationCursorKeys,
      bracketedPaste = bracketedPaste,
    )
  }

  @Synchronized
  fun cursorPosition(): TerminalCursor = TerminalCursor(buffer.cursorRow, buffer.cursorColumn, cursorVisible)

  @Synchronized
  fun screenText(): List<String> = buffer.lines.map { lineText(it) }

  @Synchronized
  fun scrollbackText(): List<String> = history.map { lineText(it) }

  @Synchronized
  fun isAlternateScreen(): Boolean = altActive

  @Synchronized
  fun isApplicationCursorKeys(): Boolean = applicationCursorKeys

  @Synchronized
  fun isBracketedPaste(): Boolean = bracketedPaste

  private fun lineText(line: TerminalLine): String {
    val builder = StringBuilder(columns)
    for (cell in line.cells) {
      if (cell.width == 0) continue
      builder.append(cell.text)
    }
    return builder.toString().trimEnd()
  }

  private fun processByte(byte: Int) {
    when (state) {
      STATE_GROUND -> groundByte(byte)
      STATE_ESC -> escByte(byte)
      STATE_ESC_INTERMEDIATE -> escIntermediateByte(byte)
      STATE_CSI -> csiByte(byte)
      STATE_OSC -> oscByte(byte)
      STATE_OSC_ESC -> when (byte) {
        0x5C -> finishOsc() // ESC \
        0x07 -> finishOsc()
        0x1B -> Unit
        else -> {
          oscBytes.write(byte)
          state = STATE_OSC
        }
      }
      STATE_DCS -> {
        if (byte == 0x1B) state = STATE_DCS_ESC
      }
      STATE_DCS_ESC -> state = if (byte == 0x5C) STATE_GROUND else STATE_DCS
      STATE_CHARSET0 -> {
        charsetG[0] = byte.toChar()
        state = STATE_GROUND
      }
      STATE_CHARSET1 -> {
        charsetG[1] = byte.toChar()
        state = STATE_GROUND
      }
      else -> state = STATE_GROUND
    }
  }

  private fun groundByte(byte: Int) {
    if (utf8Remaining > 0) {
      if (byte in 0x80..0xBF) {
        utf8CodePoint = (utf8CodePoint shl 6) or (byte and 0x3F)
        utf8Remaining--
        if (utf8Remaining == 0) {
          val cp =
            if (utf8CodePoint < utf8Minimum || utf8CodePoint > 0x10FFFF) 0xFFFD else utf8CodePoint
          putCodePoint(cp)
        }
        return
      }
      utf8Remaining = 0
      putCodePoint(0xFFFD)
      // Fall through and process this byte normally.
    }

    when {
      byte == 0x1B -> {
        state = STATE_ESC
        escIntermediate.setLength(0)
      }
      byte < 0x20 -> executeControl(byte)
      byte == 0x7F -> Unit
      byte < 0x80 -> putCodePoint(byte)
      byte in 0xC2..0xDF -> beginUtf8(byte and 0x1F, 1, 0x80)
      byte in 0xE0..0xEF -> beginUtf8(byte and 0x0F, 2, 0x800)
      byte in 0xF0..0xF4 -> beginUtf8(byte and 0x07, 3, 0x10000)
      else -> putCodePoint(0xFFFD)
    }
  }

  private fun beginUtf8(initial: Int, remaining: Int, minimum: Int) {
    utf8CodePoint = initial
    utf8Remaining = remaining
    utf8Minimum = minimum
  }

  private fun escByte(byte: Int) {
    when (byte) {
      0x5B -> {
        state = STATE_CSI
        csiBuffer.setLength(0)
      }
      0x5D -> {
        state = STATE_OSC
        oscBytes.reset()
      }
      0x50 -> state = STATE_DCS
      0x28 -> state = STATE_CHARSET0
      0x29 -> state = STATE_CHARSET1
      0x37 -> saveCursor() // DECSC
      0x38 -> restoreCursor() // DECRC
      0x44 -> index() // IND
      0x45 -> {
        buffer.cursorColumn = 0
        index()
      }
      0x4D -> reverseIndex() // RI
      0x48 -> setTabStop(buffer.cursorColumn) // HTS
      0x63 -> reset() // RIS
      0x3D, 0x3E -> state = STATE_GROUND // DECKPAM / DECKPNM
      0x5C -> state = STATE_GROUND
      in 0x20..0x2F -> {
        escIntermediate.setLength(0)
        escIntermediate.append(byte.toChar())
        state = STATE_ESC_INTERMEDIATE
      }
      else -> state = STATE_GROUND
    }
  }

  private fun escIntermediateByte(byte: Int) {
    when {
      byte in 0x20..0x2F -> escIntermediate.append(byte.toChar())
      byte in 0x30..0x7E -> {
        // DECALN (ESC # 8): fill screen with E, useful for terminal tests.
        if (escIntermediate.toString() == "#" && byte == '8'.code) {
          val fill = TerminalCell("E", 1, penFg, penBg, penAttrs)
          for (line in buffer.lines) line.cells.fill(fill)
        }
        state = STATE_GROUND
      }
      else -> state = STATE_GROUND
    }
  }

  private fun csiByte(byte: Int) {
    when {
      byte in 0x20..0x3F -> csiBuffer.append(byte.toChar())
      byte in 0x40..0x7E -> {
        val params = csiBuffer.toString()
        csiBuffer.setLength(0)
        state = STATE_GROUND
        dispatchCsi(params, byte.toChar())
      }
      byte == 0x1B -> {
        state = STATE_ESC
        escIntermediate.setLength(0)
      }
      byte < 0x20 -> executeControl(byte)
      byte == 0x7F -> Unit
      else -> {
        csiBuffer.setLength(0)
        state = STATE_GROUND
      }
    }
  }

  private fun oscByte(byte: Int) {
    when (byte) {
      0x07 -> finishOsc()
      0x1B -> state = STATE_OSC_ESC
      else -> oscBytes.write(byte)
    }
  }

  private fun finishOsc() {
    state = STATE_GROUND
    val sequence = oscBytes.toString(Charsets.UTF_8.name())
    oscBytes.reset()
    val separator = sequence.indexOf(';')
    val command = if (separator < 0) sequence else sequence.substring(0, separator)
    val payload = if (separator < 0) "" else sequence.substring(separator + 1)
    when (command) {
      "0", "2" -> setTitle(payload)
      "1" -> Unit // icon name
      "10" -> if (payload == "?") respond("\u001b]10;rgb:d0d0/d7d7/e6e6\u0007")
      "11" -> if (payload == "?") respond("\u001b]11;rgb:0b0b/1010/1414\u0007")
      else -> Unit
    }
  }

  private fun setTitle(value: String) {
    val clean = value.filter { it == '\t' || it >= ' ' }.take(120)
    if (clean != title) {
      title = clean
      onTitleChanged?.invoke(clean)
    }
  }

  private fun executeControl(byte: Int) {
    when (byte) {
      0x07 -> {
        bellCount++
        onBell?.invoke()
      }
      0x08 -> {
        buffer.pendingWrap = false
        if (buffer.cursorColumn > 0) buffer.cursorColumn--
      }
      0x09 -> {
        buffer.pendingWrap = false
        var column = buffer.cursorColumn + 1
        while (column < columns - 1 && !tabStops[column]) column++
        buffer.cursorColumn = min(column, columns - 1)
      }
      0x0A, 0x0B, 0x0C -> {
        buffer.pendingWrap = false
        if (newlineMode) buffer.cursorColumn = 0
        index()
      }
      0x0D -> {
        buffer.pendingWrap = false
        buffer.cursorColumn = 0
      }
      0x0E -> activeCharset = 1
      0x0F -> activeCharset = 0
      else -> Unit
    }
  }

  private fun dispatchCsi(raw: String, final: Char) {
    var paramPart = raw
    var intermediates = ""
    val firstIntermediate = raw.indexOfFirst { it in '\u0020'..'\u002F' }
    if (firstIntermediate >= 0) {
      paramPart = raw.substring(0, firstIntermediate)
      intermediates = raw.substring(firstIntermediate)
    }
    var privateMarker = '\u0000'
    if (paramPart.isNotEmpty() && paramPart[0] in "<=>?") {
      privateMarker = paramPart[0]
      paramPart = paramPart.substring(1)
    }
    val rawParams = if (paramPart.isEmpty()) emptyList() else paramPart.split(';')
    val params = rawParams.map { token ->
      token.substringBefore(':').toIntOrNull() ?: -1
    }

    fun p(index: Int, default: Int = 0): Int {
      val value = params.getOrNull(index) ?: -1
      return if (value < 0) default else value
    }

    when (final) {
      '@' -> insertCharacters(max(1, p(0, 1)))
      'A' -> moveCursorUp(max(1, p(0, 1)))
      'B' -> moveCursorDown(max(1, p(0, 1)))
      'C' -> moveCursorForward(max(1, p(0, 1)))
      'D' -> moveCursorBackward(max(1, p(0, 1)))
      'E' -> {
        moveCursorDown(max(1, p(0, 1)))
        buffer.cursorColumn = 0
      }
      'F' -> {
        moveCursorUp(max(1, p(0, 1)))
        buffer.cursorColumn = 0
      }
      'G', '`' -> setCursorColumn(max(1, p(0, 1)) - 1)
      'H', 'f' -> setCursorPosition(max(1, p(0, 1)) - 1, max(1, p(1, 1)) - 1)
      'I' -> repeat(max(1, p(0, 1))) { tabForward() }
      'J' -> eraseDisplay(p(0, 0))
      'K' -> eraseLine(p(0, 0))
      'L' -> insertLines(max(1, p(0, 1)))
      'M' -> deleteLines(max(1, p(0, 1)))
      'P' -> deleteCharacters(max(1, p(0, 1)))
      'S' -> scrollUp(max(1, p(0, 1)))
      'T' -> scrollDown(max(1, p(0, 1)))
      'X' -> eraseCharacters(max(1, p(0, 1)))
      'Z' -> repeat(max(1, p(0, 1))) { tabBackward() }
      'a' -> moveCursorForward(max(1, p(0, 1)))
      'b' -> repeat(max(1, p(0, 1)).coerceAtMost(columns * rows).coerceAtMost(4096)) {
        putTextString(lastPrinted)
      }
      'c' -> {
        if (privateMarker == '>') {
          respond("\u001b[>0;95;1c")
        } else if (privateMarker == '\u0000' && p(0, 0) == 0) {
          respond("\u001b[?62;1;2;6;9;15;18;21;22c")
        }
      }
      'd' -> setCursorRow(max(1, p(0, 1)) - 1)
      'e' -> moveCursorDown(max(1, p(0, 1)))
      'g' -> when (p(0, 0)) {
        0 -> clearTabStop(buffer.cursorColumn)
        3 -> tabStops.fill(false)
        else -> Unit
      }
      'h' -> setModes(privateMarker, params, true)
      'l' -> setModes(privateMarker, params, false)
      'm' -> applySgr(rawParams)
      'n' -> when (p(0, 0)) {
        5 -> respond("\u001b[0n")
        6 -> respond("\u001b[${buffer.cursorRow + 1};${buffer.cursorColumn + 1}R")
        else -> Unit
      }
      'r' -> setScrollRegion(p(0, 1), p(1, rows))
      's' -> if (privateMarker == '\u0000') saveCursor()
      't' -> when (p(0, 0)) {
        18 -> respond("\u001b[8;${rows};${columns}t")
        else -> Unit
      }
      'u' -> if (privateMarker == '\u0000') restoreCursor()
      else -> {
        // Unknown CSI sequences are intentionally ignored, matching xterm behavior.
      }
    }
  }

  private fun setModes(privateMarker: Char, params: List<Int>, enabled: Boolean) {
    if (privateMarker == '?') {
      for (value in params) {
        when (value) {
          1 -> applicationCursorKeys = enabled
          6 -> {
            originMode = enabled
            setCursorPosition(0, 0)
          }
          7 -> autowrap = enabled
          12 -> Unit
          25 -> cursorVisible = enabled
          47, 1047 -> switchAlternate(enabled, clear = enabled)
          1048 -> if (enabled) saveCursor() else restoreCursor()
          1049 -> {
            if (enabled) {
              saveCursor()
              switchAlternate(true, clear = true)
            } else {
              switchAlternate(false, clear = false)
              restoreCursor()
            }
          }
          1000, 1002, 1003, 1006 -> Unit // mouse reporting is not consumed by the view
          2004 -> bracketedPaste = enabled
          else -> Unit
        }
      }
    } else if (privateMarker == '\u0000') {
      for (value in params) {
        when (value) {
          4 -> insertMode = enabled
          20 -> newlineMode = enabled
          else -> Unit
        }
      }
    }
  }

  private fun switchAlternate(enabled: Boolean, clear: Boolean) {
    if (enabled == altActive) {
      if (enabled && clear) clearBuffer(altBuffer)
      return
    }
    altActive = enabled
    if (enabled) {
      if (clear) clearBuffer(altBuffer)
      buffer = altBuffer
      buffer.pendingWrap = false
    } else {
      buffer = mainBuffer
      buffer.pendingWrap = false
    }
  }

  private fun clearBuffer(target: Buffer) {
    target.lines = Array(rows) { blankLine(columns) }
    target.cursorRow = 0
    target.cursorColumn = 0
    target.pendingWrap = false
  }

  private fun saveCursor() {
    buffer.saved =
      SavedCursor(
        row = buffer.cursorRow,
        column = buffer.cursorColumn,
        fg = penFg,
        bg = penBg,
        attrs = penAttrs,
        originMode = originMode,
        autowrap = autowrap,
        charsets = charsetG.copyOf(),
        activeCharset = activeCharset,
      )
  }

  private fun restoreCursor() {
    val saved = buffer.saved ?: return
    buffer.cursorRow = saved.row.coerceIn(0, rows - 1)
    buffer.cursorColumn = saved.column.coerceIn(0, columns - 1)
    penFg = saved.fg
    penBg = saved.bg
    penAttrs = saved.attrs
    originMode = saved.originMode
    autowrap = saved.autowrap
    saved.charsets.copyInto(charsetG)
    activeCharset = saved.activeCharset
    buffer.pendingWrap = false
  }

  private fun setScrollRegion(topParameter: Int, bottomParameter: Int) {
    val top = (topParameter - 1).coerceIn(0, rows - 1)
    val bottom = (bottomParameter - 1).coerceIn(0, rows - 1)
    if (top < bottom) {
      scrollTop = top
      scrollBottom = bottom
    } else {
      scrollTop = 0
      scrollBottom = rows - 1
    }
    setCursorPosition(0, 0)
  }

  private fun setCursorPosition(row: Int, column: Int) {
    buffer.pendingWrap = false
    if (originMode) {
      val height = scrollBottom - scrollTop + 1
      buffer.cursorRow = (scrollTop + row).coerceIn(scrollTop, scrollBottom)
      buffer.cursorColumn = column.coerceIn(0, columns - 1)
    } else {
      buffer.cursorRow = row.coerceIn(0, rows - 1)
      buffer.cursorColumn = column.coerceIn(0, columns - 1)
    }
  }

  private fun setCursorRow(row: Int) {
    buffer.pendingWrap = false
    if (originMode) {
      buffer.cursorRow = (scrollTop + row).coerceIn(scrollTop, scrollBottom)
    } else {
      buffer.cursorRow = row.coerceIn(0, rows - 1)
    }
  }

  private fun setCursorColumn(column: Int) {
    buffer.pendingWrap = false
    buffer.cursorColumn = column.coerceIn(0, columns - 1)
  }

  private fun moveCursorUp(count: Int) {
    buffer.pendingWrap = false
    val limit = if (buffer.cursorRow >= scrollTop && buffer.cursorRow <= scrollBottom) scrollTop else 0
    buffer.cursorRow = max(limit, buffer.cursorRow - count)
  }

  private fun moveCursorDown(count: Int) {
    buffer.pendingWrap = false
    val limit = if (buffer.cursorRow in scrollTop..scrollBottom) scrollBottom else rows - 1
    buffer.cursorRow = min(limit, buffer.cursorRow + count)
  }

  private fun moveCursorForward(count: Int) {
    buffer.pendingWrap = false
    buffer.cursorColumn = min(columns - 1, buffer.cursorColumn + count)
  }

  private fun moveCursorBackward(count: Int) {
    buffer.pendingWrap = false
    buffer.cursorColumn = max(0, buffer.cursorColumn - count)
  }

  private fun tabForward() {
    buffer.pendingWrap = false
    var column = buffer.cursorColumn + 1
    while (column < columns - 1 && !tabStops[column]) column++
    buffer.cursorColumn = min(column, columns - 1)
  }

  private fun tabBackward() {
    buffer.pendingWrap = false
    var column = buffer.cursorColumn - 1
    while (column > 0 && !tabStops[column]) column--
    buffer.cursorColumn = max(0, column)
  }

  private fun setTabStop(column: Int) {
    if (column in tabStops.indices) tabStops[column] = true
  }

  private fun clearTabStop(column: Int) {
    if (column in tabStops.indices) tabStops[column] = false
  }

  private fun index() {
    if (buffer.cursorRow == scrollBottom) {
      scrollUp(1)
    } else if (buffer.cursorRow < rows - 1) {
      buffer.cursorRow++
    }
  }

  private fun reverseIndex() {
    if (buffer.cursorRow == scrollTop) {
      scrollDown(1)
    } else if (buffer.cursorRow > 0) {
      buffer.cursorRow--
    }
  }

  private fun scrollUp(count: Int) {
    val regionHeight = scrollBottom - scrollTop + 1
    val amount = count.coerceIn(0, regionHeight)
    if (amount <= 0) return
    repeat(amount) {
      if (scrollTop == 0 && scrollBottom == rows - 1 && !altActive) {
        history.addLast(buffer.lines[scrollTop])
        while (history.size > maxScrollback) history.removeFirst()
      }
      for (row in scrollTop until scrollBottom) {
        buffer.lines[row] = buffer.lines[row + 1]
      }
      buffer.lines[scrollBottom] = blankLine(columns)
    }
  }

  private fun scrollDown(count: Int) {
    val regionHeight = scrollBottom - scrollTop + 1
    val amount = count.coerceIn(0, regionHeight)
    if (amount <= 0) return
    repeat(amount) {
      for (row in scrollBottom downTo scrollTop + 1) {
        buffer.lines[row] = buffer.lines[row - 1]
      }
      buffer.lines[scrollTop] = blankLine(columns)
    }
  }

  private fun blankCell(bg: Int = TerminalCell.COLOR_DEFAULT): TerminalCell =
    if (bg == TerminalCell.COLOR_DEFAULT) TerminalCell.BLANK
    else TerminalCell(" ", 1, TerminalCell.COLOR_DEFAULT, bg, 0)

  private fun blankLineForCurrentBg(): TerminalLine =
    TerminalLine(Array(columns) { blankCell(penBg) })

  private fun eraseDisplay(mode: Int) {
    when (mode) {
      0 -> {
        eraseRange(buffer.lines[buffer.cursorRow], buffer.cursorColumn, columns)
        for (row in buffer.cursorRow + 1 until rows) {
          buffer.lines[row] = blankLineForCurrentBg()
        }
      }
      1 -> {
        eraseRange(buffer.lines[buffer.cursorRow], 0, buffer.cursorColumn + 1)
        for (row in 0 until buffer.cursorRow) {
          buffer.lines[row] = blankLineForCurrentBg()
        }
      }
      2 -> {
        for (row in 0 until rows) buffer.lines[row] = blankLineForCurrentBg()
      }
      3 -> {
        history.clear()
        eraseDisplay(2)
      }
    }
    buffer.pendingWrap = false
  }

  private fun eraseLine(mode: Int) {
    val line = buffer.lines[buffer.cursorRow]
    when (mode) {
      0 -> eraseRange(line, buffer.cursorColumn, columns)
      1 -> eraseRange(line, 0, buffer.cursorColumn + 1)
      2 -> eraseRange(line, 0, columns)
    }
    buffer.pendingWrap = false
  }

  private fun eraseCharacters(count: Int) {
    val line = buffer.lines[buffer.cursorRow]
    val end = min(columns, buffer.cursorColumn + count)
    eraseRange(line, buffer.cursorColumn, end)
    buffer.pendingWrap = false
  }

  private fun eraseRange(line: TerminalLine, fromInput: Int, toInput: Int) {
    val from = fromInput.coerceIn(0, columns)
    val to = toInput.coerceIn(0, columns)
    if (from >= to) return
    // Break wide characters at the range edges so no orphaned halves remain.
    if (from > 0 && line.cells[from].width == 0 && line.cells[from - 1].width == 2) {
      line.cells[from - 1] = blankCell(penBg)
    }
    if (to < columns && line.cells[to - 1].width == 2 && line.cells[to].width == 0) {
      line.cells[to] = blankCell(penBg)
    }
    for (column in from until to) {
      line.cells[column] = blankCell(penBg)
    }
  }

  private fun blankLine(width: Int): TerminalLine =
    TerminalLine(Array(width) { TerminalCell.BLANK })

  private fun clearCellForOverwrite(line: TerminalLine, column: Int) {
    if (column !in 0 until columns) return
    val cell = line.cells[column]
    if (cell.width == 2 && column + 1 < columns && line.cells[column + 1].width == 0) {
      line.cells[column + 1] = blankCell()
    } else if (cell.width == 0 && column > 0 && line.cells[column - 1].width == 2) {
      line.cells[column - 1] = blankCell()
    }
  }

  private fun insertCharacters(count: Int) {
    val line = buffer.lines[buffer.cursorRow]
    val column = buffer.cursorColumn
    val amount = count.coerceIn(0, columns - column)
    if (amount <= 0) return
    clearCellForOverwrite(line, column)
    for (index in columns - 1 downTo column + amount) {
      line.cells[index] = line.cells[index - amount]
    }
    for (index in column until column + amount) {
      line.cells[index] = blankCell(penBg)
    }
    buffer.pendingWrap = false
  }

  private fun deleteCharacters(count: Int) {
    val line = buffer.lines[buffer.cursorRow]
    val column = buffer.cursorColumn
    val amount = count.coerceIn(0, columns - column)
    if (amount <= 0) return
    for (index in column until columns - amount) {
      line.cells[index] = line.cells[index + amount]
    }
    for (index in columns - amount until columns) {
      line.cells[index] = blankCell(penBg)
    }
    if (column > 0 && line.cells[column].width == 0 && line.cells[column - 1].width == 2) {
      line.cells[column - 1] = blankCell(penBg)
    }
    buffer.pendingWrap = false
  }

  private fun insertLines(count: Int) {
    if (buffer.cursorRow !in scrollTop..scrollBottom) return
    val amount = count.coerceIn(0, scrollBottom - buffer.cursorRow + 1)
    if (amount <= 0) return
    for (row in scrollBottom downTo buffer.cursorRow + amount) {
      buffer.lines[row] = buffer.lines[row - amount]
    }
    for (row in buffer.cursorRow until buffer.cursorRow + amount) {
      buffer.lines[row] = blankLine(columns)
    }
    buffer.cursorColumn = 0
    buffer.pendingWrap = false
  }

  private fun deleteLines(count: Int) {
    if (buffer.cursorRow !in scrollTop..scrollBottom) return
    val amount = count.coerceIn(0, scrollBottom - buffer.cursorRow + 1)
    if (amount <= 0) return
    for (row in buffer.cursorRow..scrollBottom - amount) {
      buffer.lines[row] = buffer.lines[row + amount]
    }
    for (row in scrollBottom - amount + 1..scrollBottom) {
      buffer.lines[row] = blankLine(columns)
    }
    buffer.cursorColumn = 0
    buffer.pendingWrap = false
  }

  private fun putTextString(text: String) {
    for (ch in text) {
      putCodePoint(ch.code)
    }
  }

  private fun mappedCodePoint(codePoint: Int): Int {
    val charset = charsetG[activeCharset]
    if (charset == '0' && codePoint in 0x60..0x7E) {
      return DEC_SPECIAL_GRAPHICS[codePoint - 0x60].code
    }
    return codePoint
  }

  private fun putCodePoint(codePoint: Int) {
    val cp = mappedCodePoint(codePoint)
    val width = wcWidth(cp)
    if (width == 0) {
      appendCombining(String(Character.toChars(cp)))
      return
    }

    if (buffer.pendingWrap) {
      buffer.pendingWrap = false
      if (autowrap) {
        buffer.lines[buffer.cursorRow].wrapped = true
        buffer.cursorColumn = 0
        index()
      }
    }

    if (width == 2 && buffer.cursorColumn == columns - 1) {
      if (autowrap) {
        buffer.lines[buffer.cursorRow].wrapped = true
        buffer.cursorColumn = 0
        index()
      } else {
        buffer.cursorColumn = max(0, columns - 2)
      }
    }

    if (insertMode) {
      val line = buffer.lines[buffer.cursorRow]
      val shift = width
      for (index in columns - 1 downTo buffer.cursorColumn + shift) {
        line.cells[index] = line.cells[index - shift]
      }
      for (index in buffer.cursorColumn until min(columns, buffer.cursorColumn + shift)) {
        line.cells[index] = blankCell(penBg)
      }
    }

    val line = buffer.lines[buffer.cursorRow]
    val column = buffer.cursorColumn
    clearCellForOverwrite(line, column)
    if (width == 2 && column + 1 < columns) clearCellForOverwrite(line, column + 1)

    val text = String(Character.toChars(cp))
    line.cells[column] = TerminalCell(text, if (width == 2) 2 else 1, penFg, penBg, penAttrs)
    if (width == 2 && column + 1 < columns) {
      line.cells[column + 1] = TerminalCell("", 0, penFg, penBg, penAttrs)
    }
    lastPrinted = text

    if (column + width >= columns) {
      buffer.cursorColumn = columns - 1
      buffer.pendingWrap = true
    } else {
      buffer.cursorColumn = column + width
    }
  }

  private fun appendCombining(combining: String) {
    val line = buffer.lines[buffer.cursorRow]
    var column =
      if (buffer.pendingWrap) buffer.cursorColumn
      else max(0, buffer.cursorColumn - 1)
    if (column > 0 && line.cells[column].width == 0) column--
    val cell = line.cells[column]
    if (cell.width == 0) return
    line.cells[column] = cell.copy(text = cell.text + combining)
  }

  private fun applySgr(rawParams: List<String>) {
    if (rawParams.isEmpty()) {
      resetSgr()
      return
    }
    val tokens =
      if (rawParams.size == 1 && rawParams[0].isEmpty()) listOf("0") else rawParams
    var index = 0
    while (index < tokens.size) {
      val colonParts = tokens[index].split(':').mapNotNull { it.toIntOrNull() }
      val code = colonParts.firstOrNull() ?: 0
      when (code) {
        0 -> resetSgr()
        1 -> penAttrs = penAttrs or TerminalCell.BOLD
        2 -> penAttrs = penAttrs or TerminalCell.DIM
        3 -> penAttrs = penAttrs or TerminalCell.ITALIC
        4 -> penAttrs = penAttrs or TerminalCell.UNDERLINE
        5, 6 -> penAttrs = penAttrs or TerminalCell.BLINK
        7 -> penAttrs = penAttrs or TerminalCell.INVERSE
        8 -> penAttrs = penAttrs or TerminalCell.HIDDEN
        9 -> penAttrs = penAttrs or TerminalCell.STRIKE
        21 -> penAttrs = penAttrs or TerminalCell.UNDERLINE
        22 -> penAttrs = penAttrs and TerminalCell.BOLD.inv() and TerminalCell.DIM.inv()
        23 -> penAttrs = penAttrs and TerminalCell.ITALIC.inv()
        24 -> penAttrs = penAttrs and TerminalCell.UNDERLINE.inv()
        25 -> penAttrs = penAttrs and TerminalCell.BLINK.inv()
        27 -> penAttrs = penAttrs and TerminalCell.INVERSE.inv()
        28 -> penAttrs = penAttrs and TerminalCell.HIDDEN.inv()
        29 -> penAttrs = penAttrs and TerminalCell.STRIKE.inv()
        in 30..37 -> penFg = TerminalPalette.ANSI[code - 30]
        38 -> {
          val (color, consumed) = parseExtendedColor(tokens, index, colonParts)
          if (color != null) penFg = color
          index += consumed
        }
        39 -> penFg = TerminalCell.COLOR_DEFAULT
        in 40..47 -> penBg = TerminalPalette.ANSI[code - 40]
        48 -> {
          val (color, consumed) = parseExtendedColor(tokens, index, colonParts)
          if (color != null) penBg = color
          index += consumed
        }
        49 -> penBg = TerminalCell.COLOR_DEFAULT
        in 90..97 -> penFg = TerminalPalette.ANSI[code - 90 + 8]
        in 100..107 -> penBg = TerminalPalette.ANSI[code - 100 + 8]
        else -> Unit
      }
      index++
    }
  }

  private fun resetSgr() {
    penFg = TerminalCell.COLOR_DEFAULT
    penBg = TerminalCell.COLOR_DEFAULT
    penAttrs = 0
  }

  private fun parseExtendedColor(
    tokens: List<String>,
    tokenIndex: Int,
    colonParts: List<Int>,
  ): Pair<Int?, Int> {
    // Colon form: 38:5:N or 38:2[:colorspace]:R:G:B
    if (colonParts.size >= 2) {
      return when (colonParts[1]) {
        5 -> {
          val n = colonParts.getOrNull(2)
          (if (n != null) TerminalPalette.index256(n) else null) to 0
        }
        2 -> {
          val offset = if (colonParts.size >= 6) 3 else 2
          val r = colonParts.getOrNull(offset)
          val g = colonParts.getOrNull(offset + 1)
          val b = colonParts.getOrNull(offset + 2)
          (if (r != null && g != null && b != null) TerminalPalette.rgb(r, g, b) else null) to 0
        }
        else -> null to 0
      }
    }
    // Semicolon form: 38;5;N or 38;2;R;G;B
    val kind = tokens.getOrNull(tokenIndex + 1)?.toIntOrNull()
    return when (kind) {
      5 -> {
        val n = tokens.getOrNull(tokenIndex + 2)?.toIntOrNull()
        (if (n != null) TerminalPalette.index256(n) else null) to 2
      }
      2 -> {
        val r = tokens.getOrNull(tokenIndex + 2)?.toIntOrNull()
        val g = tokens.getOrNull(tokenIndex + 3)?.toIntOrNull()
        val b = tokens.getOrNull(tokenIndex + 4)?.toIntOrNull()
        (if (r != null && g != null && b != null) TerminalPalette.rgb(r, g, b) else null) to 4
      }
      else -> null to 0
    }
  }

  private fun respond(text: String) {
    onResponse?.invoke(text)
  }

  private fun wcWidth(codePoint: Int): Int {
    if (codePoint == 0 || codePoint == 0x200B || codePoint == 0x200C || codePoint == 0x200D) return 0
    if (codePoint == 0xFE0F || codePoint == 0xFE0E) return 0
    if (codePoint in 0x0300..0x036F ||
      codePoint in 0x1AB0..0x1AFF ||
      codePoint in 0x1DC0..0x1DFF ||
      codePoint in 0x20D0..0x20FF ||
      codePoint in 0xFE20..0xFE2F ||
      codePoint in 0xE0100..0xE01EF ||
      codePoint in 0x1160..0x11FF
    ) {
      return 0
    }
    if (codePoint in 0x1100..0x115F ||
      codePoint in 0x2E80..0x303E ||
      codePoint in 0x3041..0x33FF ||
      codePoint in 0x3400..0x4DBF ||
      codePoint in 0x4E00..0x9FFF ||
      codePoint in 0xA000..0xA4CF ||
      codePoint in 0xAC00..0xD7A3 ||
      codePoint in 0xF900..0xFAFF ||
      codePoint in 0xFE10..0xFE19 ||
      codePoint in 0xFE30..0xFE6F ||
      codePoint in 0xFF00..0xFF60 ||
      codePoint in 0xFFE0..0xFFE6 ||
      codePoint in 0x1F300..0x1FAFF ||
      codePoint in 0x20000..0x3FFFD
    ) {
      return 2
    }
    return 1
  }

  companion object {
    const val MIN_COLUMNS = 20
    const val MAX_COLUMNS = 400
    const val MIN_ROWS = 5
    const val MAX_ROWS = 200

    private const val STATE_GROUND = 0
    private const val STATE_ESC = 1
    private const val STATE_ESC_INTERMEDIATE = 2
    private const val STATE_CSI = 3
    private const val STATE_OSC = 4
    private const val STATE_DCS = 5
    private const val STATE_DCS_ESC = 6
    private const val STATE_OSC_ESC = 7
    private const val STATE_CHARSET0 = 8
    private const val STATE_CHARSET1 = 9

    private const val DEC_SPECIAL_GRAPHICS =
      "◆▒␉␌␍␊°±␤␋┘┐┌└┼⎺⎻─⎼⎽├┤┴┬│≤≥π≠£·"
  }
}
