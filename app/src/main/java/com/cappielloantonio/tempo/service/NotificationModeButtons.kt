package com.cappielloantonio.tempo.service

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import com.cappielloantonio.tempo.R
import com.google.common.collect.ImmutableList

/**
 * The media notification's shuffle and repeat buttons (B6), shared by the tempo and degoogled
 * session callbacks: the buttons, the commands the session must accept for them, the layout
 * showing the player's current modes, and what a tap does.
 */
@SuppressLint("PrivateResource") // the exo_* strings and icons are Media3's own resources
@UnstableApi
class NotificationModeButtons(context: Context) {
    // Shuffle: the button shows the current mode and turns it the other way. Media3 names its
    // descriptions after the current mode: "shuffle_off" is "Enable shuffle mode", the action
    // offered while shuffle is off (the two were swapped, so screen readers said the opposite)
    private val shuffleOff = button(context, SHUFFLE_ON, R.string.exo_controls_shuffle_off_description, R.drawable.exo_icon_shuffle_off)
    private val shuffleOn = button(context, SHUFFLE_OFF, R.string.exo_controls_shuffle_on_description, R.drawable.exo_icon_shuffle_on)

    // Repeat: one button per mode, showing the current one; a tap moves to the next mode
    private val repeatOff = button(context, REPEAT_OFF, R.string.exo_controls_repeat_off_description, R.drawable.exo_icon_repeat_off)
    private val repeatOne = button(context, REPEAT_ONE, R.string.exo_controls_repeat_one_description, R.drawable.exo_icon_repeat_one)
    private val repeatAll = button(context, REPEAT_ALL, R.string.exo_controls_repeat_all_description, R.drawable.exo_icon_repeat_all)

    /** The commands behind the buttons; without them the session refuses the taps. */
    val sessionCommands: List<SessionCommand> =
        listOf(shuffleOff, shuffleOn, repeatOff, repeatOne, repeatAll).mapNotNull { it.sessionCommand }

    /** The shuffle and repeat buttons showing [player]'s current modes. */
    fun layout(player: Player): ImmutableList<CommandButton> {
        val shuffle = if (player.shuffleModeEnabled) shuffleOn else shuffleOff
        val repeat = when (player.repeatMode) {
            Player.REPEAT_MODE_ONE -> repeatOne
            Player.REPEAT_MODE_ALL -> repeatAll
            else -> repeatOff
        }
        return ImmutableList.of(shuffle, repeat)
    }

    /** Applies a button's command to [player]; false when [customAction] isn't one of them. */
    fun handle(player: Player, customAction: String): Boolean {
        when (customAction) {
            SHUFFLE_ON -> player.shuffleModeEnabled = true
            SHUFFLE_OFF -> player.shuffleModeEnabled = false
            REPEAT_OFF, REPEAT_ONE, REPEAT_ALL -> player.repeatMode = nextRepeatMode(player.repeatMode)
            else -> return false
        }
        return true
    }

    companion object {
        private const val SHUFFLE_ON = "android.media3.session.demo.SHUFFLE_ON"
        private const val SHUFFLE_OFF = "android.media3.session.demo.SHUFFLE_OFF"
        private const val REPEAT_OFF = "android.media3.session.demo.REPEAT_OFF"
        private const val REPEAT_ONE = "android.media3.session.demo.REPEAT_ONE"
        private const val REPEAT_ALL = "android.media3.session.demo.REPEAT_ALL"

        /** Off → one → all → off. */
        @JvmStatic
        fun nextRepeatMode(repeatMode: Int): Int = when (repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
            else -> Player.REPEAT_MODE_OFF
        }

        private fun button(context: Context, action: String, description: Int, icon: Int): CommandButton =
            CommandButton.Builder()
                .setDisplayName(context.getString(description))
                .setSessionCommand(SessionCommand(action, Bundle.EMPTY))
                .setIconResId(icon)
                .build()
    }
}
