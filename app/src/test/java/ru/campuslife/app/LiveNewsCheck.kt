package ru.campuslife.app

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Не запускается в обычном наборе: требует доступности сайтов вузов. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class LiveNewsCheck {
    @Test fun liveSourcesAreFetchedParsedAndSaved() {
        assumeTrue(System.getenv("NAVIGATOR_LIVE_CHECK") == "1")
        val context = RuntimeEnvironment.getApplication()
        val result = NewsRepository.refresh(context)
        println("Checked: ${result.updated}; failed: ${result.failed}")
        println("Counts: ${result.publications.groupingBy { it.university }.eachCount()}")
        assertEquals("Some sources are unavailable", emptyList<String>(), result.failed)
        assertEquals(6, result.updated.size)
        assertTrue("No upcoming university events", result.publications.any { it.id.startsWith("ssau-event-") && it.isEvent })
        assertTrue("No upcoming medical events", result.publications.any { it.id.startsWith("samsmu-event-") && it.isEvent })
        assertTrue("No upcoming Polytechnic events", result.publications.any { it.id.startsWith("samgtu-event-") && it.isEvent })
        assertEquals(result.publications.map { it.source }.toSet(), NewsRepository.loadCache(context).map { it.source }.toSet())
        assertTrue("No Polytechnic publications", result.publications.any { it.university == "Самарский политех" })
    }
}
