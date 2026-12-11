package app.linkclear.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
internal data class RawProvider(
    val urlPattern: String,
    val completeProvider: Boolean = false,
    val rules: List<String> = emptyList(),
    val rawRules: List<String> = emptyList(),
    val referralMarketing: List<String> = emptyList(),
    val exceptions: List<String> = emptyList(),
    val redirections: List<String> = emptyList(),
    val redirectRules: List<JsonElement> = emptyList(),
)

@Serializable
internal data class RawRuleFile(
    val providers: Map<String, RawProvider>,
)

data class Provider(
    val name: String,
    val urlPattern: String,
    val completeProvider: Boolean,
    val rules: List<String>,
    val rawRules: List<String>,
    val referralMarketing: List<String>,
    val exceptions: List<String>,
    val redirections: List<String>,
    /** Declared redirects, tried before [redirections]. */
    val redirectRules: List<RedirectRule> = emptyList(),
    /**
     * Why some `redirectRules` entries were left out. The engine skips such
     * entries, as the ClearURLs add-on does, so a ruleset written for a newer
     * format still loads; validation of user rules reports them.
     */
    val problems: List<String> = emptyList(),
)

data class RuleSet(val providers: List<Provider>)
