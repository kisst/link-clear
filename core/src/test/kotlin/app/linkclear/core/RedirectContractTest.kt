package app.linkclear.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

/**
 * Cases ported from the ClearURLs add-on's redirect contract
 * (tests/redirect-decoder.contract.test.cjs in ClearURLs/Addon), so that a
 * rule resolves to the same destination in the app as in the browser.
 * Assertions are on one redirect hop, before any parameter cleaning.
 */
class RedirectContractTest {
    private fun engine(json: String) = CleaningEngine(RuleLoader.parse(json))

    private val legacy =
        engine(
            """
            {"providers":{
              "capture":{"urlPattern":"^https?://wrapper\\.test/",
                "redirections":["^https?://wrapper\\.test/\\?target=([\\s\\S]*)$"]},
              "sequence":{"urlPattern":"^https?://wrapper\\.test/",
                "redirections":["^https?://wrapper\\.test/\\?first=([^&]*)&second=([^&]+)$",
                                "^https?://wrapper\\.test/\\?first=[^&]*&second=(.+)$"]}
            }}
            """.trimIndent(),
        )

    private fun encode(value: String) = RedirectCodecs.urlEncode(value)

    private fun delay(value: String) = encode(encode(value))

    private fun wrapValue(
        value: String,
        depth: Int,
    ): String = if (depth == 0) value else wrapValue(encode(value), depth - 1)

    /** URLSearchParams serialisation (application/x-www-form-urlencoded). */
    private fun formEncode(value: String): String {
        val out = StringBuilder()
        for (b in value.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xff).toChar()
            when {
                c == ' ' -> out.append('+')
                c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "*-._" -> out.append(c)
                else -> out.append("%%%02X".format(c.code))
            }
        }
        return out.toString()
    }

    private fun b64(value: String) = Base64.getEncoder().encodeToString(value.toByteArray())

    private fun b64url(value: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray())

    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

    private fun b64url(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun assertLegacy(
        capture: String,
        expected: String?,
        label: String = capture,
    ) = assertEquals(expected, legacy.redirectOnce("https://wrapper.test/?target=$capture"), label)

    private val opaqueLegacyCapture = "https://example.com%3Fq%FF%26x%3D1"
    private val opaqueLegacyTarget = "https://example.com?q%FF&x=1"

    @Test fun `legacy retains literal http destinations and validates their hosts`() {
        for (target in listOf(
            "http://example.com", "https://example.com", "https://example.com/", "https://example.com/index.html",
            "http://example.com?", "http://example.com#", "http://example.com/?q=", "http://example.com/#",
            "http://example.com?#", "HTTPS://HTTPBIN.ORG/path",
            "http://127.0.0.1:8080/a", "https://[2001:db8::1]:8443/a",
            "https:///example.test/path", "https://example.test\\path", "https://example.test/straße?q=grüß",
        )) {
            assertLegacy(target, target)
        }
    }

    @Test fun `legacy decodes until no percent layer changes the destination`() {
        for ((target, expected) in listOf(
            "HTTPS://User:Pass@Example.COM:8443/a%2Fb?keep=a%26b&data=x%2By#bookmark%23part" to
                "HTTPS://User:Pass@Example.COM:8443/a/b?keep=a&b&data=x+y#bookmark#part",
            "HTTPS://exämplé.test" to "HTTPS://exämplé.test",
            "https://example.test:8443/a%252Fb?q=a%2526b" to "https://example.test:8443/a/b?q=a&b",
            "https://example.test/?next=https%3A%2F%2Fother.test%2Fa%252Fb" to
                "https://example.test/?next=https://other.test/a/b",
            "//example.test/a%2Fb?q=a%26b" to "http://example.test/a/b?q=a&b",
            "example.test/a%2Fb?q=a%26b" to "http://example.test/a/b?q=a&b",
        )) {
            for (depth in 0..3) assertLegacy(wrapValue(target, depth), expected, "depth $depth: $target")
        }
    }

    @Test fun `legacy opens separators in mixed and partially wrapped captures`() {
        for ((capture, expected) in listOf(
            "HTTPS%3A//example.test/a%2Fb?q=a%26b" to "HTTPS://example.test/a/b?q=a&b",
            "HTTPS%3A/%2Fexample.test/a%2Fb?q=a%26b" to "HTTPS://example.test/a/b?q=a&b",
            "HTTPS%3A%2F/example.test/a%2Fb?q=a%26b" to "HTTPS://example.test/a/b?q=a&b",
            "https://example.com%2Fguide?q=a%26b" to "https://example.com/guide?q=a&b",
            "https://example.com%3Fq%3Da%26x%3D1" to "https://example.com?q=a&x=1",
            "https://example.com%3Fq%26x%3D1" to "https://example.com?q&x=1",
            "https://example.com%2Fp%23frag" to "https://example.com/p#frag",
            "https://example.test%2Fstraße%2Fguide" to "https://example.test/straße/guide",
            "https://example.test%252Fa%25252Fb" to "https://example.test/a/b",
            "https://example.test%25%32%46path?q=1" to "https://example.test/path?q=1",
            "h%74tps%3A%2F%2Fexample.test%2Fa" to "https://example.test/a",
            "https://%2565xample.test/a%2Fb" to "https://example.test/a/b",
            "https://example.test%3A%38%34%34%33/a" to "https://example.test:8443/a",
            "https://%5B2001%3Adb8%3A%3A%31%5D%3A8443/a%2Fb" to "https://[2001:db8::1]:8443/a/b",
            formEncode("https://example.test/a b!?q=a+b#data%26x") to "https://example.test/a+b!?q=a+b#data&x",
        )) {
            assertLegacy(capture, expected)
        }
    }

    @Test fun `legacy completes network and host paths after decoding`() {
        for ((capture, expected) in listOf(
            "example.test%2Fguide%23notes%2520team" to "http://example.test/guide#notes team",
            "HTTPBIN.ORG/path" to "http://HTTPBIN.ORG/path",
            "https%2Ffile" to "http://https/file",
            "https-gateway.example.com/path" to "http://https-gateway.example.com/path",
            "127.0.0.1:8080/a%2Fb" to "http://127.0.0.1:8080/a/b",
            "[2001:db8::1]:8443/a%2Fb?q=a%26b" to "http://[2001:db8::1]:8443/a/b?q=a&b",
            "user:password@example.test/a%2Fb?q=a%26b" to "http://user:password@example.test/a/b?q=a&b",
            "user:password@example.test?view=summary" to "http://user:password@example.test?view=summary",
        )) {
            assertLegacy(capture, expected)
        }
    }

    @Test fun `legacy rejects raw controls in the capture and after every decode pass`() {
        for ((raw, escaped) in listOf(
            "\t" to "%09",
            "\n" to "%0A",
            "\r" to "%0D",
            "\u0000" to "%00",
            "\u007f" to "%7F",
            "\u0080" to "%C2%80",
            "\u0085" to "%C2%85",
            "\u009f" to "%C2%9F",
        )) {
            val rawTarget = "https://example.test/a?q=x${raw}y"
            val escapedTarget = "https://example.test/a$escaped?q=x${escaped}y#$escaped"
            for (depth in 0..3) {
                assertLegacy(wrapValue(rawTarget, depth), null, "raw $escaped depth $depth")
                assertLegacy(wrapValue(escapedTarget, depth), null, "escaped $escaped depth $depth")
            }
        }
        assertLegacy("https://example.test/a?q=x%25%30%41y", null)
        assertLegacy("https://example.test/a?q=x%25%43%32%25%38%35y", null)
        assertLegacy("https%3A//example.test/path%250Atail", null)
        assertLegacy(encode(formEncode("https://example.test/foo bar\u0085baz!")), null)
    }

    @Test fun `legacy restores the narrow opaque-byte query exception`() {
        for (depth in 0..3) assertLegacy(wrapValue(opaqueLegacyCapture, depth), opaqueLegacyTarget, "depth $depth")
    }

    private val invalidTargets =
        listOf(
            "", " ", "/", "//", "?x", "#f", "http:", "https:", "https://", "https:/example.com", "https:example.com",
            "https-not-a-url", "HTTPS-NOT-A-URL", "https-example.com%2Fbad",
            "https://%FF.example.com/", "https://[invalid]/", "https://example.com:65536/",
            "https://example.test/a%FFb?q=x%FF#frag%FF", "https://example.test/a%G0b?q=x%A#x%C0%AF%ED%A0%80",
            "https://example.test/%25", "https://example.test/a%2525", "https://example.test/?q=%C0%AF",
            opaqueLegacyTarget, "https://example.com%3Fq%FF%26x%3D1%26y%3D2", "https://example.com%3Fq%FF",
            "ftp://example.test/a", "file:///etc/passwd", "mailto:user@example.test",
            "javascript:alert(1)", "data:text/html,test", "ws://example.test/socket", "urn:123", "mailto:123", "ftp:21",
            "mailto:user@example.test?subject=hi", "f%74p%3A%2F%2Fexample.test%2Fa",
            "ftp%25%32%35%33%41%252F%252Fexample.test",
            "https%3A%2F%2Fexample.test%2Fa\ud800",
        )

    @Test fun `legacy rejects invalid targets and unsupported schemes`() {
        for (target in invalidTargets) assertLegacy(target, null, "\"$target\"")
        for (target in listOf(
            "ftp://example.test/a",
            "file:///etc/passwd",
            "mailto:user@example.test",
            "javascript:alert(1)",
            "data:text/html,test",
            "ws://example.test/socket",
        )) {
            for (depth in 1..3) assertLegacy(wrapValue(target, depth), null, "depth $depth: $target")
        }
    }

    @Test fun `legacy falls through an invalid first rule and prefers a valid first rule`() {
        val expected = "https://example.test/good?q=a&b"
        val next = "https://example.test/good?q=a%26b"
        for (target in invalidTargets.filter { '&' !in it }) {
            assertEquals(
                expected,
                legacy.redirectOnce("https://wrapper.test/?first=$target&second=${encode(next)}"),
                target,
            )
        }
        assertEquals(
            expected,
            legacy.redirectOnce("https://wrapper.test/?first=${encode(next)}&second=https%3A%2F%2Fother.test%2F"),
        )
    }

    private fun rule(
        id: String,
        regex: String,
        steps: List<String> = emptyList(),
        defaultScheme: String? = null,
    ): String {
        val pre = steps.joinToString(",") { """{"type":"$it","inputs":[1]}""" }
        val scheme = defaultScheme?.let { ""","defaultScheme":"$it"""" } ?: ""
        return """{"id":"$id","match":{"regex":${jsonString(
            regex,
        )},"caseSensitive":false},"preprocessors":[$pre]$scheme}"""
    }

    private fun jsonString(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun explicit(
        rules: List<String>,
        redirections: List<String> = emptyList(),
    ) = engine(
        """{"providers":{"explicit":{"urlPattern":"^https://explicit\\.test/",
           "redirections":[${redirections.joinToString(",") { jsonString(it) }}],
           "redirectRules":[${rules.joinToString(",")}]}}}""",
    )

    @Test fun `declared codecs decode only the specified layers`() {
        val names =
            listOf(
                "raw" to emptyList(),
                "percent" to listOf("urlDecode"),
                "twice" to listOf("urlDecode", "urlDecode"),
                "form" to listOf("formDecode"),
                "base64" to listOf("base64Decode"),
                "base64url" to listOf("base64UrlDecode"),
                "chain" to listOf("urlDecode", "base64UrlDecode"),
                "form-chain" to listOf("urlDecode", "formDecode"),
            )
        val e =
            explicit(
                names.map {
                        (id, steps) ->
                    rule(id, "^https://explicit\\.test/$id\\?target=([\\s\\S]+)$", steps)
                },
            )
        val opaque = "https://EXAMPLE.test/a%2Fb?q=a%26b#legacy%FF"
        val rawControls = "https://example.test/foo\nbar!"
        val escapedControls = "https://example.test/foo%0Abar!"
        val rawC1 = "https://example.test/foo\u0085bar!"
        val formTarget = "https://example.test/a?q=left right&plus=+#data%26x"
        val targetWithPlus = "https://example.test/a?q=left+right&plus=+#data%26x"
        val encodedForm = formEncode(formTarget)
        val base64Target = "https://example.test/🐶/é?x=%2B"
        val invalidUtf8 = "https://example.test/".toByteArray() + byteArrayOf(0xff.toByte())

        for (case in listOf(
            listOf("raw URL preserves escapes", "raw", opaque, opaque),
            listOf(
                "raw URL preserves existing authority",
                "raw",
                "https://user%2Fname@example.test/a",
                "https://user%2Fname@example.test/a",
            ),
            listOf("raw mode rejects an encoded URL", "raw", encode(opaque), null),
            listOf("percent unwraps exactly once", "percent", encode(opaque), opaque),
            listOf("percent preserves literal plus", "percent", encodedForm, targetWithPlus),
            listOf(
                "percent opens an ambiguous query separator",
                "percent",
                "https://example.com%3Fq%3Da%26x%3D1",
                "https://example.com?q=a&x=1",
            ),
            listOf(
                "percent leaves an inner escape",
                "percent",
                encode("https://example.test/a%252Fb"),
                "https://example.test/a%252Fb",
            ),
            listOf("one step cannot unwrap two layers", "percent", delay(opaque), null),
            listOf("two steps unwrap two layers", "twice", delay(opaque), opaque),
            listOf("two steps reject an invalid inner UTF-8 escape", "twice", encode(opaque), null),
            listOf("percent rejects malformed triplet", "percent", "https%3A%2F%2Fexample.test%2Fa%G0", null),
            listOf("percent rejects malformed UTF-8", "percent", "https%3A%2F%2Fexample.test%2Fa%FF", null),
            listOf("form decodes plus as space", "form", encodedForm, formTarget),
            listOf("form rejects malformed escapes", "form", "https%3A%2F%2Fexample.test%2Fa%ZZ", null),
            listOf("base64 decodes UTF-8", "base64", b64(base64Target), base64Target),
            listOf("base64url decodes unpadded UTF-8", "base64url", b64url(base64Target), base64Target),
            listOf("base64 rejects the URL-safe alphabet", "base64", b64url(base64Target), null),
            listOf("base64url rejects the standard alphabet", "base64url", b64(base64Target), null),
            listOf("base64 rejects excess padding", "base64", b64(base64Target) + "=", null),
            listOf("base64url rejects excess padding", "base64url", b64url(base64Target) + "===", null),
            listOf(
                "base64 rejects whitespace",
                "base64",
                b64(base64Target).let { it.take(4) + " " + it.drop(4) },
                null,
            ),
            listOf("base64 rejects invalid UTF-8", "base64", b64(invalidUtf8), null),
            listOf("base64url rejects invalid UTF-8", "base64url", b64url(invalidUtf8), null),
            listOf("percent then base64url in order", "chain", "%61" + b64url(base64Target).drop(1), base64Target),
            listOf("percent then form", "form-chain", encode(encodedForm), formTarget),
            listOf("raw mode rejects a raw LF", "raw", rawControls, null),
            listOf("percent rejects a decoded LF", "percent", encode(rawControls), null),
            listOf("two percent steps reject a decoded LF", "twice", delay(rawControls), null),
            listOf("one step keeps an escaped LF", "percent", encode(escapedControls), escapedControls),
            listOf(
                "a form layer keeps an escaped LF",
                "form-chain",
                encode(formEncode(escapedControls)),
                escapedControls,
            ),
            listOf("a second form layer rejects a raw LF", "form-chain", encode(formEncode(rawControls)), null),
            listOf("base64 rejects a decoded LF", "base64", b64(rawControls), null),
            listOf("base64url rejects a decoded C1 control", "base64url", b64url(rawC1), null),
        )) {
            val (label, id, capture) = case
            assertEquals(case[3], e.redirectOnce("https://explicit.test/$id?target=$capture"), label as String)
        }
    }

    @Test fun `declared rules complete a missing scheme only when asked`() {
        val e =
            explicit(
                listOf(
                    rule("no-default", "^https://explicit\\.test/none\\?target=([^&]+)", listOf("urlDecode")),
                    rule("http-default", "^https://explicit\\.test/http\\?target=([^&]+)", listOf("urlDecode"), "http"),
                    rule(
                        "https-default",
                        "^https://explicit\\.test/https\\?target=([^&]+)",
                        listOf("urlDecode"),
                        "https",
                    ),
                    rule("fallback", "[?&]fallback=([^&]+)", listOf("urlDecode")),
                ),
            )
        val fallback = "https://fallback.test/a%2Fb"
        for (case in listOf(
            listOf("https", "example.test/a%2Fb", "https://example.test/a%2Fb", false),
            listOf("https", "//example.test/a%2Fb", "https://example.test/a%2Fb", false),
            listOf("http", "example.test/a%2Fb", "http://example.test/a%2Fb", false),
            listOf("https", "example.test:8443/a", "https://example.test:8443/a", false),
            listOf("https", "[2001:db8::1]:8443/a", "https://[2001:db8::1]:8443/a", false),
            listOf("https", "http://example.test/a%2Fb", "http://example.test/a%2Fb", false),
            listOf("http", "https://example.test/a%2Fb", "https://example.test/a%2Fb", false),
            listOf("none", "example.test/a", null, false),
            listOf("none", "//example.test/a", null, false),
            listOf("https", "../example.test/a", null, false),
            listOf("https", "%2E%2E/example.test/a", null, false),
            listOf("https", "/example.test/a", null, false),
            listOf("https", "https:/example.test/a", null, false),
            listOf("https", "ftp://example.test/a", null, false),
            listOf("https", "mailto:user@example.test", null, false),
            listOf("https", "urn:123", null, false),
            listOf("https", "https:/example.test/a", fallback, true),
            listOf("https", "ftp://example.test/a", fallback, true),
        )) {
            val (name, target, expected) = case
            val extra = if (case[3] as Boolean) "&fallback=${encode(fallback)}" else ""
            val url = "https://explicit.test/$name?target=${encode(target as String)}$extra"
            assertEquals(expected, e.redirectOnce(url), "$name $target")
        }
    }

    @Test fun `declared precedence, shadowing and fallthrough`() {
        val shared = "^https://explicit\\.test/\\?(?:[^&]*&)*first=([^&]+)"
        val unknown = "[?&]unknown=([^&]+)"
        val duplicate = "[?&]duplicate=([^&]+)"
        val e =
            explicit(
                listOf(
                    rule("invalid-regex", "("),
                    rule("first", shared, listOf("unknown")),
                    rule("unknown-operation", unknown, listOf("unknown")),
                    rule("invalid-scheme", "[?&]badScheme=([^&]+)", emptyList(), "ftp"),
                    rule("first", shared, listOf("urlDecode")),
                    rule("first", duplicate, listOf("urlDecode")),
                    rule("next", "[?&]next=([^&]+)", listOf("urlDecode")),
                ),
                redirections = listOf("[?&]legacy=([^&]+)", shared, unknown, duplicate),
            )
        val legacyTarget = "https://legacy.test/a/b"
        val first = "https://first.test/a%2Fb"
        val next = "https://next.test/a%2Fb"
        val invalid = "https://invalid.test/a%FF"
        for ((query, expected) in listOf(
            "legacy=$legacyTarget&first=${encode(first)}" to first,
            "next=${encode(next)}&first=${encode(first)}" to first,
            "first=$invalid&next=${encode(next)}&legacy=$legacyTarget" to next,
            "first=$invalid&legacy=$legacyTarget" to legacyTarget,
            "first=$invalid" to null,
            "unknown=$first&next=${encode(next)}" to next,
            "unknown=$legacyTarget" to legacyTarget,
            "duplicate=$legacyTarget" to legacyTarget,
            "badScheme=$first&next=${encode(next)}" to next,
        )) {
            assertEquals(expected, e.redirectOnce("https://explicit.test/?$query"), query)
        }
    }

    @Test fun `declared rules sharing a regex use the first usable one and shadow legacy`() {
        val shared = "^https://explicit\\.test/\\?target=([^&]+)$"
        val e =
            explicit(
                listOf(rule("decode-target", shared, listOf("urlDecode")), rule("literal-target", shared)),
                listOf(shared),
            )
        val opaque = "https://destination.test/a%FF"
        val escaped = "https://destination.test/a%2Fb"
        assertEquals(opaque, e.redirectOnce("https://explicit.test/?target=$opaque"))
        assertEquals("https://destination.test/a/b", e.redirectOnce("https://explicit.test/?target=$escaped"))
        assertEquals(null, e.redirectOnce("https://explicit.test/?target=${delay(escaped)}"))
    }

    @Test fun `declared rules resolve selected captures into a template`() {
        val e =
            explicit(
                listOf(
                    """{"id":"compose","match":{"regex":"[?&]host=([^&]+)&path=([^&]+)&ref=([^&]+)$"},
                       "preprocessors":[{"type":"urlDecode","inputs":[1,2]},{"type":"base64Encode","inputs":[3]},
                                        {"type":"urlEncode","inputs":[2,3]}],
                       "replacePattern":"https://§1§/§2§?ref=§3§"}""",
                    """{"id":"optional","match":{"regex":"[?&]path=([^&]*)(?:&query=([^&]*))?$"},
                       "replacePattern":"https://destination.test/§1§?q=§2§"}""",
                    """{"id":"all-captures","match":{"regex":"[?&]piece=([^&]*)(?:&other=([^&]*))?$"},
                       "preprocessors":[{"type":"urlDecode","inputs":"all"}],
                       "replacePattern":"https://destination.test/§1§?q=§2§"}""",
                    """{"id":"constant","match":{"regex":"[?&]fixed$","caseSensitive":true},
                       "replacePattern":"https://destination.test/fixed"}""",
                ),
            )
        val ref = "Grüße"
        val encodedRef = encode(b64(ref))
        for ((query, expected) in listOf(
            "host=destination%2Etest&path=a%2Fb&ref=$ref" to "https://destination.test/a%2Fb?ref=$encodedRef",
            "path=&query=" to "https://destination.test/?q=",
            "path=present" to null,
            "piece=a%252Fb&other=x%2526y" to "https://destination.test/a%2Fb?q=x%26y",
            "piece=a%252Fb" to null,
            "fixed" to "https://destination.test/fixed",
            "Fixed" to null,
        )) {
            assertEquals(expected, e.redirectOnce("https://explicit.test/?$query"), query)
        }
    }

    @Test fun `google legacy results and fallthrough with the bundled rules`() {
        val google = CleaningEngine(BundledRules.load())
        val searchURL = "https://www.google.com/url?q="
        val searchTarget = "https://example.test%2Fguide%23notes?q=x%2By"
        val expectedSearch = "https://example.test/guide#notes?q=x+y"
        val expectedAd = "https://fallback.test/a/b?q=x"
        val adParameter = "&adurl=" + encode("https://fallback.test/a%2Fb?q=x")
        val encodedHttpsPrefix = "https%25%32%35%33%41%252F%252F"
        val formTarget = "https://example.test/docs/chapter(1)/page?q=summary#intro"
        val cases =
            mutableListOf<Pair<String, String?>>(
                searchURL + searchTarget to expectedSearch,
                "https://www.google.com/redirect?adurl=https://example.test%3Fq%26x%3D1" to
                    "https://example.test?q&x=1",
                "https://www.google.com/amp/s/example.test%2Fguide%23notes" to "http://example.test/guide#notes",
                searchURL + searchTarget + adParameter to expectedSearch,
                searchURL + encodedHttpsPrefix + "example.test" + adParameter to "https://example.test",
                searchURL + encodedHttpsPrefix + "example.test/a%2Fb?q=x%252By" to "https://example.test/a/b?q=x+y",
                searchURL + "https://user@name@example.test/path" to "https://user@name@example.test/path",
                searchURL + "https://example.test%3Fq%40b" + adParameter to "https://example.test?q@b",
                searchURL + "https://first.test:99999%2Fpath%40second.test/a" + adParameter to expectedAd,
                searchURL + "https://first.test%3A%399999%2Fpath%40second.test/a" + adParameter to expectedAd,
                searchURL + "https://%FF%2Fleft%40first.test%2Fignored%40second.test/a" + adParameter to expectedAd,
                searchURL + formEncode(formTarget) to formTarget,
                searchURL + "https://example.test%3Fone%3D1%26two%3D2" to "https://example.test?one=1&two=2",
                searchURL + "https://example.test%2Fguide%2Ffile%3Fq%3Da%2526b" to
                    "https://example.test/guide/file?q=a&b",
                searchURL + "https://example.test%252Fa%3Fa%3D1%26b%3D2" to "https://example.test/a?a=1&b=2",
                searchURL + "https://example.com%3Fq%3Da=b" to "https://example.com?q=a=b",
                searchURL + "https://example.com%3Fq=a%3Db" to "https://example.com?q=a=b",
                searchURL + "https://example.com%3Fq%3Dx%FF%2B%26b%3Dc" + adParameter to expectedAd,
                searchURL + opaqueLegacyCapture + adParameter to opaqueLegacyTarget,
            )
        for (invalid in listOf(
            delay("https://example.test/a?q=x\ny"),
            delay("https://example.test/a?q=x\u0085y"),
            encode(formEncode("https://example.test/foo%0Abar!")),
            encode(formEncode("https://example.test/foo bar\nbaz!")),
            "https%3A//example.test/foo%25%43%32%25%38%35bar",
        )) {
            cases += searchURL + invalid to null
            cases += searchURL + invalid + adParameter to expectedAd
            cases += searchURL + searchTarget + "&adurl=" + invalid to expectedSearch
        }
        for ((url, expected) in cases) assertEquals(expected, google.redirectOnce(url), url)
    }

    @Test fun `seeded legacy captures never produce invalid urls or raw controls`() {
        val alphabet =
            listOf("%", "25", "FF", "2F", "/", "?", "&", "=", "#", "+", ":", "@", "\\", " ", "A", "\n", "%C2%85")
        val bases =
            listOf(
                "HTTPS://example.test/",
                "https://example.com%2Fguide%3Fq%3D",
                "https%3A%2F%2Fexample.com%2F",
                "//example.test/",
                "example.test/",
                "https://%5B2001%3Adb8%3A%3A1%5D%3A8443%2F",
                "https-not-a-url",
            )
        var seed = 0x4c8a91L

        fun next(): Long {
            seed = (seed * 1664525 + 1013904223) and 0xffffffffL
            return seed
        }
        repeat(256) { index ->
            var target = bases[(next() % bases.size).toInt()]
            val cap = 32 + (seed % 225).toInt()
            var length = 0
            while (length < 64 && target.length < cap) {
                target += alphabet[(next() % alphabet.size).toInt()]
                length++
            }
            target = target.take(256)
            val value = legacy.redirectOnce("https://wrapper.test/?target=$target") ?: return@repeat
            assertTrue(Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(value), "mutation $index: $target")
            assertNotNull(RedirectDecoder.validateDeclaredTarget(value, null), "mutation $index: $target")
            assertTrue(!Regex("[\\u0000-\\u001f\\u007f-\\u009f]").containsMatchIn(value), "mutation $index")
        }
    }
}
