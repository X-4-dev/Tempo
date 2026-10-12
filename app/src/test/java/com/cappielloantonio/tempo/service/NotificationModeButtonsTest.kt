package com.cappielloantonio.tempo.service

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationModeButtonsTest {

    @Test
    fun repeatCyclesOffOneAllOff() {
        assertEquals(Player.REPEAT_MODE_ONE, NotificationModeButtons.nextRepeatMode(Player.REPEAT_MODE_OFF))
        assertEquals(Player.REPEAT_MODE_ALL, NotificationModeButtons.nextRepeatMode(Player.REPEAT_MODE_ONE))
        assertEquals(Player.REPEAT_MODE_OFF, NotificationModeButtons.nextRepeatMode(Player.REPEAT_MODE_ALL))
    }
}
