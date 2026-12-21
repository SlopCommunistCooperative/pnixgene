package io.indusy55.pnixgene.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.widget.Toast
import android.view.KeyEvent
import io.indusy55.pnixgene.R
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Canvas-rendered terminal surface for an interactive [TerminalSession]. It draws the emulator
 * grid (ANSI/256/true color, bold/italic/underline/inverse, wide CJK cells, scrollback, cursor),
 * forwards IME and hardware keyboard events to the PTY, and resizes the PTY on layout changes.
 */
class TerminalView(context: Context) : View(context) {
  private var session: TerminalSession? = null
  private val textPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      typeface = Typeface.MONOSPACE
      textSize = sp(14f)
    }
  private val rectPaint = Paint().apply { style = Paint.Style.FILL }
  private var cellWidth = 1f
  private var cellHeight = 1f
  private var textBaseline = 0f
  private var padding = dp(4f)
  private var lastColumns = 0
  private var lastRows = 0

  private var scrollOffsetLines = 0
  private var touchDownY = 0f
  private var lastTouchY = 0f
  private var dragging = false
  private var scrollRemainder = 0f
  private var longPressHandled = false
  private val longPressHandler = Handler(Looper.getMainLooper())
  private val longPressRunnable =
    Runnable {
      longPressHandled = true
      dragging = false
      copyVisibleScreen()
    }

  var ctrlLatched: Boolean = false
    private set
  var altLatched: Boolean = false
    private set
  var onModifiersChanged: ((Boolean, Boolean) -> Unit)? = null

  private val redrawListener: () -> Unit = { invalidate() }

  init {
    isFocusable = true
    isFocusableInTouchMode = true
    setWillNotDraw(false)
    isVerticalScrollBarEnabled = false
    setBackgroundColor(TerminalPalette.DEFAULT_BG)
    configureMetrics()
  }

  private fun dp(value: Float): Float = value * resources.displayMetrics.density

  private fun sp(value: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

  private fun configureMetrics() {
    padding = dp(4f)
    textPaint.typeface = Typeface.MONOSPACE
    textPaint.textSize = sp(14f)
    cellWidth = max(1f, textPaint.measureText("M"))
    val metrics = textPaint.fontMetrics
    val textHeight = metrics.descent - metrics.ascent
    cellHeight = ceil(textHeight * 1.06f)
    textBaseline = (cellHeight - textHeight) / 2f - metrics.ascent
  }

  fun bindSession(newSession: TerminalSession?) {
    if (session === newSession) return
    session?.removeRedrawListener(redrawListener)
    session = newSession
    scrollOffsetLines = 0
    lastColumns = 0
    lastRows = 0
    newSession?.addRedrawListener(redrawListener)
    if (width > 0 && height > 0) updateGridSize()
    invalidate()
  }

  fun currentSession(): TerminalSession? = session

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    session?.addRedrawListener(redrawListener)
  }

  override fun onDetachedFromWindow() {
    session?.removeRedrawListener(redrawListener)
    super.onDetachedFromWindow()
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    updateGridSize()
  }

  private fun updateGridSize() {
    val active = session ?: return
    val usableWidth = width - padding * 2
    val usableHeight = height - padding * 2
    if (usableWidth <= cellWidth || usableHeight <= cellHeight) return
    val columns =
      floor(usableWidth / cellWidth).toInt().coerceIn(TerminalEmulator.MIN_COLUMNS, TerminalEmulator.MAX_COLUMNS)
    val rows =
      floor(usableHeight / cellHeight).toInt().coerceIn(TerminalEmulator.MIN_ROWS, TerminalEmulator.MAX_ROWS)
    if (columns != lastColumns || rows != lastRows) {
      lastColumns = columns
      lastRows = rows
      active.resize(columns, rows)
    }
  }

  override fun onDraw(canvas: Canvas) {
    canvas.drawColor(TerminalPalette.DEFAULT_BG)
    val active = session ?: return
    val emulator = active.emulator
    synchronized(emulator) {
      val snapshot = emulator.snapshot(scrollOffsetLines)
      if (scrollOffsetLines != snapshot.scrollOffset) scrollOffsetLines = snapshot.scrollOffset

      val originX = padding
      val originY = padding
      val lineCount = minOf(snapshot.rows, snapshot.lines.size)
      for (row in 0 until lineCount) {
        val line = snapshot.lines[row]
        val top = originY + row * cellHeight
        for (column in 0 until snapshot.columns) {
          val cell = line.cells.getOrNull(column) ?: continue
          if (cell.width == 0) continue
          val span = if (cell.width == 2) 2 else 1
          val left = originX + column * cellWidth
          val attrs = cell.attrs
          var fg = if (cell.fg == TerminalCell.COLOR_DEFAULT) TerminalPalette.DEFAULT_FG else cell.fg
          var bg = if (cell.bg == TerminalCell.COLOR_DEFAULT) TerminalPalette.DEFAULT_BG else cell.bg
          if ((attrs and TerminalCell.INVERSE) != 0) {
            val tmp = fg
            fg = bg
            bg = tmp
          }
          if (bg != TerminalPalette.DEFAULT_BG) {
            rectPaint.color = bg
            rectPaint.alpha = 255
            canvas.drawRect(left, top, left + cellWidth * span, top + cellHeight, rectPaint)
          }
          if (cell.text.isEmpty() || cell.text == " " || (attrs and TerminalCell.HIDDEN) != 0) continue

          textPaint.reset()
          textPaint.isAntiAlias = true
          textPaint.textSize = sp(14f)
          textPaint.typeface = typefaceFor(attrs)
          textPaint.color = fg
          textPaint.alpha = if ((attrs and TerminalCell.DIM) != 0) 150 else 255
          textPaint.isUnderlineText = (attrs and TerminalCell.UNDERLINE) != 0
          textPaint.isStrikeThruText = (attrs and TerminalCell.STRIKE) != 0
          textPaint.isFakeBoldText = false
          canvas.drawText(cell.text, left, top + textBaseline, textPaint)
        }
      }

      if (snapshot.cursorVisible && snapshot.cursorRow in 0 until lineCount) {
        val line = snapshot.lines[snapshot.cursorRow]
        var column = snapshot.cursorColumn.coerceIn(0, snapshot.columns - 1)
        if (line.cells.getOrNull(column)?.width == 0 && column > 0) column--
        val cell = line.cells.getOrNull(column) ?: TerminalCell.BLANK
        val span = if (cell.width == 2) 2 else 1
        val left = originX + column * cellWidth
        val top = originY + snapshot.cursorRow * cellHeight
        rectPaint.color = TerminalPalette.CURSOR
        rectPaint.alpha = if (isFocused) 0xA0 else 0x55
        canvas.drawRect(left, top, left + cellWidth * span, top + cellHeight, rectPaint)
        rectPaint.alpha = 255
        if (cell.text.isNotEmpty() && cell.text != " ") {
          textPaint.color = TerminalPalette.DEFAULT_BG
          textPaint.alpha = 255
          textPaint.typeface = Typeface.MONOSPACE
          textPaint.isUnderlineText = false
          textPaint.isStrikeThruText = false
          canvas.drawText(cell.text, left, top + textBaseline, textPaint)
        }
      }

      if (snapshot.scrollOffset > 0) {
        val label = "↑ ${snapshot.scrollOffset}"
        textPaint.reset()
        textPaint.isAntiAlias = true
        textPaint.textSize = sp(10f)
        textPaint.typeface = Typeface.MONOSPACE
        textPaint.color = TerminalPalette.DEFAULT_FG
        val textWidth = textPaint.measureText(label)
        val badgeLeft = width - padding - textWidth - dp(12f)
        val badgeTop = padding
        rectPaint.color = TerminalPalette.DEFAULT_BG
        rectPaint.alpha = 220
        canvas.drawRect(badgeLeft - dp(4f), badgeTop, width - padding + dp(4f), badgeTop + dp(18f), rectPaint)
        rectPaint.alpha = 255
        canvas.drawText(label, badgeLeft, badgeTop + dp(13f), textPaint)
      }
    }
  }

  private fun typefaceFor(attrs: Int): Typeface {
    val bold = (attrs and TerminalCell.BOLD) != 0
    val italic = (attrs and TerminalCell.ITALIC) != 0
    val style =
      when {
        bold && italic -> Typeface.BOLD_ITALIC
        bold -> Typeface.BOLD
        italic -> Typeface.ITALIC
        else -> Typeface.NORMAL
      }
    return Typeface.create(Typeface.MONOSPACE, style)
  }

  private fun scrollByLines(delta: Int) {
    if (delta == 0) return
    val active = session ?: return
    val snapshot = active.emulator.snapshot(scrollOffsetLines)
    val target = (scrollOffsetLines + delta).coerceIn(0, snapshot.maxScrollOffset)
    if (target != scrollOffsetLines) {
      scrollOffsetLines = target
      invalidate()
    }
  }

  fun scrollToBottom() {
    if (scrollOffsetLines != 0) {
      scrollOffsetLines = 0
      invalidate()
    }
  }

  fun pageUp() {
    scrollByLines(max(1, lastRows - 1))
  }

  fun pageDown() {
    scrollByLines(-max(1, lastRows - 1))
  }

  override fun onTouchEvent(event: MotionEvent): Boolean {
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        touchDownY = event.y
        lastTouchY = event.y
        dragging = false
        scrollRemainder = 0f
        longPressHandled = false
        longPressHandler.postDelayed(longPressRunnable, 500L)
        return true
      }
      MotionEvent.ACTION_MOVE -> {
        if (abs(event.y - touchDownY) > dp(6f)) longPressHandler.removeCallbacks(longPressRunnable)
        if (!dragging && abs(event.y - touchDownY) > dp(6f)) {
          dragging = true
          lastTouchY = touchDownY
        }
        if (dragging) {
          scrollRemainder += (event.y - lastTouchY) / cellHeight
          val whole = scrollRemainder.toInt()
          if (whole != 0) {
            scrollRemainder -= whole
            scrollByLines(whole)
          }
          lastTouchY = event.y
        }
        return true
      }
      MotionEvent.ACTION_UP -> {
        longPressHandler.removeCallbacks(longPressRunnable)
        if (!dragging && !longPressHandled) {
          focusAndShowKeyboard()
          performClick()
        }
        dragging = false
        longPressHandled = false
        return true
      }
      MotionEvent.ACTION_CANCEL -> {
        longPressHandler.removeCallbacks(longPressRunnable)
        dragging = false
        longPressHandled = false
        return true
      }
    }
    return super.onTouchEvent(event)
  }

  override fun performClick(): Boolean {
    super.performClick()
    return true
  }

  override fun onGenericMotionEvent(event: MotionEvent): Boolean {
    if (event.action == MotionEvent.ACTION_SCROLL) {
      val value = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
      val lines = (value * 3f).roundToInt()
      scrollByLines(if (lines != 0) lines else if (value > 0f) 1 else -1)
      return true
    }
    return super.onGenericMotionEvent(event)
  }

  fun focusAndShowKeyboard() {
    if (!isFocused) requestFocus()
    val imm = context.getSystemService(InputMethodManager::class.java) ?: return
    // IME focus is delivered on the next traversal; posting avoids losing the first show request.
    postDelayed(
      {
        if (isFocused) {
          imm.restartInput(this)
          imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }
      },
      40L,
    )
  }

  override fun onCheckIsTextEditor(): Boolean = true

  override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
    outAttrs.inputType =
      InputType.TYPE_CLASS_TEXT or
        InputType.TYPE_TEXT_FLAG_MULTI_LINE or
        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    outAttrs.imeOptions =
      EditorInfo.IME_ACTION_NONE or
        EditorInfo.IME_FLAG_NO_EXTRACT_UI or
        EditorInfo.IME_FLAG_NO_ENTER_ACTION
    return TerminalInputConnection(this)
  }

  override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
    super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    invalidate()
  }

  override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
    if (handleHardwareKey(event)) return true
    return super.onKeyDown(keyCode, event)
  }

  override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
    if (isHandledKeyCode(keyCode)) return true
    return super.onKeyUp(keyCode, event)
  }

  override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean {
    val chars = event.characters
    if (!chars.isNullOrEmpty()) {
      scrollToBottom()
      session?.sendText(chars)
      return true
    }
    return super.onKeyMultiple(keyCode, repeatCount, event)
  }

  private fun isHandledKeyCode(keyCode: Int): Boolean =
    mapKeyCode(keyCode) != null ||
      (keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) ||
      (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9)

  private fun mapKeyCode(keyCode: Int): TerminalKey? =
    when (keyCode) {
      KeyEvent.KEYCODE_ESCAPE -> TerminalKey.ESC
      KeyEvent.KEYCODE_TAB -> TerminalKey.TAB
      KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> TerminalKey.ENTER
      KeyEvent.KEYCODE_DEL -> TerminalKey.BACKSPACE
      KeyEvent.KEYCODE_FORWARD_DEL -> TerminalKey.DELETE
      KeyEvent.KEYCODE_DPAD_UP -> TerminalKey.UP
      KeyEvent.KEYCODE_DPAD_DOWN -> TerminalKey.DOWN
      KeyEvent.KEYCODE_DPAD_LEFT -> TerminalKey.LEFT
      KeyEvent.KEYCODE_DPAD_RIGHT -> TerminalKey.RIGHT
      KeyEvent.KEYCODE_MOVE_HOME -> TerminalKey.HOME
      KeyEvent.KEYCODE_MOVE_END -> TerminalKey.END
      KeyEvent.KEYCODE_INSERT -> TerminalKey.INSERT
      KeyEvent.KEYCODE_PAGE_UP -> TerminalKey.PAGE_UP
      KeyEvent.KEYCODE_PAGE_DOWN -> TerminalKey.PAGE_DOWN
      KeyEvent.KEYCODE_F1 -> TerminalKey.F1
      KeyEvent.KEYCODE_F2 -> TerminalKey.F2
      KeyEvent.KEYCODE_F3 -> TerminalKey.F3
      KeyEvent.KEYCODE_F4 -> TerminalKey.F4
      KeyEvent.KEYCODE_F5 -> TerminalKey.F5
      KeyEvent.KEYCODE_F6 -> TerminalKey.F6
      KeyEvent.KEYCODE_F7 -> TerminalKey.F7
      KeyEvent.KEYCODE_F8 -> TerminalKey.F8
      KeyEvent.KEYCODE_F9 -> TerminalKey.F9
      KeyEvent.KEYCODE_F10 -> TerminalKey.F10
      KeyEvent.KEYCODE_F11 -> TerminalKey.F11
      KeyEvent.KEYCODE_F12 -> TerminalKey.F12
      else -> null
    }

  private fun handleHardwareKey(event: KeyEvent): Boolean {
    if (event.action != KeyEvent.ACTION_DOWN) return isHandledKeyCode(event.keyCode)
    val active = session ?: return false
    scrollToBottom()
    val mapped = mapKeyCode(event.keyCode)
    val ctrl = ctrlLatched || event.isCtrlPressed
    val alt = altLatched || event.isAltPressed
    if (mapped != null) {
      if (mapped == TerminalKey.TAB && event.isShiftPressed) {
        active.sendBytes("\u001b[Z".toByteArray(Charsets.UTF_8))
      } else {
        active.sendKey(mapped, ctrl, alt)
      }
      if (ctrlLatched || altLatched) clearModifiers()
      return true
    }

    val cleanMeta =
      event.metaState and
        KeyEvent.META_CTRL_MASK.inv() and
        KeyEvent.META_ALT_MASK.inv() and
        KeyEvent.META_META_MASK.inv()
    val unicode = event.getUnicodeChar(cleanMeta)
    if (unicode == 0) return false
    if (unicode >= 0x20 || unicode == '\t'.code) {
      active.sendText(String(Character.toChars(unicode)), ctrl, alt)
      if (ctrlLatched || altLatched) clearModifiers()
      return true
    }
    return false
  }

  private fun sendTextWithModifiers(text: String) {
    val active = session ?: return
    scrollToBottom()
    val ctrl = ctrlLatched
    val alt = altLatched
    active.sendText(text, ctrl, alt)
    if (ctrl || alt) clearModifiers()
  }

  private fun sendRawInput(bytes: ByteArray) {
    val active = session ?: return
    scrollToBottom()
    active.sendBytes(bytes)
  }

  fun sendExtraKey(key: TerminalKey) {
    val active = session ?: return
    scrollToBottom()
    val ctrl = ctrlLatched
    val alt = altLatched
    active.sendKey(key, ctrl, alt)
    if (ctrl || alt) clearModifiers()
  }

  fun sendCtrlC() {
    scrollToBottom()
    session?.sendControl('\u0003')
    if (ctrlLatched || altLatched) clearModifiers()
  }

  fun sendRawText(text: String) {
    if (text.isEmpty()) return
    if (text.startsWith("\u001b")) sendRawInput(text.toByteArray(Charsets.UTF_8))
    else sendTextWithModifiers(text)
  }

  fun toggleCtrl() {
    ctrlLatched = !ctrlLatched
    notifyModifiers()
    invalidate()
  }

  fun toggleAlt() {
    altLatched = !altLatched
    notifyModifiers()
    invalidate()
  }

  fun clearModifiers() {
    if (!ctrlLatched && !altLatched) return
    ctrlLatched = false
    altLatched = false
    notifyModifiers()
    invalidate()
  }

  private fun notifyModifiers() {
    onModifiersChanged?.invoke(ctrlLatched, altLatched)
  }

  fun pasteText(text: String) {
    if (text.isEmpty()) return
    scrollToBottom()
    val active = session ?: return
    active.paste(text)
  }

  private fun copyVisibleScreen() {
    val active = session ?: return
    val text =
      buildString {
        val snapshot = active.emulator.snapshot(0)
        for (line in snapshot.lines) {
          for (cell in line.cells) {
            if (cell.width == 0) continue
            append(cell.text)
          }
          append('\n')
        }
      }.trimEnd()
    if (text.isEmpty()) return
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard?.setPrimaryClip(ClipData.newPlainText("Pnixgene terminal", text))
    Toast.makeText(context, R.string.terminal_screen_copied, Toast.LENGTH_SHORT).show()
  }

  fun writeDirect(text: String) {
    val active = session ?: return
    scrollToBottom()
    active.sendBytes(text.toByteArray(Charsets.UTF_8))
  }

  private inner class TerminalInputConnection(target: TerminalView) :
    BaseInputConnection(target, false) {
    private var composing = ""

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
      val value = text?.toString().orEmpty()
      val active = session ?: return true
      scrollToBottom()
      if (composing.isNotEmpty()) {
        val oldCodePoints = composing.codePoints().toArray()
        if (value == composing) {
          composing = ""
          return true
        }
        val newCodePoints = value.codePoints().toArray()
        var common = 0
        while (common < oldCodePoints.size && common < newCodePoints.size && oldCodePoints[common] == newCodePoints[common]) {
          common++
        }
        val eraseCount = oldCodePoints.size - common
        if (eraseCount > 0) {
          active.sendBytes(ByteArray(eraseCount) { 0x7F })
        }
        if (newCodePoints.size > common) {
          val suffix = String(newCodePoints, common, newCodePoints.size - common)
          sendTextWithModifiers(normalizeLineEndings(suffix))
        }
        composing = ""
        return true
      }
      if (value.isNotEmpty()) {
        sendTextWithModifiers(normalizeLineEndings(value))
      }
      return true
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
      val value = text?.toString().orEmpty()
      val active = session ?: return true
      scrollToBottom()
      if (value == composing) return true
      val oldCodePoints = composing.codePoints().toArray()
      val newCodePoints = value.codePoints().toArray()
      var common = 0
      while (common < oldCodePoints.size && common < newCodePoints.size && oldCodePoints[common] == newCodePoints[common]) {
        common++
      }
      val eraseCount = oldCodePoints.size - common
      if (eraseCount > 0) {
        active.sendBytes(ByteArray(eraseCount) { 0x7F })
      }
      if (newCodePoints.size > common) {
        val suffix = String(newCodePoints, common, newCodePoints.size - common)
        sendTextWithModifiers(normalizeLineEndings(suffix))
      }
      composing = value
      return true
    }

    override fun finishComposingText(): Boolean {
      composing = ""
      return true
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
      val active = session ?: return true
      scrollToBottom()
      if (beforeLength > 0) active.sendBytes(ByteArray(beforeLength) { 0x7F })
      repeat(afterLength) { active.sendKey(TerminalKey.DELETE) }
      composing = ""
      return true
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
      if (event.action == KeyEvent.ACTION_DOWN) {
        if (handleHardwareKey(event)) return true
      } else if (event.action == KeyEvent.ACTION_UP && isHandledKeyCode(event.keyCode)) {
        return true
      }
      return super.sendKeyEvent(event)
    }

    override fun performEditorAction(actionCode: Int): Boolean {
      val active = session ?: return true
      scrollToBottom()
      active.sendKey(TerminalKey.ENTER)
      return true
    }

    override fun closeConnection() {
      composing = ""
      super.closeConnection()
    }
  }

  private fun normalizeLineEndings(value: String): String {
    if ('\n' !in value) return value
    return value.replace("\r\n", "\r").replace('\n', '\r')
  }
}
