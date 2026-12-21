package io.indusy55.pnixgene.deb

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.indusy55.pnixgene.PnixgeneApp
import io.indusy55.pnixgene.core.deb.DebPackageInstaller
import io.indusy55.pnixgene.runtime.StartOutcome
import io.indusy55.pnixgene.ui.screens.DebInstallPhase
import io.indusy55.pnixgene.ui.screens.DebInstallScreen
import io.indusy55.pnixgene.ui.screens.DebInstallUiState
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles `.deb` files opened from file managers/browsers (ACTION_VIEW / ACTION_SEND) and the
 * in-app document picker. Imports the package into cache, validates the Debian ar archive header,
 * then runs a noninteractive apt/dpkg installation inside the selected PnixRoot environment.
 */
class DebPackageActivity : ComponentActivity() {
  private val ui = MutableStateFlow(DebInstallUiState())
  private var installer: DebPackageInstaller? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val app = application as PnixgeneApp
    val installer = DebPackageInstaller(applicationContext, app.graph.runtime).also { this.installer = it }
    val uri = extractUri(intent)
    val preferredEnvId = intent.getStringExtra(EXTRA_ENV_ID)
    setContent {
      PnixgeneTheme {
        val state by ui.collectAsStateWithLifecycle()
        DebInstallScreen(
          state = state,
          onSelectEnvironment = { id -> ui.update { it.copy(selectedEnvId = id) } },
          onInstall = { startInstall(installer) },
          onOpenApp = {
            startActivity(
              Intent(this, io.indusy55.pnixgene.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
            finish()
          },
          onClose = { finish() },
        )
      }
    }
    lifecycleScope.launch {
      val environments =
        withContext(Dispatchers.IO) {
          runCatching { app.graph.environmentStore.loadAll() }.getOrDefault(emptyList())
        }
      val selected = environments.firstOrNull { it.id == preferredEnvId } ?: environments.firstOrNull()
      if (uri == null) {
        ui.update {
          it.copy(
            phase = DebInstallPhase.FAILED,
            environments = environments,
            selectedEnvId = selected?.id,
            errorDetail = "No .deb package URI was provided by the launching intent.",
          )
        }
        return@launch
      }
      val imported = installer.import(uri)
      imported
        .onSuccess { deb ->
          ui.update {
            it.copy(
              phase = if (environments.isEmpty()) DebInstallPhase.FAILED else DebInstallPhase.READY,
              environments = environments,
              selectedEnvId = selected?.id,
              deb = deb,
              errorDetail = if (environments.isEmpty()) "No Debian environment is installed yet. Create one in Pnixgene first." else null,
            )
          }
        }
        .onFailure { error ->
          ui.update {
            it.copy(
              phase = DebInstallPhase.FAILED,
              environments = environments,
              selectedEnvId = selected?.id,
              errorDetail = error.message ?: error.javaClass.simpleName,
            )
          }
        }
    }
  }

  private fun startInstall(installer: DebPackageInstaller) {
    val state = ui.value
    val environment = state.environments.firstOrNull { it.id == state.selectedEnvId } ?: return
    val deb = state.deb ?: return
    ui.update { it.copy(phase = DebInstallPhase.INSTALLING, lines = emptyList(), exitCode = null, errorDetail = null) }
    val outcome =
      installer.install(
        environment = environment,
        deb = deb,
        onLine = { line -> ui.update { it.copy(lines = (it.lines + line).takeLast(300)) } },
        onExit = { code ->
          ui.update { current ->
            current.copy(
              phase = if (code == 0) DebInstallPhase.SUCCESS else DebInstallPhase.FAILED,
              exitCode = code,
              lines = (current.lines + "[exit $code]").takeLast(300),
              errorDetail = if (code == 0) null else "apt/dpkg exited with code $code",
            )
          }
        },
      )
    if (outcome is StartOutcome.Failed) {
      ui.update {
        it.copy(
          phase = DebInstallPhase.FAILED,
          errorDetail = outcome.error.detail ?: "Could not start PnixRoot",
        )
      }
    }
  }

  private fun extractUri(intent: Intent?): Uri? {
    if (intent == null) return null
    intent.data?.let { return it }
    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { return it }
    return intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
  }

  companion object {
    const val EXTRA_ENV_ID = "io.indusy55.pnixgene.extra.DEB_ENV_ID"

    fun intentFor(context: Context, uri: Uri, envId: String? = null): Intent =
      Intent(context, DebPackageActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .setData(uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply {
          if (!envId.isNullOrBlank()) putExtra(EXTRA_ENV_ID, envId)
        }
  }
}
