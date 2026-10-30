package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.testing.FakeNavidrome
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.Executor

/** "Sync now"'s question to Navidrome: when it last finished a scan. */
class LastScanTest {
    private val fake = FakeNavidrome()
    private val direct = Executor { it.run() }
    private val answers = mutableListOf<String?>()

    @After
    fun tearDown() {
        fake.close()
    }

    private fun ask(lastScan: LastScan = LastScan({ fake.nativeApi() }, direct, direct)) =
        lastScan.ask({ answers += it }, { answers += "failed" })

    @Test
    fun aFinishedScanAnswersItsTime() {
        fake.lastScan = "2026-10-23T13:34:03Z"

        ask()

        assertEquals(listOf("2026-10-23T13:34:03Z"), answers)
    }

    @Test
    fun theLastScanOfAServerStillScanningIsntKnownYet() {
        // Navidrome holds lastScan while it scans: "Sync now" mustn't take it as nothing new and
        // answer "up to date" (emulator check 2026-10-23); the sync then says Navidrome is scanning
        fake.lastScan = "2026-10-23T13:34:03Z"
        fake.scanning = true

        ask()

        assertEquals(listOf<String?>(null), answers)
    }

    @Test
    fun anErrorOrNoLoginAnswersTheFailure() {
        fake.failNext("/rest/getScanStatus", 500)
        ask()
        ask(LastScan({ null }, direct, direct))

        assertEquals(listOf("failed", "failed"), answers)
    }

    @Test
    fun theAnswerComesOnTheMainExecutor() {
        val posted = mutableListOf<Runnable>()

        ask(LastScan({ fake.nativeApi() }, direct, Executor { posted += it }))
        assertEquals(emptyList<String?>(), answers)
        posted.forEach(Runnable::run)

        assertEquals(listOf(fake.lastScan), answers)
    }
}
