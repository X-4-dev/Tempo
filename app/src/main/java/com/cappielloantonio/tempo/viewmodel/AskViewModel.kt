package com.cappielloantonio.tempo.viewmodel

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import com.cappielloantonio.tempo.AppContainer
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.sonic.SonicCall
import com.cappielloantonio.tempo.sonic.SonicPrompted
import com.cappielloantonio.tempo.sonic.SonicRepository
import com.cappielloantonio.tempo.sonic.SonicResolve
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.util.AccountScope
import com.google.common.util.concurrent.ListenableFuture
import java.util.UUID
import java.util.function.Supplier

/** Where the Ask page is: nothing asked, waiting for AudioMuse, or what it answered. */
enum class AskStatus { EMPTY, ASKING, RESULTS, NO_RESULTS, UNAVAILABLE }

/**
 * The Ask page (spec 2026-11-09 T6, plan 5): a sentence to AudioMuse's LLM, its answer as songs to
 * play as a queue. Everything answers on the main thread. What's shown lasts for the visit only (the
 * view model's life); the songs stay while the next sentence waits, until it answers.
 *
 * Only the pattern of BlendViewModel (generation, epoch, a queue id per answer), no shared helper:
 * the Blend reads missing items before sending and names its queue from the blend.
 */
class AskViewModel : ViewModel() {
    private val statusData = MutableLiveData(AskStatus.EMPTY)
    private val songsData = MutableLiveData<List<Child>>(emptyList())
    private val titleData = MutableLiveData("")

    val status: LiveData<AskStatus> = statusData
    val songs: LiveData<List<Child>> = songsData

    /** The shown answer's heading: AudioMuse's name for it, else the sentence. */
    val title: LiveData<String> = titleData

    private var call: SonicCall? = null
    // Bumped by every ask, Cancel and account switch: an answer for an older one is dropped
    private var generation = 0
    private var epoch = AccountScope.epoch()
    private var lastPrompt = ""
    // The queue's id: one per answer, so Play all, Shuffle and a tapped row of it share a queue, and
    // the same sentence asked again (another list) never overwrites the first
    private var shownId: String? = null

    private val main = Handler(Looper.getMainLooper())

    // Another login: none of the old one's call or songs. A switch can come off the main thread, and
    // LiveData takes values only on it (final review, 2026-11-12)
    private val onSwitch = Runnable {
        if (Looper.myLooper() == Looper.getMainLooper()) dropForSwitch() else main.post(::dropForSwitch)
    }

    private fun dropForSwitch() {
        epoch = AccountScope.epoch()
        generation++
        stopCall()
        songsData.value = emptyList()
        titleData.value = ""
        shownId = null
        statusData.value = AskStatus.EMPTY
    }

    init {
        AccountScope.onSwitch(onSwitch)
    }

    fun canAsk(text: String): Boolean = text.isNotBlank()

    /** Sends [text], trimmed, to AudioMuse's LLM; a call still waiting is dropped. Nothing for a blank one. */
    fun ask(text: String) {
        if (!canAsk(text)) return
        val prompt = text.trim()
        stopCall()
        lastPrompt = prompt
        val generation = ++generation
        statusData.value = AskStatus.ASKING
        // An answer can come before prompt returns (offline): then no call is under way
        var answered = false
        val made = AppContainer.get().sonic().prompt(prompt, SonicRepository.PROMPT_COUNT, object : SonicPrompted {
            override fun onAnswer(name: String?, matches: List<SonicMatch>) {
                if (!current(generation)) return
                answered = true
                call = null
                show(matches, if (name.isNullOrBlank()) fallbackTitle(prompt) else name.trim(), generation)
            }

            override fun onUnavailable() {
                if (!current(generation)) return
                answered = true
                call = null
                statusData.value = AskStatus.UNAVAILABLE
            }
        })
        if (!answered) call = made
    }

    /** Asks the last sentence sent once more (Try again). */
    fun retry() = ask(lastPrompt)

    /** Stops the ask under way: back to the songs shown before, or to the empty page. */
    fun cancel() {
        generation++
        stopCall()
        statusData.value = if (songsData.value.isNullOrEmpty()) AskStatus.EMPTY else AskStatus.RESULTS
    }

    // This ask's, and for the login it was made under
    private fun current(generation: Int): Boolean = generation == this.generation && AccountScope.isCurrent(epoch)

    private fun show(matches: List<SonicMatch>, title: String, generation: Int) {
        val library = LocalLibrary.get()
        library.read({ SonicResolve.resolve(library.database(), matches, library.libraryFilter()).songs }, { resolved ->
            shown(resolved, title, generation)
        }, {
            // Not read on the phone: Navidrome's entries as they came, unless the account changed meanwhile
            shown(SonicResolve.resolve(null, matches, null).songs, title, generation)
        })
    }

    private fun shown(resolved: List<Child>, title: String, generation: Int) {
        if (!current(generation)) return
        shownId = UUID.randomUUID().toString()
        titleData.value = title
        songsData.value = resolved
        statusData.value = if (resolved.isEmpty()) AskStatus.NO_RESULTS else AskStatus.RESULTS
    }

    private fun stopCall() {
        call?.cancel()
        call = null
    }

    /** The songs shown now, in AudioMuse's order (for Save as playlist). */
    fun shownSongs(): List<Child> = songsData.value.orEmpty()

    /** The shown answer's heading (Save as playlist's name). */
    fun shownTitle(): String = titleData.value.orEmpty()

    /** Plays the songs shown, in order or shuffled, as the answer's queue. */
    @UnstableApi
    fun playAll(browser: Supplier<ListenableFuture<MediaBrowser>?>, shuffle: Boolean, onStarted: Runnable) {
        val shown = shownSongs()
        if (shown.isEmpty()) return
        start(browser, if (shuffle) shown.shuffled() else shown, 0, onStarted)
    }

    /** A song tapped in [songs], the list as its row offered it, as the answer's queue. */
    @UnstableApi
    fun playTapped(browser: Supplier<ListenableFuture<MediaBrowser>?>, songs: List<Child>, index: Int, onStarted: Runnable) {
        if (index !in songs.indices) return
        start(browser, songs, index, onStarted)
    }

    @UnstableApi
    private fun start(browser: Supplier<ListenableFuture<MediaBrowser>?>, songs: List<Child>, position: Int, onStarted: Runnable) {
        val future = browser.get() ?: return
        MediaManager.startQueue(future, songs, position, QueueSource(QueueSource.Type.PROMPT, shownId, shownTitle()))
        onStarted.run()
    }

    override fun onCleared() {
        generation++
        stopCall()
        AccountScope.removeOnSwitch(onSwitch)
    }

    companion object {
        /** Navidrome's longest prompt-playlist name, in runes (code points). */
        const val PROMPT_TITLE_MAX = 60

        /**
         * The heading when AudioMuse gives no name: the sentence, whitespace collapsed, at most
         * [PROMPT_TITLE_MAX] code points (the first 59 and "…" when longer), as Navidrome names it.
         */
        @JvmStatic
        fun fallbackTitle(prompt: String): String {
            val collapsed = prompt.trim().replace(Regex("\\s+"), " ")
            val points = collapsed.codePointCount(0, collapsed.length)
            if (points <= PROMPT_TITLE_MAX) return collapsed
            return collapsed.substring(0, collapsed.offsetByCodePoints(0, PROMPT_TITLE_MAX - 1)) + "…"
        }
    }
}
