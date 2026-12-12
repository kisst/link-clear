package app.linkclear.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Where a ruleset comes from. Every kind uses the ClearURLs `data.min.json` format.
 *
 * - [BUNDLED]: shipped inside the APK as a classpath resource ([RuleSource.resource]).
 *   May also carry a [RuleSource.url] to refresh from; the downloaded copy then
 *   takes precedence over the bundled one.
 * - [REMOTE]: a user-added https URL. Nothing is available until the first
 *   successful download.
 * - [LOCAL]: rules the user pasted into the app. Never touches the network.
 */
enum class RuleSourceKind { BUNDLED, REMOTE, LOCAL }

@Serializable
data class RuleSource(
    val id: String,
    val name: String,
    val kind: RuleSourceKind,
    val enabled: Boolean = true,
    val url: String? = null,
    val resource: String? = null,
    /** User-chosen location replacing [url] (built-in sources only); null means the default. */
    val urlOverride: String? = null,
    /** Why the last refresh failed; cleared by the next successful one. */
    val lastError: String? = null,
    /** When rules were last downloaded, epoch millis; null if never. */
    val updatedAt: Long? = null,
) {
    /** The URL actually downloaded from, if any. */
    val effectiveUrl: String? get() = urlOverride ?: url
}

/**
 * Persists the source list as JSON. Decoding is lenient: a corrupt or
 * unreadable list yields `null` so callers fall back to their defaults rather
 * than crashing the app over a settings file.
 */
object RuleSourceCodec {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    private val serializer = ListSerializer(RuleSource.serializer())

    fun encode(sources: List<RuleSource>): String = json.encodeToString(serializer, sources)

    fun decode(text: String): List<RuleSource>? = runCatching { json.decodeFromString(serializer, text) }.getOrNull()
}

/**
 * Combines rulesets in order. Providers with distinct names are all kept; when a
 * later ruleset defines a provider with the same name as an earlier one, the
 * later definition replaces it. That lets an extension fix a broken provider of
 * the default ruleset by redefining it under the same key.
 */
fun mergeRuleSets(sets: List<RuleSet>): RuleSet {
    val byName = LinkedHashMap<String, Provider>()
    for (set in sets) for (p in set.providers) byName[p.name] = p
    return RuleSet(byName.values.toList())
}

sealed interface RuleValidation {
    data class Valid(val ruleSet: RuleSet) : RuleValidation

    data class Invalid(val reason: String) : RuleValidation
}

/**
 * Checks an extension ruleset (pasted locally or downloaded from a user-added
 * URL) before it is stored. Stricter than the engine, which silently skips a
 * provider whose regex does not compile: here the user is told which provider
 * is broken, so a typo in pasted rules is not silently ignored.
 */
fun validateCustomRules(
    text: String,
    maxProviders: Int = 5000,
): RuleValidation {
    val ruleSet =
        try {
            RuleLoader.parse(text)
        } catch (e: Exception) {
            return RuleValidation.Invalid("Not a valid ClearURLs-format ruleset: ${e.message?.lineSequence()?.first()}")
        }
    if (ruleSet.providers.isEmpty()) return RuleValidation.Invalid("Ruleset has no providers")
    if (ruleSet.providers.size > maxProviders) {
        return RuleValidation.Invalid("Ruleset has too many providers (${ruleSet.providers.size})")
    }
    ruleSet.providers.firstNotNullOfOrNull { providerProblem(it) }?.let { return RuleValidation.Invalid(it) }
    return RuleValidation.Valid(ruleSet)
}

/** What is wrong with one provider of a user's rules, or null. */
private fun providerProblem(p: Provider): String? {
    p.problems.firstOrNull()?.let { return "Provider \"${p.name}\": $it" }
    val patterns = listOf(p.urlPattern) + p.rules + p.rawRules + p.referralMarketing + p.exceptions + p.redirections
    patterns.firstOrNull { !compiles(it) }?.let { return "Provider \"${p.name}\" has an invalid pattern: $it" }
    return redirectRuleProblem(p.redirectRules)?.let { "Provider \"${p.name}\": $it" }
}

private fun compiles(pattern: String): Boolean =
    try {
        Regex(pattern)
        true
    } catch (_: java.util.regex.PatternSyntaxException) {
        false
    }

/**
 * The checks the rules repo's CI runs on `redirectRules` (checkRedirectRules.cjs):
 * the regex compiles, ids are unique, every referenced capture exists, and a
 * template without placeholders is itself a valid destination.
 */
private fun redirectRuleProblem(rules: List<RedirectRule>): String? {
    val ids = mutableSetOf<String>()
    for (rule in rules) {
        if (!ids.add(rule.id)) return "redirect rule \"${rule.id}\" is defined twice"
        val captures =
            try {
                java.util.regex.Pattern.compile(rule.regex).matcher("").groupCount()
            } catch (_: java.util.regex.PatternSyntaxException) {
                return "redirect rule \"${rule.id}\" has an invalid regex: ${rule.regex}"
            }
        rule.referencedCaptures.firstOrNull { it > captures }?.let {
            return "redirect rule \"${rule.id}\" refers to capture $it, but its regex has $captures"
        }
        if (rule.templateCaptures.isEmpty() && rule.resolve(List(captures) { null }) == null) {
            return "redirect rule \"${rule.id}\" doesn't produce a valid http(s) link"
        }
    }
    return null
}
