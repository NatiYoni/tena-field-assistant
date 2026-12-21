package dev.natiyoni.tena

import androidx.room.Room
import dev.natiyoni.tena.core.Assessment
import dev.natiyoni.tena.core.Kind
import dev.natiyoni.tena.core.SyncEngine
import dev.natiyoni.tena.core.SyncResult
import dev.natiyoni.tena.data.ChildDetails
import dev.natiyoni.tena.data.Repository
import dev.natiyoni.tena.data.ServerClient
import dev.natiyoni.tena.data.TenaDatabase
import dev.natiyoni.tena.data.json
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The real database and the real HTTP client against a local server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TestApp::class)
class RepositoryTest {
    private lateinit var db: TenaDatabase
    private lateinit var repository: Repository
    private val server = MockWebServer()
    private val abebe = ChildDetails("Abebe", female = false, birthDate = "2025-06-01")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), TenaDatabase::class.java).build()
        repository = Repository(db)
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
        db.close()
    }

    private fun engine() = SyncEngine(repository, ServerClient(server.url("/").toString(), "code"))
    private fun reply(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())
    private val nothingNew = """{"records":[],"cursor":0,"more":false}"""
    private suspend fun opId() = repository.pending().first().opId

    @Test
    fun `saving a child and a visit queues both in order`() = runTest {
        val id = repository.saveChild(null, abebe)
        repository.saveVisit(id, Assessment(ageMonths = 18, convulsions = true))
        assertEquals(listOf(Kind.CHILD, Kind.VISIT), repository.pending().map { it.kind })
    }

    @Test
    fun `an accepted change leaves the queue and moves the next edit onto the new version`() = runTest {
        val id = repository.saveChild(null, abebe)
        val first = repository.pending().single()
        repository.saveChild(id, abebe.copy(name = "Abebe Kebede"))
        repository.accepted(first, 1)
        assertEquals(1L, repository.pending().single().baseVersion)
    }

    @Test
    fun `sends the access code and clears the queue`() = runTest {
        repository.saveChild(null, abebe)
        reply("""{"results":[{"opId":"${opId()}","outcome":"ACCEPTED","version":1}]}""")
        reply(nothingNew)
        assertEquals(SyncResult.Done(1, 0, 0, 0), engine().run())
        assertEquals("Bearer code", server.takeRequest().headers["Authorization"])
        assertTrue(repository.pending().isEmpty())
    }

    @Test
    fun `a server error keeps the change on the phone`() = runTest {
        repository.saveChild(null, abebe)
        reply("oops", 503)
        assertTrue(engine().run() is SyncResult.Retry)
        assertEquals(1, repository.pending().size)
    }

    @Test
    fun `keeping my copy after a conflict sends it on top of theirs`() = runTest {
        val id = repository.saveChild(null, abebe)
        conflictOn(id)
        assertEquals("Abebe", details(id).name)

        repository.resolve(id, keepMine = true)
        val op = repository.pending().single()
        assertEquals(4L, op.baseVersion)
        assertTrue("Abebe" in op.payload.toString())
        assertNull(repository.dao.child(id)?.conflict)
    }

    @Test
    fun `keeping their copy sends nothing`() = runTest {
        val id = repository.saveChild(null, abebe)
        conflictOn(id)
        repository.resolve(id, keepMine = false)
        assertEquals("Sara", details(id).name)
        assertTrue(repository.pending().isEmpty())
    }

    @Test
    fun `a refused visit stays on the phone with the reason`() = runTest {
        val visit = repository.saveVisit("missing", Assessment(ageMonths = 18))
        reply("""{"results":[{"opId":"${opId()}","outcome":"REJECTED","reason":"unknown_child"}]}""")
        reply(nothingNew)
        engine().run()
        assertEquals("unknown_child", repository.dao.visit(visit)?.problem)
    }

    private suspend fun details(id: String) = json.decodeFromString<ChildDetails>(repository.dao.child(id)!!.details)

    private suspend fun conflictOn(id: String) {
        val theirs = json.encodeToString(abebe.copy(name = "Sara"))
        reply("""{"results":[{"opId":"${opId()}","outcome":"CONFLICT","current":{"kind":"CHILD","entityId":"$id","version":4,"payload":$theirs}}]}""")
        reply("""{"records":[{"kind":"CHILD","entityId":"$id","version":4,"payload":$theirs}],"cursor":9,"more":false}""")
        engine().run()
        assertNotNull(repository.dao.child(id)?.conflict)
    }
}
