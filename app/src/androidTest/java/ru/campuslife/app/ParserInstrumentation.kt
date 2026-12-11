package ru.campuslife.app

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.text.Html
import android.text.style.URLSpan

/** Интеграционный тест Android Html и разбора ленты; выполняется только в тестовом APK. */
class ParserInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }
    override fun onStart() {
        val html = """
            <html><body><h1>Новости</h1>
            <div><p>08 Декабря 2026</p>
            <a href="/news/view/v-vuze-razrabotali-informacionno-izmeritelnuyu-sistemu-dlya-mashin-treniya">В вузе разработали информационно-измерительную систему для машин трения</a>
            <p>Она отличается высокой точностью и может отключить аппарат в случае аварии</p></div>
            <a href="https://example.com/">Посторонняя ссылка</a>
            <div><p>04 Декабря 2026</p>
            <a href="https://samgtu.ru/news/view/v-politexe-poyavitsya-novaya-molodezhnaya-laboratoriya">В Политехе появится новая молодежная лаборатория</a>
            <p>Ученые будут развивать перспективное направление материаловедения</p></div>
            </body></html>
        """.trimIndent()
        try {
            val rendered = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT)
            val links = rendered.getSpans(0, rendered.length, URLSpan::class.java).map {
                LinkBounds(rendered.getSpanStart(it), rendered.getSpanEnd(it), it.url)
            }
            val news = parseSamgtuText(rendered.toString(), links)
            check(news.size == 2) { "Expected 2 publications, got ${news.size}" }
            check(news[0].date.toString() == "2026-12-08") { "Wrong first date" }
            check(news[1].source.endsWith("v-politexe-poyavitsya-novaya-molodezhnaya-laboratoriya")) { "Wrong second link" }
            check(news.all { it.university == "Самарский политех" && it.description.length > 20 }) { "Missing required fields" }
            finish(Activity.RESULT_OK, Bundle().apply { putString("result", "HTML and source parser: OK (2 items)") })
        } catch (error: Throwable) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("error", error.toString()) })
        }
    }
}
