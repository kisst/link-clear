package app.linkclear.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Port of the ClearURLs add-on's redirect target checks
 * (`core_js/utils/decodeRedirectTarget.js`, vendored in the rules repo as
 * `build_tools/vendor/decodeRedirectTarget.js`), so a rule resolves to the same
 * destination here as in the browser.
 *
 * Every function returns null for an unusable value; the caller then tries
 * the next redirect rule. A destination is only ever an http(s) URL with a
 * host and without raw control characters.
 */
internal object RedirectDecoder {
    private val RAW_CONTROLS = Regex("[\\u0000-\\u001f\\u007f-\\u009f]")
    private val HTTP_PREFIX = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val SCHEME_PREFIX = Regex("^[a-z][a-z\\d+.-]*:", RegexOption.IGNORE_CASE)
    private val BARE_HOST_WITH_PORT = Regex("^(?:[^:]+\\.[^:]*|localhost):\\d+$", RegexOption.IGNORE_CASE)
    private val COMPONENT_BOUNDARY = Regex("[/\\\\?#]")
    private val NETWORK_SCHEME = Regex("^[a-z][a-z\\d+.-]*:[/\\\\]{2}", RegexOption.IGNORE_CASE)
    private val KNOWN_SCHEME =
        Regex("^(?:https?|about|blob|data|file|ftp|geo|javascript|mailto|sms|tel|urn|ws|wss):", RegexOption.IGNORE_CASE)
    private val INCOMPLETE_HTTP_TARGET = Regex("^https?(?:-[^/?#\\\\]*)?$", RegexOption.IGNORE_CASE)
    private val ENCODED_BARE_QUERY_WITH_FF =
        Regex(
            "^(https?://[^%/?#\\\\]+)%3F([a-z\\d_.~-]+%FF)%26([a-z\\d_.~-]+)%3D([a-z\\d_.~-]+)$",
            RegexOption.IGNORE_CASE,
        )

    /** Non-empty, no raw control characters, no unpaired UTF-16 surrogates. */
    fun isValidInput(value: String): Boolean =
        value.isNotEmpty() && !RAW_CONTROLS.containsMatchIn(value) && !hasUnpairedSurrogate(value)

    private fun hasUnpairedSurrogate(value: String): Boolean =
        value.indices.any { i ->
            val c = value[i]
            when {
                Character.isHighSurrogate(c) -> i + 1 >= value.length || !Character.isLowSurrogate(value[i + 1])
                Character.isLowSurrogate(c) -> i == 0 || !Character.isHighSurrogate(value[i - 1])
                else -> false
            }
        }

    /** An http(s) URL that parses (WHATWG-style, via OkHttp) with a host; anything else is null. */
    private fun parsedHost(value: String): String? = value.toHttpUrlOrNull()?.host?.takeIf { it.isNotEmpty() }

    /** Target of a declared rule: an http(s) URL, or a host path completed with [defaultScheme]. */
    fun validateDeclaredTarget(
        value: String,
        defaultScheme: String?,
    ): String? =
        when {
            !isValidInput(value) -> null
            HTTP_PREFIX.containsMatchIn(value) -> value.takeIf { parsedHost(it) != null }
            else -> defaultScheme?.let { completeMissingScheme(value, it) }
        }

    private fun completeMissingScheme(
        value: String,
        scheme: String,
    ): String? {
        val networkPath = value.startsWith("//")
        val authority = (if (networkPath) value.substring(2) else value).split(COMPONENT_BOUNDARY, limit = 2).first()
        if (authority.isEmpty() || (!networkPath && !isBareAuthority(value, authority))) return null
        val target = if (networkPath) "$scheme:$value" else "$scheme://$value"
        val host = parsedHost(target) ?: return null
        return target.takeUnless { host.all { it == '.' } }
    }

    /** A host (with an optional port) rather than userinfo or another scheme. */
    private fun isBareAuthority(
        value: String,
        authority: String,
    ): Boolean {
        if ('@' in authority) return false
        return !SCHEME_PREFIX.containsMatchIn(value) || BARE_HOST_WITH_PORT.matches(authority)
    }

    /**
     * Legacy `redirections` capture: percent-decoded until stable, then accepted
     * if it is an http(s) URL or a scheme-less host path (completed with http).
     */
    fun decodeLegacy(capture: String): String? {
        var value = capture
        while (isValidInput(value) && !INCOMPLETE_HTTP_TARGET.matches(value)) {
            val decoded = RedirectCodecs.decodePercent(value) ?: return repairOpaqueQuery(value)
            if (decoded == value) return validateLegacyTarget(value)
            value = decoded
        }
        return null
    }

    /** The add-on's one retained exception: a bare query field with an opaque %FF byte. */
    private fun repairOpaqueQuery(value: String): String? {
        val repaired = value.replace(ENCODED_BARE_QUERY_WITH_FF, "$1?$2&$3=$4")
        return if (repaired != value) validateLegacyTarget(repaired) else null
    }

    private fun validateLegacyTarget(value: String): String? {
        if (HTTP_PREFIX.containsMatchIn(value)) return value.takeIf { parsedHost(it) != null }
        if (NETWORK_SCHEME.containsMatchIn(value) || KNOWN_SCHEME.containsMatchIn(value)) return null
        val networkPath = value.startsWith("//")
        if (!networkPath && (value.startsWith("/") || value.startsWith("\\"))) return null
        val target = (if (networkPath) "http:" else "http://") + value
        return target.takeIf { parsedHost(it) != null }
    }
}
