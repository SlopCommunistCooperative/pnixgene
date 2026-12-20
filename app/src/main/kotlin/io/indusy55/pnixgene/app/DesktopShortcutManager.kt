package io.indusy55.pnixgene.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import io.indusy55.pnixgene.core.desktop.DesktopEntry
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.core.session.LaunchIntents
import io.indusy55.pnixgene.core.session.ShortcutIds
import io.indusy55.pnixgene.shortcut.ShortcutLaunchActivity

sealed interface PinResult {
  data object Requested : PinResult

  data object Unsupported : PinResult

  data class Failed(val detail: String) : PinResult
}

/**
 * Publishes Desktop Entry apps as Android pinned shortcuts. The shortcut targets a trampoline
 * activity that resolves the environment and desktop ID again before launching, so shortcuts never
 * carry shell commands and degrade safely when the rootfs or app was removed.
 */
class DesktopShortcutManager(private val context: Context) {
  @RequiresApi(Build.VERSION_CODES.O)
  fun pin(environment: PnixEnvironment, entry: DesktopEntry): PinResult {
    val manager = context.getSystemService(android.content.pm.ShortcutManager::class.java)
      ?: return PinResult.Failed("ShortcutManager unavailable")
    if (!manager.isRequestPinShortcutSupported) return PinResult.Unsupported

    val shortcutId = ShortcutIds.forDesktop(environment.id, entry.id)
    val intent =
      Intent(LaunchIntents.ACTION_LAUNCH_SHORTCUT)
        .setClass(context, ShortcutLaunchActivity::class.java)
        .setPackage(context.packageName)
        .putExtra(LaunchIntents.EXTRA_ENV_ID, environment.id)
        .putExtra(LaunchIntents.EXTRA_DESKTOP_ID, entry.id)

    val shortcut =
      android.content.pm.ShortcutInfo.Builder(context, shortcutId)
        .setShortLabel(entry.name.take(40))
        .setLongLabel("${entry.name} · ${environment.name}")
        .setIcon(Icon.createWithAdaptiveBitmap(monogramBitmap(entry)))
        .setIntent(intent)
        .build()
    return try {
      if (manager.requestPinShortcut(shortcut, null)) {
        PinResult.Requested
      } else {
        PinResult.Failed("Launcher rejected pin request")
      }
    } catch (error: Exception) {
      PinResult.Failed(error.message ?: "requestPinShortcut failed")
    }
  }

  private fun monogramBitmap(entry: DesktopEntry): Bitmap {
    val size = 256
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val color = PALETTE[Math.floorMod(entry.id.hashCode(), PALETTE.size)]
    paint.color = color
    canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)

    paint.color = Color.argb(56, 0, 0, 0)
    canvas.drawCircle(size / 2f, size / 2f, size * 0.34f, paint)

    val glyph = entry.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
    paint.color = Color.WHITE
    paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = size * 0.40f
    val metrics = paint.fontMetrics
    val baseline = size / 2f - (metrics.ascent + metrics.descent) / 2f
    canvas.drawText(glyph, size / 2f, baseline, paint)
    return bitmap
  }

  private companion object {
    val PALETTE =
      intArrayOf(
        Color.rgb(16, 122, 97),
        Color.rgb(20, 103, 148),
        Color.rgb(126, 78, 192),
        Color.rgb(180, 86, 49),
        Color.rgb(168, 55, 86),
        Color.rgb(72, 102, 30),
        Color.rgb(30, 95, 120),
      )
  }
}
