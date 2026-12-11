package app.linkclear.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RuleSourcesTest {
    private fun provider(
        name: String,
        rules: List<String> = emptyList(),
    ) = Provider(
        name = name,
        urlPattern = ".*",
        completeProvider = false,
        rules = rules,
        rawRules = emptyList(),
        referralMarketing = emptyList(),
        exceptions = emptyList(),
        redirections = emptyList(),
    )

    @Test fun `merge keeps providers from every set`() {
        val merged = mergeRuleSets(listOf(RuleSet(listOf(provider("a"))), RuleSet(listOf(provider("b")))))
        assertEquals(listOf("a", "b"), merged.providers.map { it.name })
    }

    @Test fun `merge lets a later set replace a same-named provider`() {
        val merged =
            mergeRuleSets(
                listOf(
                    RuleSet(listOf(provider("a", listOf("old")), provider("b"))),
                    RuleSet(listOf(provider("a", listOf("new")))),
                ),
            )
        assertEquals(listOf("a", "b"), merged.providers.map { it.name })
        assertEquals(listOf("new"), merged.providers.first().rules)
    }

    @Test fun `codec round-trips a source list`() {
        val sources =
            listOf(
                RuleSource("default", "Default", RuleSourceKind.BUNDLED, url = "https://x", urlOverride = "https://y"),
                RuleSource("mine", "Mine", RuleSourceKind.LOCAL, enabled = false),
            )
        assertEquals(sources, RuleSourceCodec.decode(RuleSourceCodec.encode(sources)))
    }

    @Test fun `codec returns null for corrupt input`() {
        assertNull(RuleSourceCodec.decode("{not json"))
    }

    @Test fun `an override replaces the default url`() {
        val source = RuleSource("d", "D", RuleSourceKind.BUNDLED, url = "https://default")
        assertEquals("https://default", source.effectiveUrl)
        assertEquals("https://mine", source.copy(urlOverride = "https://mine").effectiveUrl)
    }

    @Test fun `validation accepts a well-formed ruleset`() {
        val text = """{"providers":{"x":{"urlPattern":"^https?://x\\.com","rules":["foo"]}}}"""
        assertTrue(validateCustomRules(text) is RuleValidation.Valid)
    }

    @Test fun `validation rejects malformed json`() {
        assertTrue(validateCustomRules("not json") is RuleValidation.Invalid)
    }

    @Test fun `validation rejects an empty ruleset`() {
        assertTrue(validateCustomRules("""{"providers":{}}""") is RuleValidation.Invalid)
    }

    @Test fun `validation names the provider with a broken regex`() {
        val text = """{"providers":{"broken":{"urlPattern":".*","rules":["(unclosed"]}}}"""
        val result = validateCustomRules(text)
        assertTrue(result is RuleValidation.Invalid)
        assertTrue((result as RuleValidation.Invalid).reason.contains("broken"))
    }

    @Test fun `validation rejects too many providers`() {
        val text = """{"providers":{"a":{"urlPattern":".*"},"b":{"urlPattern":".*"}}}"""
        assertTrue(validateCustomRules(text, maxProviders = 1) is RuleValidation.Invalid)
    }
}
