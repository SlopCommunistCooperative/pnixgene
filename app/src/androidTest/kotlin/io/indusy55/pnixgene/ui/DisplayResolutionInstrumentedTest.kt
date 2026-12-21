package io.indusy55.pnixgene.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.indusy55.pnixgene.app.SettingsStore
import io.indusy55.pnixgene.core.model.DisplayResolution
import io.indusy55.pnixgene.ui.components.CompositorViewport
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DisplayResolutionInstrumentedTest {
  @get:Rule val composeRule = createComposeRule()

  private val context: Context
    get() = ApplicationProvider.getApplicationContext()

  @Test
  fun fixedResolutionMeasuresCompositorAtExactGuestPixels() {
    var measured = IntSize.Zero
    composeRule.setContent {
      Box(modifier = Modifier.size(300.dp, 300.dp)) {
        CompositorViewport(resolution = DisplayResolution.HD, modifier = Modifier.fillMaxSize()) {
          Box(modifier = Modifier.fillMaxSize().onSizeChanged { measured = it })
        }
      }
    }
    composeRule.waitForIdle()
    assertEquals(IntSize(1280, 720), measured)
  }

  @Test
  fun displayResolutionPersistsInSettingsStore() {
    val name = "resolution_test_${System.nanoTime()}"
    val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    val store = SettingsStore(prefs)
    assertEquals(DisplayResolution.AUTO, store.displayResolution.value)
    store.setDisplayResolution(DisplayResolution.HD_PLUS)
    val reloaded = SettingsStore(prefs)
    assertEquals(DisplayResolution.HD_PLUS, reloaded.displayResolution.value)
    prefs.edit().clear().commit()
    context.deleteSharedPreferences(name)
  }
}
