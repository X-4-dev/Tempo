package com.cappielloantonio.tempo.glide

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bumptech.glide.Priority
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoverPriorityTest {
    private lateinit var server: FakeSubsonic

    private class Holder(view: View) : RecyclerView.ViewHolder(view)

    private class Covers : RecyclerView.Adapter<Holder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(View(parent.context))
        override fun onBindViewHolder(holder: Holder, position: Int) {}
        override fun getItemCount() = 1
    }

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun boundIn(adapter: Covers): Holder {
        val holder = adapter.createViewHolder(FrameLayout(ApplicationProvider.getApplicationContext()), 0)
        adapter.bindViewHolder(holder, 0)
        return holder
    }

    @Test
    fun aCoverInAFirstScreenListIsAskedForFirst() {
        val adapter = Covers()
        CoverPriority.set(adapter, Priority.HIGH)

        val request = CustomGlideRequest.Builder.from(boundIn(adapter), "al-1", CustomGlideRequest.ResourceType.Album).build()

        assertEquals(Priority.HIGH, request.priority)
    }

    @Test
    fun aCoverInAnyOtherListHasTheUsualPriority() {
        val request = CustomGlideRequest.Builder.from(boundIn(Covers()), "al-1", CustomGlideRequest.ResourceType.Album).build()

        assertEquals(Priority.NORMAL, request.priority)
    }
}
