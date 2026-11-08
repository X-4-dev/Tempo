package com.cappielloantonio.tempo.testing

import android.content.Context
import android.os.Bundle
import android.os.Looper
import androidx.fragment.app.Fragment
import androidx.media3.session.MediaBrowser
import androidx.navigation.fragment.NavHostFragment
import androidx.test.core.app.ApplicationProvider
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.service.DownloaderManager
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.ui.activity.MainActivity
import com.cappielloantonio.tempo.util.DownloadUtil
import com.cappielloantonio.tempo.util.NavigationUtil
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/**
 * The app's real MainActivity under Robolectric, with what can't run on the JVM standing in at the
 * edge: the server ([server], every request a [FakeCall] the test answers), the player
 * ([MediaManager] mocked, its browser never connecting, so queue commands can be verified), the
 * database (in memory), downloads (a set of ids) and the startup prompts (battery optimisation,
 * the update check, the unreachable-server dialog) switched off. Navigation, fragments, view
 * models and repositories are the app's own. Use with InstantTaskExecutorRule; close in @After.
 */
class MainScreen : AutoCloseable {
    val app: MockedStatic<App> = mockStatic(App::class.java)
    val store: FakePreferences = FakePreferences.installOn(app)
    val server = FakeSubsonic(app)
    val database = InMemoryDatabase()
    val media: MockedStatic<MediaManager> = mockStatic(MediaManager::class.java)
    private val downloads: MockedStatic<DownloadUtil> = mockStatic(DownloadUtil::class.java)
    /** Stands in for WorkManager: what the app enqueued and cancelled. */
    val work = RecordingWorkOps().install()

    /** Song ids the download tracker reports as downloaded. */
    val downloaded = mutableSetOf<String>()
    /** Song ids whose download is on its way (queued, stopped): not downloaded, but the tracker has them. */
    val pending = mutableSetOf<String>()

    /** The download tracker the app is handed (a mock): what it was asked to download or remove. */
    val tracker: DownloaderManager = mock(DownloaderManager::class.java)

    private var controller: ActivityController<MainActivity>? = null
    val activity: MainActivity get() = controller!!.get()

    /** The activity's lifecycle and intents, driven by hand. */
    fun controller(): ActivityController<MainActivity> = controller!!

    init {
        freshProcess()
        // Lists work out their diffs at once: on their own lane they raced the checks after idle()
        com.cappielloantonio.tempo.ui.adapter.ListDiffers.inPlaceForTesting(true)
        // Smart playlists: none, and no request to the made-up server; a test installs a FakeNavidrome-backed one
        val direct = java.util.concurrent.Executor { it.run() }
        com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository.install(
            com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository({ null }, direct, direct, { 0L })
        )
        // Navidrome's last scan: not asked (it stays unknown); a test installs a FakeNavidrome-backed one
        com.cappielloantonio.tempo.repository.LastScan.install(com.cappielloantonio.tempo.repository.LastScan({ null }, {}, direct))
        val context: Context = ApplicationProvider.getApplicationContext()
        app.`when`<Context> { App.getContext() }.thenReturn(context)

        media.`when`<ListenableFuture<MediaBrowser>> { MediaManager.connectBrowser(any()) }.thenAnswer { SettableFuture.create<MediaBrowser>() }

        `when`(tracker.isDownloaded(anyString())).thenAnswer { it.getArgument<String>(0) in downloaded }
        `when`(tracker.isDownloadedOrPending(anyString())).thenAnswer { it.getArgument<String>(0).let { id -> id in downloaded || id in pending } }
        `when`(tracker.isAnyDownloaded(any())).thenAnswer { it.getArgument<Collection<String>>(0).any { id -> id in downloaded } }
        downloads.`when`<DownloaderManager> { DownloadUtil.getDownloadTracker(any()) }.thenReturn(tracker)
        downloads.`when`<Boolean> { DownloadUtil.isDownloadedIfTracked(any()) }.thenAnswer { it.getArgument<String>(0) in downloaded }

        // No prompts at start: battery optimisation, the update check, the unreachable server
        val now = System.currentTimeMillis()
        store.edit()
            .putBoolean("battery_optimization", false)
            .putLong("next_update_check", now)
            .putLong("server_unreachable", now)
            .apply()
    }

    /**
     * Signs in as the `test` user of a server, as a finished login leaves the preferences. With
     * [setUp] (the default) its local library has finished a Full Scan, so Home opens; without, the
     * library state is unknown until a test installs one (the library setup page, plan deviation 21).
     */
    fun signedIn(setUp: Boolean = true): MainScreen = apply {
        if (setUp) TestLibrary.pretendSetUp()
        store.edit()
            .putString("server_id", "srv-1")
            .putString("server", "https://music.example")
            .putString("user", "test")
            .putString("password", "test")
            .apply()
    }

    /** A current play queue "Q" holding [titles] (ids s1, s2, …), as playing something leaves it. */
    fun queued(vararg titles: String): MainScreen = apply {
        database.db.queueListDao().insert(com.cappielloantonio.tempo.model.QueueInfo("Q").apply { name = "Queue"; sourceType = "MANUAL" })
        database.db.queueDao().replaceAll("Q", titles.mapIndexed { i, title ->
            com.cappielloantonio.tempo.model.Queue("s${i + 1}").apply { trackOrder = i; this.title = title }
        })
        store.edit().putString("current_queue_id", "Q").apply()
    }

    /** Starts MainActivity (created, started, resumed, visible) and runs what it queued. */
    fun launch(): MainScreen = apply {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        idle()
    }

    fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Runs what is queued over the next [millis], delayed posts included (the app's 100 ms bottom-sheet checks). */
    fun idleFor(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(millis))
        settleDatabase()
    }

    /**
     * Lets the database thread finish what the main thread asked of it, and delivers its answers
     * (reads that answer on the main thread: DatabaseWorker.read with a callback, code health DATA-2).
     */
    fun settleDatabase() {
        repeat(3) {
            com.cappielloantonio.tempo.database.DatabaseWorker.read({ null }, null)
            com.cappielloantonio.tempo.database.DatabaseWorker.queue().read({ null }, null)
            idle()
        }
    }

    /** Recreates MainActivity with its saved state, as a rotation does. */
    fun recreate(): MainScreen = apply {
        controller!!.recreate()
        idle()
    }

    /** The page the navigation shows now. */
    val page: Fragment get() = navHost().childFragmentManager.primaryNavigationFragment!!

    val destination: Int get() = activity.navController.currentDestination!!.id

    /** Opens [destination] as the app would from a tap. */
    fun open(destination: Int, args: Bundle? = null) {
        NavigationUtil.navigate(activity.navController, destination, args)
        idle()
    }

    @Suppress("UNCHECKED_CAST")
    fun <F : Fragment> page(): F = page as F

    private fun navHost(): NavHostFragment = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment

    private fun freshProcess() = FreshProcess.reset()

    override fun close() {
        controller?.let { runCatching { it.pause().stop().destroy() } }
        com.cappielloantonio.tempo.ui.adapter.ListDiffers.inPlaceForTesting(false)
        // And leaves none behind: a starred request the page asked for would reach the next test
        freshProcess()
        work.close()
        downloads.close()
        media.close()
        database.close()
        server.close()
        app.close()
    }
}
