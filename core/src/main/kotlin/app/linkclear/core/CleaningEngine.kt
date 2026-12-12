package app.linkclear.core

class CleaningEngine(private val ruleSet: RuleSet) {
    private companion object {
        /** Max redirection hops followed per URL, to bound cost and prevent loops. */
        const val MAX_REDIRECTS = 5
    }

    private data class CompiledProvider(
        val provider: Provider,
        val urlPattern: Regex,
        val exceptions: List<Regex>,
        val redirects: List<Redirect>,
        val rawRules: List<Regex>,
    )

    /** A compiled redirect: where to look, and how to turn the captures into a destination. */
    private class Redirect(val expression: Regex, val resolve: (List<String?>) -> String?)

    private val compiled: List<CompiledProvider> =
        ruleSet.providers.mapNotNull { p ->
            try {
                CompiledProvider(
                    provider = p,
                    urlPattern = Regex(p.urlPattern, RegexOption.IGNORE_CASE),
                    exceptions = p.exceptions.map { Regex(it, RegexOption.IGNORE_CASE) },
                    redirects = compileRedirects(p),
                    rawRules = p.rawRules.map { Regex(it, RegexOption.IGNORE_CASE) },
                )
            } catch (_: java.util.regex.PatternSyntaxException) {
                null
            }
        }

    fun cleanUrl(url: String): CleanResult {
        return try {
            cleanInternal(url)
        } catch (_: Exception) {
            CleanResult(url, url, emptyList(), wasChanged = false)
        }
    }

    private fun applicable(url: String): List<CompiledProvider> =
        compiled.filter { cp ->
            cp.urlPattern.containsMatchIn(url) &&
                cp.exceptions.none { it.containsMatchIn(url) }
        }

    private fun cleanInternal(url: String): CleanResult {
        var current = url
        var changed = false
        val removed = mutableListOf<RemovedParam>()

        // A provider marked `completeProvider` means the whole URL is a
        // tracking/redirect domain ClearURLs would block outright. We flag it
        // (non-destructively) so callers can warn; the URL is still cleaned and
        // returned. Evaluated on the input URL — the host the user is warned
        // about — before any redirect-following rewrites `current`.
        val blocked = applicable(current).any { it.provider.completeProvider }

        // 1. Follow redirects (bounded by MAX_REDIRECTS to prevent loops).
        // Takes the first destination found across all applicable providers,
        // so the hop chosen is order-dependent on the compiled provider list
        // when more than one provider matches. The bound guarantees
        // termination regardless of ordering.
        var hops = 0
        var target = redirectOnce(current)
        while (target != null && target != current && hops < MAX_REDIRECTS) {
            current = target
            changed = true
            hops++
            target = redirectOnce(current)
        }

        // Split off the fragment before any param stripping/tidying, so a
        // "#fragment" that happens to contain query-like punctuation ('?',
        // '&') is never touched by the param regex or by tidy()'s separator
        // cleanup. It is re-appended verbatim at the end.
        val fragmentIndex = current.indexOf('#')
        val fragment = if (fragmentIndex >= 0) current.substring(fragmentIndex) else null
        if (fragmentIndex >= 0) current = current.substring(0, fragmentIndex)

        // 2. Strip params (rules + referralMarketing) for all applicable providers.
        val provs = applicable(current)
        val paramNames = provs.flatMap { it.provider.rules + it.provider.referralMarketing }.toSet()
        for (name in paramNames) {
            // `name` is itself a regex pattern (ClearURLs rules use patterns like
            // "utm(?:_[a-z_]*)?", not literal param names), so it must not be escaped.
            val re = Regex("""(?:&|[/?#&])(?:(?:$name)=([^&]*))""")
            val matches = re.findAll(current).toList()
            if (matches.isNotEmpty()) {
                for (m in matches) {
                    val fullMatch = m.value.trimStart('&', '/', '?', '#')
                    val key = fullMatch.substringBefore('=')
                    val value = m.groupValues.getOrNull(1).orEmpty()
                    removed += RemovedParam(key, value)
                }
                current = re.replace(current, "")
                changed = true
            }
        }

        // 3. Raw rules.
        for (cp in provs) for (raw in cp.rawRules) {
            val next = raw.replace(current, "")
            if (next != current) {
                current = next
                changed = true
            }
        }

        current = tidy(current)
        if (fragment != null) current += fragment
        return CleanResult(url, current, removed, changed, blocked = blocked)
    }

    /**
     * Compiles a provider's redirects the way the ClearURLs add-on does:
     * `redirectRules` first, in order, skipping entries that don't compile and
     * repeated ids; then `redirections`, skipping any pattern a declared rule
     * already uses (so a declared rule can replace a legacy one) and repeats.
     */
    private fun compileRedirects(p: Provider): List<Redirect> {
        val ids = mutableSetOf<String>()
        val patterns = mutableSetOf<String>()
        val declared =
            p.redirectRules.mapNotNull { rule ->
                val options = if (rule.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                compileOrNull(rule.regex, options)
                    ?.takeIf { rule.id !in ids }
                    ?.let { expression ->
                        ids += rule.id
                        patterns += rule.regex
                        Redirect(expression, rule::resolve)
                    }
            }
        val legacy =
            p.redirections
                .filter { it.isNotEmpty() && patterns.add(it) }
                .mapNotNull { compileOrNull(it, setOf(RegexOption.IGNORE_CASE)) }
                .map { expression ->
                    Redirect(expression) { captures ->
                        captures.firstOrNull()?.takeIf { it.isNotEmpty() }?.let(RedirectDecoder::decodeLegacy)
                    }
                }
        return declared + legacy
    }

    private fun compileOrNull(
        pattern: String,
        options: Set<RegexOption>,
    ): Regex? =
        try {
            Regex(pattern, options)
        } catch (_: java.util.regex.PatternSyntaxException) {
            null
        }

    /** One redirect hop, as the ClearURLs add-on takes it; null if no rule applies. For tests. */
    internal fun redirectOnce(url: String): String? = applicable(url).firstNotNullOfOrNull { redirectTarget(it, url) }

    /** Destination of the provider's first redirect that matches [url] and resolves. */
    private fun redirectTarget(
        cp: CompiledProvider,
        url: String,
    ): String? =
        cp.redirects.firstNotNullOfOrNull { redirect ->
            redirect.expression.find(url)?.let { m -> redirect.resolve(m.groups.drop(1).map { it?.value }) }
        }

    private fun tidy(url: String): String {
        var u = url.replace("?&", "?").replace("&&", "&")
        u = u.trimEnd('?', '&')
        // If the query separator itself was stripped (e.g. removing the first
        // param ate the "?"), the remaining params are left dangling after a
        // bare "&" with no "?" earlier in the same segment. Promote that first
        // stray "&" back to "?" so the URL has a well-formed query string.
        val pathAndQuery = u.substringAfter("://", missingDelimiterValue = u)
        val hostAndRest = if (pathAndQuery === u) null else u.substringBefore("://")
        if (hostAndRest != null && !pathAndQuery.contains('?') && pathAndQuery.contains('&')) {
            val fixedRest = pathAndQuery.replaceFirst('&', '?')
            u = "$hostAndRest://$fixedRest"
        }
        return u
    }
}

fun CleaningEngine.cleanText(text: String): List<CleanResult> = UrlExtractor.extract(text).map { cleanUrl(it) }
