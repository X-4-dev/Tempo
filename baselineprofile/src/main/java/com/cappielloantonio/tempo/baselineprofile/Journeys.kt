package com.cappielloantonio.tempo.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

/** The app's id (app/build.gradle, the degoogled flavor). */
const val PACKAGE = "com.x_4.tempo.degoogled"

private const val WAIT_MS = 10_000L
private const val BACK_MS = 2_000L

/**
 * What a user does first, for the profile to cover: Search with a word, Home scrolled, Library,
 * Downloads. On a device that is logged in with a synced library (the dev box's emulator); logged
 * out, the login page is all there is, and the journey stops there. Logged in, a page that can't be
 * reached fails the run: skipping it left a profile of Home alone, and a build that passed.
 */
fun MacrobenchmarkScope.firstMinutes() {
    if (!device.wait(Until.hasObject(By.res(PACKAGE, "homeFragment")), WAIT_MS)) {
        if (device.hasObject(By.res(PACKAGE, "login_navidrome_only_text_view"))) return
        error("Neither Home nor the login page on screen")
    }
    device.waitForIdle()

    // First, while the box is on screen: scrolling Home takes it away
    onScreen("toolbar_search_bar").click()
    onScreen("search_input").text = "love"
    device.waitForIdle()
    // One Back when the keyboard is closed already; a second then would leave the app, so what
    // decides is Search going, not how soon Home has drawn
    device.pressBack()
    if (!device.wait(Until.gone(By.res(PACKAGE, "search_input")), BACK_MS)) device.pressBack()
    onScreen("toolbar_search_bar")

    scrollDown()

    onScreen("libraryFragment").click()
    onScreen("fragment_library_nested_scroll_view")
    device.waitForIdle()
    scrollDown()

    onScreen("downloadFragment").click()
    device.waitForIdle()
}

private fun MacrobenchmarkScope.onScreen(id: String) =
    device.wait(Until.findObject(By.res(PACKAGE, id)), WAIT_MS) ?: error("Not on screen: $id")

// Mid-screen swipes: a fling on the page's list starts at its bottom edge, which is the mini
// player when a queue is loaded, and that opens the player over every tab
private fun MacrobenchmarkScope.scrollDown() {
    val x = device.displayWidth / 2
    val high = device.displayHeight / 4
    val low = device.displayHeight * 3 / 5
    repeat(3) {
        device.swipe(x, low, x, high, 10)
        device.waitForIdle()
    }
    device.swipe(x, high, x, low, 10)
    device.waitForIdle()
}
