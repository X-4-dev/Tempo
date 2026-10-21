package com.cappielloantonio.tempo.smartplaylist

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.InMemoryDatabase
import com.cappielloantonio.tempo.testing.InMemoryDatabase.Companion.answer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Generators kept on the device, per server and user, kept on logout (spec §10.1). */
@RunWith(AndroidJUnit4::class)
class GeneratorStoreTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val database = InMemoryDatabase()
    private var login: Pair<String, String>? = "s1" to "u1"
    private val store = GeneratorStore(database.db.generatorDao()) { login }

    @After
    fun tearDown() = database.close()

    @Test
    fun generatorsBelongToTheirLogin() {
        val id = store.create("Tango", "{}", GeneratorRefresh.START)

        login = "s1" to "u2"

        assertTrue(store.all().isEmpty())
        assertTrue(store.live().answer()!!.isEmpty())
        assertNull(store.get(id))
    }

    @Test
    fun generatorsSurviveLogout() {
        store.create("Tango", "{}", GeneratorRefresh.WEEKLY)

        login = null
        assertTrue(store.live().answer()!!.isEmpty())
        assertTrue(store.all().isEmpty())

        login = "s1" to "u1"
        val row = store.live().answer()!!.single()
        assertEquals("Tango", row.name)
        assertEquals("WEEKLY", row.refresh)
        assertEquals("s1", row.serverId)
        assertEquals("u1", row.user)
    }

    @Test
    fun markGeneratedAndWaitingAreStored() {
        val id = store.create("Tango", "{}", GeneratorRefresh.START)

        store.markGenerated(id, 1_234)
        store.setWaiting(id, true)

        assertEquals(1_234L, store.get(id)!!.generatedAt)
        assertTrue(store.get(id)!!.waiting)

        store.setWaiting(id, false)
        assertEquals(false, store.get(id)!!.waiting)
    }

    @Test
    fun aGeneratorIsUpdatedAndDeleted() {
        val id = store.create("Tango", "{}", GeneratorRefresh.START)

        store.update(store.get(id)!!.copy(name = "Milonga"))
        assertEquals("Milonga", store.get(id)!!.name)

        store.delete(id)
        assertNull(store.get(id))
    }

    @Test
    fun signedOutNothingIsCreated() {
        login = null

        assertEquals(0L, store.create("Tango", "{}", GeneratorRefresh.START))
        login = "s1" to "u1"
        assertTrue(store.all().isEmpty())
    }
}
