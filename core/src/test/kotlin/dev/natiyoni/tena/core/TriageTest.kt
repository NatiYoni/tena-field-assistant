package dev.natiyoni.tena.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal val shared = File(System.getProperty("shared.dir"))

class TriageTest {
    @Serializable
    private data class Case(val name: String, val assessment: Assessment, val level: Level, val findings: List<String>)

    private val cases: List<Case> = Json.decodeFromString(shared.resolve("triage-cases.json").readText())

    @Test
    fun `every shared case gives the expected level and findings`() {
        for (c in cases) {
            val r = triage(c.assessment)
            assertEquals(c.level, r.level, c.name)
            assertEquals(c.findings, r.findings.map { it.name }.sorted(), c.name)
        }
    }

    @Test
    fun `every finding is covered by a case and points at real guidance`() {
        val covered = cases.flatMap { it.findings }.toSet()
        val passages = Guidance.parse(shared.resolve("guidance.json").readText()).passages.map { it.id }.toSet()
        for (f in Finding.entries) {
            assertTrue(f.name in covered, "${f.name} has no case")
            assertTrue(f.guidanceId in passages, "${f.name} points at missing guidance")
        }
    }

    @Test
    fun `adding a danger sign never lowers the level`() {
        for (c in cases.filter { it.level != Level.AGE_NOT_COVERED }) {
            assertEquals(Level.URGENT_REFERRAL, triage(c.assessment.copy(convulsions = true)).level, c.name)
        }
    }
}
