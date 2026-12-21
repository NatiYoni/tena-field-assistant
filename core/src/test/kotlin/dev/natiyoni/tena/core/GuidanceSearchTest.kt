package dev.natiyoni.tena.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GuidanceSearchTest {
    @Serializable
    private data class Case(val question: String, val expect: String?, val lang: String)

    private val guidance = Guidance.parse(shared.resolve("guidance.json").readText())
    private val search = GuidanceSearch(guidance.passages)
    private val cases: List<Case> = Json.decodeFromString(shared.resolve("search-cases.json").readText())

    @Test
    fun `finds the right passage in English and Amharic, and nothing for unrelated questions`() {
        val wrong = cases.mapNotNull { c ->
            val hits = search.search(c.question, limit = 2)
            val ids = hits.map { it.passage.id }
            val ok = if (c.expect == null) ids.isEmpty() else c.expect in ids
            if (ok) null else "${c.question}: expected ${c.expect}, got ${hits.map { it.passage.id to it.score }}"
        }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun `spots danger signs in the question itself`() {
        assertTrue(guidance.mentionsDanger("The baby had convulsions this morning"))
        assertTrue(guidance.mentionsDanger("she can’t drink anything"))
        assertTrue(guidance.mentionsDanger("ልጁ መጠጣት አይችልም"))
        assertFalse(guidance.mentionsDanger("how do I use the MUAC tape"))
    }
}
