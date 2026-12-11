package ru.campuslife.app

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class UniversityEventsTest {
    @Test fun medicalApiKeepsPublishedUpcomingEventsAndTheirIdentity() {
        val data = JSONArray("""[{"id":"827ee9e4-a0f1-2c53-bd8a-df5e89e108b3","published":true,"timestamp":"2026-12-17T10:00:00+04:00","endTimestamp":"2026-12-17T15:00:00+04:00","name":"<b>Школа молодого врача</b>","shortAddress":"school2026","location":"Самара"}]""")
        val result = parseSamsmuEvents(data, LocalDate.of(2026, 12, 10)).single()
        assertEquals(LocalDate.of(2026, 12, 17), result.date)
        assertEquals("Школа молодого врача", result.title)
        assertTrue(result.isEvent)
        assertTrue(keepCachedPublication(result.id, result.title, emptySet()))
        assertEquals("https://nmo.samsmu.ru/event/school2026", result.source)
        assertEquals(1, parseSamsmuEvents(data, LocalDate.of(2026, 12, 18)).size)
        assertTrue(parseSamsmuEvents(data, LocalDate.of(2027, 3, 18)).isEmpty())
    }

    @Test fun polytechnicEventsKeepIndependentLinksAndSkipInconsistentDate() {
        val html = """<table><tr><td>12.12.2026-13.12.2026</td><td><a href='/apib'>Научная конференция по безопасности</a></td></tr>
            <tr><td>15.12.2026-16.12.2026</td><td>Научная конференция по технологиям</td></tr>
            <tr><td>17.12.2026</td><td>Научный семинар по исследованию</td></tr></table>"""
        val result = parseSamgtuEvents(html, LocalDate.of(2026, 12, 10))
        assertEquals(2, result.size)
        assertEquals(2, result.map { publicationKey(it) }.distinct().size)
        assertTrue(result.all { it.isEvent && it.source.startsWith("https://samgtu.ru/conferences#") })
    }
    @Test fun calendarRecognitionDoesNotDependOnOneSpecificConference() {
        assertTrue(isRecognizedSamgtuCalendar("<table><tr><td>12.01.2027</td><td>Наименование мероприятия</td></tr></table>"))
        assertFalse(isRecognizedSamgtuCalendar("<html>Наименование мероприятия 12.01.2027</html>"))
        assertFalse(isRecognizedSamgtuCalendar("<table><tr><td>Сайт временно недоступен</td></tr></table>"))
    }
}
