package com.cappielloantonio.tempo.subsonic.models

import androidx.annotation.Keep

@Keep
class Line {
    var start: Int? = null
    // Optional in a server's answer: lateinit threw on a line without it
    var value: String? = null
}