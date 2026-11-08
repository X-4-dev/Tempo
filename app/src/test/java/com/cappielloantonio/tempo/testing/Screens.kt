package com.cappielloantonio.tempo.testing

import android.content.Context
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.service.DownloaderManager
import com.cappielloantonio.tempo.subsonic.Subsonic
import com.cappielloantonio.tempo.subsonic.SubsonicPreferences
import com.cappielloantonio.tempo.util.DownloadUtil
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`

/**
 * What a Robolectric screen test needs: the app's theme on a context, App and the download tracker
 * standing in (preferences in memory, a Subsonic client for cover and stream addresses, a set of
 * downloaded ids), and a RecyclerView laid out tall enough to bind every row. Close it in
 * {@code @After}.
 */
class Screens : AutoCloseable {
    val context: Context = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.AppTheme)

    val app: MockedStatic<App> = mockStatic(App::class.java)
    val store: FakePreferences = FakePreferences.installOn(app)
    val downloads: MockedStatic<DownloadUtil> = mockStatic(DownloadUtil::class.java)
    /** Stands in for WorkManager: what the app enqueued and cancelled. */
    val work = RecordingWorkOps().install()

    /** Song ids the download tracker reports as downloaded. */
    val downloaded = mutableSetOf<String>()

    init {
        // Lists work out their diffs at once: on their own lane they raced the checks after a layout
        com.cappielloantonio.tempo.ui.adapter.ListDiffers.inPlaceForTesting(true)
        val subsonic = Subsonic(SubsonicPreferences().apply {
            serverUrl = "https://music.example"
            username = "anna"
            setAuthentication("sesame", null, null)
        })
        app.`when`<Subsonic> { App.getSubsonicClientInstance(anyBoolean()) }.thenReturn(subsonic)
        app.`when`<Context> { App.getContext() }.thenReturn(ApplicationProvider.getApplicationContext())

        val tracker = mock(DownloaderManager::class.java)
        `when`(tracker.isDownloaded(anyString())).thenAnswer { it.getArgument<String>(0) in downloaded }
        `when`(tracker.isDownloadedOrPending(anyString())).thenAnswer { it.getArgument<String>(0) in downloaded }
        downloads.`when`<DownloaderManager> { DownloadUtil.getDownloadTracker(any()) }.thenReturn(tracker)
        downloads.`when`<Boolean> { DownloadUtil.isDownloadedIfTracked(any()) }.thenAnswer { it.getArgument<String>(0) in downloaded }
    }

    /** A vertical list showing [adapter], measured and laid out with room for every row. */
    fun list(adapter: RecyclerView.Adapter<*>): RecyclerView = RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context)
        this.adapter = adapter
        layOut()
    }

    /** Lays the list out again, after its adapter changed. */
    fun RecyclerView.layOut() {
        measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(100_000, View.MeasureSpec.EXACTLY))
        layout(0, 0, 1080, 100_000)
    }

    /** The view holder showing row [position], or a failure if it isn't laid out. */
    @Suppress("UNCHECKED_CAST")
    fun <VH : RecyclerView.ViewHolder> RecyclerView.row(position: Int): VH =
        findViewHolderForAdapterPosition(position) as VH? ?: throw AssertionError("row $position isn't laid out (${adapter?.itemCount} items)")

    /** A started, resumed activity with the app's theme, to host dialogs and fragments. */
    fun activity(): org.robolectric.android.controller.ActivityController<ThemedActivity> =
        org.robolectric.Robolectric.buildActivity(ThemedActivity::class.java).setup()

    /** Runs what the main thread has queued: fragment transactions, posted work. */
    fun idle() = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

    override fun close() {
        com.cappielloantonio.tempo.ui.adapter.ListDiffers.inPlaceForTesting(false)
        work.close()
        downloads.close()
        app.close()
    }
}
