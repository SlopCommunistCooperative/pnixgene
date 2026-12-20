package io.indusy55.pnixgene.core.desktop

enum class AppCategory {
  INTERNET,
  MEDIA_GRAPHICS,
  SYSTEM,
  UTILITIES,
  OTHER;

  companion object {
    private val internet =
      setOf(
        "Network",
        "WebBrowser",
        "Chat",
        "Email",
        "FileTransfer",
        "P2P",
        "InstantMessaging",
        "IRCClient",
        "Feed",
        "RemoteAccess",
        "Telephony",
        "VideoConference",
      )
    private val mediaGraphics =
      setOf(
        "AudioVideo",
        "Audio",
        "Video",
        "Graphics",
        "2DGraphics",
        "3DGraphics",
        "VectorGraphics",
        "RasterGraphics",
        "Photography",
        "Player",
        "Recorder",
        "TV",
        "AudioVideoEditing",
        "Mixer",
        "Sequencer",
        "Midi",
        "Tuner",
      )
    private val system =
      setOf(
        "System",
        "Settings",
        "TerminalEmulator",
        "FileTools",
        "FileManager",
        "Monitor",
        "Security",
        "PackageManager",
        "Accessibility",
        "HardwareSettings",
      )
    private val utilities =
      setOf(
        "Utility",
        "Development",
        "IDE",
        "TextEditor",
        "Archiving",
        "Compression",
        "Calculator",
        "Clock",
        "Office",
        "Spreadsheet",
        "WordProcessor",
        "Presentation",
        "Finance",
        "Science",
        "Math",
        "Education",
      )

    fun from(categories: List<String>): AppCategory {
      val lowered = categories.map { it.lowercase() }.toSet()
      fun hasAny(group: Set<String>) = group.any { it.lowercase() in lowered }
      return when {
        hasAny(internet) -> INTERNET
        hasAny(mediaGraphics) -> MEDIA_GRAPHICS
        hasAny(system) -> SYSTEM
        hasAny(utilities) -> UTILITIES
        else -> OTHER
      }
    }
  }
}

data class DesktopEntry(
  val id: String,
  val sourcePath: String,
  val name: String,
  val comment: String?,
  val exec: String,
  val icon: String?,
  val categories: List<String>,
  val terminal: Boolean,
  val noDisplay: Boolean,
  val tryExec: String?,
  val startupWmClass: String?,
  val path: String?,
) {
  val category: AppCategory = AppCategory.from(categories)
}

sealed interface ExecParseResult {
  data class Success(val argv: List<String>) : ExecParseResult

  data class Failure(val reason: String) : ExecParseResult
}

/**
 * Implements the freedesktop.org Exec key quoting rules plus Desktop Entry field code expansion.
 * Only double quotes are special according to the spec, but single quotes are honored as well
 * because many real-world desktop entries rely on them through a shell-like spelling.
 */
object DesktopExec {
  fun expand(
    execLine: String,
    entryName: String,
    entryIcon: String?,
    entryPath: String,
    fileArgs: List<String> = emptyList(),
  ): ExecParseResult {
    val tokens = tokenize(execLine) ?: return ExecParseResult.Failure("unterminated quote or escape")
    val argv = mutableListOf<String>()
    for (token in tokens) {
      when (token) {
        "%f", "%u" -> fileArgs.firstOrNull()?.let { argv.add(it) }
        "%F", "%U" -> argv.addAll(fileArgs)
        "%i" -> if (!entryIcon.isNullOrEmpty()) {
          argv.add("--icon")
          argv.add(entryIcon)
        }
        "%c" -> argv.add(entryName)
        "%k" -> argv.add(entryPath)
        "%d", "%D", "%n", "%N", "%v", "%m" -> Unit
        else -> {
          val expanded = expandToken(token, entryName, entryIcon, entryPath, fileArgs)
          if (expanded != null) argv.add(expanded)
        }
      }
    }
    return if (argv.isEmpty()) {
      ExecParseResult.Failure("Exec expands to an empty command")
    } else {
      ExecParseResult.Success(argv)
    }
  }

  fun tokenize(execLine: String): List<String>? {
    val tokens = mutableListOf<String>()
    val current = StringBuilder()
    var inToken = false
    var quote: Char? = null
    var index = 0
    while (index < execLine.length) {
      val c = execLine[index]
      when {
        quote == '\'' -> {
          if (c == '\'') quote = null else current.append(c)
        }
        quote == '"' -> {
          when (c) {
            '"' -> quote = null
            '\\' -> {
              if (index + 1 >= execLine.length) return null
              val next = execLine[index + 1]
              if (next == '"' || next == '`' || next == '$' || next == '\\') {
                current.append(next)
                index++
              } else {
                current.append('\\')
              }
            }
            else -> current.append(c)
          }
        }
        c == '\'' -> {
          quote = '\''
          inToken = true
        }
        c == '"' -> {
          quote = '"'
          inToken = true
        }
        c == '\\' -> {
          if (index + 1 >= execLine.length) return null
          current.append(execLine[index + 1])
          index++
          inToken = true
        }
        c.isWhitespace() -> {
          if (inToken) {
            tokens.add(current.toString())
            current.setLength(0)
            inToken = false
          }
        }
        else -> {
          current.append(c)
          inToken = true
        }
      }
      index++
    }
    if (quote != null) return null
    if (inToken) tokens.add(current.toString())
    return tokens
  }

  private fun expandToken(
    token: String,
    entryName: String,
    entryIcon: String?,
    entryPath: String,
    fileArgs: List<String>,
  ): String? {
    if (token.isEmpty()) return ""
    val out = StringBuilder()
    var removedCode = false
    var index = 0
    while (index < token.length) {
      val c = token[index]
      if (c != '%' || index + 1 >= token.length) {
        out.append(c)
        index++
        continue
      }
      val code = token[index + 1]
      index += 2
      when (code) {
        '%' -> out.append('%')
        'f', 'u' -> {
          val file = fileArgs.firstOrNull()
          if (file != null) out.append(file) else removedCode = true
        }
        'F', 'U' -> {
          if (fileArgs.isNotEmpty()) out.append(fileArgs.joinToString(" ")) else removedCode = true
        }
        'i' -> {
          if (!entryIcon.isNullOrEmpty()) out.append(entryIcon) else removedCode = true
        }
        'c' -> out.append(entryName)
        'k' -> out.append(entryPath)
        'd', 'D', 'n', 'N', 'v', 'm' -> removedCode = true
        else -> {
          out.append('%')
          out.append(code)
        }
      }
    }
    val value = out.toString()
    return if (value.isEmpty() && removedCode) null else value
  }
}
