package app.linkclear.core

/**
 * A declared redirect (`redirectRules` entry), the ClearURLs format's explicit
 * alternative to a `redirections` pattern:
 *
 * ```json
 * {
 *   "id": "bing-click",
 *   "match": { "regex": "^https?://www\\.bing\\.com/ck/a\\?(?:[^#]*?&)?u=a1([A-Za-z0-9_-]+)" },
 *   "preprocessors": [{ "type": "base64UrlDecode", "inputs": [1] }],
 *   "replacePattern": "§1§",
 *   "defaultScheme": "https"
 * }
 * ```
 *
 * [regex] is matched case-sensitively unless `caseSensitive` is false. Each
 * preprocessor transforms the listed capture groups (1-based, or all of them),
 * in order; [replacePattern] then builds the destination from `§n§`
 * placeholders. The result must be an http(s) URL, or a host path when
 * [defaultScheme] says which scheme to add. Read with [RedirectRuleReader].
 */
data class RedirectRule(
    val id: String,
    val regex: String,
    val caseSensitive: Boolean = true,
    val preprocessors: List<Preprocessor> = emptyList(),
    val replacePattern: String = "§1§",
    val defaultScheme: String? = null,
) {
    /** [inputs] are 1-based capture numbers; null means every capture. */
    data class Preprocessor(val type: Operation, val inputs: List<Int>?)

    enum class Operation(val jsonName: String) {
        URL_DECODE("urlDecode"),
        FORM_DECODE("formDecode"),
        BASE64_DECODE("base64Decode"),
        BASE64_URL_DECODE("base64UrlDecode"),
        URL_ENCODE("urlEncode"),
        BASE64_ENCODE("base64Encode"),
        ;

        internal fun apply(value: String): String? =
            when (this) {
                URL_DECODE -> RedirectCodecs.decodePercent(value)
                FORM_DECODE -> RedirectCodecs.formDecode(value)
                BASE64_DECODE -> RedirectCodecs.base64Decode(value, urlSafe = false)
                BASE64_URL_DECODE -> RedirectCodecs.base64Decode(value, urlSafe = true)
                URL_ENCODE -> RedirectCodecs.urlEncode(value)
                BASE64_ENCODE -> RedirectCodecs.base64Encode(value)
            }

        companion object {
            fun fromJson(name: String): Operation? = entries.firstOrNull { it.jsonName == name }
        }
    }

    /** Capture numbers (1-based) used by the template. */
    internal val templateCaptures: Set<Int>
        get() = PLACEHOLDER.findAll(replacePattern).map { it.groupValues[1].toInt() }.toSet()

    /** Capture numbers (1-based) the template and preprocessors refer to. */
    internal val referencedCaptures: Set<Int>
        get() = templateCaptures + preprocessors.flatMap { it.inputs.orEmpty() }

    /**
     * Destination for a match, given its capture groups (null = group did not
     * take part), or null when the rule doesn't produce a valid one.
     */
    internal fun resolve(captures: List<String?>): String? {
        if (captures.any { it != null && !isSafeCapture(it) }) return null
        val processed = captures.toMutableList()
        if (!preprocessors.all { applyStep(it, processed) }) return null
        val target = render(processed) ?: return null
        return RedirectDecoder.validateDeclaredTarget(target, defaultScheme)
    }

    private fun applyStep(
        step: Preprocessor,
        captures: MutableList<String?>,
    ): Boolean {
        val indexes = step.inputs?.map { it - 1 } ?: captures.indices.toList()
        return indexes.all { index ->
            if (index >= captures.size) return@all false
            val capture = captures[index] ?: return@all true
            val transformed = step.type.apply(capture)?.takeIf { isSafeCapture(it) } ?: return@all false
            captures[index] = transformed
            true
        }
    }

    /** Fills the `§n§` placeholders; null if one refers to a group that didn't take part. */
    private fun render(captures: List<String?>): String? {
        val out = StringBuilder()
        var cursor = 0
        for (m in PLACEHOLDER.findAll(replacePattern)) {
            out.append(replacePattern, cursor, m.range.first)
            out.append(captures.getOrNull(m.groupValues[1].toInt() - 1) ?: return null)
            cursor = m.range.last + 1
        }
        return out.append(replacePattern, cursor, replacePattern.length).toString()
    }

    private fun isSafeCapture(value: String) = value.isEmpty() || RedirectDecoder.isValidInput(value)

    internal companion object {
        val PLACEHOLDER = Regex("§(\\d+)§")
    }
}
