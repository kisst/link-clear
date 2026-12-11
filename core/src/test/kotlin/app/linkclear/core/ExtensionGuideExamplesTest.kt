package app.linkclear.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The rulesets in docs/rule-extensions.md are meant to be pasted into the app,
 * so each must pass the app's validation, and the redirect examples must clean
 * the way the guide says.
 */
class ExtensionGuideExamplesTest {
    private val guide = File("../docs/rule-extensions.md").readText()
    private val rulesets =
        Regex("```json\\n(\\{\\n  \"providers\".*?)\\n```", RegexOption.DOT_MATCHES_ALL)
            .findAll(guide).map { it.groupValues[1] }.toList()

    private fun engineWith(extension: String): CleaningEngine {
        val valid = validateCustomRules(extension)
        assertInstanceOf(RuleValidation.Valid::class.java, valid, extension)
        return CleaningEngine(mergeRuleSets(listOf(BundledRules.load(), (valid as RuleValidation.Valid).ruleSet)))
    }

    @Test fun `every complete ruleset in the guide is valid`() {
        assertTrue(rulesets.size >= 4, "found ${rulesets.size}")
        rulesets.forEach { engineWith(it) }
    }

    @Test fun `redirect examples clean as documented`() {
        val (percent, base64) = rulesets.filter { "wrap.example" in it }
        assertEquals(
            "https://shop.example/a",
            engineWith(
                percent,
            ).cleanUrl("https://wrap.example/go?to=https%3A%2F%2Fshop.example%2Fa%3Futm_source%3Dnl&sig=1").cleaned,
        )
        val encoded =
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                "https://shop.example/b?fbclid=1".toByteArray(),
            )
        assertEquals(
            "https://shop.example/b",
            engineWith(base64).cleanUrl("https://wrap.example/go?t=$encoded").cleaned,
        )
    }
}
