package ru.campuslife.app

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class EventArchiveTest {
    private val today = LocalDate.of(2026, 12, 10)
    private val publication = Publication("id", "Название", "Описание", today.minusYears(1), "Вуз", "Наука", "https://example.com", 0)

    @Test fun eventsAreArchivedWhenTheirStartDateArrives() {
        assertFalse(isInEventArchive(publication, today))
        assertFalse(isInEventArchive(publication.copy(isEvent = true, date = today.plusDays(1)), today))
        assertTrue(isInEventArchive(publication.copy(isEvent = true, date = today, endDate = today.plusDays(1)), today))
        assertTrue(isInEventArchive(publication.copy(isEvent = true, date = today.minusDays(1), endDate = today.plusDays(1)), today))
        assertTrue(isInEventArchive(publication.copy(isEvent = true, date = today.minusDays(1)), today))
    }
    @Test fun upcomingEventsComeFirstThenLatestNews() {
        val first = publication.copy(id = "event1", isEvent = true, date = today.plusDays(2))
        val second = publication.copy(id = "event2", isEvent = true, date = today.plusDays(7))
        val news = publication.copy(id = "news", date = today)
        val old = publication.copy(id = "old", date = today.minusDays(4))
        assertEquals(listOf("event1", "event2", "news", "old"), sortByUpcoming(listOf(old, second, news, first), today).map { it.id })
    }
    @Test fun expiredEventsAreOlderThanThreeCalendarMonths() {
        assertFalse(isExpiredPublication(publication.copy(isEvent = true, endDate = today.minusMonths(3)), today))
        assertTrue(isExpiredPublication(publication.copy(isEvent = true, endDate = today.minusMonths(3).minusDays(1)), today))
        assertTrue(isExpiredPublication(publication, today))
    }
    @Test fun archiveSortingUsesEndDate() {
        val first = publication.copy(id = "a", isEvent = true, date = today.minusDays(9), endDate = today.minusDays(2))
        val second = publication.copy(id = "b", isEvent = true, date = today.minusDays(4), endDate = today.minusDays(4))
        assertEquals(listOf("a", "b"), sortArchive(listOf(second, first), true).map { it.id })
        assertEquals(listOf("b", "a"), sortArchive(listOf(first, second), false).map { it.id })
    }

    @Test fun educationWeekShowsConferenceSpecialtyFirst() {
        val event = publication.copy(isEvent = true, university = "СамГМУ", title = "62 Образовательная неделя. Научно-практическая конференция «Актуальные вопросы хирургии»")
        assertEquals("Актуальные вопросы хирургии · 62-я образовательная неделя", cardTitle(event))
        assertEquals(publication.title, cardTitle(publication))
    }
    @Test fun newsStaysInFeedForThirtyDaysAndExpiresAfterThreeMonths() {
        assertFalse(isArchivedPublication(publication.copy(date = today), today))
        assertFalse(isArchivedPublication(publication.copy(date = today.minusDays(30)), today))
        assertTrue(isArchivedPublication(publication.copy(date = today.minusDays(31)), today))
        assertFalse(isExpiredPublication(publication.copy(date = today.minusMonths(3)), today))
        assertTrue(isExpiredPublication(publication.copy(date = today.minusMonths(3).minusDays(1)), today))
    }
}
