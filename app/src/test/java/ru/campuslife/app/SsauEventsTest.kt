package ru.campuslife.app

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SsauEventsTest {
    @Test fun plannedEventsUseStartDateAndIgnorePastOrInvalidDates() {
        val text = "Будущая конференция\nМесто проведения: Самара\nДата проведения: 25.05.2027 - 28.05.2027\n" +
            "Прошлая конференция\nДата проведения: 01.01.2026\n" +
            "Событие без даты\nМесто проведения: Самара\n"
        fun link(title: String, id: Int): LinkBounds {
            val start = text.indexOf(title)
            return LinkBounds(start, start + title.length, "https://ssau.ru/events/$id-event")
        }
        val events = parseSsauEvents(text, listOf(link("Будущая конференция", 1), link("Прошлая конференция", 2), link("Событие без даты", 3)), LocalDate.of(2026, 12, 10))
        assertEquals(1, events.size)
        assertEquals(LocalDate.of(2027, 5, 25), events.single().date)
        assertEquals(LocalDate.of(2027, 5, 28), events.single().endDate)
        assertTrue(events.single().isEvent)
        assertTrue(events.single().description.contains("Самара"))
    }
}
