package com.cappielloantonio.tempo.testing

import android.app.Application
import org.mockito.Mockito
import org.robolectric.TestLifecycleApplication
import java.lang.reflect.Method

/**
 * The plain Application every Robolectric test starts (robolectric.properties), which lets go of
 * the test's mocks when it ends.
 *
 * Mockito's inline mock maker (Mockito 5's default) keeps every mock, and every call recorded on it
 * with its arguments, until clearInlineMocks: a mock given an activity or a context kept that test's
 * activities, Application and themes, and Robolectric's theme registry with them, for the rest of
 * the test JVM. In a heap dump 7 minutes in (2026-11-08, Eclipse MAT), Mockito's MockMethodDispatcher
 * held 142 MainActivity and 616 Application instances from earlier tests, and the themes they kept
 * took 1 GB of the 1.7 GB live; the live heap grew with every screen test until near the 4 GB cap.
 * See handoff/TESTING.md, "Memory".
 */
class TestApplication : Application(), TestLifecycleApplication {
    // App.getContext() outside a mocked App (a library closing in a test's tearDown): App itself never starts here
    override fun onCreate() {
        super.onCreate()
        com.cappielloantonio.tempo.App::class.java.getDeclaredField("context").apply { isAccessible = true }.set(null, this)
    }

    override fun beforeTest(method: Method) {}

    override fun prepareTest(test: Any) {}

    // After the test's @After methods (its static mocks are closed by then)
    override fun afterTest(method: Method) {
        Mockito.framework().clearInlineMocks()
    }
}
