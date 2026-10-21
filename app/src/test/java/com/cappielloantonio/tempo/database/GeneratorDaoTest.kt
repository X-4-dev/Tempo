package com.cappielloantonio.tempo.database

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.model.GeneratorRow
import com.cappielloantonio.tempo.testing.InMemoryDatabase
import com.cappielloantonio.tempo.testing.InMemoryDatabase.Companion.answer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeneratorDaoTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var database: InMemoryDatabase
    private val dao get() = database.db.generatorDao()

    @Before
    fun setUp() {
        database = InMemoryDatabase()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun generator(server: String, user: String, name: String) =
        dao.insert(GeneratorRow(serverId = server, user = user, name = name))

    @Test
    fun generatorsAreListedPerServerAndUserByName() {
        generator("s1", "u1", "b")
        generator("s1", "u1", "A")
        generator("s1", "u2", "c")

        assertEquals(listOf("A", "b"), dao.all("s1", "u1").map { it.name })
        assertEquals(listOf("A", "b"), dao.live("s1", "u1").answer()!!.map { it.name })
        assertEquals(listOf("c"), dao.all("s1", "u2").map { it.name })
    }

    @Test
    fun aGeneratorIsUpdatedAndDeletedById() {
        val id = generator("s1", "u1", "Tango")

        dao.update(dao.get(id).copy(generatedAt = 42, waiting = true))
        assertEquals(42L, dao.get(id).generatedAt)
        assertEquals(true, dao.get(id).waiting)

        dao.delete(id)
        assertNull(dao.get(id))
    }
}
