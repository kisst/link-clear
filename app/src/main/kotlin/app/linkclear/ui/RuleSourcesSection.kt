package app.linkclear.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.linkclear.core.RuleSource
import app.linkclear.core.RuleSourceKind
import kotlinx.coroutines.launch

/** A rule source plus its precomputed one-line status, as shown in Settings. */
data class RuleSourceItem(val source: RuleSource, val status: String)

/**
 * Callbacks for editing rule sources. The ones returning `String?` give an error
 * message to show in the dialog, or null when the change was accepted.
 */
class RuleSourceActions(
    val onToggle: (String, Boolean) -> Unit,
    val onSetDefaultLocation: suspend (url: String?) -> String?,
    val onAddRemote: suspend (name: String, url: String) -> String?,
    val onSaveLocal: suspend (id: String?, name: String, content: String) -> String?,
    val loadLocal: suspend (id: String) -> String,
    val onDelete: (String) -> Unit,
)

private sealed interface SourceDialog {
    data class DefaultLocation(val current: String) : SourceDialog

    data object AddRemote : SourceDialog

    data class EditLocal(val id: String?, val name: String, val content: String) : SourceDialog

    data class ConfirmDelete(val source: RuleSource) : SourceDialog
}

/** Body of the "Rules" settings section: the default ruleset, then the extensions. */
@Composable
fun RuleSourcesContent(
    items: List<RuleSourceItem>,
    actions: RuleSourceActions,
    onUpdateNow: () -> Unit,
) {
    var dialog by remember { mutableStateOf<SourceDialog?>(null) }
    val scope = rememberCoroutineScope()
    val default = items.firstOrNull { it.source.kind == RuleSourceKind.BUNDLED }
    val extensions = items.filter { it.source.kind != RuleSourceKind.BUNDLED }

    if (default != null) {
        RuleSourceRow(
            item = default,
            onToggle = { actions.onToggle(default.source.id, it) },
            onEdit = { dialog = SourceDialog.DefaultLocation(default.source.effectiveUrl.orEmpty()) },
            editLabel = "Change location of ${default.source.name}",
            onDelete = null,
        )
    }
    HorizontalDivider()
    Text("Extensions", style = MaterialTheme.typography.titleSmall)
    Text(
        "Extra rules applied on top of the default ones, top to bottom. An extension " +
            "can replace a default provider by using the same name.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    extensions.forEach { item ->
        RuleSourceRow(
            item = item,
            onToggle = { actions.onToggle(item.source.id, it) },
            onEdit =
                if (item.source.kind == RuleSourceKind.LOCAL) {
                    {
                        scope.launch {
                            val content = actions.loadLocal(item.source.id)
                            dialog = SourceDialog.EditLocal(item.source.id, item.source.name, content)
                        }
                    }
                } else {
                    null
                },
            editLabel = "Edit ${item.source.name}",
            onDelete = { dialog = SourceDialog.ConfirmDelete(item.source) },
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { dialog = SourceDialog.AddRemote }) { Text("Add URL") }
        OutlinedButton(onClick = { dialog = SourceDialog.EditLocal(null, "", "") }) { Text("Add local rules") }
    }
    Button(onClick = onUpdateNow) { Text("Update rules now") }
    Text(
        "Default rules from Link Clear rules, a fork of the ClearURLs project (LGPL-3.0). " +
            "Link Clear is licensed GPL-3.0.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    SourceDialogHost(dialog, actions, onDismiss = { dialog = null })
}

@Composable
private fun SourceDialogHost(
    dialog: SourceDialog?,
    actions: RuleSourceActions,
    onDismiss: () -> Unit,
) {
    when (dialog) {
        null -> Unit
        is SourceDialog.DefaultLocation ->
            SourceEditorDialog(
                title = "Default rules location",
                initialName = null,
                initialBody = dialog.current,
                bodyLabel = "https URL of a complete ruleset",
                multiLineBody = false,
                onConfirm = { _, url -> actions.onSetDefaultLocation(url) },
                onDismiss = onDismiss,
                extraAction = "Reset to default" to { actions.onSetDefaultLocation(null) },
                hint =
                    "Must be a complete ruleset, such as a mirror of Link Clear rules. To add a few " +
                        "rules of your own, use an extension instead.",
            )
        SourceDialog.AddRemote ->
            SourceEditorDialog(
                title = "Add rules from a URL",
                initialName = "",
                initialBody = "",
                bodyLabel = "https URL of a ClearURLs-format ruleset",
                multiLineBody = false,
                onConfirm = { name, url -> actions.onAddRemote(name, url) },
                onDismiss = onDismiss,
                hint =
                    "Rules in ClearURLs JSON format, applied on top of the default ones. Partial " +
                        "rules are fine. Downloaded now and whenever you tap \"Update rules now\".",
                withHelp = true,
            )
        is SourceDialog.EditLocal ->
            SourceEditorDialog(
                title = if (dialog.id == null) "Add local rules" else "Edit local rules",
                initialName = dialog.name,
                initialBody = dialog.content,
                bodyLabel = "Rules (ClearURLs JSON format)",
                multiLineBody = true,
                onConfirm = { name, content -> actions.onSaveLocal(dialog.id, name, content) },
                onDismiss = onDismiss,
                hint = "Only \"urlPattern\" is required. Tap Help for the format and examples.",
                withHelp = true,
                example = RuleHelp.EXAMPLE,
            )
        is SourceDialog.ConfirmDelete ->
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("Remove \"${dialog.source.name}\"?") },
                text = { Text("Its rules will no longer be applied.") },
                confirmButton = {
                    TextButton(onClick = {
                        actions.onDelete(dialog.source.id)
                        onDismiss()
                    }) { Text("Remove") }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
            )
    }
}

@Composable
private fun RuleSourceRow(
    item: RuleSourceItem,
    onToggle: (Boolean) -> Unit,
    onEdit: (() -> Unit)?,
    editLabel: String,
    onDelete: (() -> Unit)?,
) {
    val source = item.source
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(source.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                item.status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            source.lastError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        if (onEdit != null) {
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = editLabel) }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Remove ${source.name}") }
        }
        Switch(checked = source.enabled, onCheckedChange = onToggle)
    }
}

/**
 * Name + body editor. [initialName] null hides the name field. [extraAction] adds
 * a third button (label to action) that closes the dialog when it succeeds.
 * [hint] is shown above the fields. [withHelp] adds a Help button opening
 * [RuleHelpDialog]; with an [example], an "Insert example" button fills an empty
 * body with it.
 */
@Composable
private fun SourceEditorDialog(
    title: String,
    initialName: String?,
    initialBody: String,
    bodyLabel: String,
    multiLineBody: Boolean,
    onConfirm: suspend (String, String) -> String?,
    onDismiss: () -> Unit,
    extraAction: Pair<String, suspend () -> String?>? = null,
    hint: String? = null,
    withHelp: Boolean = false,
    example: String? = null,
) {
    var name by remember { mutableStateOf(initialName.orEmpty()) }
    var body by remember { mutableStateOf(initialBody) }
    var error by remember { mutableStateOf<String?>(null) }
    var showHelp by remember { mutableStateOf(false) }
    val insertExample: (() -> Unit)? =
        example?.takeIf { body.isBlank() }?.let { text ->
            {
                body = text
                error = null
            }
        }
    val scope = rememberCoroutineScope()

    fun submit(action: suspend () -> String?) {
        scope.launch {
            error = action()
            if (error == null) onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                hint?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (initialName != null) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = body,
                    onValueChange = {
                        body = it
                        error = null
                    },
                    label = { Text(bodyLabel) },
                    singleLine = !multiLineBody,
                    minLines = if (multiLineBody) 6 else 1,
                    textStyle =
                        if (multiLineBody) {
                            MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                        } else {
                            MaterialTheme.typography.bodyLarge
                        },
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                )
                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (extraAction != null) {
                    TextButton(onClick = { submit(extraAction.second) }) { Text(extraAction.first) }
                }
                if (withHelp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { showHelp = true }) { Text("Help") }
                        if (example != null) {
                            TextButton(onClick = { insertExample?.invoke() }, enabled = insertExample != null) {
                                Text("Insert example")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { submit { onConfirm(name.trim(), body.trim()) } }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (showHelp) RuleHelpDialog(onInsertExample = insertExample, onDismiss = { showHelp = false })
}
