package io.indusy55.pnixgene.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.indusy55.pnixgene.PnixgeneApp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.app.CatalogUiState
import io.indusy55.pnixgene.app.MainViewModel
import io.indusy55.pnixgene.app.TerminalEntry
import io.indusy55.pnixgene.app.TerminalUiState
import io.indusy55.pnixgene.bridge.BridgeStatus
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.ui.screens.AppDetailScreen
import io.indusy55.pnixgene.ui.screens.AppsScreen
import io.indusy55.pnixgene.ui.screens.SettingsScreen
import io.indusy55.pnixgene.ui.screens.TerminalScreen
import io.indusy55.pnixgene.ui.theme.PnixgeneTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PnixUiBehaviorTest {
  @get:Rule val composeRule = createComposeRule()

  private val context: Context
    get() = ApplicationProvider.getApplicationContext()

  @Test
  fun settingsScreenForwardsLaunchModeAndAudioToggle() {
    val modeChanges = mutableListOf<LaunchMode>()
    val audioChanges = mutableListOf<Boolean>()
    composeRule.setContent {
      PnixgeneTheme(darkTheme = true, dynamicColor = false) {
        SettingsScreen(
          launchMode = LaunchMode.MULTI_WINDOW,
          audioEnabled = false,
          audioStatus = BridgeStatus(),
          micGranted = false,
          notificationsGranted = false,
          waylandAvailable = true,
          onSetLaunchMode = { modeChanges += it },
          onSetAudioEnabled = { audioChanges += it },
          onRequestMic = {},
          onRequestNotifications = {},
        )
      }
    }

    composeRule
      .onNodeWithText(context.getString(R.string.settings_mode_single_title))
      .performScrollTo()
      .performClick()
    composeRule.onNode(isToggleable()).performScrollTo().performClick()

    composeRule.runOnIdle {
      assertEquals(listOf(LaunchMode.SINGLE_APP), modeChanges)
      assertEquals(listOf(true), audioChanges)
    }
  }

  @Test
  fun appsScreenFiltersBySearchAndLaunchesEntry() {
    val launched = mutableListOf<Pair<String, String>>()
    composeRule.setContent {
      PnixgeneTheme(darkTheme = true, dynamicColor = false) {
        AppsScreen(
          environments = listOf(Samples.environment),
          catalog =
            CatalogUiState(
              envId = Samples.environment.id,
              entries = Samples.entries,
              hasScanned = true,
            ),
          launchMode = LaunchMode.SINGLE_APP,
          onSelectEnvironment = {},
          onRescan = {},
          onOpenApp = { environment, entry -> launched += environment.id to entry.id },
          onOpenAppDetail = { _, _ -> },
          onInstallEnvironment = {},
          onOpenEnvironmentTools = {},
        )
      }
    }

    composeRule.onNode(hasSetTextAction()).performTextInput("Firefox")
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Firefox ESR").assertIsDisplayed()
    composeRule.onNodeWithText("XTerm").assertDoesNotExist()
    composeRule
      .onNodeWithContentDescription(context.getString(R.string.action_launch))
      .performClick()

    composeRule.runOnIdle {
      assertEquals(listOf(Samples.environment.id to "firefox-esr"), launched)
    }
  }

  @Test
  fun appDetailScreenForwardsLaunchAndShortcutPin() {
    val entry = Samples.entries.first { it.id == "firefox-esr" }
    var launches = 0
    var pins = 0
    composeRule.setContent {
      PnixgeneTheme(darkTheme = true, dynamicColor = false) {
        AppDetailScreen(
          environment = Samples.environment,
          entry = entry,
          launchMode = LaunchMode.MULTI_WINDOW,
          onBack = {},
          onLaunch = { launches++ },
          onPinShortcut = { pins++ },
        )
      }
    }

    val launchLabel =
      context.getString(
        R.string.apps_launch,
        context.getString(launchModeLabelRes(LaunchMode.MULTI_WINDOW)),
      )
    composeRule.onNodeWithText(launchLabel).performScrollTo().performClick()
    composeRule
      .onNodeWithText(context.getString(R.string.apps_pin_shortcut))
      .performScrollTo()
      .performClick()

    composeRule.runOnIdle {
      assertEquals(1, launches)
      assertEquals(1, pins)
    }
  }

  @Test
  fun terminalScreenSubmitsTypedCommand() {
    val commands = mutableListOf<String>()
    composeRule.setContent {
      PnixgeneTheme(darkTheme = true, dynamicColor = false) {
        TerminalScreen(
          environments = listOf(Samples.environment),
          terminal =
            TerminalUiState(
              envId = Samples.environment.id,
              entries = listOf(TerminalEntry.Welcome(Samples.environment.name)),
            ),
          onSelectEnvironment = {},
          onRunCommand = { commands += it },
          onStopCommand = {},
          onClear = {},
          onInstall = {},
        )
      }
    }

    composeRule.onNode(hasSetTextAction()).performTextInput("cat /etc/os-release")
    composeRule
      .onNodeWithContentDescription(context.getString(R.string.action_run))
      .performClick()

    composeRule.runOnIdle {
      assertEquals(listOf("cat /etc/os-release"), commands)
    }
  }

  @Test
  fun appShellNavigatesBetweenTopLevelDestinations() {
    val app = ApplicationProvider.getApplicationContext<PnixgeneApp>()
    val viewModel = MainViewModel(app)
    composeRule.setContent {
      PnixgeneTheme(darkTheme = true, dynamicColor = false) {
        PnixgeneApp(vm = viewModel)
      }
    }

    composeRule.onNodeWithText(context.getString(R.string.nav_apps)).performClick()
    composeRule.onNodeWithText(context.getString(R.string.apps_title)).assertIsDisplayed()
    composeRule.onNodeWithText(context.getString(R.string.nav_settings)).performClick()
    composeRule.onNodeWithText(context.getString(R.string.settings_subtitle)).assertIsDisplayed()
    composeRule.onNodeWithText(context.getString(R.string.nav_overview)).performClick()
    composeRule.onNodeWithText(context.getString(R.string.overview_title)).assertIsDisplayed()
  }
}
