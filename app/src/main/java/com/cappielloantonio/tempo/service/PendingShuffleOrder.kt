package com.cappielloantonio.tempo.service

/**
 * A stored shuffle order waiting for its songs. The app sends it as a custom command right after
 * setting the songs, but custom commands and player commands from a controller aren't ordered, so
 * the service holds it until the player holds exactly those songs, or for at most [timeoutMs].
 * A newer order replaces an older one.
 */
class PendingShuffleOrder(private val timeoutMs: Long = PlayNextOrder.REQUEST_TIMEOUT_MS) {
    private var mediaIds: List<String>? = null
    private var order: IntArray? = null
    private var receivedAt = 0L

    fun offer(mediaIds: List<String>, order: IntArray, nowMs: Long) {
        this.mediaIds = mediaIds.toList()
        this.order = order.copyOf()
        receivedAt = nowMs
    }

    fun hasPending(): Boolean = mediaIds != null

    /** The order, once [playerIds] are its songs; null while it waits, or when it expired or doesn't fit. */
    fun take(playerIds: List<String>, nowMs: Long): IntArray? {
        val ids = mediaIds ?: return null
        if (nowMs - receivedAt > timeoutMs) {
            clear()
            return null
        }
        if (playerIds != ids) return null
        val taken = order
        clear()
        return taken?.takeIf { ShuffleOrders.isValid(it, ids.size) }
    }

    private fun clear() {
        mediaIds = null
        order = null
    }
}
