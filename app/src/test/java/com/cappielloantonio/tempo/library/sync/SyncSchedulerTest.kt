package com.cappielloantonio.tempo.library.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.RecordingWorkOps
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic

/** What a sync waits for (the "Sync on" setting), and how it is enqueued: one per server and user. */
@RunWith(AndroidJUnit4::class)
class SyncSchedulerTest {
    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private lateinit var work: RecordingWorkOps
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        app.`when`<Context> { App.getContext() }.thenReturn(context)
        store.edit().putString("server_id", "srv-1").putString("user", "anna").apply()
        work = RecordingWorkOps().install()
    }

    @After
    fun tearDown() {
        work.close()
        app.close()
    }

    // ---- Constraints ---------------------------------------------------------------------------

    @Test
    fun wifiAndChargingIsTheDefault() {
        for (setting in listOf(null, "wifi_charging", "something else")) {
            val constraints = SyncConstraints.forSetting(setting)
            assertEquals(NetworkType.UNMETERED, constraints.requiredNetworkType)
            assertTrue(constraints.requiresCharging())
        }
    }

    @Test
    fun wifiOnlyNeedsNoCharging() {
        val constraints = SyncConstraints.forSetting("wifi")

        assertEquals(NetworkType.UNMETERED, constraints.requiredNetworkType)
        assertFalse(constraints.requiresCharging())
    }

    @Test
    fun anyNetworkNeedsAConnection() {
        val constraints = SyncConstraints.forSetting("any")

        assertEquals(NetworkType.CONNECTED, constraints.requiredNetworkType)
        assertFalse(constraints.requiresCharging())
    }

    @Test
    fun syncNowAnywayNeedsOnlyAConnection() {
        val constraints = SyncConstraints.anyway()

        assertEquals(NetworkType.CONNECTED, constraints.requiredNetworkType)
        assertFalse(constraints.requiresCharging())
    }

    @Test
    fun theWaitIsNamedForTheSetting() {
        assertEquals(R.string.library_waiting_wifi_charging, SyncConstraints.waitingFor(null))
        assertEquals(R.string.library_waiting_wifi_charging, SyncConstraints.waitingFor("wifi_charging"))
        assertEquals(R.string.library_waiting_wifi, SyncConstraints.waitingFor("wifi"))
        assertNull(SyncConstraints.waitingFor("any"))
        assertEquals("Waiting for Wi-Fi and charging", context.getString(R.string.library_waiting_wifi_charging))
        assertEquals("Waiting for Wi-Fi", context.getString(R.string.library_waiting_wifi))
    }

    // ---- Requests ------------------------------------------------------------------------------

    @Test
    fun theRequestCarriesTheServerUserAndKind() {
        val request = SyncScheduler.buildRequest("full", true, false, "srv-1", "anna", "wifi")

        val input = request.workSpec.input
        assertEquals("srv-1", input.getString("server_id"))
        assertEquals("anna", input.getString("user"))
        assertEquals("full", input.getString("kind"))
        assertTrue(input.getBoolean("resume", false))
        assertEquals(NetworkType.UNMETERED, request.workSpec.constraints.requiredNetworkType)
        assertFalse(request.workSpec.constraints.requiresCharging())
        assertEquals(BackoffPolicy.EXPONENTIAL, request.workSpec.backoffPolicy)
        assertEquals(30_000L, request.workSpec.backoffDelayDuration)
        assertEquals(LibrarySyncWorker::class.java.name, request.workSpec.workerClassName)
    }

    @Test
    fun theUniqueNameIsPerServerAndUser() {
        assertEquals("library-sync-srv-1-anna", SyncScheduler.uniqueName("srv-1", "anna"))
        assertEquals("library-sync-srv-1-bob", SyncScheduler.uniqueName("srv-1", "bob"))
    }

    @Test
    fun syncNowKeepsASyncAlreadyQueued() {
        SyncScheduler.enqueue(context, "full", false, false)
        SyncScheduler.enqueue(context, "full", false, false)

        assertEquals(listOf("library-sync-srv-1-anna", "library-sync-srv-1-anna"), work.enqueued.map { it.name })
        assertEquals(listOf(ExistingWorkPolicy.KEEP, ExistingWorkPolicy.KEEP), work.enqueued.map { it.policy })
        // Under the default setting
        assertTrue(work.enqueued[0].request.workSpec.constraints.requiresCharging())
    }

    @Test
    fun syncNowAnywayReplacesTheWaitingSync() {
        SyncScheduler.enqueue(context, "quick", false, true)

        val sent = work.enqueued.single()
        assertEquals(ExistingWorkPolicy.REPLACE, sent.policy)
        assertEquals(NetworkType.CONNECTED, sent.request.workSpec.constraints.requiredNetworkType)
        assertFalse(sent.request.workSpec.constraints.requiresCharging())
        assertEquals("quick", sent.request.workSpec.input.getString("kind"))
    }

    @Test
    fun whatWasEnqueuedIsRememberedForSyncNowAnyway() {
        store.edit().putString("library_sync_network", "wifi").apply()

        SyncScheduler.enqueue(context, "quick", true, false)

        assertEquals("wifi", store.getString("library_sync_waiting_setting", null))
        assertEquals("quick", store.getString("library_sync_waiting_kind", null))
        assertTrue(store.getBoolean("library_sync_waiting_resume", false))

        SyncScheduler.enqueue(context, "quick", true, true)
        assertEquals("any", store.getString("library_sync_waiting_setting", null))
    }

    @Test
    fun syncNowAnywayKeepsTheWaitingKind() {
        SyncScheduler.enqueue(context, "quick", true, false)

        SyncScheduler.enqueueAnyway(context)

        val anyway = work.enqueued.last()
        assertEquals(ExistingWorkPolicy.REPLACE, anyway.policy)
        assertEquals("quick", anyway.request.workSpec.input.getString("kind"))
        assertTrue(anyway.request.workSpec.input.getBoolean("resume", false))
        assertEquals(NetworkType.CONNECTED, anyway.request.workSpec.constraints.requiredNetworkType)
    }

    @Test
    fun withoutALoginNothingIsEnqueued() {
        store.edit().remove("server_id").apply()

        SyncScheduler.enqueue(context, "full", false, false)

        assertTrue(work.enqueued.isEmpty())
    }

    @Test
    fun cancellingCancelsThatServerAndUsersSync() {
        SyncScheduler.cancel(context, "srv-1", "anna")

        assertEquals(listOf("library-sync-srv-1-anna"), work.cancelled)
    }

    @Test
    fun theListeningCheckIsQueuedOncePerLogin() {
        val id = SyncScheduler.enqueueListeningCheck(context)
        SyncScheduler.enqueueListeningCheck(context)

        assertEquals(listOf("listening-check-srv-1-anna", "listening-check-srv-1-anna"), work.enqueued.map { it.name })
        assertEquals(listOf(ExistingWorkPolicy.KEEP, ExistingWorkPolicy.KEEP), work.enqueued.map { it.policy })
        val request = work.enqueued[0].request
        // No delay: StartUpWork queues it once start-up has settled
        assertEquals(0L, request.workSpec.initialDelay)
        assertEquals(request.id, id)
        assertEquals("srv-1", request.workSpec.input.getString("server_id"))
        assertEquals("anna", request.workSpec.input.getString("user"))
        assertEquals(NetworkType.CONNECTED, request.workSpec.constraints.requiredNetworkType)
    }
}
