package com.cappielloantonio.tempo.subsonic.models

import androidx.annotation.Keep

/** One song of an AudioMuse answer (`sonicMatch`): the song as Navidrome has it, and how alike it is. */
@Keep
class SonicMatch {
    var entry: Child? = null
    var similarity: Double? = null
}
