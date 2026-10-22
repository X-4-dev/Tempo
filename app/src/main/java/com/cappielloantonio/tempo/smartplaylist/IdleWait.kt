package com.cappielloantonio.tempo.smartplaylist

/**
 * Runs work once the app has settled: after [gapMs], then as soon as [busy] says no, checking every
 * [checkMs]; after [maxWaitMs] in all it runs anyway. Start-up's regenerations each wait here, so
 * they don't compete for the disk with the pages' own reads on a cold phone (FOLLOWUPS 1.13, 5).
 */
class IdleWait(
    private val post: (Long, Runnable) -> Unit,
    private val busy: () -> Boolean,
    private val gapMs: Long = 2_000,
    private val checkMs: Long = 500,
    private val maxWaitMs: Long = 30_000,
) {
    fun then(work: Runnable) = post(gapMs) { check(work, gapMs) }

    private fun check(work: Runnable, waitedMs: Long) {
        if (waitedMs < maxWaitMs && busy()) post(checkMs) { check(work, waitedMs + checkMs) } else work.run()
    }
}
