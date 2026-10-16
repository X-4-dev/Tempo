package com.cappielloantonio.tempo.library

/** A handle on queued work: once cancelled, it never answers. */
fun interface Cancellable {
    fun cancel()
}
