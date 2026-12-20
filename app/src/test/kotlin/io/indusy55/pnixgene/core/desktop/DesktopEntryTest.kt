package io.indusy55.pnixgene.core.desktop

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopEntryTest {
  @get:Rule val temp = TemporaryFolder()

  private val parser = DesktopEntryParser()

  private fun write(path: String, content: String) {
    val file = File(temp.root, path)
    file.parentFile.mkdirs()
    file.writeText(content.trimIndent())
  }

  @Test
  fun parserSelectsLocalizedValuesAndUnescapesStrings() {
    val entry =
      parser.parse(
        text =
          """
          # comment
          [Desktop Entry]
          Type=Application
          Name=Text Editor
          Name[zh_CN]=文本编辑器
          Comment=Edit\stext\nquickly
          Comment[zh_CN]=快速编辑文本
          Exec=editor --new-window %F
          Icon=accessories-text-editor
          Terminal=false
          NoDisplay=false
          Categories=Utility;TextEditor;Development;
          Path=/home/user
          """.trimIndent(),
        id = "editor",
        sourcePath = "/usr/share/applications/editor.desktop",
        preferredLocales = listOf("zh_CN"),
      )
    assertNotNull(entry)
    entry!!
    assertEquals("文本编辑器", entry.name)
    assertEquals("快速编辑文本", entry.comment)
    assertEquals("editor --new-window %F", entry.exec)
    assertEquals(listOf("Utility", "TextEditor", "Development"), entry.categories)
    assertEquals(AppCategory.UTILITIES, entry.category)
    assertEquals("/home/user", entry.path)
    assertFalse(entry.terminal)
    assertFalse(entry.noDisplay)

    val fallback =
      parser.parse(
        text = "[Desktop Entry]\nType=Application\nName=Editor\nExec=editor\nComment=Edit\\stext\\nquickly\n",
        id = "editor",
        sourcePath = "/x.desktop",
        preferredLocales = DesktopEntryParser.localesFor(Locale.FRANCE),
      )!!
    assertEquals("Editor", fallback.name)
    assertEquals("Edit text\nquickly", fallback.comment)
  }

  @Test
  fun parserRejectsNonApplicationsHiddenAndIncompleteEntries() {
    assertNull(parser.parse("[Desktop Entry]\nType=Link\nName=Site\nURL=https://example.com\n", "a", "/a"))
    assertNull(parser.parse("[Desktop Entry]\nType=Application\nName=Hidden\nExec=x\nHidden=true\n", "a", "/a"))
    assertNull(parser.parse("[Desktop Entry]\nType=Application\nName=NoExec\n", "a", "/a"))
    assertNull(parser.parse("[Desktop Entry]\nType=Application\nExec=x\n", "a", "/a"))
    assertNull(parser.parse("[Other Group]\nType=Application\nName=X\nExec=x\n", "a", "/a"))
  }

  @Test
  fun execTokenizerAndFieldCodesMatchDesktopEntryRules() {
    assertEquals(
      listOf("sh", "-c", "echo hi", "a b", "c d"),
      DesktopExec.tokenize("sh -c \"echo hi\" 'a b' c\\ d"),
    )
    assertNull(DesktopExec.tokenize("sh -c \"unterminated"))
    assertNull(DesktopExec.tokenize("trailing\\"))

    val expanded =
      DesktopExec.expand(
        execLine = "app %F --name=%c %i %k %% %d",
        entryName = "My App",
        entryIcon = "my-icon",
        entryPath = "/usr/share/applications/my.desktop",
        fileArgs = listOf("/tmp/a b", "c"),
      )
    assertEquals(
      ExecParseResult.Success(
        listOf(
          "app",
          "/tmp/a b",
          "c",
          "--name=My App",
          "--icon",
          "my-icon",
          "/usr/share/applications/my.desktop",
          "%",
        ),
      ),
      expanded,
    )

    val withoutFiles = DesktopExec.expand("app %U %f", "App", null, "/a.desktop", emptyList())
    assertEquals(ExecParseResult.Success(listOf("app")), withoutFiles)

    val singleWithFile = DesktopExec.expand("viewer --open=%f", "Viewer", null, "/v.desktop", listOf("doc.pdf"))
    assertEquals(ExecParseResult.Success(listOf("viewer", "--open=doc.pdf")), singleWithFile)

    assertEquals(ExecParseResult.Failure("Exec expands to an empty command"), DesktopExec.expand("%F", "X", null, "/x"))
  }

  @Test
  fun catalogAppliesPrecedenceHiddenSuppressionTryExecAndLocale() {
    write(
      "usr/share/applications/foo.desktop",
      "[Desktop Entry]\nType=Application\nName=System Foo\nExec=foo\n",
    )
    write(
      "usr/local/share/applications/foo.desktop",
      "[Desktop Entry]\nType=Application\nName=Local Foo\nExec=foo\nHidden=true\n",
    )
    write(
      "usr/share/applications/bar.desktop",
      "[Desktop Entry]\nType=Application\nName=Bar\nExec=bar\nTryExec=missing-binary\n",
    )
    write(
      "usr/share/applications/baz.desktop",
      "[Desktop Entry]\nType=Application\nName=Baz\nExec=baz %U\nTryExec=present-binary\nCategories=Network;WebBrowser;\n",
    )
    write("usr/bin/present-binary", "")
    write(
      "root/.local/share/applications/qux.desktop",
      "[Desktop Entry]\nType=Application\nName=Qux\nName[zh_CN]=趣应用\nExec=qux\nComment=Hello\n",
    )
    write(
      "usr/share/applications/nodisplay.desktop",
      "[Desktop Entry]\nType=Application\nName=NoDisplay\nExec=x\nNoDisplay=true\n",
    )
    write(
      "usr/share/applications/sub/entry.desktop",
      "[Desktop Entry]\nType=Application\nName=Sub Entry\nExec=sub-entry\n",
    )

    val scan = DesktopEntryCatalog(parser).scan(temp.root, Locale.SIMPLIFIED_CHINESE)
    val ids = scan.entries.map { it.id }.toSet()
    assertFalse("hidden override must suppress system entry", "foo" in ids)
    assertFalse("missing TryExec must hide entry", "bar" in ids)
    assertFalse("NoDisplay must be filtered by default", "nodisplay" in ids)
    assertTrue("baz" in ids)
    assertTrue("qux" in ids)
    assertTrue("sub-entry" in ids)
    assertEquals("趣应用", scan.entries.first { it.id == "qux" }.name)
    assertEquals(AppCategory.INTERNET, scan.entries.first { it.id == "baz" }.category)

    val withNoDisplay = DesktopEntryCatalog(parser).scan(temp.root, Locale.US, includeNoDisplay = true)
    assertTrue(withNoDisplay.entries.any { it.id == "nodisplay" })
  }
}
