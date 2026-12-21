package dev.natiyoni.tena.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
enum class Kind { CHILD, VISIT }

/** One change waiting on the phone. [opId] stays the same on every resend, so the server can spot a repeat. */
@Serializable
data class Op(
    val opId: String,
    val kind: Kind,
    val entityId: String,
    /** The server version this edit started from. 0 means the record is new. */
    val baseVersion: Long,
    val payload: JsonObject,
)

@Serializable
data class Record(val kind: Kind, val entityId: String, val version: Long, val payload: JsonObject)

@Serializable
enum class Outcome { ACCEPTED, CONFLICT, REJECTED }

@Serializable
data class OpResult(
    val opId: String,
    val outcome: Outcome,
    val version: Long? = null,
    /** The server's copy, sent with a conflict. */
    val current: Record? = null,
    val reason: String? = null,
)

@Serializable data class PushRequest(val ops: List<Op>)
@Serializable data class PushResponse(val results: List<OpResult>)
@Serializable data class PullResponse(val records: List<Record>, val cursor: Long, val more: Boolean)

/** Local database. Each call must be one transaction. */
interface LocalStore {
    /** Oldest first. */
    suspend fun pending(): List<Op>

    /** Drops the op, stores the new version, and moves later ops on the same record onto that version. */
    suspend fun accepted(op: Op, version: Long)

    /** Drops every waiting op on this record and keeps both copies until the health worker picks one. */
    suspend fun conflicted(op: Op, server: Record)

    /** Drops the op and marks the record as needing attention. The local data stays. */
    suspend fun rejected(op: Op, reason: String)

    suspend fun cursor(): Long

    /** Saves the records and the cursor together. Must skip records that still have pending ops or an open conflict. */
    suspend fun apply(records: List<Record>, cursor: Long)
}

interface SyncApi {
    suspend fun push(request: PushRequest): PushResponse
    suspend fun pull(cursor: Long): PullResponse
}

/** No signal, a timeout, or a 5xx reply. Safe to try again. */
class TransportException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The access code is wrong or was withdrawn. Trying again will not help. */
class AuthException : Exception("Access code refused")

sealed interface SyncResult {
    data class Done(val sent: Int, val conflicts: Int, val rejected: Int, val received: Int) : SyncResult
    data class Retry(val reason: String) : SyncResult
    data object SignInNeeded : SyncResult
}

/**
 * Sends waiting changes, then fetches everyone else's.
 *
 * An op leaves the phone's queue only after the server has answered for it. If the reply is lost, the op is sent
 * again with the same id and the server returns its first answer.
 */
class SyncEngine(private val store: LocalStore, private val api: SyncApi, private val batchSize: Int = 25) {

    suspend fun run(): SyncResult = try {
        var sent = 0
        var conflicts = 0
        var rejected = 0
        while (true) {
            // One op per record in a batch: the second edit needs the version the first one produces.
            val batch = store.pending().distinctBy { it.kind to it.entityId }.take(batchSize)
            if (batch.isEmpty()) break
            val answers = api.push(PushRequest(batch)).results.associateBy { it.opId }
            var progress = false
            for (op in batch) {
                val answer = answers[op.opId] ?: continue
                when (answer.outcome) {
                    Outcome.ACCEPTED -> { store.accepted(op, answer.version ?: throw TransportException("No version in reply")); sent++ }
                    Outcome.CONFLICT -> { store.conflicted(op, answer.current ?: throw TransportException("No server copy in reply")); conflicts++ }
                    Outcome.REJECTED -> { store.rejected(op, answer.reason ?: "unknown"); rejected++ }
                }
                progress = true
            }
            if (!progress) throw TransportException("The server answered none of the changes")
        }

        var received = 0
        do {
            val page = api.pull(store.cursor())
            store.apply(page.records, page.cursor)
            received += page.records.size
        } while (page.more)
        SyncResult.Done(sent, conflicts, rejected, received)
    } catch (e: TransportException) {
        SyncResult.Retry(e.message ?: "No connection")
    } catch (e: AuthException) {
        SyncResult.SignInNeeded
    }
}
