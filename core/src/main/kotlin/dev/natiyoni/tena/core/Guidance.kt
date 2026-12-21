package dev.natiyoni.tena.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.ln

@Serializable
data class Source(val title: String, val url: String)

@Serializable
data class Passage(
    val id: String,
    val title: String,
    val source: String,
    val page: Int? = null,
    val text: String,
    @SerialName("keywords_en") val keywordsEn: String,
    @SerialName("keywords_am") val keywordsAm: String,
)

@Serializable
data class Guidance(
    val notice: String,
    val sources: Map<String, Source>,
    val passages: List<Passage>,
    @SerialName("danger_phrases") val dangerPhrases: Map<String, List<String>>,
) {
    /** True when the question itself describes a danger sign, so the app warns before any search or AI answer. */
    fun mentionsDanger(question: String): Boolean {
        val q = question.lowercase().replace('’', '\'')
        return dangerPhrases.values.any { list -> list.any { it in q } }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): Guidance = json.decodeFromString(text)
    }
}

/**
 * BM25 search that runs on the phone with no network. English words lose common endings. Amharic adds
 * prefixes and suffixes to words, so Ethiopic words are also indexed as three-letter pieces.
 */
class GuidanceSearch(private val passages: List<Passage>) {
    data class Hit(val passage: Passage, val score: Double)

    private val docs = passages.map { p ->
        tokens("${p.title} ${p.title} ${p.text} ${p.keywordsEn} ${p.keywordsAm}").groupingBy { it }.eachCount()
    }
    private val lengths = docs.map { it.values.sum() }
    private val averageLength = lengths.average()
    private val documentFrequency = docs.flatMap { it.keys }.groupingBy { it }.eachCount()

    fun search(question: String, limit: Int = 4): List<Hit> {
        val query = tokens(question).toSet()
        return passages.indices.map { i ->
            var score = 0.0
            for (t in query) {
                val tf = docs[i][t] ?: continue
                val df = documentFrequency.getValue(t)
                val idf = ln(1 + (passages.size - df + 0.5) / (df + 0.5))
                score += idf * tf * 2.2 / (tf + 1.2 * (0.25 + 0.75 * lengths[i] / averageLength))
            }
            Hit(passages[i], score)
        }.filter { it.score >= MIN_SCORE }.sortedByDescending { it.score }.take(limit)
    }

    companion object {
        /** Below this, a match is a stray common word. Chosen on shared/search-cases.json. */
        const val MIN_SCORE = 1.5

        private val word = Regex("[\\p{L}\\p{N}]+")
        private val stop = ("a an and are as at be but by can do does for from give go had has have he her his how i if in is it its " +
            "me my no not of on or she should so than that the their them then there this to too was we what when which who will with you your " +
            "child baby many much tell say").split(" ").toSet()

        fun tokens(text: String): List<String> = word.findAll(text.lowercase()).flatMap { m ->
            val w = m.value
            when {
                w[0] in '\u1200'..'\u137F' -> if (w.length <= 3) listOf(w) else listOf(w) + w.windowed(3)
                w in stop -> emptyList()
                else -> listOf(stem(w))
            }
        }.toList()

        private fun stem(w: String): String {
            val s = w.replace("diarrhoea", "diarrhea").replace("oedema", "edema")
            return when {
                s.length > 5 && s.endsWith("ing") -> s.dropLast(3)
                s.length > 4 && s.endsWith("ed") -> s.dropLast(2)
                s.length > 4 && s.endsWith("es") -> s.dropLast(2)
                s.length > 3 && s.endsWith("s") && !s.endsWith("ss") -> s.dropLast(1)
                else -> s
            }
        }
    }
}
