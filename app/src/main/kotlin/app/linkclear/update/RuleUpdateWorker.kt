package app.linkclear.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.linkclear.Engine
import app.linkclear.core.RuleLoader
import app.linkclear.core.RuleValidation
import app.linkclear.core.validateCustomRules
import app.linkclear.rules.RuleSourceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Refreshes every enabled rule source that has a URL: the default Link Clear
 * rules (or wherever the user pointed them) and any remote extensions. Each
 * source is fetched and validated on its own, so one broken URL never blocks the
 * others; a failure is recorded on that source and shown in Settings.
 *
 * Integrity note: the rules are not signed, so a download cannot be
 * cryptographically verified. Instead of trusting a bare parse, the default
 * ruleset must pass [validateRuleset]: a provider-count band plus a check that
 * well-known providers are present, since it has to be a complete ruleset. This
 * rejects a truncated, empty-shell, or wildly-inflated payload from a compromised
 * or misbehaving endpoint. Extensions get [validateCustomRules] (parses,
 * non-empty, every pattern compiles) since they are meant to be partial. It is
 * NOT authentication — a sophisticated attacker able to serve well-formed rules
 * over HTTPS could still pass. Future work: verify the published SHA-256 or a
 * signature.
 */
class RuleUpdateWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val store = Engine.sources ?: return@withContext Result.failure()
            var transientFailure = false
            for (source in store.sources.value.filter { it.enabled && it.effectiveUrl != null }) {
                try {
                    val text = fetchRuleset(requireNotNull(source.effectiveUrl))
                    val error = validationError(source.id, text)
                    if (error == null) store.saveDownloaded(source.id, text) else store.recordError(source.id, error)
                } catch (e: IOException) {
                    transientFailure = true
                    store.recordError(source.id, "Download failed: ${e.message ?: e.javaClass.simpleName}")
                } catch (e: Exception) {
                    store.recordError(source.id, "Download rejected: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            if (transientFailure && runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
        }

    companion object {
        const val MIN_PROVIDERS = 50

        // Upper bound: a real ruleset has a few hundred providers. A payload an
        // order of magnitude larger is almost certainly hostile or corrupt, even
        // if it parsed and cleared the size cap.
        const val MAX_PROVIDERS = 5000
        const val MAX_BYTES = 5 * 1024 * 1024
        const val TIMEOUT_MS = 10_000

        // Network errors are retried with WorkManager's backoff, but not forever:
        // a user-added URL that is simply gone should not keep the job alive.
        const val MAX_ATTEMPTS = 3

        // A subset of long-standing provider keys. A genuine ruleset always
        // contains these; their absence signals a truncated or spoofed file.
        val REQUIRED_PROVIDERS = setOf("globalRules", "google", "amazon")

        /** Queues a refresh of all URL-backed sources, on an unmetered network. */
        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueue(
                OneTimeWorkRequestBuilder<RuleUpdateWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
                    .build(),
            )
        }
    }
}

/**
 * Returns why downloaded [text] for source [sourceId] must not be used, or null if
 * it is acceptable. The default ruleset gets the strict structural check, wherever
 * it is downloaded from; extensions get the generic custom-rules check.
 */
internal fun validationError(
    sourceId: String,
    text: String,
): String? =
    if (sourceId == RuleSourceStore.DEFAULT_ID) {
        val parsed = runCatching { RuleLoader.parse(text) }.getOrNull()
        if (parsed != null && validateRuleset(parsed)) null else "Downloaded rules are not a complete ruleset"
    } else {
        (validateCustomRules(text) as? RuleValidation.Invalid)?.reason
    }

/**
 * Structural sanity check for a parsed ruleset, factored out of [RuleUpdateWorker]
 * so it can be unit-tested. Accepts the ruleset only when the provider count is
 * within [RuleUpdateWorker.MIN_PROVIDERS]..[RuleUpdateWorker.MAX_PROVIDERS] and
 * every key in [RuleUpdateWorker.REQUIRED_PROVIDERS] is present. See the worker's
 * class KDoc for why this is validation, not authentication.
 */
internal fun validateRuleset(ruleSet: app.linkclear.core.RuleSet): Boolean {
    val count = ruleSet.providers.size
    if (count < RuleUpdateWorker.MIN_PROVIDERS || count > RuleUpdateWorker.MAX_PROVIDERS) {
        return false
    }
    val names = ruleSet.providers.map { it.name }.toSet()
    return RuleUpdateWorker.REQUIRED_PROVIDERS.all { it in names }
}

/**
 * Downloads [urlString] with bounded time and size, enforcing HTTPS.
 *
 * Guards against a hostile or misbehaving endpoint: rejects non-HTTPS schemes,
 * caps connect/read time, caps response size (throws before buffering unbounded
 * data), and requires a 2xx response. Any failure surfaces as an exception so the
 * caller can retry rather than trust a partial or oversized payload. This function
 * does not verify the ruleset's authenticity — see the class-level KDoc above.
 */
internal fun fetchRuleset(
    urlString: String,
    maxBytes: Int = RuleUpdateWorker.MAX_BYTES,
    connectTimeoutMs: Int = RuleUpdateWorker.TIMEOUT_MS,
    readTimeoutMs: Int = RuleUpdateWorker.TIMEOUT_MS,
): String {
    require(urlString.startsWith("https://")) { "refusing non-HTTPS ruleset URL" }

    val connection = URL(urlString).openConnection() as HttpURLConnection
    return readBoundedResponse(connection, maxBytes, connectTimeoutMs, readTimeoutMs)
}

/**
 * Applies the timeout/size/status guards to an already-opened [HttpURLConnection] and
 * returns the decoded body. Split out from [fetchRuleset] so the guard behavior itself
 * (size cap, timeouts, status handling) can be exercised in tests against a plain-HTTP
 * loopback server, independent of the HTTPS-enforcement check.
 */
internal fun readBoundedResponse(
    connection: HttpURLConnection,
    maxBytes: Int = RuleUpdateWorker.MAX_BYTES,
    connectTimeoutMs: Int = RuleUpdateWorker.TIMEOUT_MS,
    readTimeoutMs: Int = RuleUpdateWorker.TIMEOUT_MS,
): String {
    try {
        connection.connectTimeout = connectTimeoutMs
        connection.readTimeout = readTimeoutMs
        connection.requestMethod = "GET"

        val responseCode = connection.responseCode
        if (responseCode !in 200..299) {
            throw IOException("HTTP $responseCode")
        }

        val buffer = ByteArray(8192)
        val output = java.io.ByteArrayOutputStream()
        connection.inputStream.use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                output.write(buffer, 0, read)
                if (output.size() > maxBytes) {
                    throw IOException("ruleset too large")
                }
            }
        }
        return output.toString("UTF-8")
    } finally {
        connection.disconnect()
    }
}
