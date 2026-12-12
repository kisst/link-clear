package app.linkclear.rules

import app.linkclear.core.BundledRules
import app.linkclear.core.RuleLoader
import app.linkclear.core.RuleSet
import app.linkclear.core.RuleSource
import app.linkclear.core.RuleSourceCodec
import app.linkclear.core.RuleSourceKind
import app.linkclear.core.RuleValidation
import app.linkclear.core.validateCustomRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * The ordered list of rule sources and the rules each one holds on disk.
 *
 * The first source is always the built-in default ruleset ([DEFAULT_ID]). It is
 * defined in code, so an app update can change it; only its on/off state, a
 * user-chosen location ([RuleSource.urlOverride]) and download status are
 * persisted. Extensions ([RuleSourceKind.REMOTE], [RuleSourceKind.LOCAL]) come
 * after it and can redefine one of its providers by reusing the name (see
 * [app.linkclear.core.mergeRuleSets]).
 *
 * Plain files under [filesDir], no Android types, so it is unit-testable on the
 * JVM. [onChanged] fires after any change that affects which rules apply.
 *
 * [appVersion] guards against a stale download: rules fetched by an older app
 * version may be older than the snapshot bundled in this one, so after an
 * update the downloaded copy of the default rules is discarded (unless the
 * user pointed the default somewhere else, where the bundle is no substitute).
 */
class RuleSourceStore(
    private val filesDir: File,
    appVersion: Long,
    private val readBundled: (String) -> String = BundledRules::readResource,
    private val onChanged: () -> Unit = {},
) {
    companion object {
        const val DEFAULT_ID = "linkclear-default"
        const val DEFAULT_URL = "https://kisst.github.io/link-clear-rules/data.minify.json"

        val DEFAULT_SOURCE =
            RuleSource(
                id = DEFAULT_ID,
                name = "Link Clear rules",
                kind = RuleSourceKind.BUNDLED,
                url = DEFAULT_URL,
                resource = BundledRules.DEFAULT_RESOURCE,
            )
    }

    private val sourcesFile = File(filesDir, "rules/sources.json")
    private val versionFile = File(filesDir, "rules/app-version")
    private val state: MutableStateFlow<List<RuleSource>>

    init {
        // Before Link Clear rules, "Update rules now" saved upstream ClearURLs here.
        // It lacks our additions and would shadow the bundled default, so drop it.
        File(filesDir, "clearurls").deleteRecursively()
        state = MutableStateFlow(readSources())
        val lastVersion = versionFile.takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull()
        if (lastVersion != appVersion) {
            if (state.value.first().urlOverride == null) {
                rulesFile(DEFAULT_ID).delete()
                update(
                    notify = false,
                ) { list -> list.map { if (it.id == DEFAULT_ID) it.copy(updatedAt = null) else it } }
            }
            writeAtomically(versionFile, appVersion.toString())
        }
    }

    val sources: StateFlow<List<RuleSource>> = state.asStateFlow()

    /** Where a source's downloaded or user-entered rules live. */
    internal fun rulesFile(id: String): File = File(filesDir, "rules/$id.json")

    /**
     * The rulesets of all enabled sources, in order. A source whose rules are
     * missing or unreadable is skipped rather than failing the whole engine; the
     * default falls back to its bundled copy.
     */
    fun loadRuleSets(): List<RuleSet> =
        state.value.filter { it.enabled }.mapNotNull { source ->
            val file = rulesFile(source.id)
            val downloaded = if (file.exists()) runCatching { RuleLoader.parse(file.readText()) }.getOrNull() else null
            downloaded ?: source.resource?.let { res -> runCatching { RuleLoader.parse(readBundled(res)) }.getOrNull() }
        }

    @Synchronized
    fun setEnabled(
        id: String,
        enabled: Boolean,
    ) = update { list -> list.map { if (it.id == id) it.copy(enabled = enabled) else it } }

    /**
     * Points the default ruleset at [url], or back at the built-in location when
     * [url] is null. The previous download is dropped, so the bundled rules apply
     * until the new location has been fetched. Returns an error message, or null.
     */
    @Synchronized
    fun setDefaultLocation(url: String?): String? {
        if (url != null && !url.startsWith("https://")) return "URL must start with https://"
        val override = url?.takeIf { it != DEFAULT_URL }
        rulesFile(DEFAULT_ID).delete()
        update { list ->
            list.map {
                if (it.id == DEFAULT_ID) it.copy(urlOverride = override, lastError = null, updatedAt = null) else it
            }
        }
        return null
    }

    /** Adds a remote extension. Returns an error message, or null on success. */
    @Synchronized
    fun addRemote(
        name: String,
        url: String,
    ): String? {
        if (!url.startsWith("https://")) return "URL must start with https://"
        val source = RuleSource(newId("remote"), name.ifBlank { url }, RuleSourceKind.REMOTE, url = url)
        update { it + source }
        return null
    }

    /**
     * Creates (when [id] is null) or replaces a local extension. The rules are
     * validated first; returns an error message, or null on success.
     */
    @Synchronized
    fun saveLocal(
        id: String?,
        name: String,
        content: String,
    ): String? {
        val validation = validateCustomRules(content)
        if (validation is RuleValidation.Invalid) return validation.reason
        val sourceId = id ?: newId("local")
        writeAtomically(rulesFile(sourceId), content)
        val displayName = name.ifBlank { "My rules" }
        if (id == null) {
            update { it + RuleSource(sourceId, displayName, RuleSourceKind.LOCAL) }
        } else {
            update { list -> list.map { if (it.id == id) it.copy(name = displayName) else it } }
        }
        return null
    }

    fun localContent(id: String): String = rulesFile(id).takeIf { it.exists() }?.readText().orEmpty()

    /** Removes an extension and its rules. The default ruleset can only be disabled. */
    @Synchronized
    fun remove(id: String) {
        if (id == DEFAULT_ID) return
        rulesFile(id).delete()
        update { list -> list.filterNot { it.id == id } }
    }

    /** Stores rules freshly downloaded for [id] (already validated by the caller). */
    @Synchronized
    fun saveDownloaded(
        id: String,
        text: String,
    ) {
        writeAtomically(rulesFile(id), text)
        val now = System.currentTimeMillis()
        update { list -> list.map { if (it.id == id) it.copy(lastError = null, updatedAt = now) else it } }
    }

    @Synchronized
    fun recordError(
        id: String,
        error: String,
    ) = update(notify = false) { list -> list.map { if (it.id == id) it.copy(lastError = error) else it } }

    /** One-line human status for the settings list. */
    fun statusOf(source: RuleSource): String {
        val updated =
            source.updatedAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString() }
        return when (source.kind) {
            RuleSourceKind.BUNDLED ->
                when {
                    source.urlOverride != null && updated != null -> "Updated $updated · ${source.urlOverride}"
                    source.urlOverride != null -> "Not downloaded yet · ${source.urlOverride} (using bundled rules)"
                    updated != null -> "Updated $updated"
                    else -> "Bundled with the app"
                }
            RuleSourceKind.REMOTE -> if (updated != null) "Updated $updated · ${source.url}" else "Not downloaded yet"
            RuleSourceKind.LOCAL -> "Local rules"
        }
    }

    private fun readSources(): List<RuleSource> {
        val persisted = sourcesFile.takeIf { it.exists() }?.let { RuleSourceCodec.decode(it.readText()) }.orEmpty()
        val saved = persisted.firstOrNull { it.id == DEFAULT_ID }
        val default =
            DEFAULT_SOURCE.copy(
                enabled = saved?.enabled ?: true,
                urlOverride = saved?.urlOverride,
                lastError = saved?.lastError,
                updatedAt = saved?.updatedAt,
            )
        return listOf(default) + persisted.filter { it.kind != RuleSourceKind.BUNDLED }
    }

    private fun update(
        notify: Boolean = true,
        change: (List<RuleSource>) -> List<RuleSource>,
    ) {
        val next = change(state.value)
        writeAtomically(sourcesFile, RuleSourceCodec.encode(next))
        state.value = next
        if (notify) onChanged()
    }

    private fun newId(prefix: String) = "$prefix-${UUID.randomUUID()}"

    private fun writeAtomically(
        dst: File,
        text: String,
    ) {
        dst.parentFile?.mkdirs()
        val tmp = File(dst.parentFile, "${dst.name}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(dst)) {
            tmp.copyTo(dst, overwrite = true)
            tmp.delete()
        }
    }
}
