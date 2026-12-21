package io.indusy55.pnixgene.bridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import io.indusy55.pnixgene.MainActivity
import io.indusy55.pnixgene.PnixgeneApp
import io.indusy55.pnixgene.R

/**
 * Hosts the loopback control/audio bridges in the main process and keeps them alive as a
 * media-playback foreground service while at least one guest desktop session is running.
 * Activities bind for control/audio status and additionally call [acquire] while a guest
 * process is alive; going to background therefore no longer destroys audio or the bridge.
 */
class BridgeService : Service() {
  private val binder = Binder()
  private var foregroundClients = 0
  private var boundClients = 0
  private var wakeLock: PowerManager.WakeLock? = null

  private val graph: io.indusy55.pnixgene.app.AppGraph
    get() = (application as PnixgeneApp).graph

  override fun onBind(intent: Intent?): IBinder {
    boundClients++
    graph.bridgeRuntime.start()
    return binder
  }

  override fun onRebind(intent: Intent?) {
    boundClients++
    graph.bridgeRuntime.start()
  }

  override fun onUnbind(intent: Intent?): Boolean {
    if (boundClients > 0) boundClients--
    if (boundClients == 0 && foregroundClients <= 0) graph.bridgeRuntime.stop()
    return true
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_ACQUIRE -> {
        foregroundClients++
        graph.bridgeRuntime.start()
        enterForeground()
      }
      ACTION_RELEASE -> {
        if (foregroundClients > 0) foregroundClients--
        if (foregroundClients <= 0) {
          leaveForeground()
          if (boundClients == 0) stopSelf()
        }
      }
      else -> if (foregroundClients > 0) enterForeground()
    }
    return START_NOT_STICKY
  }

  override fun onDestroy() {
    foregroundClients = 0
    boundClients = 0
    releaseWakeLock()
    runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    graph.bridgeRuntime.stop()
    super.onDestroy()
  }

  private fun enterForeground() {
    val notification = buildNotification()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }
    acquireWakeLock()
  }

  private fun leaveForeground() {
    releaseWakeLock()
    runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
  }

  private fun acquireWakeLock() {
    val existing = wakeLock
    if (existing?.isHeld == true) return
    runCatching {
      val manager = getSystemService(PowerManager::class.java) ?: return
      val lock =
        manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pnixgene:guest-session").apply {
          setReferenceCounted(false)
        }
      lock.acquire(WAKE_LOCK_TIMEOUT_MS)
      wakeLock = lock
    }
  }

  private fun releaseWakeLock() {
    val lock = wakeLock
    wakeLock = null
    if (lock != null) runCatching { if (lock.isHeld) lock.release() }
  }

  private fun buildNotification(): Notification {
    createChannel()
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
        Notification.Builder(this, CHANNEL_ID)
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
    if (manager.getNotificationChannel(CHANNEL_ID) == null) {
      manager.createNotificationChannel(
        NotificationChannel(
          CHANNEL_ID,
          getString(R.string.session_foreground_channel),
          NotificationManager.IMPORTANCE_LOW,
        ).apply { setShowBadge(false) },
      )
    }
  }

  companion object {
    const val ACTION_ACQUIRE = "io.indusy55.pnixgene.action.BRIDGE_ACQUIRE"
    const val ACTION_RELEASE = "io.indusy55.pnixgene.action.BRIDGE_RELEASE"
    private const val CHANNEL_ID = "pnix_background_session"
    private const val NOTIFICATION_ID = 0x504e01
    private const val WAKE_LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L

    fun acquire(context: Context) {
      val app = context.applicationContext
      runCatching {
        ContextCompat.startForegroundService(
          app,
          Intent(app, BridgeService::class.java).setAction(ACTION_ACQUIRE),
        )
      }
    }

    fun release(context: Context) {
      val app = context.applicationContext
      runCatching {
        app.startService(Intent(app, BridgeService::class.java).setAction(ACTION_RELEASE))
      }
    }
  }
}
