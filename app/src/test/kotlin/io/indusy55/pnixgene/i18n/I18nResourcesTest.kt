package io.indusy55.pnixgene.i18n

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class I18nResourcesTest {
  private fun resDir(): File {
    val candidates = listOf(File("src/main/res"), File("app/src/main/res"))
    return candidates.firstOrNull { it.isDirectory } ?: error("Cannot locate res directory from ${File(".").absolutePath}")
  }

  private fun parseStrings(file: File): Map<String, String> {
    val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
    val nodes = document.getElementsByTagName("string")
    val result = linkedMapOf<String, String>()
    for (index in 0 until nodes.length) {
      val element = nodes.item(index) as Element
      val name = element.getAttribute("name")
      result[name] = element.textContent
    }
    return result
  }

  private fun formatSpecifiers(value: String): List<String> =
    Regex("%(\\d+\\$)?[sd]").findAll(value).map { it.value }.sorted().toList()

  @Test
  fun englishAndSimplifiedChineseStringsHaveIdenticalKeysAndPlaceholders() {
    val res = resDir()
    val english = parseStrings(File(res, "values/strings.xml"))
    val chinese = parseStrings(File(res, "values-zh-rCN/strings.xml"))

    assertTrue("Expected a substantial string table", english.size > 200)
    assertEquals("Missing keys in zh-rCN: ${(english.keys - chinese.keys)}", english.keys, chinese.keys)
    assertFalse("Empty English strings: ${english.filterValues { it.isBlank() }.keys}", english.values.any { it.isBlank() })
    assertFalse("Empty Chinese strings: ${chinese.filterValues { it.isBlank() }.keys}", chinese.values.any { it.isBlank() })

    val mismatches =
      english.keys.filter { key ->
        formatSpecifiers(english.getValue(key)) != formatSpecifiers(chinese.getValue(key))
      }
    assertTrue("Format specifier mismatches: $mismatches", mismatches.isEmpty())
  }

  @Test
  fun localeConfigDeclaresBothSupportedLocales() {
    val config = File(resDir(), "xml/locales_config.xml").readText()
    assertTrue(config.contains("android:name=\"en\""))
    assertTrue(config.contains("android:name=\"zh-CN\""))
  }

  @Test
  fun chineseStringsAreActuallyLocalizedForCoreScreens() {
    val chinese = parseStrings(File(resDir(), "values-zh-rCN/strings.xml"))
    val english = parseStrings(File(resDir(), "values/en/strings.xml".replace("values/en", "values")))
    val keys =
      listOf(
        "nav_overview",
        "nav_environments",
        "nav_apps",
        "nav_terminal",
        "nav_settings",
        "overview_title",
        "apps_title",
        "settings_title",
        "workbench_title",
        "window_error_title",
      )
    for (key in keys) {
      assertTrue("Missing $key", key in chinese)
      assertTrue("$key is not localized", chinese.getValue(key) != english.getValue(key))
    }
  }
}
