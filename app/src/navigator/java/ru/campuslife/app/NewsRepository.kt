package ru.campuslife.app

import android.content.Context
import android.text.Html
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

private const val CACHE_FILE = "ssau_rss_cache.json"
internal fun requireSourceStructure(itemCount: Int, structuredCount: Int) {
    check(itemCount > 0 && structuredCount > 0) { "Источник пуст или изменил формат" }
}
internal fun isRecognizedSamgtuCalendar(html: String): Boolean =
    html.contains("<table", ignoreCase = true) && html.contains("мероприят", ignoreCase = true) &&
        Regex("\\d{2}\\.\\d{2}\\.\\d{4}").containsMatchIn(html)

internal fun requireParsableMatches(candidateCount: Int, resultCount: Int) {
    check(candidateCount == 0 || resultCount > 0) { "Не удалось разобрать подходящие публикации" }
}
internal fun keepCachedPublication(id: String, title: String, favorites: Set<String>): Boolean =
    !id.startsWith("samsmu-") || id.startsWith("samsmu-event-") || id in favorites || scienceTitle(title)
internal fun scienceTitle(title: String): Boolean = listOf("науч", "наук", "исследован", "разработ", "патент", "изобрет", "инновац", "технолог", "учён", "учены", "лаборатор", "car-t").any { title.contains(it, ignoreCase = true) }
data class RefreshResult(val publications: List<Publication>, val updated: List<String>, val failed: List<String>)

object NewsRepository {
    fun loadSnapshot(context: Context): List<Publication> = try {
        decode(context, JSONArray(context.assets.open("ssau_snapshot.json").bufferedReader(Charsets.UTF_8).use { it.readText() }))
    } catch (_: Exception) { emptyList() }

    fun loadCache(context: Context): List<Publication> = synchronized(this) {
        try {
            val file = android.util.AtomicFile(java.io.File(context.filesDir, CACHE_FILE))
            val data = JSONArray(file.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() })
            val cutoff = LocalDate.now().minusMonths(3)
            val retained = JSONArray()
            for (index in 0 until data.length()) {
                val item = data.getJSONObject(index)
                val rawDate = if (item.optBoolean("isEvent", false)) item.optString("endDate").takeIf { it.isNotBlank() && it != "null" } ?: item.getString("date") else item.getString("date")
                val date = runCatching { LocalDate.parse(rawDate) }.getOrNull()
                if (date == null || !date.isBefore(cutoff)) retained.put(item)
            }
            if (retained.length() != data.length()) {
                runCatching {
                    val stream = file.startWrite()
                    try { stream.write(retained.toString().toByteArray(Charsets.UTF_8)); file.finishWrite(stream) }
                    catch (error: Exception) { file.failWrite(stream); throw error }
                }.onFailure { android.util.Log.w("NewsRefresh", "Не удалось очистить архив", it) }
            }
            decode(context, retained)
        } catch (_: Exception) { emptyList() }
    }

    private fun decode(context: Context, data: JSONArray): List<Publication> {
        val favorites = context.getSharedPreferences("navigator", Context.MODE_PRIVATE)
            .getStringSet("favorites", emptySet()).orEmpty().toSet()
        return (0 until data.length()).mapNotNull { index ->
            try {
                val o = data.getJSONObject(index)
                if (!keepCachedPublication(o.getString("id"), o.getString("title"), favorites)) return@mapNotNull null
                val resourceName = o.optString("imageResource", "")
                val resource = if (resourceName.isBlank()) 0 else context.resources.getIdentifier(resourceName, "drawable", context.packageName)
                Publication(o.getString("id"), o.getString("title"), o.getString("description"), LocalDate.parse(o.getString("date")), o.optString("university", "Самарский университет"), o.optString("topic", "Наука"), o.getString("source"), if (resource != 0) resource else R.drawable.cover_science, resource != 0, o.optBoolean("isEvent", false), o.optString("endDate").takeIf { it.isNotBlank() && it != "null" }?.let { LocalDate.parse(it) })
            } catch (_: Exception) { null }
        }
    }

    private fun getBytes(address: String): ByteArray {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000; readTimeout = 15000
            setRequestProperty("User-Agent", "ScienceNavigator/1.0")
        }
        return try {
            check(connection.responseCode == 200) { "Ошибка сервера" }
            connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val count = input.read(chunk)
                    if (count < 0) break
                    check(out.size() + count <= 3_000_000) { "Слишком большой ответ" }
                    out.write(chunk, 0, count)
                }
                out.toByteArray()
            }
        } finally { connection.disconnect() }
    }

    private fun fetchSsau(): List<Publication> {
        val bytes = getBytes("https://ssau.ru/rss")
        check(!String(bytes, Charsets.UTF_8).contains("<!DOCTYPE", ignoreCase = true)) { "Неподдерживаемый формат XML" }
        val factory = DocumentBuilderFactory.newInstance().apply { isExpandEntityReferences = false }
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) }
        val document = bytes.inputStream().use { builder.parse(it) }
        val nodes = document.getElementsByTagName("item")
        val taggedCount = (0 until nodes.length).count { index ->
            (nodes.item(index) as Element).getElementsByTagName("tag").length > 0
        }
        requireSourceStructure(nodes.length, taggedCount)
        val scienceCount = (0 until nodes.length).count { index ->
            val tags = (nodes.item(index) as Element).getElementsByTagName("tag")
            (0 until tags.length).any { tags.item(it).textContent.trim().equals("Наука", true) }
        }
        val result = (0 until nodes.length).mapNotNull { index ->
            try {
                val item = nodes.item(index) as Element
                fun field(name: String) = item.getElementsByTagName(name).item(0)?.textContent?.trim().orEmpty()
                val tags = item.getElementsByTagName("tag")
                val science = (0 until tags.length).any { tags.item(it).textContent.trim().equals("Наука", true) }
                val title = field("title"); val source = field("link"); val uri = URI(source)
                val date = ZonedDateTime.parse(field("pubDate"), DateTimeFormatter.RFC_1123_DATE_TIME.withLocale(Locale.ENGLISH)).toLocalDate()
                val description = Html.fromHtml(field("description"), Html.FROM_HTML_MODE_COMPACT).toString().trim()
                if (!science || title.isBlank() || description.isBlank() || uri.scheme != "https" || uri.host !in setOf("ssau.ru", "www.ssau.ru")) null
                else Publication("rss-" + source.hashCode().toUInt().toString(16), title, description, date, "Самарский университет", "Наука", source, R.drawable.cover_science)
            } catch (_: Exception) { null }
        }
        check(nodes.length > 0) { "Пустая RSS-лента" }
        requireParsableMatches(scienceCount, result.size)
        return result
    }

    private fun fetchSamsmu(): List<Publication> {
        val address = "https://clinica.samsmu.ru/wp-json/wp/v2/news?per_page=30&_fields=id,date,link,title,excerpt"
        val data = JSONArray(String(getBytes(address), Charsets.UTF_8))
        check(data.length() > 0) { "Пустой ответ СамГМУ" }
        var matchingCount = 0
        var validTitleCount = 0
        val result = (0 until data.length()).mapNotNull { index ->
            try {
                val item = data.getJSONObject(index)
                fun clean(html: String) = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT).toString().replace('\u00a0', ' ').trim()
                val title = clean(item.getJSONObject("title").getString("rendered"))
                if (title.isNotBlank()) validTitleCount++
                val relevant = scienceTitle(title)
                if (relevant) matchingCount++
                val description = clean(item.getJSONObject("excerpt").getString("rendered")).removeSuffix("[…]").trim()
                val source = item.getString("link"); val uri = URI(source)
                val date = LocalDate.parse(item.getString("date").take(10))
                if (!relevant || title.isBlank() || description.isBlank() || uri.scheme != "https" || uri.host != "clinica.samsmu.ru") null
                else Publication("samsmu-" + item.getLong("id"), title, description, date, "СамГМУ", "Медицина", source, R.drawable.cover_science)
            } catch (_: Exception) { null }
        }
        requireSourceStructure(data.length(), validTitleCount)
        requireParsableMatches(matchingCount, result.size)
        return result
    }

    private fun fetchSamgtu(): List<Publication> {
        val address = "https://samgtu.ru/news/index?tag=%D0%9D%D0%B0%D1%83%D0%BA%D0%B0"
        val html = String(getBytes(address), Charsets.UTF_8)
        val rendered = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT)
        val spans = rendered.getSpans(0, rendered.length, android.text.style.URLSpan::class.java).map {
            LinkBounds(rendered.getSpanStart(it), rendered.getSpanEnd(it), it.url)
        }
        val result = parseSamgtuText(rendered.toString(), spans)
        check(result.isNotEmpty()) { "Не удалось разобрать научную ленту Политеха" }
        return result
    }

    private fun fetchSsauEvents(): List<Publication> {
        val html = String(getBytes("https://ssau.ru/events/plan"), Charsets.UTF_8)
        check(html.contains("/events/plan")) { "Не удалось распознать страницу мероприятий" }
        val rendered = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT)
        val spans = rendered.getSpans(0, rendered.length, android.text.style.URLSpan::class.java).map {
            LinkBounds(rendered.getSpanStart(it), rendered.getSpanEnd(it), it.url)
        }
        return parseSsauEvents(rendered.toString(), spans)
    }

    private fun fetchSsauArchivedEvents(): List<Publication> {
        val html = String(getBytes("https://ssau.ru/events/over"), Charsets.UTF_8)
        check(html.contains("/events/over")) { "Не удалось распознать архив мероприятий" }
        val rendered = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT)
        val spans = rendered.getSpans(0, rendered.length, android.text.style.URLSpan::class.java).map {
            LinkBounds(rendered.getSpanStart(it), rendered.getSpanEnd(it), it.url)
        }
        return parseSsauEvents(rendered.toString(), spans)
    }

    private fun fetchSamsmuEvents(): List<Publication> {
        val data = JSONArray(String(getBytes("https://nmo.samsmu.ru/nmo/rest/events?active=true&lang=ru"), Charsets.UTF_8))
        return parseSamsmuEvents(data)
    }

    private fun fetchSamgtuEvents(): List<Publication> {
        val html = String(getBytes("https://samgtu.ru/conferences"), Charsets.UTF_8)
        check(isRecognizedSamgtuCalendar(html)) { "Не удалось распознать календарь Политеха" }
        return parseSamgtuEvents(html)
    }

    fun refresh(context: Context): RefreshResult = refreshFromSources(context,
        listOf("Самарский университет" to ::fetchSsau, "СамГМУ" to ::fetchSamsmu, "Самарский политех" to ::fetchSamgtu, "Мероприятия Самарского университета" to ::fetchSsauEvents, "Архив Самарского университета" to ::fetchSsauArchivedEvents, "Мероприятия СамГМУ" to ::fetchSamsmuEvents, "Мероприятия Политеха" to ::fetchSamgtuEvents))

    internal fun refreshFromSources(context: Context, sources: List<Pair<String, () -> List<Publication>>>): RefreshResult {
        val updated = mutableListOf<String>(); val failed = mutableListOf<String>(); val fetched = mutableListOf<Publication>()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(sources.size)
        try {
            val tasks = sources.map { (name, fetch) -> name to pool.submit<List<Publication>> { fetch() } }
            tasks.forEach { (name, task) ->
                runCatching { task.get(28, java.util.concurrent.TimeUnit.SECONDS) }.onSuccess { fetched.addAll(it); updated.add(name) }
                    .onFailure { error -> android.util.Log.w("NewsRefresh", "$name: не удалось загрузить новости", error); failed.add(name) }
            }
        } finally { pool.shutdownNow() }
        check(updated.isNotEmpty()) { "Источники недоступны" }
        // После пересоздания экрана могут одновременно завершиться два обновления.
        // Чтение, объединение и замена файла должны оставаться одной операцией.
        return synchronized(this) {
            val combined = mergeCachedNews(loadCache(context), fetched).filterNot { isExpiredPublication(it) }
            val data = JSONArray()
            combined.forEach { p -> data.put(JSONObject().put("id", p.id).put("title", p.title).put("description", p.description).put("date", p.date.toString()).put("source", p.source).put("university", p.university).put("topic", p.topic).put("isEvent", p.isEvent).put("endDate", p.endDate?.toString())) }
            val file = android.util.AtomicFile(java.io.File(context.filesDir, CACHE_FILE))
            val stream = file.startWrite()
            try {
                stream.write(data.toString().toByteArray(Charsets.UTF_8))
                file.finishWrite(stream)
            } catch (error: Exception) {
                file.failWrite(stream)
                throw error
            }
            RefreshResult(combined, updated, failed)
        }
    }
}

internal fun publicationKey(publication: Publication): String {
    val match = Regex("ssau\\.ru/news/(\\d+)").find(publication.source)
    return match?.groupValues?.get(1)?.let { "ssau-$it" } ?: publication.source.trimEnd('/')
}

/** Сохраняет идентификатор ранее загруженного материала, даже если изменился адрес статьи. */
internal fun mergeCachedNews(cached: List<Publication>, fetched: List<Publication>): List<Publication> {
    val previous = cached.distinctBy(::publicationKey).associateBy(::publicationKey)
    val refreshed = fetched.map { fresh ->
        previous[publicationKey(fresh)]?.let { fresh.copy(id = it.id) } ?: fresh
    }
    return (refreshed + cached).distinctBy(::publicationKey)
}

fun mergeNews(bundled: List<Publication>, remote: List<Publication>): List<Publication> {
    val initial = bundled.distinctBy(::publicationKey)
    val fresh = remote.distinctBy(::publicationKey)
    val updates = fresh.associateBy(::publicationKey)
    val initialKeys = initial.map(::publicationKey).toSet()
    val updated = initial.map { old ->
        val current = updates[publicationKey(old)] ?: return@map old
        // Свежий текст и дата, но прежний ID, категория и подтверждённая фотография.
        val keepOldPhoto = old.sourcePhoto || !current.sourcePhoto
        current.copy(
            id = old.id,
            // Дата из RSS/API — дата публикации, а не начала мероприятия.
            date = if (old.isEvent) old.date else current.date,
            university = old.university,
            topic = old.topic,
            cover = if (keepOldPhoto) old.cover else current.cover,
            sourcePhoto = old.sourcePhoto || current.sourcePhoto,
            isEvent = old.isEvent,
            endDate = if (old.isEvent) old.endDate ?: current.endDate else current.endDate
        )
    }
    return updated + fresh.filter { publicationKey(it) !in initialKeys }
}
