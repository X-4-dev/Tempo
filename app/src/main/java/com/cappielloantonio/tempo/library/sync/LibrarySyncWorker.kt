package com.cappielloantonio.tempo.library.sync

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/** The library sync's WorkManager job (filled in by the next commit). */
class LibrarySyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = Result.failure()
}
