package com.cappielloantonio.tempo.testing

import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.util.Preferences

/** AudioMuse test helpers: the extensions the server advertises, and canned `sonicMatch` answers. */
object Sonic {
    /** The server is OpenSubsonic and advertises exactly [names] (none: an empty list). */
    @JvmStatic
    fun advertise(vararg names: String) {
        Preferences.setOpenSubsonic(true)
        Preferences.setOpenSubsonicExtensions(names.map { name -> OpenSubsonicExtension().apply { this.name = name; versions = listOf(1) } })
    }

    /** Answers [call] with these songs as AudioMuse's `sonicMatch`, most alike first. */
    @JvmStatic
    fun answer(call: FakeCall, vararg ids: String) = call.reply { r ->
        r.sonicMatch = ids.mapIndexed { i, id -> SonicMatch().apply { entry = Child(id = id).apply { title = id }; similarity = 1.0 - i / 100.0 } }
    }
}
