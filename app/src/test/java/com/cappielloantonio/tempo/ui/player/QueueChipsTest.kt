package com.cappielloantonio.tempo.ui.player

import com.cappielloantonio.tempo.model.QueueInfo
import com.cappielloantonio.tempo.model.QueueSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueChipsTest {
    private fun summary(id: String, songs: Int, pinned: Boolean = false, name: String = id) = QueueSummary().apply {
        info = QueueInfo(id).apply { this.name = name; this.pinned = pinned }
        songCount = songs
    }

    private val label: (String, Int) -> String = { n, c -> "$n · $c" }

    @Test
    fun chipsKeepTheListsOrderAndCheckTheCurrentQueue() {
        val chips = QueueChips.chips(listOf(summary("A", 2, pinned = true), summary("B", 3), summary("C", 1)), "B", label)

        assertEquals(listOf("A · 2", "B · 3", "C · 1"), chips.map { it.label })
        assertEquals(listOf(false, true, false), chips.map { it.checked })
        assertEquals(listOf(true, false, false), chips.map { it.pinned })
        assertEquals(listOf("A", "B", "C"), chips.map { it.id })
    }

    @Test
    fun noCurrentQueueChecksNothing() {
        val chips = QueueChips.chips(listOf(summary("A", 2), summary("B", 3)), null, label)

        assertTrue(chips.none { it.checked })
    }

    @Test
    fun noQueuesHidesTheRow() {
        assertFalse(QueueChips.showRow(emptyList()))
        assertTrue(QueueChips.showRow(listOf(summary("A", 1))))
    }

    @Test
    fun generatorChipsAreMarked() {
        val generator = summary("G", 5).apply { info.sourceType = "GENERATOR"; info.sourceId = "7" }

        val chips = QueueChips.chips(listOf(generator, summary("A", 2)), null, label)

        assertEquals(listOf(true, false), chips.map { it.generator })
    }
}
