package com.cappielloantonio.tempo

import org.junit.Assert.assertThrows
import org.junit.Test

class AppTest {
    // A new App() that was never attached only moved the crash to the first preference read (v1 review UTIL-8)
    @Test
    fun askingForTheAppBeforeItHasStartedFailsAtOnce() {
        assertThrows(IllegalStateException::class.java) { App.getInstance() }
    }
}
