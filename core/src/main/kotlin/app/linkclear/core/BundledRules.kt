package app.linkclear.core

object BundledRules {
    /**
     * The default ruleset shipped in the APK: a snapshot of Link Clear rules
     * (github.com/kisst/link-clear-rules, a fork of ClearURLs), refreshed with
     * `scripts/update-bundled-rules.sh`. Its source commit is in `linkclear/SOURCE`.
     */
    const val DEFAULT_RESOURCE = "/linkclear/data.min.json"

    fun load(): RuleSet = RuleLoader.parse(readResource(DEFAULT_RESOURCE))

    fun readResource(path: String): String {
        val stream =
            javaClass.getResourceAsStream(path)
                ?: error("bundled $path missing from resources")
        return stream.bufferedReader().use { it.readText() }
    }
}
