package ru.campuslife.app

import java.net.URI
import java.time.LocalDate
import java.util.Locale

data class LinkBounds(val start: Int, val end: Int, val target: String)

/** Разбор видимого текста научной ленты Политеха после Html.fromHtml. */
internal fun parseSamgtuText(text: String, links: List<LinkBounds>): List<Publication> {
    // Замена не меняет длину строки, поэтому координаты Android URLSpan остаются верными.
    val renderedText = text.replace('\u00a0', ' ').replace('\u202f', ' ')
    val months = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
    val datePattern = Regex("(\\d{1,2})\\s+([а-яА-ЯёЁ]+)\\s+(20\\d{2})")
    val dateLinePattern = Regex("(?m)^[\\t ]*\\d{1,2}[\\t ]+[а-яА-ЯёЁ]+[\\t ]+20\\d{2}[\\t ]*\\r?$")
    val scienceKeywords = listOf("науч", "наук", "исследован", "разработ", "патент", "изобрет", "инновац", "технолог", "лаборатор", "учены", "учён", "водород", "материал", "эколог", "инженер")
    val sorted = links.filter { it.start >= 0 && it.end > it.start && it.end <= renderedText.length }.sortedBy { it.start }
    return sorted.mapIndexedNotNull { index, link ->
        try {
            val uri = URI("https://samgtu.ru/").resolve(link.target)
            if (uri.scheme != "https" || uri.host !in setOf("samgtu.ru", "www.samgtu.ru") || !uri.path.startsWith("/news/view/")) return@mapIndexedNotNull null
            val title = renderedText.substring(link.start, link.end).replace(Regex("\\s+"), " ").trim()
            if (title.length !in 12..220 || scienceKeywords.none { title.contains(it, true) }) return@mapIndexedNotNull null
            val before = renderedText.substring((link.start - 300).coerceAtLeast(0), link.start)
            val dateMatch = datePattern.findAll(before).lastOrNull() ?: return@mapIndexedNotNull null
            if (before.length - dateMatch.range.last > 180) return@mapIndexedNotNull null
            val month = months.indexOf(dateMatch.groupValues[2].lowercase(Locale("ru"))) + 1
            if (month == 0) return@mapIndexedNotNull null
            val date = LocalDate.of(dateMatch.groupValues[3].toInt(), month, dateMatch.groupValues[1].toInt())
            val nextArticle = sorted.drop(index + 1).firstOrNull { candidate ->
                val candidateUri = runCatching { URI("https://samgtu.ru/").resolve(candidate.target) }.getOrNull()
                val candidateTitle = renderedText.substring(candidate.start, candidate.end).replace(Regex("\\s+"), " ").trim()
                candidateUri?.host in setOf("samgtu.ru", "www.samgtu.ru") &&
                    candidateUri?.path?.startsWith("/news/view/") == true && candidateTitle.length >= 12 &&
                    scienceKeywords.any { candidateTitle.contains(it, true) }
            }?.start ?: renderedText.length
            val sectionEnd = minOf(nextArticle, link.end + 350, renderedText.length)
            val after = renderedText.substring(link.end, sectionEnd)
            // Никогда не используем описание следующей новости, если у текущей его нет.
            val beforeNextDate = after.substring(0, dateLinePattern.find(after)?.range?.first ?: after.length)
            val description = beforeNextDate.lineSequence().map { it.replace(Regex("\\s+"), " ").trim() }
                .firstOrNull { it.length in 20..300 && !dateLinePattern.matches(it) && !it.startsWith("Объявления", true) && !it.startsWith("Подробнее", true) }
                ?: return@mapIndexedNotNull null
            val source = URI("https", "samgtu.ru", uri.path, null).toString()
            Publication("samgtu-" + source.hashCode().toUInt().toString(16), title, description, date, "Самарский политех", "Наука", source, R.drawable.cover_science)
        } catch (_: Exception) { null }
    }.distinctBy { it.source }
}
