package ru.campuslife.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.Html
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Semaphore
import org.json.JSONObject

internal fun decodeSourceImage(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth < 100 || bounds.outHeight < 100 || bounds.outWidth.toLong() * bounds.outHeight > 40_000_000) return null
    val opts = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (bounds.outWidth / inSampleSize > 1600 || bounds.outHeight / inSampleSize > 1600) inSampleSize *= 2
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

private object SourcePhotoCache {
    private val slots = Semaphore(3)
    private val failures = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val tag = Regex("<(?:img|meta)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val attribute = Regex("([\\w:-]+)\\s*=\\s*[\"']([^\"']*)[\"']")

    private fun read(url: String, limit: Int): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 7000
        connection.readTimeout = 10000
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 ScienceNavigator/1.0")
        return try {
            check(connection.responseCode == 200)
            connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    check(out.size() + count <= limit)
                    out.write(buffer, 0, count)
                }
                out.toByteArray()
            }
        } finally { connection.disconnect() }
    }

    fun get(context: Context, source: String): String? {
        val uri = runCatching { URI(source) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (uri.scheme != "https" || host !in setOf("ssau.ru", "www.ssau.ru", "clinica.samsmu.ru", "nmo.samsmu.ru", "samgtu.ru", "www.samgtu.ru")) return null
        if (host.endsWith("samgtu.ru") && uri.path == "/conferences") return null
        val key = MessageDigest.getInstance("SHA-256").digest(source.toByteArray()).joinToString("") { "%02x".format(it) }
        val file = File(context.cacheDir, "source_photos/$key.jpg")
        if (file.isFile && file.length() > 0) return file.toURI().toString()
        if (System.currentTimeMillis() - (failures[source] ?: 0L) < 60_000L) return null
        slots.acquire()
        try {
            if (file.isFile && file.length() > 0) return file.toURI().toString()
            val nmoSlug = if (host == "nmo.samsmu.ru") uri.path.removePrefix("/event/").takeIf { uri.path.startsWith("/event/") && it.matches(Regex("[A-Za-z0-9_&-]{1,100}")) } else null
            val nmoImage = nmoSlug?.let {
                val data = JSONObject(String(read("https://nmo.samsmu.ru/nmo/rest/events/$it?lang=ru", 1_000_000), Charsets.UTF_8))
                data.optString("backgroundFileId").takeIf { id -> id.matches(Regex("[0-9a-fA-F-]{36}")) }
                    ?.let { id -> "https://nmo.samsmu.ru/nmo/rest/v2/files/$id" }
            }
            val html = if (nmoSlug == null) String(read(source, 3_000_000), Charsets.UTF_8) else ""
            val articleId = Regex("/news/(\\d+)").find(uri.path)?.groupValues?.get(1)
            val eventId = Regex("/events/(\\d+)").find(uri.path)?.groupValues?.get(1)
            val image = nmoImage ?: tag.findAll(html).mapNotNull { match ->
                val attrs = attribute.findAll(match.value).associate { it.groupValues[1].lowercase() to Html.fromHtml(it.groupValues[2], Html.FROM_HTML_MODE_COMPACT).toString() }
                val src = attrs["data-src"]?.takeIf { it.isNotBlank() } ?: attrs["src"].orEmpty()
                val meta = attrs["content"].orEmpty()
                when {
                    host.endsWith("ssau.ru") && articleId != null && attrs["property"] == "og:image" && meta.contains("/news/$articleId/") -> meta
                    host.endsWith("ssau.ru") && eventId != null && attrs["property"] == "og:image" && meta.contains("/events/$eventId/") -> meta
                    host.endsWith("ssau.ru") && eventId != null && src.contains("/storage/events/$eventId/") -> src
                    host == "clinica.samsmu.ru" && attrs["class"].orEmpty().contains("attachment-news_big") -> src
                    host == "clinica.samsmu.ru" && attrs["property"] == "og:image" && meta.contains("/wp-content/uploads/") && !meta.contains("logo", true) -> meta
                    host.endsWith("samgtu.ru") && (src.startsWith("/uploads/thumbs/") || src.startsWith("/uploads/conferences/")) -> src
                    else -> null
                }
            }.firstOrNull() ?: run { failures[source] = System.currentTimeMillis(); return null }
            val imageUri = uri.resolve(image.replace(" ", "%20"))
            if (imageUri.scheme != "https" || imageUri.host?.lowercase()?.removePrefix("www.") != host.removePrefix("www.")) return null
            val bytes = read(imageUri.toASCIIString(), 5_000_000)
            val bitmap = decodeSourceImage(bytes) ?: return null
            file.parentFile?.mkdirs()
            val temp = File.createTempFile("photo-", ".tmp", file.parentFile)
            try {
                temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
                if (!temp.renameTo(file)) return null
            } finally { temp.delete(); bitmap.recycle() }
            return file.toURI().toString()
        } catch (error: Exception) {
            android.util.Log.w("SourcePhoto", "Не удалось загрузить изображение материала с $host", error)
            failures[source] = System.currentTimeMillis()
            return null
        } finally { slots.release() }
    }
}

@Composable
internal fun rememberPublicationPhoto(news: Publication): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    val bundled = if (news.sourcePhoto) "android.resource://${context.packageName}/${news.cover}" else ""
    val photo by produceState(initialValue = bundled, news.source, bundled) {
        if (bundled.isEmpty()) {
            while (value.isEmpty()) {
                value = withContext(Dispatchers.IO) { SourcePhotoCache.get(context, news.source).orEmpty() }
                if (value.isEmpty()) kotlinx.coroutines.delay(120_000)
            }
        }
    }
    return photo
}
