package io.indusy55.pnixgene.bridge

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.core.bridge.BridgeActionResult
import io.indusy55.pnixgene.core.bridge.BridgeActions
import io.indusy55.pnixgene.core.bridge.BridgeErrorCode
import java.util.concurrent.atomic.AtomicInteger

/** Android implementation of the guest XDG bridge: open URI, notifications and clipboard. */
class AndroidBridgeActions(context: Context) : BridgeActions {
  private val appContext = context.applicationContext
  private val notificationSequence = AtomicInteger(1000)

  override fun openUri(uri: String): BridgeActionResult {
    val parsed = runCatching { Uri.parse(uri) }.getOrNull()
      ?: return BridgeActionResult.error(BridgeErrorCode.INVALID, "invalid uri")
    val scheme = parsed.scheme?.lowercase()
    if (scheme == null || scheme !in ALLOWED_SCHEMES) {
      return BridgeActionResult.error(BridgeErrorCode.UNSUPPORTED, "scheme ${scheme ?: "none"}")
    }
    val intent =
      Intent(Intent.ACTION_VIEW, parsed).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    if (intent.resolveActivity(appContext.packageManager) == null) {
      return BridgeActionResult.error(BridgeErrorCode.UNAVAILABLE, "no activity for $scheme")
    }
    return try {
      appContext.startActivity(intent)
      BridgeActionResult.ok()
    } catch (error: Exception) {
      BridgeActionResult.error(BridgeErrorCode.IO, error.message)
    }
  }

  override fun notify(title: String, body: String): BridgeActionResult {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
      return BridgeActionResult.error(BridgeErrorCode.DENIED, "notification permission")
    }
    return try {
      val manager = appContext.getSystemService(NotificationManager::class.java)
        ?: return BridgeActionResult.error(BridgeErrorCode.UNAVAILABLE, "notification service")
      if (manager.getNotificationChannel(CHANNEL_ID) == null) {
        manager.createNotificationChannel(
          NotificationChannel(
            CHANNEL_ID,
            appContext.getString(R.string.settings_notifications_title),
            NotificationManager.IMPORTANCE_DEFAULT,
          ),
        )
      }
      val safeTitle = title.trim().ifEmpty { appContext.getString(R.string.app_name) }
      val notification =
        NotificationCompat.Builder(appContext, CHANNEL_ID)
          .setSmallIcon(R.drawable.ic_stat_pnix)
          .setContentTitle(safeTitle)
          .setContentText(body)
          .setStyle(NotificationCompat.BigTextStyle().bigText(body))
          .setAutoCancel(true)
          .setPriority(NotificationCompat.PRIORITY_DEFAULT)
          .build()
      NotificationManagerCompat.from(appContext).notify(notificationSequence.incrementAndGet(), notification)
      BridgeActionResult.ok()
    } catch (error: SecurityException) {
      BridgeActionResult.error(BridgeErrorCode.DENIED, error.message)
    } catch (error: Exception) {
      BridgeActionResult.error(BridgeErrorCode.IO, error.message)
    }
  }

  override fun clipboardGet(): BridgeActionResult {
    return try {
      val manager = appContext.getSystemService(ClipboardManager::class.java)
        ?: return BridgeActionResult.error(BridgeErrorCode.UNAVAILABLE, "clipboard service")
      val clip = manager.primaryClip
      val text =
        if (clip == null || clip.itemCount == 0) {
          ""
        } else {
          clip.getItemAt(0)?.coerceToText(appContext)?.toString().orEmpty()
        }
      BridgeActionResult.ok(text)
    } catch (error: SecurityException) {
      BridgeActionResult.error(BridgeErrorCode.DENIED, error.message)
    } catch (error: Exception) {
      BridgeActionResult.error(BridgeErrorCode.IO, error.message)
    }
  }

  override fun clipboardSet(text: String): BridgeActionResult {
    return try {
      val manager = appContext.getSystemService(ClipboardManager::class.java)
        ?: return BridgeActionResult.error(BridgeErrorCode.UNAVAILABLE, "clipboard service")
      manager.setPrimaryClip(ClipData.newPlainText(appContext.getString(R.string.app_name), text))
      BridgeActionResult.ok()
    } catch (error: SecurityException) {
      BridgeActionResult.error(BridgeErrorCode.DENIED, error.message)
    } catch (error: Exception) {
      BridgeActionResult.error(BridgeErrorCode.IO, error.message)
    }
  }

  private companion object {
    const val CHANNEL_ID = "pnix_bridge"
    val ALLOWED_SCHEMES = setOf("http", "https", "mailto", "tel", "geo", "sms")
  }
}
