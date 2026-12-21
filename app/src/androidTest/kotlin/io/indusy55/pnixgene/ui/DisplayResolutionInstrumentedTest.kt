package io.indusy55.pnixgene.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.indusy55.pnixgene.app.SettingsStore
import io.indusy55.pnixgene.core.model.DisplayResolution
import io.indusy55.pnixgene.core.model.DisplayScale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DisplayResolutionInstrumentedTest {
  private val context: Context
    get() = ApplicationProvider.getApplicationContext()

  @Test
  fun displayResolutionAndScalePersistInSettingsStore() {
    val name = "resolution_test_${System.nanoTime()}"
    val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    val store = SettingsStore(prefs)
    assertEquals(DisplayResolution.AUTO, store.displayResolution.value)
    assertEquals(DisplayScale.NORMAL, store.displayScale.value)
    store.setDisplayResolution(DisplayResolution.HD_PLUS)
    store.setDisplayScale(DisplayScale.LARGE)
    val reloaded = SettingsStore(prefs)
    assertEquals(DisplayResolution.HD_PLUS, reloaded.displayResolution.value)
    assertEquals(DisplayScale.LARGE, reloaded.displayScale.value)
    prefs.edit().clear().commit()
    context.deleteSharedPreferences(name)
  }
}
