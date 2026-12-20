package io.indusy55.pnixgene

import android.app.Application
import io.indusy55.pnixgene.app.AppGraph

class PnixgeneApp : Application() {
  lateinit var graph: AppGraph
    private set

  override fun onCreate() {
    super.onCreate()
    graph = AppGraph(this)
  }
}
