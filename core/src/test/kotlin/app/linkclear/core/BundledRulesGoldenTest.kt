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
        )

    @Test fun `bundled ruleset cleans real-world urls`() {
        for (c in cases) {
            assertEquals(c.clean, engine.cleanUrl(c.dirty).cleaned, "dirty: ${c.dirty}")
        }
    }
}
