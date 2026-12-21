package io.indusy55.pnixgene.core.model

/** Fixed logical output presets for the Wayland/X11 GUI workbench, plus match-display sizing. */
enum class DisplayResolution(val width: Int, val height: Int) {
  AUTO(0, 0),
  XGA(1024, 768),
  HD(1280, 720),
  WXGA(1280, 800),
  HD_PLUS(1600, 900),
  FHD(1920, 1080),
  QHD(2560, 1440),

  // Phone aspect ratios in landscape orientation; portrait devices rotate these automatically.
  PHONE_HD(1600, 720),
  PHONE_FHD(2400, 1080);

  val isAuto: Boolean
    get() = width <= 0 || height <= 0

  val label: String
    get() =
      when (this) {
        AUTO -> "Auto"
        PHONE_HD -> "${width}×${height} (20:9)"
        PHONE_FHD -> "${width}×${height} (20:9)"
        else -> "${width}×${height}"
      }

  /**
   * Resolves the physical output mode for the current viewport. AUTO matches the exact safe
   * viewport pixels (and therefore its aspect ratio); fixed presets are declared in landscape and
   * rotate when the Android window is portrait so a 16:9 phone does not get a tiny landscape box.
   */
  fun orientedFor(viewportWidth: Int, viewportHeight: Int): Pair<Int, Int> {
    val safeWidth = viewportWidth.coerceAtLeast(1)
    val safeHeight = viewportHeight.coerceAtLeast(1)
    if (isAuto) return safeWidth to safeHeight
    return if (safeHeight > safeWidth) height to width else width to height
  }

  companion object {
    fun fromStored(value: String?): DisplayResolution =
      entries.firstOrNull { it.name == value } ?: AUTO
  }
}
