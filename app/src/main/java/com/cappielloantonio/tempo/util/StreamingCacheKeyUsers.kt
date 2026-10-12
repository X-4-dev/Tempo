package com.cappielloantonio.tempo.util

/**
 * Who is reading or writing each streaming cache key right now: the player's data sources and the
 * queue pre-cache (QueuePreloader) share keys. Both drop a cached part of unknown length when they
 * finish with it (it can't be resumed), and without this one could delete the part the other was
 * still writing. Only the last user to let go of a key may clean it up.
 */
object StreamingCacheKeyUsers {
    private val users = HashMap<String, Int>()

    /** Registers a user of [key]; returns true when it is the only one. */
    @Synchronized
    fun acquire(key: String): Boolean {
        val count = (users[key] ?: 0) + 1
        users[key] = count
        return count == 1
    }

    /** Lets go of [key]; returns true when no one else is using it, so it may be cleaned up. */
    @Synchronized
    fun release(key: String): Boolean {
        val count = (users[key] ?: return true) - 1
        if (count <= 0) {
            users.remove(key)
            return true
        }
        users[key] = count
        return false
    }
}
