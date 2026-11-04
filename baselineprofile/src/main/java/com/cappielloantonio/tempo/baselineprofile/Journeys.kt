package com.cappielloantonio.tempo.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until

/** The app's id (app/build.gradle, the degoogled flavor). */
const val PACKAGE = "com.x_4.tempo.degoogled"

private const val WAIT_MS = 10_000L

/**
 * What a user does first, for the profile to cover: Home scrolled, Library, Downloads, Search with a word.
 * On a device that is logged in with a synced library (the dev box's emulator); logged out, the
 * login page is all there is, and the journey stops there.
 */
fun MacrobenchmarkScope.firstMinutes() {
    device.wait(Until.findObject(By.res(PACKAGE, "homeFragment")), WAIT_MS) ?: return
    device.waitForIdle()

    scrollDown("home_music_container")

    device.findObject(By.res(PACKAGE, "libraryFragment"))?.click()
    device.waitForIdle()
    scrollDown("fragment_library_nested_scroll_view")

    device.findObject(By.res(PACKAGE, "downloadFragment"))?.click()
    device.waitForIdle()

    // Found again: the node found at the start can be stale after two page changes
    device.findObject(By.res(PACKAGE, "homeFragment"))?.click()
    device.waitForIdle()
    device.findObject(By.res(PACKAGE, "search_bar"))?.click()
    device.wait(Until.findObject(By.res(PACKAGE, "search_input")), WAIT_MS)?.text = "love"
    device.waitForIdle()
    device.pressBack()
    device.pressBack()
}

// Flings the first scrolling view on screen (the page's list), down then back up
private fun MacrobenchmarkScope.scrollDown(hint: String) {
    val list = device.findObject(By.res(PACKAGE, hint)) ?: device.findObject(By.scrollable(true)) ?: return
    repeat(3) {
        list.fling(Direction.DOWN)
        device.waitForIdle()
    }
    list.fling(Direction.UP)
    device.waitForIdle()
}
