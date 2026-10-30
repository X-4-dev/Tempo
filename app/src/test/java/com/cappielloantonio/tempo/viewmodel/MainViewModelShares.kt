package com.cappielloantonio.tempo.viewmodel

import com.cappielloantonio.tempo.subsonic.models.Share
import java.util.function.Consumer

/** For tests outside this package: shares load by hand, the test answering each in its own time. */
fun MainViewModel.loadSharesWith(load: (shareId: String, onDone: Consumer<Share?>) -> Unit) {
    shareLoader = MainViewModel.ShareLoader { id, onDone -> load(id, onDone) }
}
