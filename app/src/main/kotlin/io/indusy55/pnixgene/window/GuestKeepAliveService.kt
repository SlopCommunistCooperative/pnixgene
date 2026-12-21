package io.indusy55.pnixgene.window

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import io.indusy55.pnixgene.MainActivity
import io.indusy55.pnixgene.R

/**
 * Foreground service hosted inside each multi-window slot process. A slot process owns the
 * guest PRoot process and its compositor; without a foreground service MIUI/Android freezes
 * and kills the process as soon as the window goes to background, stopping playback and
 * guest networking. Each concrete subclass is declared with its slot's `android:process`.
 */
abstract class GuestKeepAliveService : Service() {
  protected abstract val slotNumber: Int

  override fun onCreate() {
    super.onCreate()
    createChannel()
    enterForeground()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    enterForeground()
    return START_STICKY
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun enterForeground() {
    val notification = buildNotification()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(notificationId(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
    } else {
      startForeground(notificationId(), notification)
    }
  }

  private fun buildNotification(): Notification {
    val pendingIntent =
      PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).addFlags(
          Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP,
        ),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
    val builder =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Notification.Builder(this, channelId())
      } else {
        Notification.Builder(this)
      }
    return builder
      .setSmallIcon(R.drawable.ic_stat_pnix)
      .setContentTitle(getString(R.string.app_name))
      .setContentText(getString(R.string.session_foreground_text))
      .setContentIntent(pendingIntent)
      .setOngoing(true)
      .setCategory(Notification.CATEGORY_SERVICE)
      .build()
  }

  private fun createChannel() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = getSystemService(NotificationManager::class.java) ?: return
    if (manager.getNotificationChannel(channelId()) == null) {
      manager.createNotificationChannel(
        NotificationChannel(
          channelId(),
          getString(R.string.session_foreground_channel),
          NotificationManager.IMPORTANCE_LOW,
        ).apply { setShowBadge(false) },
      )
    }
  }

  private fun channelId(): String = "pnix_guest_session_$slotNumber"

  private fun notificationId(): Int = 0x504e10 + slotNumber

  companion object {
    fun serviceClassForSlot(slot: Int): Class<out GuestKeepAliveService> =
      when (slot) {
        1 -> WindowSlot1KeepAliveService::class.java
        2 -> WindowSlot2KeepAliveService::class.java
        3 -> WindowSlot3KeepAliveService::class.java
        else -> WindowSlot4KeepAliveService::class.java
      }

    fun start(context: Context, slotNumber: Int) {
      val app = context.applicationContext
      val cls = serviceClassForSlot(slotNumber)
      runCatching {
        ContextCompat.startForegroundService(app, Intent(app, cls))
      }
    }

    fun stop(context: Context, slotNumber: Int) {
      val app = context.applicationContext
      val cls = serviceClassForSlot(slotNumber)
      runCatching { app.stopService(Intent(app, cls)) }
    }
  }
}

class WindowSlot1KeepAliveService : GuestKeepAliveService() {
  override val slotNumber: Int = 1
}

class WindowSlot2KeepAliveService : GuestKeepAliveService() {
  override val slotNumber: Int = 2
}

class WindowSlot3KeepAliveService : GuestKeepAliveService() {
  override val slotNumber: Int = 3
}

class WindowSlot4KeepAliveService : GuestKeepAliveService() {
  override val slotNumber: Int = 4
}
