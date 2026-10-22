package com.cappielloantonio.tempo.library

import android.os.Handler
import android.os.Looper
import com.cappielloantonio.tempo.library.sync.SyncScheduler
import com.cappielloantonio.tempo.smartplaylist.GeneratorRunner
import com.cappielloantonio.tempo.smartplaylist.IdleWait
import com.cappielloantonio.tempo.smartplaylist.usesListening
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.NetworkUtil
import com.cappielloantonio.tempo.viewmodel.LibraryRearrangementViewModel

/**
 * The work a start leaves for after it has settled, instead of fixed delays (FOLLOWUPS 1.13): once
 * the first screen has drawn and nothing loads (no local-library read, no API request or cover),
 * the listening check is queued, the generators due at start-up that don't read listening data
 * regenerate, and those that do regenerate once the check has finished, so none is a start behind.
 * Offline they don't wait for a check that can't run. Before the first sync there's nothing to
 * check yet: the check waits for it, and the generators wait for the library themselves.
 */
class StartUpWork(
    private val whenSettled: (Runnable) -> Unit,
    private val librarySetUp: () -> Boolean,
    private val whenSetUpLater: (Runnable) -> Unit,
    private val generatorsShown: () -> Boolean,
    private val online: () -> Boolean,
    /** Queues the listening check; answers its request id. */
    private val enqueueCheck: () -> Any?,
    private val whenCheckDone: (Any?, Runnable) -> Unit,
    /** Start-up's regeneration of the generators that read listening data, or of the others. */
    private val regenerate: (listening: Boolean) -> Unit,
) {
    /** Call once per start, after the first frame. */
    fun afterStartUp() = whenSettled(Runnable { settled() })

    private fun settled() {
        val shown = generatorsShown()
        if (!librarySetUp()) {
            if (shown) {
                regenerate(false)
                regenerate(true)
            }
            whenSetUpLater(Runnable { enqueueCheck() })
            return
        }
        val check = enqueueCheck()
        if (!shown) return
        regenerate(false)
        if (online()) whenCheckDone(check, Runnable { regenerate(true) }) else regenerate(true)
    }

    companion object {
        private const val CHECK_CAP_MS = 60_000L

        private val mainThread = Handler(Looper.getMainLooper())

        @JvmStatic
        fun get(): StartUpWork = StartUpWork(
            whenSettled = IdleWait(
                post = { delayMs, task -> mainThread.postDelayed(task, delayMs) },
                busy = { LocalLibrary.get().busy() || SubsonicHttpClient.busy() },
            )::then,
            librarySetUp = { LocalLibrary.get().isSetUp() },
            whenSetUpLater = { then -> whenSetUp(then) },
            generatorsShown = { LibraryRearrangementViewModel.isShown(Constants.LIBRARY_SECTOR_SMART_PLAYLISTS) },
            online = { !NetworkUtil.isOffline() },
            enqueueCheck = { SyncScheduler.enqueueListeningCheck(null) },
            whenCheckDone = { id, then ->
                val infos = SyncScheduler.observeListeningCheck()
                if (infos == null) then.run()
                else WorkFinished.watch(infos, id as? java.util.UUID, CHECK_CAP_MS, { delayMs, task -> mainThread.postDelayed(task, delayMs) }, then)
            },
            regenerate = { listening -> GeneratorRunner.get().later { it.startUp { form -> form.usesListening() == listening } } },
        )

        /** Runs [then] once the library's first sync has finished (one that finishes while the app is open counts). */
        private fun whenSetUp(then: Runnable) {
            val setUp = LocalLibrary.get().setUp()
            setUp.observeForever(object : androidx.lifecycle.Observer<Boolean?> {
                override fun onChanged(value: Boolean?) {
                    if (value != true) return
                    setUp.removeObserver(this)
                    then.run()
                }
            })
        }
    }
}
