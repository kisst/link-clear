package app.linkclear.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * End-to-end cases against the REAL bundled Link Clear ruleset (not a synthetic
 * one). Guards against regressions when the shipped ruleset is updated: if a
 * future ruleset stops stripping a common tracker — or starts eating a
 * meaningful param like `v`, `id`, or `q` — one of these breaks.
 */
class BundledRulesGoldenTest {
    private val engine = CleaningEngine(BundledRules.load())

    private data class Case(val dirty: String, val clean: String)

    private val cases =
        listOf(
            // Amazon: ref/keywords/qid/sr affiliate + search-context params stripped.
            Case(
                "https://www.amazon.com/dp/B08N5WRWNW/ref=sr_1_1?keywords=x&qid=123&sr=8-1",
                "https://www.amazon.com/dp/B08N5WRWNW",
            ),
            // YouTube: feature + utm_source stripped, the video id `v` preserved.
            Case(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ&feature=share&utm_source=nl",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            ),
            // Generic UTM campaign params stripped, real `id` preserved.
            Case(
                "https://example.com/article?utm_source=newsletter&utm_medium=email&id=42",
                "https://example.com/article?id=42",
            ),
            // Google search: utm stripped, the query `q` preserved.
            Case(
                "https://www.google.com/search?q=test&utm_source=x",
                "https://www.google.com/search?q=test",
            ),
            // Click-id trackers (fbclid, gclid) fully stripped.
            Case(
                "https://shop.example.com/p?fbclid=abc123&gclid=xyz",
                "https://shop.example.com/p",
            ),
            // Temu (added by Link Clear rules; missing upstream, ClearURLs/Rules#177).
            // Real-world link from that issue, session id anonymised.
            Case(
                "https://www.temu.com/hu-en/product-desc-601100171620802.html?_oak_mp_inf=%3D%3D" +
                    "&top_gallery_url=https%3A%2F%2Fimg.kwcdn.com%2Fproduct%2Ffancy%2Fa190ac1e.jpg" +
                    "&spec_gallery_id=6712626458&refer_page_sn=10005&refer_source=0&freesia_scene=1" +
                    "&_oak_freesia_scene=1&_oak_rec_ext_1=MjU0MjAw&_oak_gallery_order=385541317%2C1802937840" +
                    "&refer_page_el_sn=200024&refer_page_name=home&refer_page_id=10005_1755352576150_lhm1n9pvj8" +
                    "&_x_sessn_id=abc123defg",
                "https://www.temu.com/hu-en/product-desc-601100171620802.html",
            ),
            // Rules adopted from the upstream ClearURLs backlog by Link Clear rules.
            // X "Copy link" fingerprint `a` (plus the long-standing `s`).
            Case(
                "https://x.com/someone/status/2115653182814613911?a=uimaJy3bBcbyfnLBrjs&s=20",
                "https://x.com/someone/status/2115653182814613911",
            ),
            // Instagram share id `igsi`.
            Case(
                "https://www.instagram.com/reel/Db8u4REpzUb/?igsi=azBrY2s1NDd",
                "https://www.instagram.com/reel/Db8u4REpzUb/",
            ),
            // YouTube mobile-app share id `is`; the timestamp `t` preserved.
            Case(
                "https://youtu.be/dQw4w9WgXcQ?is=AbCdEfGh123&t=42",
                "https://youtu.be/dQw4w9WgXcQ?t=42",
            ),
            // Threads (new provider) sharer id `xmt`.
            Case(
                "https://www.threads.com/@someone/post/C1a2b3c4d5e?xmt=AQGzAbCdEf",
                "https://www.threads.com/@someone/post/C1a2b3c4d5e",
            ),
            // Global ad-click ids: TikTok ttclid, Google iOS gbraid; real `id` preserved.
            Case(
                "https://shop.example.com/p?id=7&ttclid=E.C.P.abc&gbraid=0AAA",
                "https://shop.example.com/p?id=7",
            ),
            // LinkedIn job search's background request needs its trk (upstream exception);
            // trk is still stripped on ordinary LinkedIn links.
            Case(
                "https://www.linkedin.com/flagship-web/jobs/search-results/?trk=abc&keywords=kotlin",
                "https://www.linkedin.com/flagship-web/jobs/search-results/?trk=abc&keywords=kotlin",
            ),
            Case(
                "https://www.linkedin.com/jobs/view/1?trk=abc",
                "https://www.linkedin.com/jobs/view/1",
            ),
            // Instagram's link wrapper resolves to its http(s) target.
            Case(
                "https://l.instagram.com/?u=https%3A%2F%2Fexample.com%2Fpage&e=AT0abc",
                "https://example.com/page",
            ),
            // Bing's click tracking keeps the destination base64url-encoded in `u`
            // (a declared redirect rule; a plain redirection can't decode it).
            Case(
                "https://www.bing.com/ck/a?!&&p=6e5c1f2b&ptn=3&ver=2" +
                    "&u=a1aHR0cHM6Ly9lbi53aWtpcGVkaWEub3JnL3dpa2kvVVJM&ntb=1",
                "https://en.wikipedia.org/wiki/URL",
            ),
            // Outlook Safe Links wraps the destination in `url`; trackers on the
            // destination are removed after unwrapping.
            Case(
                "https://nam12.safelinks.protection.outlook.com/?data=05%7C02" +
                    "&url=https%3A%2F%2Fexample.com%2Fnews%3Fid%3D42%26utm_source%3Dmail&reserved=0",
                "https://example.com/news?id=42",
            ),
        )

    @Test fun `bundled ruleset cleans real-world urls`() {
        for (c in cases) {
            assertEquals(c.clean, engine.cleanUrl(c.dirty).cleaned, "dirty: ${c.dirty}")
        }
    }
}
