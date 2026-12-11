package app.linkclear.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Extension rules with `redirectRules`: what is accepted, and what the user is told otherwise. */
class RedirectRulesValidationTest {
    private fun provider(redirectRules: String) =
        """{"providers":{"wrap":{"urlPattern":"^https?://wrap\\.example/","redirectRules":[$redirectRules]}}}"""

    private val base64Rule =
        """{"id":"b64","match":{"regex":"[?&]t=([A-Za-z0-9_-]+)"},""" +
            """"preprocessors":[{"type":"base64UrlDecode","inputs":[1]}]}"""

    private fun reason(rules: String): String {
        val result = validateCustomRules(provider(rules))
        assertInstanceOf(RuleValidation.Invalid::class.java, result, rules)
        return (result as RuleValidation.Invalid).reason
    }

    @Test fun `a valid rule is accepted and cleans end to end`() {
        val result = validateCustomRules(provider(base64Rule))
        assertInstanceOf(RuleValidation.Valid::class.java, result)
        val rules = mergeRuleSets(listOf(BundledRules.load(), (result as RuleValidation.Valid).ruleSet))
        val target =
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                "https://shop.example/a?utm_source=x&id=2".toByteArray(),
            )
        assertEquals(
            "https://shop.example/a?id=2",
            CleaningEngine(rules).cleanUrl("https://wrap.example/go?t=$target").cleaned,
        )
    }

    @Test fun `broken entries are reported with provider and reason`() {
        for ((rules, expected) in listOf(
            "\"x\"" to "must be an object",
            """{"id":"Bad Id","match":{"regex":"a(b)"}}""" to "\"id\"",
            """{"id":"r","match":{"regex":"a(b)"},"extra":1}""" to "unknown field \"extra\"",
            """{"id":"r"}""" to "\"match\"",
            """{"id":"r","match":{"regex":"a(b)","caseSensitive":"no"}}""" to "caseSensitive",
            """{"id":"r","match":{"regex":"a(b)"},"preprocessors":[{"type":"rot13","inputs":[1]}]}""" to "rot13",
            """{"id":"r","match":{"regex":"a(b)"},"preprocessors":[{"type":"urlDecode"}]}""" to "inputs",
            """{"id":"r","match":{"regex":"a(b)"},"preprocessors":[{"type":"urlDecode","inputs":[0]}]}""" to "inputs",
            """{"id":"r","match":{"regex":"a(b)"},"defaultScheme":"ftp"}""" to "defaultScheme",
            """{"id":"r","match":{"regex":"a(b)"},"replacePattern":"https://x/§0§"}""" to "§1§",
            """{"id":"r","match":{"regex":"a(b"}}""" to "invalid regex",
            """{"id":"r","match":{"regex":"a(b)"},"replacePattern":"https://x/§2§"}""" to "capture 2",
            """{"id":"r","match":{"regex":"a(b)"},"preprocessors":[{"type":"urlDecode","inputs":[3]}]}""" to
                "capture 3",
            """{"id":"r","match":{"regex":"ab"},"replacePattern":"ftp://x"}""" to "valid http(s) link",
            "$base64Rule,$base64Rule" to "twice",
        )) {
            val r = reason(rules)
            assertTrue(r.startsWith("Provider \"wrap\""), r)
            assertTrue(r.contains(expected), "expected \"$expected\" in: $r")
        }
    }

    @Test fun `the loader keeps good entries when others are unusable`() {
        val p =
            RuleLoader.parse(
                provider(
                    """{"id":"new","match":{"regex":"x"},"preprocessors":[{"type":"future","inputs":[1]}]},""" +
                        base64Rule,
                ),
            ).providers.single()
        assertEquals(listOf("b64"), p.redirectRules.map { it.id })
        assertEquals(1, p.problems.size)
    }
}
