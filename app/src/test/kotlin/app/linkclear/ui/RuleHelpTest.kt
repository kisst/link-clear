package app.linkclear.ui

import app.linkclear.core.BundledRules
import app.linkclear.core.CleaningEngine
import app.linkclear.core.RuleLoader
import app.linkclear.core.RuleValidation
import app.linkclear.core.mergeRuleSets
import app.linkclear.core.validateCustomRules
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The in-app help must stay true: its examples are run through the real engine. */
class RuleHelpTest {
    private fun engineWith(extension: String) =
        CleaningEngine(mergeRuleSets(listOf(BundledRules.load(), RuleLoader.parse(extension))))

    @Test fun `example is a valid extension`() {
        assertInstanceOf(RuleValidation.Valid::class.java, validateCustomRules(RuleHelp.EXAMPLE))
    }

    @Test fun `example cleans the link the help shows`() {
        assertEquals(RuleHelp.EXAMPLE_CLEAN, engineWith(RuleHelp.EXAMPLE).cleanUrl(RuleHelp.EXAMPLE_DIRTY).cleaned)
    }

    @Test fun `urlPattern snippet is valid JSON-escaped and matches subdomains only of the site`() {
        val snippet = RuleHelp.sections.first { it.title == "Writing patterns" }.code!!
        val pattern =
            RuleLoader.parse(
                """{"providers":{"p":{"urlPattern":"$snippet"}}}""",
            ).providers.single().urlPattern
        val re = Regex(pattern, RegexOption.IGNORE_CASE)
        assertTrue(re.containsMatchIn("https://www.example.org/a"))
        assertTrue(re.containsMatchIn("https://example.org/a"))
        assertTrue(!re.containsMatchIn("https://notexample.org/a"))
    }

    @Test fun `names match whole and case-sensitively, as the help says`() {
        val engine =
            engineWith(
                """{"providers":{"t":{"urlPattern":"^https?:\\/\\/example\\.org","rules":["s","utm_source"]}}}""",
            )
        assertEquals("https://example.org/?ss=1", engine.cleanUrl("https://example.org/?ss=1&s=20").cleaned)
        assertEquals(
            "https://example.org/?UTM_SOURCE=x",
            engine.cleanUrl("https://example.org/?UTM_SOURCE=x&utm_source=y").cleaned,
        )
    }
}
