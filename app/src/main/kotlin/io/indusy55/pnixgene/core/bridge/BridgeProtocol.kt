package io.indusy55.pnixgene.core.bridge

import java.nio.charset.StandardCharsets
import java.util.Base64

enum class BridgeOp(val wireName: String, val argCount: Int) {
  PING("PING", 0),
  OPEN("OPEN", 1),
  NOTIFY("NOTIFY", 2),
  CLIPBOARD_GET("CLIPBOARD_GET", 0),
  CLIPBOARD_SET("CLIPBOARD_SET", 1);

  companion object {
    fun fromWire(value: String): BridgeOp? = entries.firstOrNull { it.wireName == value }
  }
}

data class BridgeRequest(
  val op: BridgeOp,
  val token: String,
  val args: List<String>,
)

enum class BridgeErrorCode(val wireName: String) {
  UNAUTHORIZED("UNAUTHORIZED"),
  INVALID("INVALID"),
  UNAVAILABLE("UNAVAILABLE"),
  DENIED("DENIED"),
  UNSUPPORTED("UNSUPPORTED"),
  IO("IO"),
  INTERNAL("INTERNAL");

  companion object {
    fun fromWire(value: String): BridgeErrorCode? = entries.firstOrNull { it.wireName == value }
  }
}

data class BridgeResponse(
  val ok: Boolean,
  val payload: String? = null,
  val errorCode: BridgeErrorCode? = null,
  val errorDetail: String? = null,
) {
  companion object {
    fun ok(payload: String? = null) = BridgeResponse(ok = true, payload = payload)

    fun error(code: BridgeErrorCode, detail: String? = null) =
      BridgeResponse(ok = false, errorCode = code, errorDetail = detail)
  }
}

data class BridgeActionResult(
  val ok: Boolean,
  val payload: String? = null,
  val errorCode: BridgeErrorCode? = null,
  val errorDetail: String? = null,
) {
  fun toResponse(): BridgeResponse =
    if (ok) BridgeResponse.ok(payload) else BridgeResponse.error(errorCode ?: BridgeErrorCode.INTERNAL, errorDetail)

  companion object {
    fun ok(payload: String? = null) = BridgeActionResult(ok = true, payload = payload)

    fun error(code: BridgeErrorCode, detail: String? = null) =
      BridgeActionResult(ok = false, errorCode = code, errorDetail = detail)
  }
}

/** Callbacks implemented by the Android host that receives guest XDG bridge requests. */
interface BridgeActions {
  fun openUri(uri: String): BridgeActionResult

  fun notify(title: String, body: String): BridgeActionResult

  fun clipboardGet(): BridgeActionResult

  fun clipboardSet(text: String): BridgeActionResult

  fun ping(): BridgeActionResult = BridgeActionResult.ok()
}

/**
 * Line protocol for the loopback XDG control bridge:
 * request  = `OP<TAB>TOKEN[<TAB>BASE64_ARG]...`
 * response = `OK[<TAB>BASE64_PAYLOAD]` or `ERR<TAB>CODE[<TAB>BASE64_DETAIL]`
 */
object BridgeProtocol {
  const val CONTROL_PORT = 47615
  const val AUDIO_PLAY_PORT = 47616
  const val AUDIO_MIC_PORT = 47617
  const val VIDEO_DECODE_PORT = 47619
  const val MAX_LINE_CHARS = 64 * 1024
  const val TOKEN_FILE_IN_GUEST = "/etc/pnix/bridge.token"

  private val encoder: Base64.Encoder = Base64.getEncoder()
  private val decoder: Base64.Decoder = Base64.getDecoder()

  fun encodeRequest(op: BridgeOp, token: String, args: List<String>): String {
    require(args.size == op.argCount) { "${op.wireName} expects ${op.argCount} argument(s)" }
    require(token.isNotBlank() && '\t' !in token && '\n' !in token && '\r' !in token) {
      "bridge token must be a single non-empty line"
    }
    return buildString {
      append(op.wireName).append('\t').append(token)
      for (arg in args) {
        append('\t').append(encode(arg))
      }
    }
  }

  fun decodeRequest(line: String): BridgeRequest? {
    val trimmed = line.trimEnd('\r', '\n')
    if (trimmed.isEmpty() || trimmed.length > MAX_LINE_CHARS) return null
    val parts = trimmed.split('\t')
    if (parts.size < 2) return null
    val op = BridgeOp.fromWire(parts[0]) ?: return null
    val token = parts[1]
    if (token.isBlank() || parts.size - 2 != op.argCount) return null
    val args = ArrayList<String>(op.argCount)
    for (index in 2 until parts.size) {
      val decoded = decode(parts[index]) ?: return null
      args.add(decoded)
    }
    return BridgeRequest(op = op, token = token, args = args)
  }

  fun encodeResponse(response: BridgeResponse): String {
    return if (response.ok) {
      val payload = response.payload
      if (payload == null) "OK" else "OK\t${encode(payload)}"
    } else {
      val code = (response.errorCode ?: BridgeErrorCode.INTERNAL).wireName
      val detail = response.errorDetail
      if (detail == null) "ERR\t$code" else "ERR\t$code\t${encode(detail)}"
    }
  }

  fun decodeResponse(line: String): BridgeResponse? {
    val trimmed = line.trimEnd('\r', '\n')
    if (trimmed.isEmpty() || trimmed.length > MAX_LINE_CHARS) return null
    val parts = trimmed.split('\t')
    return when (parts[0]) {
      "OK" -> {
        if (parts.size == 1) BridgeResponse.ok()
        else if (parts.size == 2) decode(parts[1])?.let { BridgeResponse.ok(it) } ?: BridgeResponse(ok = false, errorCode = BridgeErrorCode.INVALID)
        else BridgeResponse(ok = false, errorCode = BridgeErrorCode.INVALID)
      }
      "ERR" -> {
        if (parts.size < 2) return null
        val code = BridgeErrorCode.fromWire(parts[1]) ?: BridgeErrorCode.INTERNAL
        val detail = parts.getOrNull(2)?.let { decode(it) }
        BridgeResponse(ok = false, errorCode = code, errorDetail = detail)
      }
      else -> null
    }
  }

  private fun encode(value: String): String =
    encoder.encodeToString(value.toByteArray(StandardCharsets.UTF_8))

  private fun decode(value: String): String? =
    runCatching { String(decoder.decode(value), StandardCharsets.UTF_8) }.getOrNull()
}
