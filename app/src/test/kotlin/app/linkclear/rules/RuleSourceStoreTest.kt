package app.linkclear.rules

import app.linkclear.core.CleaningEngine
import app.linkclear.core.RuleSourceKind
import app.linkclear.core.mergeRuleSets
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class RuleSourceStoreTest {
    @TempDir lateinit var dir: File

    private val localRules = """{"providers":{"mine":{"urlPattern":"^https?://shop\\.example","rules":["track"]}}}"""
    private val temuLink = "https://www.temu.com/p.html?refer_page_name=home&_x_sessn_id=abc"
    private val defaultId = RuleSourceStore.DEFAULT_ID

    private fun store(
        appVersion: Long = 1,
        onChanged: () -> Unit = {},
    ) = RuleSourceStore(dir, appVersion, onChanged = onChanged)

    private fun clean(
        s: RuleSourceStore,
        url: String,
    ) = CleaningEngine(mergeRuleSets(s.loadRuleSets())).cleanUrl(url).cleaned

    private fun default(s: RuleSourceStore) = s.sources.value.first { it.id == defaultId }

    @Test fun `defaults to the bundled default ruleset only`() {
        val sources = store().sources.value
        assertEquals(listOf(defaultId), sources.map { it.id })
        assertTrue(sources.single().enabled)
        assertEquals(RuleSourceStore.DEFAULT_URL, sources.single().effectiveUrl)
    }

    @Test fun `the bundled default cleans temu out of the box`() {
        assertEquals("https://www.temu.com/p.html", clean(store(), temuLink))
    }

    @Test fun `disabling a source drops its rules and survives a restart`() {
        store().setEnabled(defaultId, false)
        val reopened = store()
        assertFalse(default(reopened).enabled)
        assertEquals(temuLink, clean(reopened, temuLink))
    }

    @Test fun `the default location can be changed and reset`() {
        val s = store()
        assertNotNull(s.setDefaultLocation("http://insecure.example/rules.json"))
        assertNull(s.setDefaultLocation("https://mirror.example/rules.json"))
        assertEquals("https://mirror.example/rules.json", default(store()).effectiveUrl)
        assertNull(s.setDefaultLocation(null))
        assertEquals(RuleSourceStore.DEFAULT_URL, default(store()).effectiveUrl)
        assertNull(default(s).urlOverride)
    }

    @Test fun `changing the default location drops the old download until the new one arrives`() {
        val s = store()
        s.saveDownloaded(defaultId, localRules)
        assertEquals(listOf("mine"), s.loadRuleSets().single().providers.map { it.name })
        s.setDefaultLocation("https://mirror.example/rules.json")
        assertTrue(s.loadRuleSets().single().providers.size > 100, "falls back to the bundled rules")
        assertTrue(s.statusOf(default(s)).startsWith("Not downloaded yet"))
    }

    @Test fun `local rules are validated, applied and persisted`() {
        assertNull(store().saveLocal(null, "Mine", localRules))
        val reopened = store()
        val local = reopened.sources.value.last()
        assertEquals(RuleSourceKind.LOCAL, local.kind)
        assertEquals("Mine", local.name)
        assertEquals(localRules, reopened.localContent(local.id))
        assertEquals("https://shop.example/x?keep=1", clean(reopened, "https://shop.example/x?track=1&keep=1"))
    }

    @Test fun `invalid local rules are rejected and nothing is added`() {
        val s = store()
        assertNotNull(s.saveLocal(null, "Bad", "{nope"))
        assertEquals(1, s.sources.value.size)
    }

    @Test fun `editing local rules replaces their content`() {
        val s = store()
        s.saveLocal(null, "Mine", localRules)
        val id = s.sources.value.last().id
        val edited = localRules.replace("track", "other")
        assertNull(s.saveLocal(id, "Renamed", edited))
        assertEquals("Renamed", s.sources.value.last().name)
        assertEquals(edited, s.localContent(id))
        assertEquals(2, s.sources.value.size)
    }

    @Test fun `remote extensions require https and apply only once downloaded`() {
        val s = store()
        assertNotNull(s.addRemote("Plain", "http://example.com/rules.json"))
        assertNull(s.addRemote("Community", "https://example.com/rules.json"))
        val id = s.sources.value.last().id
        assertEquals(1, s.loadRuleSets().size)
        s.saveDownloaded(id, localRules)
        assertEquals(2, s.loadRuleSets().size)
    }

    @Test fun `an extension replaces a same-named default provider`() {
        val s = store()
        s.saveLocal(null, "Override", """{"providers":{"temu.com":{"urlPattern":"^https?://never\\.invalid"}}}""")
        assertEquals(temuLink, clean(s, temuLink))
    }

    @Test fun `the default cannot be removed but extensions can`() {
        val s = store()
        s.saveLocal(null, "Mine", localRules)
        val id = s.sources.value.last().id
        s.remove(defaultId)
        s.remove(id)
        assertEquals(listOf(defaultId), s.sources.value.map { it.id })
        assertFalse(s.rulesFile(id).exists())
    }

    @Test fun `an old upstream ClearURLs download is discarded on upgrade`() {
        val legacy = File(dir, "clearurls/data.min.json").apply { parentFile.mkdirs() }
        legacy.writeText(localRules)
        val s = store()
        assertFalse(legacy.exists())
        assertEquals("https://www.temu.com/p.html", clean(s, temuLink))
    }

    @Test fun `an app update discards the downloaded default so the newer bundle applies`() {
        store(appVersion = 1).saveDownloaded(defaultId, localRules)
        assertEquals(listOf("mine"), store(appVersion = 1).loadRuleSets().single().providers.map { it.name })
        val updated = store(appVersion = 2)
        assertTrue(updated.loadRuleSets().single().providers.size > 100)
        assertNull(default(updated).updatedAt)
    }

    @Test fun `an app update keeps the download from a user-chosen default location`() {
        val s = store(appVersion = 1)
        s.setDefaultLocation("https://mirror.example/rules.json")
        s.saveDownloaded(defaultId, localRules)
        assertEquals(listOf("mine"), store(appVersion = 2).loadRuleSets().single().providers.map { it.name })
    }

    @Test fun `extension downloads survive an app update`() {
        val s = store(appVersion = 1)
        s.addRemote("Community", "https://example.com/rules.json")
        s.saveDownloaded(s.sources.value.last().id, localRules)
        assertEquals(2, store(appVersion = 2).loadRuleSets().size)
    }

    @Test fun `an unreadable download falls back to the bundled rules`() {
        val s = store()
        s.saveDownloaded(defaultId, "garbage")
        assertTrue(s.loadRuleSets().single().providers.size > 100)
    }

    @Test fun `errors are recorded and cleared by the next successful download`() {
        val s = store()
        s.recordError(defaultId, "boom")
        assertEquals("boom", default(store()).lastError)
        s.saveDownloaded(defaultId, localRules)
        assertNull(default(s).lastError)
    }

    @Test fun `a download changes the observable list so the UI refreshes`() {
        val s = store()
        s.addRemote("Community", "https://example.com/rules.json")
        val before = s.sources.value
        assertEquals("Not downloaded yet", s.statusOf(before.last()))
        s.saveDownloaded(before.last().id, localRules)
        assertTrue(s.sources.value != before)
        assertTrue(s.statusOf(s.sources.value.last()).startsWith("Updated "))
    }

    @Test fun `rule changes notify the engine`() {
        var changes = 0
        val s = store { changes++ }
        s.setEnabled(defaultId, false)
        s.saveLocal(null, "Mine", localRules)
        s.setDefaultLocation("https://mirror.example/rules.json")
        assertEquals(3, changes)
    }

    @Test fun `a corrupt sources file falls back to defaults`() {
        File(dir, "rules/sources.json").apply { parentFile.mkdirs() }.writeText("{corrupt")
        assertEquals(listOf(defaultId), store().sources.value.map { it.id })
    }
}
