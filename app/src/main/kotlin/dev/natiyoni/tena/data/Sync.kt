package dev.natiyoni.tena.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.natiyoni.tena.TenaApp
import dev.natiyoni.tena.core.SyncEngine
import dev.natiyoni.tena.core.SyncResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

class Settings(private val prefs: SharedPreferences) {
    var server: String
        get() = prefs.getString("server", "").orEmpty()
        set(value) = prefs.edit { putString("server", value.trim()) }
    var code: String
        get() = prefs.getString("code", "").orEmpty()
        set(value) = prefs.edit { putString("code", value.trim()) }
    var lastSync: Long
        get() = prefs.getLong("lastSync", 0)
        set(value) = prefs.edit { putLong("lastSync", value) }
    val ready get() = server.isNotEmpty() && code.isNotEmpty()

    fun client() = ServerClient(server, code)
}

data class SyncStatus(val running: Boolean = false, val last: SyncResult? = null, val at: Long = 0)

/** Runs one sync at a time, whether it was started by the button, a saved change or the timer. */
class SyncRunner(private val repository: Repository, private val settings: Settings) {
    private val mutex = Mutex()
    private val _status = MutableStateFlow(SyncStatus(at = settings.lastSync))
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    suspend fun run(): SyncResult? = mutex.withLock {
        if (!settings.ready) return null
        _status.value = _status.value.copy(running = true)
        try {
            val result = SyncEngine(repository, settings.client()).run()
            if (result is SyncResult.Done) settings.lastSync = System.currentTimeMillis()
            _status.value = SyncStatus(last = result, at = settings.lastSync)
            result
        } finally {
            _status.value = _status.value.copy(running = false)
        }
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        when ((applicationContext as TenaApp).sync.run()) {
            is SyncResult.Retry -> Result.retry()
            // A refused code cannot fix itself. The Sync screen asks for a new one.
            SyncResult.SignInNeeded, is SyncResult.Done, null -> Result.success()
        }

    companion object {
        private val online = Constraints(requiredNetworkType = NetworkType.CONNECTED)

        /** Runs as soon as there is a connection, even if the app has been closed by then. */
        fun soon(context: Context) {
            val work = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("sync-now", ExistingWorkPolicy.APPEND_OR_REPLACE, work)
        }

        fun everyHour(context: Context) {
            val work = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS).setConstraints(online).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("sync-hourly", ExistingPeriodicWorkPolicy.KEEP, work)
        }
    }
}
