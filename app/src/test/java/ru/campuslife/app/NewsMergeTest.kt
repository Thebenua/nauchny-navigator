package ru.campuslife.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate

class NewsMergeTest {
    private fun news(id: String, source: String) = Publication(id, id, "Description", LocalDate.of(2026, 12, 1), "University", "Science", source, 0)

    @Test fun medicalScienceFilterUsesTheTitleInsteadOfIncidentalWordsInDescription() {
        assertFalse(scienceTitle("Где сделать УЗИ мягких тканей?"))
        assertFalse(scienceTitle("Ученики посетили университет"))
        assertTrue(scienceTitle("В СамГМУ разработали новую тест-систему"))
        assertTrue(scienceTitle("Пациенты прошли CAR-T-терапию"))
        assertTrue(scienceTitle("Учёные СамГМУ выявили речевые биомаркеры"))
        assertTrue(scienceTitle("СамГМУ представил итоги науки"))
        assertTrue(scienceTitle("Ученые СамГМУ выявили речевые биомаркеры"))
    }

    @Test fun ssauShortAndCanonicalLinksAreOnePublication() {
        val first = news("original", "https://www.ssau.ru/news/12345")
        val duplicate = news("rss", "https://ssau.ru/news/12345-title")
        val result = mergeNews(listOf(first), listOf(duplicate))
        assertEquals(1, result.size)
        assertEquals(first.id, result.single().id)
        assertEquals(duplicate.source, result.single().source)
    }

    @Test fun otherSourcesAreKeptAndTrailingSlashDoesNotDuplicate() {
        val first = news("first", "https://clinica.samsmu.ru/news/example/")
        val duplicate = news("duplicate", "https://clinica.samsmu.ru/news/example")
        val different = news("different", "https://samgtu.ru/news/view/example")
        val result = mergeNews(listOf(first), listOf(duplicate, different))
        assertEquals(listOf(first.id, different.id), result.map { it.id })
        assertEquals(duplicate.source, result.first().source)
    }
    @Test fun matchingRecordsCannotBeReportedSuccessfulIfNoneWereParsed() {
        requireParsableMatches(0, 0) // Пустая тематическая выборка допустима.
        requireParsableMatches(3, 1) // Частично разобранный источник остаётся доступным.
        try {
            requireParsableMatches(2, 0)
            org.junit.Assert.fail("Expected a parsing failure")
        } catch (_: IllegalStateException) { }
    }

    @Test fun emptyOrUnrecognizableSourceCannotBeReportedSuccessful() {
        requireSourceStructure(2, 1)
        for ((items, recognized) in listOf(0 to 0, 3 to 0)) {
            try {
                requireSourceStructure(items, recognized)
                org.junit.Assert.fail("Expected a source-format failure")
            } catch (_: IllegalStateException) { }
        }
    }

    @Test fun refreshKeepsFavoriteIdentityWhenSsauChangesItsArticleSlug() {
        val old = news("saved-favorite", "https://ssau.ru/news/12345-old-title")
        val updated = news("new-url-hash", "https://www.ssau.ru/news/12345-new-title").copy(title = "Updated title")
        val other = news("other", "https://clinica.samsmu.ru/news/other/")
        val result = mergeCachedNews(listOf(old, other), listOf(updated))
        assertEquals(2, result.size)
        assertEquals("saved-favorite", result.first().id)
        assertEquals("Updated title", result.first().title)
        assertEquals(updated.source, result.first().source)
        assertEquals(other, result.last())
    }

    @Test fun refreshedSnapshotUsesNewTextButKeepsFavoriteAndPhoto() {
        val old = news("favorite", "https://ssau.ru/news/12345-old")
            .copy(title = "Старый заголовок", topic = "Физика", cover = 42, sourcePhoto = true)
        val fresh = news("new-id", "https://www.ssau.ru/news/12345-new")
            .copy(title = "Новый заголовок", description = "Новое описание", topic = "Наука", cover = 1)
        val merged = mergeNews(listOf(old), listOf(fresh)).single()
        assertEquals("favorite", merged.id)
        assertEquals("Новый заголовок", merged.title)
        assertEquals("Новое описание", merged.description)
        assertEquals("Физика", merged.topic)
        assertEquals(42, merged.cover)
        assertTrue(merged.sourcePhoto)
        assertEquals(fresh.source, merged.source)
    }

    @Test fun cachedFavoriteRemainsVisibleWhenClassificationChanges() {
        val title = "Где сделать УЗИ мягких тканей?"
        assertFalse(keepCachedPublication("samsmu-42", title, emptySet()))
        assertTrue(keepCachedPublication("samsmu-42", title, setOf("samsmu-42")))
        assertTrue(keepCachedPublication("rss-42", title, emptySet()))
    }

    @Test fun refreshPreservesEventDateButUpdatesOrdinaryPublicationDate() {
        val eventDate = LocalDate.of(2026, 12, 21)
        val publishedDate = LocalDate.of(2026, 11, 10)
        val source = "https://samgtu.ru/news/view/conference"
        val old = news("event", source).copy(date = eventDate, isEvent = true)
        val fresh = news("feed", source).copy(date = publishedDate, title = "Updated")

        val event = mergeNews(listOf(old), listOf(fresh)).single()
        assertEquals(eventDate, event.date)
        assertTrue(event.isEvent)
        assertEquals("Updated", event.title)
        assertEquals(publishedDate, mergeNews(listOf(old.copy(isEvent = false)), listOf(fresh)).single().date)
    }

}
