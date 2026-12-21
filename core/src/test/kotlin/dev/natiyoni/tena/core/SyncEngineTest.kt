package dev.natiyoni.tena.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private fun body(name: String) = JsonObject(mapOf("name" to JsonPrimitive(name)))
private typealias Key = Pair<Kind, String>
private var phones = 0
private var ops = 0

private class FakeStore : LocalStore {
    val queue = mutableListOf<Op>()
    val versions = mutableMapOf<Key, Long>()
    val records = mutableMapOf<Key, JsonObject>()
    val conflicts = mutableMapOf<Key, Record>()
    val rejections = mutableListOf<String>()
    var cursor = 0L
    private val phone = phones++

    fun edit(id: String, name: String, kind: Kind = Kind.CHILD) {
        records[kind to id] = body(name)
        queue += Op("phone$phone-op${ops++}", kind, id, versions[kind to id] ?: 0, body(name))
    }

    override suspend fun pending() = queue.toList()
    override suspend fun accepted(op: Op, version: Long) {
        queue.removeAll { it.opId == op.opId }
        versions[op.kind to op.entityId] = version
        queue.replaceAll { if (it.kind == op.kind && it.entityId == op.entityId) it.copy(baseVersion = version) else it }
    }
    override suspend fun conflicted(op: Op, server: Record) {
        queue.removeAll { it.kind == op.kind && it.entityId == op.entityId }
        conflicts[op.kind to op.entityId] = server
    }
    override suspend fun rejected(op: Op, reason: String) {
        queue.removeAll { it.opId == op.opId }
        rejections += reason
    }
    override suspend fun cursor() = cursor
    override suspend fun apply(records: List<Record>, cursor: Long) {
        for (r in records) {
            val key = r.kind to r.entityId
            if (key in conflicts || queue.any { it.kind to it.entityId == key }) continue
            this.records[key] = r.payload
            versions[key] = r.version
        }
        this.cursor = cursor
    }
}

/** Behaves like the real server: remembers op ids and checks versions. */
private class FakeServer : SyncApi {
    val log = mutableListOf<Record>()
    val current = mutableMapOf<Key, Record>()
    val answered = mutableMapOf<String, OpResult>()
    var writes = 0
    var loseReplies = 0
    var offline = false

    override suspend fun push(request: PushRequest): PushResponse {
        if (offline) throw TransportException("offline")
        val results = request.ops.map { op ->
            answered.getOrPut(op.opId) {
                val key = op.kind to op.entityId
                val now = current[key]
                if ((now?.version ?: 0) != op.baseVersion) OpResult(op.opId, Outcome.CONFLICT, current = now)
                else {
                    writes++
                    val r = Record(op.kind, op.entityId, op.baseVersion + 1, op.payload)
                    current[key] = r
                    log += r
                    OpResult(op.opId, Outcome.ACCEPTED, version = r.version)
                }
            }
        }
        if (loseReplies-- > 0) throw TransportException("reply lost")
        return PushResponse(results)
    }

    override suspend fun pull(cursor: Long): PullResponse {
        if (offline) throw TransportException("offline")
        val page = log.drop(cursor.toInt()).take(2)
        val end = cursor + page.size
        return PullResponse(page, end, more = end < log.size)
    }
}

class SyncEngineTest {
    private val store = FakeStore()
    private val server = FakeServer()
    private val engine = SyncEngine(store, server)

    @Test
    fun `keeps every change while offline and sends them later`() = runTest {
        store.edit("a", "Abebe"); store.edit("b", "Sara")
        server.offline = true
        assertIs<SyncResult.Retry>(engine.run())
        assertEquals(2, store.queue.size)

        server.offline = false
        assertEquals(2, assertIs<SyncResult.Done>(engine.run()).sent)
        assertTrue(store.queue.isEmpty())
    }

    @Test
    fun `a lost reply does not save the change twice`() = runTest {
        store.edit("a", "Abebe")
        server.loseReplies = 1
        assertIs<SyncResult.Retry>(engine.run())
        assertIs<SyncResult.Done>(engine.run())
        assertEquals(1, server.writes)
        assertEquals(1L, store.versions[Kind.CHILD to "a"])
    }

    @Test
    fun `several offline edits to one child arrive in order without a false conflict`() = runTest {
        store.edit("a", "Abebe"); store.edit("a", "Abebe K"); store.edit("a", "Abebe Kebede")
        val done = assertIs<SyncResult.Done>(engine.run())
        assertEquals(0, done.conflicts)
        assertEquals(body("Abebe Kebede"), server.current[Kind.CHILD to "a"]?.payload)
    }

    @Test
    fun `two phones editing one child keep both copies`() = runTest {
        store.edit("a", "Abebe"); engine.run()
        val other = FakeStore()
        val otherEngine = SyncEngine(other, server)
        otherEngine.run()

        other.edit("a", "Abebe (other phone)"); otherEngine.run()
        store.edit("a", "Abebe (this phone)")
        val done = assertIs<SyncResult.Done>(engine.run())

        assertEquals(1, done.conflicts)
        assertEquals(body("Abebe (this phone)"), store.records[Kind.CHILD to "a"], "the local copy must survive the pull")
        assertEquals(body("Abebe (other phone)"), store.conflicts[Kind.CHILD to "a"]?.payload)
    }

    @Test
    fun `fetches every page`() = runTest {
        val other = FakeStore()
        repeat(5) { other.edit("c$it", "Child $it") }
        SyncEngine(other, server).run()
        assertEquals(5, assertIs<SyncResult.Done>(engine.run()).received)
        assertEquals(5, store.records.size)
        assertEquals(0, assertIs<SyncResult.Done>(engine.run()).received)
    }

    @Test
    fun `stops instead of looping when the server answers nothing`() = runTest {
        store.edit("a", "Abebe")
        val silent = object : SyncApi {
            override suspend fun push(request: PushRequest) = PushResponse(emptyList())
            override suspend fun pull(cursor: Long) = PullResponse(emptyList(), 0, false)
        }
        assertIs<SyncResult.Retry>(SyncEngine(store, silent).run())
        assertEquals(1, store.queue.size)
    }

    @Test
    fun `asks for a new access code when the server refuses it`() = runTest {
        store.edit("a", "Abebe")
        val refusing = object : SyncApi {
            override suspend fun push(request: PushRequest) = throw AuthException()
            override suspend fun pull(cursor: Long) = throw AuthException()
        }
        assertEquals(SyncResult.SignInNeeded, SyncEngine(store, refusing).run())
        assertEquals(1, store.queue.size)
    }
}
