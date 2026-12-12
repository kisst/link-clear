package app.linkclear

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import app.linkclear.ui.RuleHelp
import app.linkclear.ui.RuleSourceActions
import app.linkclear.ui.RuleSourcesContent
import org.junit.Rule
import org.junit.Test

class RuleEditorHelpTest {
    @get:Rule val rule = createComposeRule()

    private val actions =
        RuleSourceActions(
            onToggle = { _, _ -> },
            onSetDefaultLocation = { null },
            onAddRemote = { _, _ -> null },
            onSaveLocal = { _, _, _ -> null },
            loadLocal = { "" },
            onDelete = {},
        )

    @Test fun localEditorExplainsTheFormatAndInsertsTheExample() {
        rule.setContent { Column { RuleSourcesContent(emptyList(), actions, onUpdateNow = {}) } }
        rule.onNodeWithText("Add local rules").performClick()
        rule.onNodeWithText(
            "Only \"urlPattern\" is required. Tap Help for the format and examples.",
        ).assertIsDisplayed()

        rule.onNodeWithText("Help").performClick()
        rule.onNodeWithText("Writing rules").assertIsDisplayed()
        rule.onNodeWithTag("rule-help").performScrollToNode(hasText("Changing a default rule"))
        rule.onNodeWithText("Changing a default rule").assertIsDisplayed()

        // "Insert example" in the help fills the empty editor and closes the help.
        rule.onNodeWithTag("help-insert-example").performClick()
        rule.onNodeWithTag("rule-help").assertDoesNotExist()
        rule.onNode(hasSetTextAction() and hasText(RuleHelp.EXAMPLE)).assertIsDisplayed()
        rule.onNodeWithText("Insert example").assertIsNotEnabled()
    }

    @Test fun urlDialogHasHintAndHelpButNoExample() {
        rule.setContent { Column { RuleSourcesContent(emptyList(), actions, onUpdateNow = {}) } }
        rule.onNodeWithText("Add URL").performClick()
        rule.onNodeWithText("Partial rules are fine", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Help").performClick()
        rule.onNodeWithText("Writing rules").assertIsDisplayed()
        rule.onNodeWithText("Insert example").assertDoesNotExist()
    }
}
