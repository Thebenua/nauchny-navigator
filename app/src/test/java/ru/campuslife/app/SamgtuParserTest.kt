package ru.campuslife.app

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SamgtuParserTest {
    private fun link(text: String, title: String, url: String): LinkBounds {
        val start = text.indexOf(title)
        return LinkBounds(start, start + title.length, url)
    }

    @Test fun parsesCardsExtractedFromRealUniversityPage() {
        // Поля девяти карточек с официальной страницы, полученной 10.12.2026.
        // Строки имитируют отображённый текст, а не проверяют Android Html.fromHtml.
        val rows = javaClass.getResourceAsStream("/samgtu-news-2026-12-10.tsv")!!
            .bufferedReader(Charsets.UTF_8).useLines { lines -> lines.map { it.split('\t') }.toList() }
        val text = StringBuilder()
        val links = mutableListOf<LinkBounds>()
        for ((date, title, description, url) in rows) {
            text.append(date).append('\n')
            val start = text.length
            text.append(title)
            links.add(LinkBounds(start, text.length, url))
            text.append('\n').append(description).append('\n')
        }
        val result = parseSamgtuText(text.toString(), links)
        assertEquals(6, result.size)
        assertEquals(LocalDate.of(2026, 12, 8), result.first().date)
        assertEquals(rows[1][2], result.first().description)
        assertEquals("https://samgtu.ru" + rows.last()[3], result.last().source)
    }

    @Test fun findsScienceNewsWithDateSummaryAndOfficialLink() {
        val title = "В Политехе создадут молодёжную лабораторию материаловедения"
        val text = "Новости\n04 Декабря 2026\n$title\nУчёные будут исследовать углеродные нанотрубки.\n"
        val result = parseSamgtuText(text, listOf(link(text, title, "/news/view/new-laboratory")))
        assertEquals(1, result.size)
        assertEquals(LocalDate.of(2026, 12, 4), result.single().date)
        assertEquals("https://samgtu.ru/news/view/new-laboratory", result.single().source)
        assertEquals("Учёные будут исследовать углеродные нанотрубки.", result.single().description)
    }

    @Test fun rejectsNonScienceInvalidDateAndForeignLinks() {
        val title = "Учёные разработали новый материал"
        val ordinary = "Студенты отметили день рождения"
        val text = "42 Марта 2026\n$title\nОписание исследования достаточно длинное.\n01 Мая 2026\n$ordinary\nОписание события достаточно длинное.\n"
        val links = listOf(link(text, title, "/news/view/bad-date"), link(text, ordinary, "/news/view/party"), link(text, title, "https://example.com/news/view/fake"))
        assertTrue(parseSamgtuText(text, links).isEmpty())
    }

    @Test fun doesNotUseAnOldDateFromUnrelatedPageContent() {
        val title = "Учёные разработали новый материал"
        val text = "01 Января 2026\n" + "Текст без даты. ".repeat(30) + title + "\nОписание исследования достаточно длинное."
        assertTrue(parseSamgtuText(text, listOf(link(text, title, "/news/view/old-date"))).isEmpty())
    }
    @Test fun ignoresAncillaryLinksBetweenHeadlineAndSummary() {
        val title = "В вузе разработали информационно-измерительную систему для машин трения"
        val more = "Читать полностью"
        val text = "08 Декабря 2026\n$title\n$more\nОна отличается высокой точностью и может отключить аппарат в случае аварии\n"
        val links = listOf(link(text, title, "/news/view/system"), link(text, more, "/news/view/system"))
        val result = parseSamgtuText(text, links)
        assertEquals(1, result.size)
        assertEquals("Она отличается высокой точностью и может отключить аппарат в случае аварии", result.single().description)
    }

    @Test fun missingSummaryCannotBorrowTheNextArticle() {
        val first = "В Политехе создали реактор для получения водорода"
        val second = "В Политехе появится новая научная лаборатория"
        val text = "23 Ноября 2026\n$first\n04 Декабря 2026\n$second\nУчёные исследуют углеродные материалы."
        val links = listOf(link(text, first, "/news/view/reactor"), link(text, second, "/news/view/lab"))
        val result = parseSamgtuText(text, links)
        assertEquals(listOf(second), result.map { it.title })
    }

    @Test fun handlesObservedSamgtuNewsLayoutAndSidebarLinks() {
        val first = "В вузе разработали информационно-измерительную систему для машин трения"
        val unrelated = "Политех участвует в развитии университетских кампусов"
        val second = "В Политехе появится новая молодежная лаборатория"
        val text = """
            09 Декабря 2026
            Вуз получил высокую оценку условий образовательной деятельности
            Объявления
            12 Октября 2026
            Канал «Историческая правда»
            08 Декабря 2026
            $first
            Она отличается высокой точностью и может отключить аппарат в случае аварии
            07 Декабря 2026
            $unrelated
            Эксперты вуза представили решения на специализированном форуме
            04 Декабря 2026
            $second
            Ученые будут развивать перспективное направление материаловедения
        """.trimIndent()
        val links = listOf(
            link(text, "Вуз получил высокую оценку условий образовательной деятельности", "/news/view/education"),
            link(text, "Канал «Историческая правда»", "https://example.com/sidebar"),
            link(text, first, "/news/view/v-vuze-razrabotali-informacionno-izmeritelnuyu-sistemu-dlya-mashin-treniya"),
            link(text, unrelated, "/news/view/campuses"),
            link(text, second, "/news/view/v-politexe-poyavitsya-novaya-molodezhnaya-laboratoriya")
        )
        val result = parseSamgtuText(text, links)
        assertEquals(listOf(first, second), result.map { it.title })
        assertEquals(listOf(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 4)), result.map { it.date })
        assertTrue(result.none { it.description.contains("Объявления") || it.description.contains("Канал") })
    }

    @Test fun handlesNonBreakingSpacesWithoutChangingLinkOffsets() {
        val title = "В Политехе разработали новый материал"
        val text = "08\u00a0Декабря\u202f2026\n$title\nУчёные исследуют прочность нового материала."
        val result = parseSamgtuText(text, listOf(link(text, title, "/news/view/new-material")))
        assertEquals(1, result.size)
        assertEquals(LocalDate.of(2026, 12, 8), result.single().date)
        assertEquals(title, result.single().title)
    }

    @Test fun recognizesScienceNounInCurrentUniversityHeadline() {
        val title = "Политех вновь включен в рейтинг междисциплинарной науки"
        val text = "25 Ноября 2026\n$title\nРейтинг оценивает научную работу на стыке разных дисциплин."
        val result = parseSamgtuText(text, listOf(link(text, title, "/news/view/politex-vnov-vklyuchen-v-rejting-mezhdisciplinarnoj-nauki")))
        assertEquals(1, result.size)
        assertEquals(LocalDate.of(2026, 11, 25), result.single().date)
    }

    @Test fun eventDateInsideSummaryIsNotTreatedAsNextPublication() {
        val first = "В Политехе состоится научная конференция"
        val second = "Учёные разработали новый материал"
        val summary = "Конференция пройдет 21 декабря 2026 года в Самаре."
        val text = "08 Декабря 2026\n$first\n$summary\n07 Декабря 2026\n$second\nУчёные представили результаты исследования."
        val links = listOf(link(text, first, "/news/view/conference"), link(text, second, "/news/view/material"))
        val result = parseSamgtuText(text, links)
        assertEquals(2, result.size)
        assertEquals(summary, result.first().description)
        assertEquals(LocalDate.of(2026, 12, 8), result.first().date)
    }

}
