package io.indusy55.pnixgene.bridge

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import io.indusy55.pnixgene.PnixgeneApp

/**
 * Bound service that keeps the loopback bridges alive while at least one Pnixgene Activity is
 * visible. The service always lives in the main process, so multi-window slot processes share one
 * control port and one audio bridge.
 */
class BridgeService : Service() {
  private val binder = Binder()

  override fun onBind(intent: Intent?): IBinder {
    (application as PnixgeneApp).graph.bridgeRuntime.start()
    return binder
  }

  override fun onRebind(intent: Intent?) {
    (application as PnixgeneApp).graph.bridgeRuntime.start()
  }

  override fun onUnbind(intent: Intent?): Boolean {
    (application as PnixgeneApp).graph.bridgeRuntime.stop()
    return true
  }

  override fun onDestroy() {
    (application as PnixgeneApp).graph.bridgeRuntime.stop()
    super.onDestroy()
  }
}
