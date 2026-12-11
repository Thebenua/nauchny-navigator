package ru.campuslife.app

import android.text.Html
import org.json.JSONArray
import java.net.URI
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

private fun plain(html: String): String = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT).toString()
    .replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim()

internal fun parseSamsmuEvents(data: JSONArray, today: LocalDate = LocalDate.now()): List<Publication> =
    (0 until data.length()).mapNotNull { index ->
        runCatching {
            val item = data.getJSONObject(index)
            if (!item.optBoolean("published", false)) return@runCatching null
            val id = item.getString("id")
            if (!id.matches(Regex("[0-9a-fA-F-]{36}"))) return@runCatching null
            val date = LocalDate.parse(item.getString("timestamp").take(10))
            val end = item.optString("endTimestamp").takeIf { it.length >= 10 && it != "null" }
                ?.let { LocalDate.parse(it.take(10)) } ?: date
            if (end < today.minusMonths(3) || end < date) return@runCatching null
            val title = plain(item.getString("name"))
            if (title.length < 8) return@runCatching null
            val slug = item.optString("shortAddress").takeIf { it.matches(Regex("[A-Za-z0-9_&-]{1,100}")) } ?: id
            val where = plain(item.optString("location", "").takeUnless { it == "null" }.orEmpty())
            val description = buildString {
                append("Мероприятие СамГМУ")
                if (where.isNotEmpty()) append(". Место: ").append(where)
                append(". Подробности и условия участия — на сайте организатора.")
            }
            Publication("samsmu-event-$id", title, description, date, "СамГМУ", "Мероприятия", "https://nmo.samsmu.ru/event/$slug", R.drawable.cover_science, isEvent = true, endDate = end)
        }.getOrNull()
    }.distinctBy { it.id }

internal fun parseSamgtuEvents(html: String, today: LocalDate = LocalDate.now()): List<Publication> {
    val rows = Regex("<tr\\b[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val cells = Regex("<td\\b[^>]*>(.*?)</td>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val date = Regex("(\\d{2}\\.\\d{2}\\.\\d{4})(?:\\s*[-–]\\s*(\\d{2}\\.\\d{2}\\.\\d{4}))?")
    val format = DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(ResolverStyle.STRICT)
    val href = Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    val terms = listOf("науч", "конференц", "семинар", "исследован", "хакатон", "инновац", "технолог", "круглый стол")
    return rows.findAll(html).mapNotNull { row ->
        runCatching {
            val columns = cells.findAll(row.value).map { it.groupValues[1] }.toList()
            if (columns.size < 2) return@runCatching null
            val match = date.find(plain(columns[0])) ?: return@runCatching null
            val start = LocalDate.parse(match.groupValues[1], format)
            val end = match.groupValues[2].takeIf { it.isNotBlank() }?.let { LocalDate.parse(it, format) } ?: start
            if (end < today.minusMonths(3) || end < start) return@runCatching null
            val title = plain(columns[1])
            if (title.length < 8 || terms.none { title.contains(it, true) }) return@runCatching null
            val link = href.find(columns[1])?.groupValues?.get(1)
            val uri = link?.let { URI("https://samgtu.ru/").resolve(it) }
            val safe = uri?.takeIf { it.scheme == "https" && it.host in setOf("samgtu.ru", "www.samgtu.ru") }
            // Список даёт 12–13 декабря, а отдельная страница /apib — 21–23 декабря.
            // До согласования дат оставляем проверенную отдельную карточку.
            if (safe?.path?.trimEnd('/') == "/apib" && start == LocalDate.of(2026, 12, 12)) return@runCatching null
            val source = safe?.toString() ?: "https://samgtu.ru/conferences#event-${title.hashCode().toUInt().toString(16)}"
            val id = "samgtu-event-" + (title + start.toString()).hashCode().toUInt().toString(16)
            Publication(id, title, "Научное мероприятие Самарского политеха. Подробности — на сайте вуза.", start, "Самарский политех", "Мероприятия", source, R.drawable.cover_science, isEvent = true, endDate = end)
        }.getOrNull()
    }.distinctBy { it.id }.toList()
}
