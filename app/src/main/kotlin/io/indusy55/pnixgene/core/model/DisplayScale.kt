package io.indusy55.pnixgene.core.model

/**
 * Display scale multiplier applied as a real Wayland output scale (wl_output.scale plus
 * wp_fractional_scale_v1). The compositor keeps rendering physical output pixels while guest apps
 * lay out and rasterize at logical pixels divided by this factor.
 */
enum class DisplayScale(val factor: Float) {
  HALF(0.5f),
  THREE_QUARTERS(0.75f),
  NORMAL(1f),
  LARGE(1.25f),
  LARGER(1.5f),
  LARGE_175(1.75f),
  DOUBLE(2f),
  LARGE_225(2.25f),
  LARGE_25(2.5f),
  LARGE_275(2.75f),
  TRIPLE(3f);

  val percent: Int
    get() = (factor * 100f + 0.5f).toInt()

  val label: String
    get() =
      when (this) {
        HALF -> "0.5×"
        THREE_QUARTERS -> "0.75×"
        NORMAL -> "1×"
        LARGE -> "1.25×"
        LARGER -> "1.5×"
        LARGE_175 -> "1.75×"
        DOUBLE -> "2×"
        LARGE_225 -> "2.25×"
        LARGE_25 -> "2.5×"
        LARGE_275 -> "2.75×"
        TRIPLE -> "3×"
      }

  val scale120: Int
    get() = (factor * 120f + 0.5f).toInt()

  companion object {
    fun fromStored(value: String?): DisplayScale =
      entries.firstOrNull { it.name == value } ?: NORMAL
  }
}
