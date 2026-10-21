package com.cappielloantonio.tempo.testing

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline

/**
 * A timeline of [count] windows, one period each, built by hand (Media3's FakeTimeline is in a test
 * library the owner hasn't approved). With [shuffled], the shuffle-aware walk follows that order.
 */
open class TestTimeline(private val count: Int, private val shuffled: IntArray? = null) : Timeline() {
    override fun getWindowCount() = count

    override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window =
        window.set(windowIndex, null, null, C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET,
            true, false, null, 0, C.TIME_UNSET, windowIndex, windowIndex, 0)

    override fun getPeriodCount() = count

    override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period =
        period.set(periodIndex, periodIndex, periodIndex, C.TIME_UNSET, 0)

    override fun getIndexOfPeriod(uid: Any) = (uid as? Int)?.takeIf { it in 0 until count } ?: C.INDEX_UNSET

    override fun getUidOfPeriod(periodIndex: Int): Any = periodIndex

    override fun getFirstWindowIndex(shuffleModeEnabled: Boolean): Int {
        if (isEmpty) return C.INDEX_UNSET
        return if (shuffleModeEnabled && shuffled != null) shuffled.first() else 0
    }

    override fun getLastWindowIndex(shuffleModeEnabled: Boolean): Int {
        if (isEmpty) return C.INDEX_UNSET
        return if (shuffleModeEnabled && shuffled != null) shuffled.last() else count - 1
    }

    override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int {
        if (!shuffleModeEnabled || shuffled == null) return super.getNextWindowIndex(windowIndex, repeatMode, false)
        if (repeatMode == Player.REPEAT_MODE_ONE) return windowIndex
        val at = shuffled.indexOf(windowIndex)
        return when {
            at + 1 < shuffled.size -> shuffled[at + 1]
            repeatMode == Player.REPEAT_MODE_ALL -> shuffled.first()
            else -> C.INDEX_UNSET
        }
    }

    override fun getPreviousWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int {
        if (!shuffleModeEnabled || shuffled == null) return super.getPreviousWindowIndex(windowIndex, repeatMode, false)
        if (repeatMode == Player.REPEAT_MODE_ONE) return windowIndex
        val at = shuffled.indexOf(windowIndex)
        return when {
            at > 0 -> shuffled[at - 1]
            repeatMode == Player.REPEAT_MODE_ALL -> shuffled.last()
            else -> C.INDEX_UNSET
        }
    }
}
