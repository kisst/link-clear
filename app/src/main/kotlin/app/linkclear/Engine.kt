package app.linkclear

import app.linkclear.core.BundledRules
import app.linkclear.core.CleanResult
import app.linkclear.core.CleaningEngine
import app.linkclear.core.UrlExtractor
import app.linkclear.core.mergeRuleSets
import app.linkclear.rules.RuleSourceStore
import app.linkclear.settings.ResolverMode
import app.linkclear.unshorten.DirectHeadResolver
import app.linkclear.unshorten.NoopResolver
import app.linkclear.unshorten.RemoteResolver
import app.linkclear.unshorten.Resolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Engine {
    @Volatile private var cached: CleaningEngine? = null

    // Bumped by [invalidate]; a build that started before a source change must
    // not be cached over it.
    @Volatile private var generation = 0

    /** The configured rule sources. Set by [init]; null only in code paths that never called it. */
    @Volatile var sources: RuleSourceStore? = null
        private set

    fun init(context: android.content.Context) {
        val app = context.applicationContext
        sources = RuleSourceStore(app.filesDir, appVersionCode(app), onChanged = ::invalidate)
    }

    fun get(): CleaningEngine {
        cached?.let { return it }
        val startedAt = generation
        return build().also { if (generation == startedAt) cached = it }
    }

    /**
     * Builds and caches the engine on [Dispatchers.Default] so the ruleset parse
     * and regex compilation (hundreds of providers) never runs on the main thread
     * at first [get]. Safe to call before any [get]; a concurrent [get] that wins
     * the race just builds an equivalent engine. No-op if already cached.
     */
    fun prewarm(scope: CoroutineScope) {
        if (cached != null) return
        scope.launch(Dispatchers.Default) { get() }
    }

    /** Drops the cached engine so the next [get] rebuilds it from the current sources. */
    fun invalidate() {
        generation++
        cached = null
    }

    private fun build(): CleaningEngine {
        val ruleSets = sources?.loadRuleSets() ?: listOf(BundledRules.load())
        return CleaningEngine(mergeRuleSets(ruleSets))
    }

    private fun appVersionCode(context: android.content.Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }
}

object UnshortenGate {
    // internal (not private) so the mode → implementation mapping — a
    // security-relevant branch, notably CUSTOM+non-https falling back to Noop —
    // is unit-testable.
    internal fun resolverFor(
        mode: ResolverMode,
        customUrl: String,
    ): Resolver =
        when (mode) {
            ResolverMode.OFF -> NoopResolver
            ResolverMode.DIRECT -> DirectHeadResolver()
            ResolverMode.CUSTOM -> if (customUrl.startsWith("https://")) RemoteResolver(customUrl) else NoopResolver
        }

    /** Resolve then clean; resolve step is a no-op (instant, no network) when [mode] is OFF. */
    suspend fun cleanUrlMaybeResolve(
        url: String,
        mode: ResolverMode,
        customUrl: String,
    ): CleanResult =
        withContext(Dispatchers.IO) {
            val resolver = resolverFor(mode, customUrl)
            val resolved = resolver.resolve(url)
            val result = Engine.get().cleanUrl(resolved)
            if (resolved != url) result.copy(unshortened = true) else result
        }

    /** Extracts URLs from [text] and resolves+cleans each. */
    suspend fun cleanTextMaybeResolve(
        text: String,
        mode: ResolverMode,
        customUrl: String,
    ): List<CleanResult> =
        withContext(Dispatchers.IO) {
            val resolver = resolverFor(mode, customUrl)
            UrlExtractor.extract(text).map { url ->
                val resolved = resolver.resolve(url)
                val result = Engine.get().cleanUrl(resolved)
                if (resolved != url) result.copy(unshortened = true) else result
            }
        }
}
