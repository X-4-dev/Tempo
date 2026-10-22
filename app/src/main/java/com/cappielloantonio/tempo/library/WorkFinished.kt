package com.cappielloantonio.tempo.library

import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.work.WorkInfo
import java.util.UUID

/** Waits for a unique job to finish (read on the main thread). */
object WorkFinished {
    /**
     * Runs [then] once, on the main thread: when request [id] has finished, or the job that kept the
     * unique name instead of it (KEEP) has, or after [capMs] at the latest. A finished job seen before
     * any running one may be an older one, answered before the request was written: it doesn't count.
     */
    @JvmStatic
    fun watch(infos: LiveData<List<WorkInfo>>, id: UUID?, capMs: Long, postDelayed: (Long, Runnable) -> Unit, then: Runnable) {
        var done = false
        var seenUnfinished = false
        lateinit var observer: Observer<List<WorkInfo>>
        fun finish() {
            if (done) return
            done = true
            infos.removeObserver(observer)
            then.run()
        }
        observer = Observer { list ->
            if (list.isNullOrEmpty()) return@Observer
            if (list.any { !it.state.isFinished }) {
                seenUnfinished = true
            } else if (seenUnfinished || list.any { it.id == id }) {
                finish()
            }
        }
        infos.observeForever(observer)
        postDelayed(capMs, Runnable { finish() })
    }
}
