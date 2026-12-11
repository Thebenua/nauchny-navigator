package ru.campuslife.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); scheduleNewsRefresh(this); setContent { CampusTheme { CompositionLocalProvider(LocalContentColor provides CampusColors.Milk) { Navigator() } } } }
    override fun onResume() { super.onResume(); preferSmoothDisplayMode() }
}

internal fun isInEventArchive(publication: Publication, today: java.time.LocalDate = java.time.LocalDate.now()): Boolean =
    publication.isEvent && !publication.date.isAfter(today)

internal fun isArchivedPublication(publication: Publication, today: java.time.LocalDate = java.time.LocalDate.now()): Boolean =
    if (publication.isEvent) isInEventArchive(publication, today) else publication.date.isBefore(today.minusDays(30))

internal fun isExpiredPublication(publication: Publication, today: java.time.LocalDate = java.time.LocalDate.now()): Boolean =
    (if (publication.isEvent) publication.endDate ?: publication.date else publication.date).isBefore(today.minusMonths(3))

internal fun sortByUpcoming(publications: List<Publication>, today: java.time.LocalDate = java.time.LocalDate.now()): List<Publication> {
    val upcoming = publications.filter { it.isEvent && !isInEventArchive(it, today) }.sortedBy { it.date }
    val rest = publications.filterNot { it.isEvent && !isInEventArchive(it, today) }.sortedByDescending { it.date }
    return upcoming + rest
}

internal fun cardTitle(publication: Publication): String {
    if (!publication.isEvent || publication.university != "СамГМУ") return publication.title
    val prefix = Regex("^62\\s+Образовательная неделя\\.\\s*Научно-практическая конференция\\s*", RegexOption.IGNORE_CASE)
    if (!prefix.containsMatchIn(publication.title)) return publication.title
    val topic = publication.title.replaceFirst(prefix, "").trim().trim('"', '«', '»', ' ')
    return if (topic.isBlank()) publication.title else "$topic · 62-я образовательная неделя"
}

internal fun sortArchive(publications: List<Publication>, newestFirst: Boolean): List<Publication> =
    if (newestFirst) publications.sortedByDescending { it.endDate ?: it.date }
    else publications.sortedBy { it.endDate ?: it.date }

@Composable
fun Navigator() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("navigator", 0) }
    var favorites by remember { mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()) }
    var interests by remember { mutableStateOf(InterestProfile.decode(prefs.getString("interests", null))) }
    fun recordInterest(news: Publication, weight: Int) {
        interests = interests.record(news, weight)
        prefs.edit().putString("interests", interests.encode()).apply()
    }
    fun toggleFavorite(news: Publication) {
        val id = news.id
        recordInterest(news, if (id !in favorites) 3 else -3)
        favorites = if (id in favorites) favorites - id else favorites + id
        prefs.edit().putStringSet("favorites", favorites).apply()
    }
    val scope = rememberCoroutineScope()
    val snapshot = remember { NewsRepository.loadSnapshot(context) }
    var remoteNews by remember { mutableStateOf(NewsRepository.loadCache(context)) }
    var today by remember { mutableStateOf(java.time.LocalDate.now()) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshMessage by remember { mutableStateOf<String?>(null) }
    val allNews = remember(remoteNews, today) { mergeNews(publications + archivedEventSnapshot + snapshot, remoteNews).filterNot { isExpiredPublication(it, today) } }
    fun refreshNews() {
        if (refreshing) return
        refreshing = true
        refreshMessage = "Обновляем источники…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { NewsRepository.refresh(context) } }
            result.onSuccess {
                remoteNews = it.publications
                val message = when {
                    it.failed.isEmpty() -> "Источники новостей и мероприятий проверены."
                    it.updated.isEmpty() -> "Не удалось обновить источники. Показываем сохранённые материалы."
                    else -> {
                        val failedUniversities = it.failed.map { source ->
                            when {
                                source.contains("Самарского университета") || source == "Самарский университет" -> "Самарский университет"
                                source.contains("СамГМУ") -> "СамГМУ"
                                source.contains("Политех") || source == "Самарский политех" -> "Самарский политех"
                                else -> source
                            }
                        }.distinct().joinToString()
                        "Не удалось обновить: $failedUniversities. Доступны сохранённые материалы."
                    }
                }
                refreshMessage = message
            }.onFailure { error ->
                android.util.Log.w("NewsRefresh", "RSS refresh failed", error)
                refreshMessage = "Не удалось обновить ленту. Сохранённые новости доступны офлайн."
            }
            refreshing = false
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            val now = java.time.ZonedDateTime.now()
            val nextDay = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
            kotlinx.coroutines.delay(java.time.Duration.between(now, nextDay).toMillis().coerceAtLeast(1L))
            today = java.time.LocalDate.now()
        }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                today = java.time.LocalDate.now()
                scope.launch {
                    remoteNews = withContext(Dispatchers.IO) { NewsRepository.loadCache(context) }
                    refreshNews()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var tab by rememberSaveable { mutableStateOf(CampusTab.Poster) }
    LaunchedEffect(tab) { if (tab == CampusTab.Bookings) tab = CampusTab.Poster }
    var query by rememberSaveable { mutableStateOf("") }
    var university by rememberSaveable { mutableStateOf("Все вузы") }
    var topic by rememberSaveable { mutableStateOf("Все темы") }
    var showArchive by rememberSaveable { mutableStateOf(false) }
    var sortMode by rememberSaveable { mutableStateOf("personalized") }
    var archiveNewestFirst by rememberSaveable { mutableStateOf(true) }
    val topicFilterState = rememberLazyListState()
    val universityFilterState = rememberLazyListState()
    LaunchedEffect(showArchive) {
        topicFilterState.scrollToItem(0)
        universityFilterState.scrollToItem(0)
    }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = allNews.find { it.id == selectedId }
    BackHandler(enabled = selected != null) { selectedId = null }
    Box(Modifier.fillMaxSize().background(CampusColors.DeepObsidian)) {
        if (selected != null) {
            DetailScreen(selected, selected.id in favorites, { toggleFavorite(selected) }, { selectedId = null })
        } else {
            val filtered = allNews.filter {
                (tab == CampusTab.Favorites || isArchivedPublication(it, today) == showArchive) &&
                (tab != CampusTab.Favorites || it.id in favorites) &&
                (university == "Все вузы" || it.university == university) &&
                (topic == "Все темы" || it.topic == topic) &&
                listOf(it.title, it.description, it.university, it.topic).any { value -> value.contains(query.trim(), true) }
            }.let { when { tab == CampusTab.Poster && showArchive -> sortArchive(it, archiveNewestFirst); sortMode == "personalized" -> recommend(it, interests); sortMode == "upcoming" -> sortByUpcoming(it, today); else -> it.sortedByDescending(Publication::date) } }
            if (tab == CampusTab.Bookings) {
                UniversitiesScreen(allNews, onUniversity = { university = it; tab = CampusTab.Poster })
            } else {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            CampusWordmark()
                            Spacer(Modifier.height(10.dp))
                            Text(if (tab == CampusTab.Favorites) "Сохранённые новости" else if (showArchive) "Архив" else "Наука Самары", style = MaterialTheme.typography.headlineLarge, color = CampusColors.Milk)
                        }
                    }
                    LazyColumn(Modifier.fillMaxSize().testTag("feedList"), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 132.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (tab == CampusTab.Poster) item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterPill(text = "Лента", selected = !showArchive, onClick = { showArchive = false })
                            FilterPill(text = "Архив", selected = showArchive, onClick = { showArchive = true; archiveNewestFirst = true; query = ""; topic = "Все темы"; university = "Все вузы" })
                        }
                    }
                    item {
                        OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                            placeholder = { Text("Поиск по названию или теме", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = { SearchGlyph(color = CampusColors.SkyMuted, size = 19.dp) },
                            shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = CampusColors.Graphite, focusedContainerColor = CampusColors.Graphite, unfocusedBorderColor = CampusColors.Hairline, focusedBorderColor = CampusColors.WarmSand))
                    }
                    item {
                        LazyRow(modifier = Modifier.testTag("topicFilters"), state = topicFilterState, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            items(listOf("Все темы") + allNews.map { it.topic }.distinct().sorted()) { value ->
                                FilterPill(text = value, selected = topic == value, onClick = {
                                    topic = value
                                    if (value != "Все темы" && university != "Все вузы" && allNews.none { it.topic == value && it.university == university }) university = "Все вузы"
                                })
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LazyRow(modifier = Modifier.testTag("universityFilters"), state = universityFilterState, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            items(listOf("Все вузы") + allNews.map { it.university }.distinct().sorted()) { value ->
                                FilterPill(text = value, selected = university == value, onClick = {
                                    university = value
                                    if (value != "Все вузы" && topic != "Все темы" && allNews.none { it.university == value && it.topic == topic }) topic = "Все темы"
                                })
                            }
                        }
                    }
                    if (tab == CampusTab.Poster) item(key = "refresh_status") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(refreshMessage ?: "Источники обновляются автоматически", modifier = Modifier.weight(1f), color = CampusColors.SlateMuted, style = MaterialTheme.typography.labelMedium)
                            TextButton(onClick = { refreshNews() }, enabled = !refreshing) {
                                if (refreshing) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = CampusColors.SkyMuted)
                                else Text("Обновить", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Публикации  ·  ${filtered.size}", color = CampusColors.SlateMuted, style = MaterialTheme.typography.labelMedium)
                        var sortMenu by remember { mutableStateOf(false) }
                        Box {
                            TextButton(onClick = { sortMenu = true }) {
                                Text(if (tab == CampusTab.Poster && showArchive) { if (archiveNewestFirst) "Сначала новые ▾" else "Сначала старые ▾" } else when (sortMode) { "personalized" -> "Для вас ▾"; "upcoming" -> "Ближайшие события ▾"; else -> "Поздние даты ▾" }, style = MaterialTheme.typography.labelMedium)
                            }
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                if (tab == CampusTab.Poster && showArchive) {
                                    DropdownMenuItem(text = { Text("Сначала новые") }, onClick = { archiveNewestFirst = true; sortMenu = false })
                                    DropdownMenuItem(text = { Text("Сначала старые") }, onClick = { archiveNewestFirst = false; sortMenu = false })
                                } else {
                                    DropdownMenuItem(text = { Text("Для вас") }, onClick = { sortMode = "personalized"; sortMenu = false })
                                    DropdownMenuItem(text = { Text("Ближайшие события") }, onClick = { sortMode = "upcoming"; sortMenu = false })
                                    DropdownMenuItem(text = { Text("Сначала поздние даты") }, onClick = { sortMode = "latest"; sortMenu = false })
                                }
                            }
                        }
                    } }
                    if (filtered.isEmpty()) item { EmptyCard(if (tab == CampusTab.Favorites && favorites.isEmpty()) "Здесь будут сохранённые новости" else if (showArchive && tab == CampusTab.Poster) "В архиве ничего не найдено" else "Ничего не найдено", "Выберите другие фильтры или вернитесь к общей ленте.") }
                    items(filtered, key = { it.id }) { news -> NewsCard(news, news.id in favorites, tab == CampusTab.Poster && showArchive, {
                        val last = prefs.getLong("view_" + news.id, 0L)
                        if (System.currentTimeMillis() - last > 24 * 60 * 60 * 1000L) { recordInterest(news, 1); prefs.edit().putLong("view_" + news.id, System.currentTimeMillis()).apply() }
                        selectedId = news.id
                    }, { toggleFavorite(news) }) }
                    }
                }
            }
            FloatingBottomNav(tab, favorites.count { id -> allNews.any { it.id == id } }, 0, onSelect = { tab = it }, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
fun NewsCard(news: Publication, favorite: Boolean, archived: Boolean, onOpen: () -> Unit, onFavorite: () -> Unit) {
    // Исходная карточка Campus Life: обложка, мягкое нажатие, анимация сердца и метаданные.
    val photo = rememberPublicationPhoto(news)
    val event = remember(news, photo) { Event(
        id = news.id.hashCode(), title = cardTitle(news), category = news.topic,
        date = news.date.atStartOfDay(), place = news.university,
        description = news.description, subtitle = news.description,
        photoUri = photo,
        tint = tintForCategory(news.topic)
    ) }
    PosterEventCard(event = event, isFavorite = favorite, isJoined = false,
        participantsCount = 0, onClick = onOpen, onToggleFavorite = onFavorite, isArchived = archived, isArchivedEvent = news.isEvent, archivedEndDate = news.endDate)
}

@Composable
fun DetailScreen(news: Publication, favorite: Boolean, onFavorite: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val photo = rememberPublicationPhoto(news)
    val event = remember(news, photo) { Event(id = news.id.hashCode(), title = news.title, category = news.topic, date = news.date.atStartOfDay(), place = news.university, description = news.description, subtitle = news.description, photoUri = photo, tint = tintForCategory(news.topic)) }
    Box(Modifier.fillMaxSize().background(CampusColors.DeepObsidian).statusBarsPadding().navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.clip(RoundedCornerShape(14.dp)).background(CampusColors.Graphite).border(1.dp, CampusColors.Hairline, RoundedCornerShape(14.dp)).pressableScale(pressedScale = .94f, onClick = onBack).padding(start = 10.dp, end = 15.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BackArrowGlyph(color = CampusColors.Milk, size = 18.dp)
                    Text("Назад", style = MaterialTheme.typography.labelLarge, color = CampusColors.Milk)
                }
                FavoriteHeartButton(isFavorite = favorite, onToggle = onFavorite, size = 42.dp, iconSize = 20.dp, glassCircle = false)
            }
            Spacer(Modifier.height(18.dp))
            var photoDisplayed by remember(event.photoUri) { mutableStateOf(false) }
            Box(Modifier.fillMaxWidth().height(236.dp).clip(RoundedCornerShape(26.dp)).background(event.tint).border(1.dp, CampusColors.Hairline, RoundedCornerShape(26.dp))) {
                Image(painter = painterResource(publicationCoverForTopic(event.category)), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                AsyncEventCover(event = event, maxDimension = 1280, showFallback = false, onPhotoDisplayed = { photoDisplayed = it })
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha=.12f), Color.Transparent, CampusColors.DeepObsidian.copy(alpha=.85f)))))
                Text(news.topic, modifier = Modifier.align(Alignment.BottomStart).padding(18.dp).clip(RoundedCornerShape(50)).background(Color(0xBA16191F)).padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium, color = CampusColors.WarmSand)
                Text(if (photoDisplayed) "" else "Иллюстрация", modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp), color = CampusColors.Milk, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(22.dp))
            Text(news.title, style = MaterialTheme.typography.headlineLarge, color = CampusColors.Milk)
            Spacer(Modifier.height(20.dp))
            DetailMetaTile(icon = { ClockGlyph(color = CampusColors.WarmSand, size = 18.dp) }, label = if (news.isEvent) "Начало мероприятия" else "Дата публикации", value = news.date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")))
            Spacer(Modifier.height(10.dp))
            DetailMetaTile(icon = { PinGlyph(color = CampusColors.SkyMuted, size = 18.dp) }, label = "Университет", value = news.university)
            Spacer(Modifier.height(22.dp))
            Text(if (news.isEvent) "О мероприятии" else "О публикации", style = MaterialTheme.typography.titleMedium, color = CampusColors.Milk)
            Spacer(Modifier.height(8.dp))
            Text(news.description, style = MaterialTheme.typography.bodyLarge, color = CampusColors.Milk.copy(alpha = .86f))
            Spacer(Modifier.height(8.dp))
            Text("Подробности доступны на сайте вуза.", color = CampusColors.SlateMuted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(24.dp))
            Button(onClick = { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(news.source))) } catch (_: Exception) { Toast.makeText(context, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show() } }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp)) { Text("Открыть первоисточник ↗") }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
fun UniversitiesScreen(allNews: List<Publication>, onUniversity: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 28.dp, bottom = 130.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("ИСТОЧНИКИ  /  САМАРА", color = CampusColors.WarmSand, style = MaterialTheme.typography.labelMedium); Spacer(Modifier.height(12.dp)); Text("Вузы", style = MaterialTheme.typography.headlineLarge); Text("Выберите вуз, чтобы открыть его ленту", color = CampusColors.SlateMuted, style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.height(12.dp)) }
        items(allNews.map { it.university }.distinct().sorted()) { name ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CampusColors.Graphite).clickable { onUniversity(name) }.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(5.dp)); Text("Публикаций: ${allNews.count { it.university == name }}", color = CampusColors.SlateMuted, style = MaterialTheme.typography.bodyMedium) }; Text("↗", color = CampusColors.WarmSand, fontSize = 22.sp)
            }
        }
        item { Text("Материалы — с официальных сайтов вузов. По кнопке обновления приложение запрашивает источники трёх вузов. При недоступности сайта остаются сохранённые публикации.", color = CampusColors.SlateMuted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp)) }
    }
}
@Composable
fun EmptyCard(title: String, description: String) { Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(CampusColors.Graphite).padding(22.dp)) { Text(title, style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(8.dp)); Text(description, color = CampusColors.SlateMuted, style = MaterialTheme.typography.bodyMedium) } }



