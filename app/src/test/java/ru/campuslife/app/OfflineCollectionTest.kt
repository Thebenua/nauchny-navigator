package ru.campuslife.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.URI

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OfflineCollectionTest {
    @Test fun bundledCollectionCoversThreeUniversitiesAndRequiredFields() {
        val news = mergeNews(publications + NewsRepository.loadSnapshot(RuntimeEnvironment.getApplication()), emptyList())
        assertTrue("Not enough publications for an offline demonstration", news.size >= 15)
        assertEquals(setOf("Самарский университет", "СамГМУ", "Самарский политех"), news.map { it.university }.toSet())
        assertEquals(news.size, news.map { it.id }.toSet().size)
        news.forEach { item ->
            assertTrue("Missing title, description or subject: ${item.id}",
                item.title.isNotBlank() && item.description.isNotBlank() && item.topic.isNotBlank())
            val uri = URI(item.source)
            assertEquals("Invalid source: ${item.id}", "https", uri.scheme)
            assertTrue("Invalid source host: ${item.id}", !uri.host.isNullOrBlank())
        }
    }
}
