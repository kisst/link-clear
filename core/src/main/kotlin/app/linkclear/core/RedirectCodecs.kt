package app.linkclear.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Base64

/**
 * The encodings redirect rules can undo or apply, with the exact JavaScript
 * semantics the ClearURLs add-on uses (`decodeURIComponent`,
 * `encodeURIComponent`, strict `atob`). Decoders return null on bad input.
 */
internal object RedirectCodecs {
    private val BASE64_ALPHABET = Regex("^[a-z\\d+/]+={0,2}$", RegexOption.IGNORE_CASE)
    private val BASE64URL_ALPHABET = Regex("^[a-z\\d_-]+={0,2}$", RegexOption.IGNORE_CASE)
    private const val URI_UNRESERVED = "-_.!~*'()"
    private const val HEX = "0123456789ABCDEF"

    /**
     * `decodeURIComponent`: decodes %XX escapes as UTF-8 and fails on a
     * malformed escape or invalid UTF-8. A literal '+' stays '+'.
     */
    fun decodePercent(value: String): String? {
        if ('%' !in value) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            if (value[i] != '%') {
                out.append(value[i++])
                continue
            }
            val bytes = ByteArrayOutputStream()
            while (i < value.length && value[i] == '%') {
                val byte = hexByte(value, i + 1) ?: return null
                bytes.write(byte)
                i += 3
            }
            out.append(strictUtf8(bytes.toByteArray()) ?: return null)
        }
        return out.toString()
    }

    private fun hexByte(
        value: String,
        at: Int,
    ): Int? {
        if (at + 1 >= value.length) return null
        val hi = Character.digit(value[at], 16)
        val lo = Character.digit(value[at + 1], 16)
        return if (hi < 0 || lo < 0) null else hi * 16 + lo
    }

    /** application/x-www-form-urlencoded: '+' is a space. */
    fun formDecode(value: String): String? = decodePercent(value.replace('+', ' '))

    /** `encodeURIComponent`. */
    fun urlEncode(value: String): String {
        val out = StringBuilder(value.length)
        for (b in value.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xff).toChar()
            if (c.isAsciiLetterOrDigit() || c in URI_UNRESERVED) {
                out.append(c)
            } else {
                out.append('%').append(HEX[c.code shr 4]).append(HEX[c.code and 0xf])
            }
        }
        return out.toString()
    }

    private fun Char.isAsciiLetterOrDigit() = this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9'

    fun base64Encode(value: String): String = Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

    /**
     * Strict base64 (or base64url) to UTF-8: the alphabet must match, the input
     * must be canonical (padding and unused bits), and base64url may omit the
     * padding. A byte order mark is kept, as the add-on does.
     */
    fun base64Decode(
        value: String,
        urlSafe: Boolean,
    ): String? {
        if (value.isEmpty()) return ""
        val alphabet = if (urlSafe) BASE64URL_ALPHABET else BASE64_ALPHABET
        if (!alphabet.matches(value)) return null
        val input = if (urlSafe) value.replace('-', '+').replace('_', '/') else value
        val bytes =
            try {
                Base64.getDecoder().decode(input)
            } catch (_: IllegalArgumentException) {
                return null
            }
        val canonical = Base64.getEncoder().encodeToString(bytes)
        val isCanonical = input == canonical || (urlSafe && input == canonical.trimEnd('='))
        return if (isCanonical) strictUtf8(bytes) else null
    }

    private fun strictUtf8(bytes: ByteArray): String? =
        try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
}
