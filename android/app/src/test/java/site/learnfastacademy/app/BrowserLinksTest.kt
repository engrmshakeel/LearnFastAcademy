package site.learnfastacademy.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import site.learnfastacademy.app.ui.browser.opensInApp

/** v2.2: which links open in the built-in browser and which go to the phone's own apps. */
class BrowserLinksTest {
    @Test fun webPagesOpenInApp() {
        listOf("https://www.dawn.com/news/123", "http://tribune.com.pk/story/1", "https://www.bbc.com/urdu/articles/x",
            "https://news.google.com/rss/articles/abc?oc=5", " https://hec.gov.pk/ ").forEach { assertTrue(it, opensInApp(it)) }
    }
    @Test fun otherAppsAndSchemesGoOutside() {
        listOf("https://www.youtube.com/watch?v=1", "https://youtu.be/1", "https://wa.me/923001234567", "https://play.google.com/store",
            "https://m.facebook.com/x", "tel:03001234567", "mailto:a@b.c", "intent://x", "javascript:alert(1)", "file:///sdcard/a",
            "content://x", "not a link", "", "https://").forEach { assertFalse(it, opensInApp(it)) }
    }
}
