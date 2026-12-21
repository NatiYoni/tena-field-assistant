package dev.natiyoni.tena

import android.app.Application
import androidx.room.Room
import dev.natiyoni.tena.core.Guidance
import dev.natiyoni.tena.data.Repository
import dev.natiyoni.tena.data.Settings
import dev.natiyoni.tena.data.SyncRunner
import dev.natiyoni.tena.data.SyncWorker
import dev.natiyoni.tena.data.TenaDatabase

open class TenaApp : Application() {
    val settings by lazy { Settings(getSharedPreferences("settings", MODE_PRIVATE)) }
    val repository by lazy {
        Repository(Room.databaseBuilder(this, TenaDatabase::class.java, "tena.db").build(), onChange = ::changed)
    }
    val sync by lazy { SyncRunner(repository, settings) }
    val guidance by lazy { Guidance.parse(assets.open("guidance.json").bufferedReader().readText()) }

    override fun onCreate() {
        super.onCreate()
        startBackgroundSync()
    }

    protected open fun startBackgroundSync() = SyncWorker.everyHour(this)

    protected open fun changed() = SyncWorker.soon(this)
}
