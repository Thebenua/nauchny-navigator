package ru.campuslife.app

import org.json.JSONObject

/** Интересы хранятся только в настройках приложения на устройстве. */
internal data class InterestProfile(val topics: Map<String, Int> = emptyMap(), val universities: Map<String, Int> = emptyMap(), val updated: Long = System.currentTimeMillis()) {
    fun record(publication: Publication, weight: Int): InterestProfile {
        fun add(values: Map<String, Int>, key: String) = values + (key to ((values[key] ?: 0) + weight).coerceIn(0, 30))
        val elapsed = ((System.currentTimeMillis() - updated).coerceAtLeast(0) / (14L * 24 * 60 * 60 * 1000)).coerceAtMost(30).toInt()
        fun decay(values: Map<String, Int>) = values.mapValues { (_, v) -> (v - elapsed).coerceAtLeast(0) }
        var next = decay(topics)
        for (key in recommendationTopics(publication)) next = add(next, key)
        return InterestProfile(next, add(decay(universities), publication.university), System.currentTimeMillis())
    }

    fun score(publication: Publication): Int = recommendationTopics(publication).sumOf { topics[it] ?: 0 } * 3 + (universities[publication.university] ?: 0)

    fun encode(): String = JSONObject().put("topics", JSONObject(topics)).put("universities", JSONObject(universities)).put("updated", updated).toString()

    companion object {
        fun decode(raw: String?): InterestProfile = runCatching {
            val root = JSONObject(raw ?: "{}")
            fun read(key: String): Map<String, Int> {
                val obj = root.optJSONObject(key) ?: return emptyMap()
                return obj.keys().asSequence().associateWith { obj.optInt(it, 0).coerceIn(0, 30) }
            }
            InterestProfile(read("topics"), read("universities"), root.optLong("updated", System.currentTimeMillis()))
        }.getOrDefault(InterestProfile())
    }
}

internal fun recommendationTopics(p: Publication): Set<String> {
    val text = (p.title + " " + p.description).lowercase()
    val groups = mapOf("Космос" to listOf("космос", "спутник", "ракет", "орбит"), "Авиация" to listOf("авиац", "самолёт", "самолет", "дрон", "беспилот"), "Медицина" to listOf("медицин", "врач", "пациент", "лечени"), "ИИ" to listOf("искусственн", "нейросет", "машинн"), "Экология" to listOf("эколог", "климат", "углерод"))
    return setOf(p.topic) + groups.filterValues { words -> words.any { text.contains(it) } }.keys
}

internal fun recommend(news: List<Publication>, profile: InterestProfile): List<Publication> {
    val today = java.time.LocalDate.now()
    val sorted = news.sortedWith(compareByDescending<Publication> {
        val days = java.time.temporal.ChronoUnit.DAYS.between(it.date, today)
        val freshness = if (it.isEvent) (30 - kotlin.math.abs(days).coerceAtMost(30)).toInt() else (30 - days.coerceIn(0, 30)).toInt()
        profile.score(it).coerceAtMost(50) + freshness
    }.thenByDescending { it.date }.thenBy { it.id }).toMutableList()
    val result = mutableListOf<Publication>()
    while (sorted.isNotEmpty()) {
        val pick = if (result.size % 5 == 4) sorted.indices.maxByOrNull { sorted[it].date } ?: 0 else 0
        result.add(sorted.removeAt(pick))
    }
    return result
}
