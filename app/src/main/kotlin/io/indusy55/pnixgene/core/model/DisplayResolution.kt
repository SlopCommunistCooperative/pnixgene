package io.indusy55.pnixgene.core.model

/** Fixed logical output resolutions for the Wayland/X11 GUI workbench, plus automatic sizing. */
enum class DisplayResolution(val width: Int, val height: Int) {
  AUTO(0, 0),
  XGA(1024, 768),
  HD(1280, 720),
  WXGA(1280, 800),
  HD_PLUS(1600, 900),
  FHD(1920, 1080),
  QHD(2560, 1440);

  val isAuto: Boolean
    get() = width <= 0 || height <= 0

  val label: String
    get() = if (isAuto) "Auto" else "${width}×${height}"

  companion object {
    fun fromStored(value: String?): DisplayResolution =
      entries.firstOrNull { it.name == value } ?: AUTO
  }
}
