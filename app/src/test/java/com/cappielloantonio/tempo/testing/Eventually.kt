package com.cappielloantonio.tempo.testing

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport

/**
 * Waits for [condition] to hold, checking every millisecond, and fails with [message] if it hasn't
 * after [timeoutMillis]. For state another thread reaches (a call waiting in a lane, a request
 * received): the test goes on as soon as it holds, rather than sleeping a fixed time that is either
 * too long (a slow suite) or too short on a loaded machine (a flaky one).
 *
 * Never use it to show that something did *not* happen: wait for the state that proves it can't
 * have yet (the call is parked, the gate is held), then assert.
 */
fun eventually(message: String, timeoutMillis: Long = 5_000, condition: () -> Boolean) {
    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
    while (!condition()) {
        if (System.nanoTime() > deadline) throw AssertionError("$message (not within $timeoutMillis ms)")
        LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1))
    }
}
