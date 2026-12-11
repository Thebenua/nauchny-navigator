package ru.campuslife.app

import java.net.URI
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Список планируемых мероприятий: используем начало события, а не дату публикации. */
internal fun parseSsauEvents(text: String, links: List<LinkBounds>, today: LocalDate = LocalDate.now()): List<Publication> {
    val eventLinks = links.filter { link ->
        val uri = runCatching { URI(link.target) }.getOrNull()
        link.start >= 0 && link.end > link.start && link.end <= text.length &&
            uri?.scheme == "https" && uri.host in setOf("ssau.ru", "www.ssau.ru") &&
            Regex("^/events/\\d+(?:-[^/]*)?/?$").matches(uri.path.orEmpty())
    }.sortedBy { it.start }
    val dates = Regex("Дата проведения\\s*:\\s*(\\d{2}\\.\\d{2}\\.\\d{4})(?:\\s*[-–]\\s*(\\d{2}\\.\\d{2}\\.\\d{4}))?", RegexOption.IGNORE_CASE)
    val format = DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT)
    return eventLinks.mapIndexedNotNull { index, link ->
        val next = eventLinks.getOrNull(index + 1)?.start ?: text.length
        val details = text.substring(link.end, minOf(next, link.end + 600))
        val match = dates.find(details) ?: return@mapIndexedNotNull null
        val start = runCatching { LocalDate.parse(match.groupValues[1], format) }.getOrNull() ?: return@mapIndexedNotNull null
        val end = match.groupValues[2].takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it, format) }.getOrNull() } ?: start
        if (end < today.minusMonths(3) || end < start) return@mapIndexedNotNull null
        val title = text.substring(link.start, link.end).replace(Regex("\\s+"), " ").trim()
        if (title.length < 8) return@mapIndexedNotNull null
        val place = Regex("Место проведения\\s*:\\s*([^\\n\\r]+)", RegexOption.IGNORE_CASE).find(details)?.groupValues?.get(1)?.trim().orEmpty()
        val description = buildString {
            append("Мероприятие Самарского университета")
            if (place.isNotBlank()) append(". Место: ").append(place)
            append(". Подробности — на сайте организатора.")
        }
        val id = Regex("/events/(\\d+)").find(link.target)!!.groupValues[1]
        Publication("ssau-event-$id", title, description, start, "Самарский университет", "Мероприятия", link.target, R.drawable.cover_science, isEvent = true, endDate = end)
    }.distinctBy { it.id }
}
