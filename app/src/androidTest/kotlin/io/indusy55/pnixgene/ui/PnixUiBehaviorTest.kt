package io.indusy55.pnixgene.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.indusy55.pnixgene.PnixgeneApp
import io.indusy55.pnixgene.R
import io.indusy55.pnixgene.app.CatalogUiState
import io.indusy55.pnixgene.app.MainViewModel
import io.indusy55.pnixgene.bridge.BridgeStatus
import io.indusy55.pnixgene.core.model.DisplayResolution
import io.indusy55.pnixgene.core.model.DisplayScale
import io.indusy55.pnixgene.core.model.LaunchMode
import io.indusy55.pnixgene.runtime.PnixRuntime
import io.indusy55.pnixgene.terminal.TerminalSessionManager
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
    val resolutionChanges = mutableListOf<DisplayResolution>()
    val scaleChanges = mutableListOf<DisplayScale>()
    val audioChanges = mutableListOf<Boolean>()
    composeRule.setContent {
      PnixgeneTheme(darkTheme = true, dynamicColor = false) {
        SettingsScreen(
          launchMode = LaunchMode.MULTI_WINDOW,
          displayResolution = DisplayResolution.AUTO,
          onSetDisplayResolution = { resolutionChanges += it },
          displayScale = DisplayScale.NORMAL,
          onSetDisplayScale = { scaleChanges += it },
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
    composeRule
      .onNodeWithText(DisplayResolution.FHD.label)
      .performScrollTo()
      .performClick()
    composeRule
      .onNodeWithText(DisplayScale.LARGE.label)
      .performScrollTo()
      .performClick()
    composeRule.onNode(isToggleable()).performScrollTo().performClick()

    composeRule.runOnIdle {
      assertEquals(listOf(LaunchMode.SINGLE_APP), modeChanges)
      assertEquals(listOf(DisplayResolution.FHD), resolutionChanges)
      assertEquals(listOf(DisplayScale.LARGE), scaleChanges)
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
  fun terminalScreenWithoutEnvironmentOffersInstall() {
    var installs = 0
    composeRule.setContent {
      PnixgeneTheme(darkTheme = true, dynamicColor = false) {
        TerminalScreen(
          environments = emptyList(),
          selectedEnvId = null,
          terminalManager = TerminalSessionManager(context, PnixRuntime(context)),
          onSelectEnvironment = {},
          onInstall = { installs++ },
          onBack = {},
        )
      }
    }

    composeRule.onNodeWithText(context.getString(R.string.terminal_title)).assertIsDisplayed()
    composeRule.onNodeWithText(context.getString(R.string.terminal_no_env_action)).performClick()
    composeRule.runOnIdle { assertEquals(1, installs) }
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

  @Test
  fun systemBackFromTopLevelReturnsToOverviewInApp() {
    val app = ApplicationProvider.getApplicationContext<PnixgeneApp>()
    val viewModel = MainViewModel(app)
    composeRule.setContent {
      PnixgeneTheme(darkTheme = true, dynamicColor = false) {
        PnixgeneApp(vm = viewModel)
      }
    }

    composeRule.onNodeWithText(context.getString(R.string.nav_terminal)).performClick()
    // The title and the selected navigation item both read "Terminal" now that chrome stays.
    composeRule
      .onAllNodesWithText(context.getString(R.string.terminal_title))
      .onFirst()
      .assertIsDisplayed()
    composeRule.onNodeWithText(context.getString(R.string.nav_overview)).assertIsDisplayed()
    Espresso.pressBack()
    composeRule.waitForIdle()
    composeRule.onNodeWithText(context.getString(R.string.overview_title)).assertIsDisplayed()
  }
}
