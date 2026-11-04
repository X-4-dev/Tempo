package com.cappielloantonio.tempo.testing

import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cappielloantonio.tempo.database.AppDatabase

/**
 * The app's real Room database, in memory, answering {@code AppDatabase.getInstance()} (Robolectric
 * tests only: it needs a Context and SQLite). Its queries run the real SQL, where [FakeDatabase]
 * answers with mocks. Use with InstantTaskExecutorRule, so LiveData queries answer at once.
 * Close it in {@code @After}.
 */
class InMemoryDatabase : AutoCloseable {
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    private val instance = AppDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private val previous = instance.get(null)

    init {
        instance.set(null, db)
        // Repositories keep the database's DAOs: the app's are built again on this one (VM-1)
        com.cappielloantonio.tempo.AppContainer.install(null)
        // The downloads in memory are read from this database on the next lookup
        com.cappielloantonio.tempo.repository.DownloadIndex.resetForTesting()
    }

    override fun close() {
        com.cappielloantonio.tempo.repository.DownloadIndex.resetForTesting()
        instance.set(null, previous)
        com.cappielloantonio.tempo.AppContainer.install(null)
        db.close()
    }

    companion object {
        /** The query's current answer. */
        @JvmStatic
        fun <T> LiveData<T>.answer(): T? {
            var value: T? = null
            val observer = Observer<T> { value = it }
            observeForever(observer)
            removeObserver(observer)
            return value
        }
    }
}
