package io.indusy55.pnixgene.app

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import io.indusy55.pnixgene.PnixgeneApp
import io.indusy55.pnixgene.bridge.BridgeRuntime
import io.indusy55.pnixgene.core.desktop.DesktopEntryCatalog
import io.indusy55.pnixgene.core.environment.BootstrapConfig
import io.indusy55.pnixgene.core.environment.EnvironmentInstaller
import io.indusy55.pnixgene.core.environment.EnvironmentStore
import io.indusy55.pnixgene.core.environment.RootfsBootstrap
import io.indusy55.pnixgene.core.model.PnixEnvironment
import io.indusy55.pnixgene.runtime.PnixRuntime
import io.indusy55.pnixgene.terminal.TerminalSessionManager
import java.io.File
import java.security.SecureRandom

/** Process-local object graph. Every process has its own graph; bridges only run in main. */
class AppGraph(val app: PnixgeneApp) {
  private val prefs: SharedPreferences = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  val settingsStore = SettingsStore(prefs)
  val bridgeToken: String = ensureBridgeToken(prefs)
  val environmentStore = EnvironmentStore(File(app.filesDir, "environments-meta"))
  val rootfsBaseDir = File(app.filesDir, "instances")
  val cacheDir = File(app.cacheDir, "pnix")
  val installer =
    EnvironmentInstaller(
      store = environmentStore,
      rootfsBaseDir = rootfsBaseDir,
      cacheDir = cacheDir,
      dnsServers = { dnsServers },
    )
  val catalog = DesktopEntryCatalog()
  val runtime = PnixRuntime(app)
  val guestGpu =
    GuestGpuManager(
      context = app,
      runtime = runtime,
      requestedMode = { settingsStore.gpuMode.value },
      requestedHardwareDecode = { settingsStore.hardwareDecodeEnabled.value },
    )
  val terminalManager = TerminalSessionManager(app, runtime)
  val waylandBridge = WaylandBridgeFactory(app, runtime)
  val shortcutManager = DesktopShortcutManager(app)
  val launchRouter = LaunchRouter(app, this)

  val dnsServers: List<String> by lazy { resolveDnsServers() }

  val bridgeRuntime: BridgeRuntime by lazy {
    BridgeRuntime(
      context = app,
      tokenProvider = { bridgeToken },
      audioEnabled = { settingsStore.audioEnabled.value },
    )
  }

  fun loadEnvironment(id: String): PnixEnvironment? = environmentStore.load(id)

  private fun resolveDnsServers(): List<String> {
    val candidates = mutableListOf<String>()
    runCatching {
      val connectivity = app.getSystemService(ConnectivityManager::class.java)
      val active = connectivity?.activeNetwork ?: return@runCatching
      connectivity.getLinkProperties(active)?.dnsServers?.forEach { address ->
        address.hostAddress?.substringBefore('%')?.let { candidates.add(it) }
      }
    }
    candidates.addAll(BootstrapConfig.DEFAULT_DNS)
    return RootfsBootstrap.sanitizeDns(candidates).sortedBy { if (':' in it) 1 else 0 }
  }

  private companion object {
    const val PREFS_NAME = "pnix_settings"
    const val KEY_BRIDGE_TOKEN = "bridge_token"

    fun ensureBridgeToken(prefs: SharedPreferences): String {
      val existing = prefs.getString(KEY_BRIDGE_TOKEN, null)
      if (existing != null && existing.length >= 32) return existing
      val random = ByteArray(16)
      SecureRandom().nextBytes(random)
      val generated = random.joinToString("") { byte -> "%02x".format(byte) }
      prefs.edit().putString(KEY_BRIDGE_TOKEN, generated).commit()
      return prefs.getString(KEY_BRIDGE_TOKEN, null)?.takeIf { it.length >= 32 } ?: generated
    }
  }
}
