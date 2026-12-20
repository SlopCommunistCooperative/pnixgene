package io.indusy55.pnixgene.core.desktop

import java.util.Locale

/** Parses freedesktop.org Desktop Entry files (`[Desktop Entry]` group). */
class DesktopEntryParser {
  fun parse(
    text: String,
    id: String,
    sourcePath: String,
    preferredLocales: List<String> = localesFor(Locale.getDefault()),
  ): DesktopEntry? {
    val values = readDesktopEntryGroup(text)
    val type = values["Type"]?.trim() ?: return null
    if (type != "Application") return null
    if (parseBoolean(values["Hidden"])) return null

    val name = localized(values, "Name", preferredLocales)?.takeIf { it.isNotBlank() } ?: return null
    val exec = values["Exec"]?.takeIf { it.isNotBlank() } ?: return null
    val comment = localized(values, "Comment", preferredLocales)?.takeIf { it.isNotBlank() }
    val icon = values["Icon"]?.trim()?.takeIf { it.isNotEmpty() }
    val categories =
      values["Categories"]?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
    return DesktopEntry(
      id = id,
      sourcePath = sourcePath,
      name = name.trim(),
      comment = comment?.trim(),
      exec = exec.trim(),
      icon = icon,
      categories = categories,
      terminal = parseBoolean(values["Terminal"]),
      noDisplay = parseBoolean(values["NoDisplay"]),
      tryExec = values["TryExec"]?.trim()?.takeIf { it.isNotEmpty() },
      startupWmClass = values["StartupWMClass"]?.trim()?.takeIf { it.isNotEmpty() },
      path = values["Path"]?.trim()?.takeIf { it.isNotEmpty() },
    )
  }

  private fun readDesktopEntryGroup(text: String): Map<String, String> {
    val values = linkedMapOf<String, String>()
    var inDesktopEntry = false
    for (rawLine in text.lineSequence()) {
      val line = rawLine.trimEnd('\r')
      val trimmed = line.trim()
      if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
      if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
        inDesktopEntry = trimmed == "[Desktop Entry]"
        continue
      }
      if (!inDesktopEntry) continue
      val separator = line.indexOf('=')
      if (separator <= 0) continue
      val key = line.substring(0, separator).trim()
      val rawValue = line.substring(separator + 1).trim()
      if (key.isEmpty()) continue
      values[key] = unescapeString(rawValue)
    }
    return values
  }

  private fun localized(values: Map<String, String>, baseKey: String, locales: List<String>): String? {
    for (locale in locales) {
      values["$baseKey[$locale]"]?.let { return it }
      val normalized = locale.replace('-', '_')
      val match =
        values.entries.firstOrNull { (key, _) ->
          if (!key.startsWith("$baseKey[") || !key.endsWith("]")) return@firstOrNull false
          key
            .substring(baseKey.length + 1, key.length - 1)
            .replace('-', '_')
            .equals(normalized, ignoreCase = true)
        }
      if (match != null) return match.value
    }
    return values[baseKey]
  }

  private fun parseBoolean(raw: String?): Boolean = raw?.trim()?.equals("true", ignoreCase = true) == true

  companion object {
    fun localesFor(locale: Locale): List<String> {
      val tags = mutableListOf<String>()
      val language = locale.language
      if (language.isNotEmpty() && language != "und") {
        if (locale.country.isNotEmpty()) tags.add("${language}_${locale.country}")
        if (locale.script.isNotEmpty()) tags.add("${language}_${locale.script}")
        tags.add(language)
      }
      return tags.distinct()
    }

    /** Unescapes Desktop Entry string values: `\s`, `\n`, `\t`, `\r`, `\\` and escapes of reserved chars. */
    fun unescapeString(value: String): String {
      if ('\\' !in value) return value
      val out = StringBuilder(value.length)
      var index = 0
      while (index < value.length) {
        val c = value[index]
        if (c != '\\' || index + 1 >= value.length) {
          out.append(c)
          index++
          continue
        }
        val next = value[index + 1]
        when (next) {
          's' -> out.append(' ')
          'n' -> out.append('\n')
          't' -> out.append('\t')
          'r' -> out.append('\r')
          '\\' -> out.append('\\')
          ';' -> out.append(';')
          else -> out.append(next)
        }
        index += 2
      }
      return out.toString()
    }
  }
}
