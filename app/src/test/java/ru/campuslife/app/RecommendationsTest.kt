package ru.campuslife.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RecommendationsTest {
    @Test fun opensAndFavoritesChangeOrderAndSurviveSerialization() {
        val space = Publication("space", "Космос", "Новость", LocalDate.of(2026, 12, 1), "Самарский университет", "Космос", "https://ssau.ru/news/1", 0)
        val medicine = Publication("med", "Медицина", "Новость", LocalDate.of(2026, 12, 9), "СамГМУ", "Медицина", "https://clinica.samsmu.ru/news/2", 0)
        assertEquals("med", recommend(listOf(space, medicine), InterestProfile()).first().id)
        val learned = InterestProfile().record(space, 1).record(space, 3)
        val restored = InterestProfile.decode(learned.encode())
        assertEquals("space", recommend(listOf(space, medicine), restored).first().id)
        assertEquals(4, restored.topics["Космос"])
        assertEquals(4, restored.universities["Самарский университет"])
    }
}
