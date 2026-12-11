package ru.campuslife.app

import android.text.Html
import android.text.style.URLSpan
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class SamgtuAndroidHtmlTest {
    @Test fun androidHtmlAndParserHandleRealNewsCards() {
        val html = javaClass.getResourceAsStream("/samgtu-news-2026-12-10.html")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val rendered = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT)
        val links = rendered.getSpans(0, rendered.length, URLSpan::class.java).map {
            LinkBounds(rendered.getSpanStart(it), rendered.getSpanEnd(it), it.url)
        }
        val result = parseSamgtuText(rendered.toString(), links)
        assertEquals(6, result.size)
        assertEquals(LocalDate.of(2026, 12, 8), result.first().date)
        assertEquals("Она отличается высокой точностью и может отключить аппарат в случае аварии", result.first().description)
        assertEquals(LocalDate.of(2026, 11, 23), result.last().date)
    }
}
