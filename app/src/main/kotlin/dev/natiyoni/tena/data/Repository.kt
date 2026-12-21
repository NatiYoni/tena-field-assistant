package dev.natiyoni.tena.data

import androidx.room.withTransaction
import dev.natiyoni.tena.core.Assessment
import dev.natiyoni.tena.core.Kind
import dev.natiyoni.tena.core.LocalStore
import dev.natiyoni.tena.core.Op
import dev.natiyoni.tena.core.Record
import dev.natiyoni.tena.core.triage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.util.UUID

val json = Json { ignoreUnknownKeys = true }

@Serializable
data class VisitPayload(val childId: String, val at: String, val assessment: Assessment, val level: String)

/**
 * Every change is written together with its outbox entry in one transaction. If the app is killed at any
 * point, either both exist or neither does.
 */
class Repository(private val db: TenaDatabase, private val onChange: () -> Unit = {}) : LocalStore {
    val dao = db.dao()

    suspend fun saveChild(id: String?, details: ChildDetails): String {
        val childId = id ?: UUID.randomUUID().toString()
        db.withTransaction {
            val old = dao.child(childId)
            check(old?.conflict == null) { "Choose a version before editing" }
            val body = json.encodeToJsonElement(details).jsonObject
            dao.put(ChildRow(childId, body.toString(), old?.version ?: 0))
            enqueue(Kind.CHILD, childId, old?.version ?: 0, body)
        }
        onChange()
        return childId
    }

    suspend fun saveVisit(childId: String, assessment: Assessment): String {
        val id = UUID.randomUUID().toString()
        val payload = VisitPayload(childId, Instant.now().toString(), assessment, triage(assessment).level.name)
        db.withTransaction {
            dao.put(VisitRow(id, childId, payload.at, json.encodeToString(assessment), payload.level))
            enqueue(Kind.VISIT, id, 0, json.encodeToJsonElement(payload).jsonObject)
        }
        onChange()
        return id
    }

    /** Ends a conflict. Keeping this phone's copy sends it again, now based on the server's version. */
    suspend fun resolve(childId: String, keepMine: Boolean) {
        db.withTransaction {
            val row = dao.child(childId) ?: return@withTransaction
            val server = json.decodeFromString<Record>(row.conflict ?: return@withTransaction)
            if (keepMine) {
                dao.put(row.copy(version = server.version, conflict = null))
                enqueue(Kind.CHILD, childId, server.version, json.parseToJsonElement(row.details).jsonObject)
            } else {
                dao.put(ChildRow(childId, server.payload.toString(), server.version))
            }
        }
        onChange()
    }

    private suspend fun enqueue(kind: Kind, id: String, base: Long, payload: JsonObject) =
        dao.enqueue(OutboxRow(opId = UUID.randomUUID().toString(), kind = kind, entityId = id, baseVersion = base, payload = payload.toString()))

    // LocalStore, used by SyncEngine

    override suspend fun pending(): List<Op> = dao.outbox().map {
        Op(it.opId, it.kind, it.entityId, it.baseVersion, json.parseToJsonElement(it.payload).jsonObject)
    }

    override suspend fun accepted(op: Op, version: Long) = db.withTransaction {
        dao.dequeue(op.opId)
        dao.rebase(op.kind, op.entityId, version)
        when (op.kind) {
            Kind.CHILD -> dao.child(op.entityId)?.let { dao.put(it.copy(version = version, problem = null)) }
            Kind.VISIT -> dao.visit(op.entityId)?.let { dao.put(it.copy(version = version, problem = null)) }
        }
        Unit
    }

    override suspend fun conflicted(op: Op, server: Record) = db.withTransaction {
        dao.dequeueAll(op.kind, op.entityId)
        if (op.kind == Kind.CHILD) dao.child(op.entityId)?.let { dao.put(it.copy(conflict = json.encodeToString(server))) }
        Unit
    }

    override suspend fun rejected(op: Op, reason: String) = db.withTransaction {
        dao.dequeue(op.opId)
        when (op.kind) {
            Kind.CHILD -> dao.child(op.entityId)?.let { dao.put(it.copy(problem = reason)) }
            Kind.VISIT -> dao.visit(op.entityId)?.let { dao.put(it.copy(problem = reason)) }
        }
        Unit
    }

    override suspend fun cursor(): Long = dao.meta(CURSOR)?.toLong() ?: 0

    override suspend fun apply(records: List<Record>, cursor: Long) = db.withTransaction {
        for (r in records) {
            if (dao.isWaiting(r.kind, r.entityId)) continue
            when (r.kind) {
                Kind.CHILD -> if (dao.child(r.entityId)?.conflict == null) dao.put(ChildRow(r.entityId, r.payload.toString(), r.version))
                Kind.VISIT -> {
                    val v = json.decodeFromString<VisitPayload>(r.payload.toString())
                    dao.put(VisitRow(r.entityId, v.childId, v.at, json.encodeToString(v.assessment), v.level, r.version))
                }
            }
        }
        dao.put(MetaRow(CURSOR, cursor.toString()))
    }

    private companion object {
        const val CURSOR = "cursor"
    }
}
