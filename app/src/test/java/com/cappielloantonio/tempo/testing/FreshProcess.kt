package com.cappielloantonio.tempo.testing

/**
 * The app's process-wide state starts empty, as in a new process: one test's unanswered starred
 * request (StarredLoader keeps it) or stars (FavoriteRegistry) would otherwise reach the next.
 */
object FreshProcess {
    @JvmStatic
    fun reset() {
        resetStarred()
        TestLibrary.reset()
        // The repositories, built again for the next test (VM-1)
        com.cappielloantonio.tempo.AppContainer.install(null)
        com.cappielloantonio.tempo.repository.DownloadIndex.resetForTesting()
        com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository.install(null)
        com.cappielloantonio.tempo.repository.LastScan.install(null)
        com.cappielloantonio.tempo.util.TailscaleStatus.reset()
        com.cappielloantonio.tempo.service.TailscaleOffNotice.reset()
        com.cappielloantonio.tempo.repository.QueueRepository::class.java.getDeclaredField("currentQueueId").apply { isAccessible = true }.set(null, null)
    }

    /**
     * The starred state alone (StarredLoader, LocalStarred, FavoriteRegistry), for plain JVM tests:
     * they share one StarredLoader, apart from the Robolectric tests' sandbox, and a getStarred2
     * left waiting is sent through the real App by the next class's invalidate().
     */
    @JvmStatic
    fun resetStarred() {
        com.cappielloantonio.tempo.repository.StarredLoader.getInstance().reset()
        com.cappielloantonio.tempo.util.FavoriteRegistry.clear()
        com.cappielloantonio.tempo.library.read.LocalStarred.clear()
    }
}
