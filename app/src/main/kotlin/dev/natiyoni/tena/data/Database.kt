package dev.natiyoni.tena.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import dev.natiyoni.tena.core.Kind
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** The part of a child's record that is shared with the server. */
@Serializable
data class ChildDetails(
    val name: String,
    val female: Boolean,
    /** ISO date, worked out from the age in months the caregiver gives. */
    val birthDate: String,
    val caregiver: String = "",
    val village: String = "",
)

@Entity(tableName = "child")
data class ChildRow(
    @PrimaryKey val id: String,
    /** [ChildDetails] as JSON. */
    val details: String,
    /** The last version the server confirmed. 0 until the first sync. */
    val version: Long = 0,
    /** The server's copy as a Record in JSON, while two versions are waiting for a choice. */
    val conflict: String? = null,
    /** Why the server refused the last change. */
    val problem: String? = null,
)

/** Visits are written once and never edited, so they cannot conflict. */
@Entity(tableName = "visit")
data class VisitRow(
    @PrimaryKey val id: String,
    val childId: String,
    val at: String,
    val assessment: String,
    val level: String,
    val version: Long = 0,
    val problem: String? = null,
)

/** The outbox: changes that the server has not confirmed yet, in the order they were made. */
@Entity(tableName = "outbox")
data class OutboxRow(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val opId: String,
    val kind: Kind,
    val entityId: String,
    val baseVersion: Long,
    val payload: String,
)

@Entity(tableName = "meta")
data class MetaRow(@PrimaryKey val key: String, val value: String)

@Dao
interface TenaDao {
    @Query("SELECT * FROM child") fun children(): Flow<List<ChildRow>>
    @Query("SELECT * FROM child WHERE id = :id") fun childFlow(id: String): Flow<ChildRow?>
    @Query("SELECT * FROM child WHERE id = :id") suspend fun child(id: String): ChildRow?
    @Upsert suspend fun put(child: ChildRow)

    @Query("SELECT * FROM visit ORDER BY at DESC") fun visits(): Flow<List<VisitRow>>
    @Query("SELECT * FROM visit WHERE childId = :childId ORDER BY at DESC") fun visitsOf(childId: String): Flow<List<VisitRow>>
    @Query("SELECT * FROM visit WHERE id = :id") suspend fun visit(id: String): VisitRow?
    @Upsert suspend fun put(visit: VisitRow)

    @Query("SELECT * FROM outbox ORDER BY seq") suspend fun outbox(): List<OutboxRow>
    @Query("SELECT * FROM outbox ORDER BY seq") fun outboxFlow(): Flow<List<OutboxRow>>
    @Insert suspend fun enqueue(row: OutboxRow)
    @Query("DELETE FROM outbox WHERE opId = :opId") suspend fun dequeue(opId: String)
    @Query("DELETE FROM outbox WHERE kind = :kind AND entityId = :entityId") suspend fun dequeueAll(kind: Kind, entityId: String)
    @Query("UPDATE outbox SET baseVersion = :version WHERE kind = :kind AND entityId = :entityId")
    suspend fun rebase(kind: Kind, entityId: String, version: Long)
    @Query("SELECT EXISTS (SELECT 1 FROM outbox WHERE kind = :kind AND entityId = :entityId)")
    suspend fun isWaiting(kind: Kind, entityId: String): Boolean

    @Query("SELECT value FROM meta WHERE `key` = :key") suspend fun meta(key: String): String?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(row: MetaRow)
}

@Database(entities = [ChildRow::class, VisitRow::class, OutboxRow::class, MetaRow::class], version = 1, exportSchema = false)
abstract class TenaDatabase : RoomDatabase() {
    abstract fun dao(): TenaDao
}
