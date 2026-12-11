package ru.campuslife.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RefreshFailureTest {
    @Test fun eventRemainsAnEventAfterSavingAndLoading() {
        val context = RuntimeEnvironment.getApplication()
        val event = Publication("ssau-event-123", "Научная конференция", "Информация", LocalDate.of(2027, 5, 25),
            "Самарский университет", "Мероприятия", "https://ssau.ru/events/123-conference", R.drawable.cover_science, isEvent = true, endDate = LocalDate.of(2027, 5, 28))
        NewsRepository.refreshFromSources(context, listOf("Мероприятия" to { listOf(event) }))
        val loaded = NewsRepository.loadCache(context).single { it.id == event.id }
        assertTrue(loaded.isEvent)
        assertEquals(event.date, loaded.date)
        assertEquals(event.endDate, loaded.endDate)
    }

    @Test fun simultaneousRefreshesKeepBothResults() {
        val context = RuntimeEnvironment.getApplication()
        val first = Publication("samgtu-one", "Исследование", "Описание", LocalDate.of(2026, 12, 1),
            "Самарский политех", "Наука", "https://samgtu.ru/news/view/first", R.drawable.cover_science)
        val second = Publication("ssau-two", "Открытие", "Описание", LocalDate.of(2026, 12, 2),
            "Самарский университет", "Наука", "https://ssau.ru/news/12345", R.drawable.cover_science)
        val bothStarted = java.util.concurrent.CountDownLatch(2)
        val workers = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val jobs = listOf(first, second).map { article -> workers.submit {
                NewsRepository.refreshFromSources(context, listOf("Источник" to {
                    bothStarted.countDown()
                    check(bothStarted.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    listOf(article)
                }))
            } }
            jobs.forEach { it.get(10, java.util.concurrent.TimeUnit.SECONDS) }
            assertEquals(setOf(first.id, second.id), NewsRepository.loadCache(context).map { it.id }.toSet())
        } finally { workers.shutdownNow() }
    }

    @Test fun interruptedWriteRestoresPreviousCache() {
        val context = RuntimeEnvironment.getApplication()
        val old = Publication("samgtu-old", "Исследование", "Описание", LocalDate.of(2026, 12, 1),
            "Самарский политех", "Наука", "https://samgtu.ru/news/view/old", R.drawable.cover_science)
        NewsRepository.refreshFromSources(context, listOf("Политех" to { listOf(old) }))

        // Имитируем завершение процесса после начала записи, но до finishWrite.
        val file = android.util.AtomicFile(java.io.File(context.filesDir, "ssau_rss_cache.json"))
        file.startWrite().use { it.write("[incomplete".toByteArray()) }
        assertEquals(listOf(old.id), NewsRepository.loadCache(context).map { it.id })
    }

    @Test fun failedSourcesDoNotEraseCachedNews() {
        val context = RuntimeEnvironment.getApplication()
        val cached = Publication("samgtu-old", "Исследование", "Описание", LocalDate.of(2026, 12, 1),
            "Самарский политех", "Наука", "https://samgtu.ru/news/view/old", R.drawable.cover_science)
        val fresh = Publication("ssau-new", "Открытие", "Описание", LocalDate.of(2026, 12, 2),
            "Самарский университет", "Наука", "https://ssau.ru/news/12345", R.drawable.cover_science)
        NewsRepository.refreshFromSources(context, listOf("Политех" to { listOf(cached) }))

        val partial = NewsRepository.refreshFromSources(context, listOf(
            "Университет" to { listOf(fresh) },
            "Политех" to { throw java.io.IOException("offline") }
        ))
        assertEquals(listOf("Университет"), partial.updated)
        assertEquals(listOf("Политех"), partial.failed)
        assertEquals(setOf(cached.id, fresh.id), NewsRepository.loadCache(context).map { it.id }.toSet())

        try {
            NewsRepository.refreshFromSources(context, listOf("Университет" to { throw java.io.IOException("offline") }))
            fail("All failed sources must report an error")
        } catch (_: IllegalStateException) { }
        assertEquals(setOf(cached.id, fresh.id), NewsRepository.loadCache(context).map { it.id }.toSet())
    }
}
