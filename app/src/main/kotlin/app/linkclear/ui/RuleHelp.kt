package app.linkclear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * Offline help for writing extension rules, shown from the rule editor. The
 * text lives here as data (not inline in the composable) so a unit test can
 * check that the examples are valid rules that do what the help says.
 * The full guides are linked at the end for readers who are online.
 */
object RuleHelp {
    /** Example rules: [EXAMPLE_DIRTY] is cleaned to [EXAMPLE_CLEAN] with these plus the defaults. */
    val EXAMPLE =
        """
        {
          "providers": {
            "example.org": {
              "urlPattern": "^https?:\\/\\/(?:[a-z0-9-]+\\.)*?example\\.org",
              "rules": ["session_tag"]
            }
          }
        }
        """.trimIndent()

    const val EXAMPLE_DIRTY = "https://www.example.org/a?session_tag=1&utm_source=nl&id=2"
    const val EXAMPLE_CLEAN = "https://www.example.org/a?id=2"

    const val EXTENSIONS_GUIDE_URL = "https://github.com/kisst/link-clear/blob/main/docs/rule-extensions.md"
    const val WRITING_GUIDE_URL = "https://kisst.github.io/link-clear-rules/guide.html"
    const val PLAYGROUND_URL = "https://kisst.github.io/link-clear-rules/"

    /** A help section: a heading, paragraphs, and an optional monospace snippet. */
    data class Section(val title: String, val paragraphs: List<String>, val code: String? = null)

    val sections =
        listOf(
            Section(
                "The format",
                listOf(
                    "Rules use the ClearURLs JSON format: a \"providers\" object with one named block per " +
                        "site. Only \"urlPattern\" is required. This example removes session_tag from " +
                        "example.org links:",
                ),
                EXAMPLE,
            ),
            Section(
                "What it does",
                listOf(
                    "Your rules are applied together with the default ones, so shared links like",
                    EXAMPLE_DIRTY,
                    "become",
                    EXAMPLE_CLEAN,
                    "session_tag is removed by your rule, utm_source by the default rules, and id stays.",
                ),
            ),
            Section(
                "Fields",
                listOf(
                    "urlPattern: which links the block applies to. Start it with ^https?: so it matches " +
                        "from the beginning of the link.",
                    "rules: names of parameters to remove, such as \"session_tag\" or \"ref_[a-z]+\".",
                    "exceptions: links where this block must not apply.",
                    "redirections: a pattern whose first group (...) is the real destination of a " +
                        "wrapped link, percent-encoded or plain.",
                    "redirectRules: for a destination encoded another way, such as base64. See the " +
                        "full guide below.",
                    "rawRules: text to delete from the link when it isn't a name=value parameter.",
                ),
            ),
            Section(
                "Writing patterns",
                listOf(
                    "Patterns are regular expressions inside JSON strings, so backslashes are doubled: " +
                        "write \\\\. for a literal dot and \\\\/ for a slash.",
                    "The usual start of a urlPattern matches the site and any subdomain:",
                ),
                "^https?:\\\\/\\\\/(?:[a-z0-9-]+\\\\.)*?example\\\\.org",
            ),
            Section(
                "Parameter names",
                listOf(
                    "A name in \"rules\" matches the whole parameter name: \"s\" removes s=20 but not ss=1.",
                    "Names are case-sensitive: \"utm_source\" doesn't remove UTM_SOURCE. Copy names from " +
                        "a real link.",
                ),
            ),
            Section(
                "Changing a default rule",
                listOf(
                    "A block with the same name as a default one (for example \"x\" or \"globalRules\") " +
                        "replaces it completely; nothing is merged. Start from a copy of the default " +
                        "block and change only what you need. Extensions apply top to bottom, so the " +
                        "last one to define a name wins.",
                ),
            ),
            Section(
                "Before you add a rule",
                listOf(
                    "Open the link with and without the parameter. Only remove it if the page is the " +
                        "same: same item, variant, timestamp, search results and language.",
                    "Keep ids of things on the page (product, variant, page number). Signed or expiring " +
                        "values can be what grants access; removing them breaks the link.",
                ),
            ),
        )
}

/** Scrollable help dialog for the rule editor. [onInsertExample] is null when the editor isn't empty. */
@Composable
fun RuleHelpDialog(
    onInsertExample: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Writing rules") },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()).testTag("rule-help"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RuleHelp.sections.forEach { section -> HelpSection(section) }
                Text("Full guides (opens in your browser)", style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { uriHandler.openUri(RuleHelp.EXTENSIONS_GUIDE_URL) }) {
                    Text("Extensions in Link Clear")
                }
                TextButton(onClick = { uriHandler.openUri(RuleHelp.WRITING_GUIDE_URL) }) {
                    Text("Writing rules, with more examples")
                }
                TextButton(onClick = { uriHandler.openUri(RuleHelp.PLAYGROUND_URL) }) {
                    Text("Playground: test rules on links")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton =
            onInsertExample?.let { insert ->
                {
                    TextButton(
                        onClick = {
                            insert()
                            onDismiss()
                        },
                        modifier = Modifier.testTag("help-insert-example"),
                    ) { Text("Insert example") }
                }
            },
    )
}

@Composable
private fun HelpSection(section: RuleHelp.Section) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(section.title, style = MaterialTheme.typography.titleSmall)
        section.paragraphs.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        section.code?.let { code ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            ) {
                SelectionContainer {
                    Text(
                        code,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
        }
    }
}
