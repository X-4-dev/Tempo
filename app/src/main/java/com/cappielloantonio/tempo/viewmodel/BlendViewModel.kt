package com.cappielloantonio.tempo.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import com.cappielloantonio.tempo.AppContainer
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.repository.RatingRepository
import com.cappielloantonio.tempo.search.LocalSearch
import com.cappielloantonio.tempo.search.SearchSpec
import com.cappielloantonio.tempo.search.SearchType
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.sonic.BlendItem
import com.cappielloantonio.tempo.sonic.BlendLibrary
import com.cappielloantonio.tempo.sonic.BlendStore
import com.cappielloantonio.tempo.sonic.SonicBlend
import com.cappielloantonio.tempo.sonic.SonicCall
import com.cappielloantonio.tempo.sonic.SonicMatches
import com.cappielloantonio.tempo.sonic.SonicResolve
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.ui.MediaActions
import com.cappielloantonio.tempo.util.AccountScope
import com.google.common.util.concurrent.ListenableFuture
import java.util.UUID
import java.util.function.Supplier

/** Where the Blend page is: editing, waiting for AudioMuse, or showing what it answered. */
enum class BlendStatus { EDITING, MAKING, RESULTS, NO_RESULTS, UNAVAILABLE }

/**
 * The Blend page (spec 2026-11-09 T5, plan 4): the blend as BlendStore keeps it, what of it left
 * the library, Make (the one AudioMuse call), its answer as songs, and the picker's local search.
 * Everything answers on the main thread. Results stay while the blend is edited, until the next Make.
 */
class BlendViewModel : ViewModel() {
    val blend: LiveData<SonicBlend> = BlendStore.live()

    private val missingData = MutableLiveData<Set<BlendItem>>(emptySet())
    private val statusData = MutableLiveData(BlendStatus.EDITING)
    private val songsData = MutableLiveData<List<Child>>(emptyList())
    private val foundData = MutableLiveData<List<BlendItem>>(emptyList())

    /** The blend's items the phone's copy no longer has: marked on the page, left out of Make. */
    val missing: LiveData<Set<BlendItem>> = missingData
    val status: LiveData<BlendStatus> = statusData
    val songs: LiveData<List<Child>> = songsData

    /** The picker's answer: artists, then songs. */
    val found: LiveData<List<BlendItem>> = foundData

    private var call: SonicCall? = null
    // Bumped by every Make, Cancel, Clear and account switch: an answer for an older one is dropped
    private var generation = 0
    private var missingGeneration = 0
    private var findGeneration = 0
    private var epoch = AccountScope.epoch()
    // The queue's name: the blend that was sent, not the one edited since
    private var shownName = ""
    // The queue's id: one per Make, so Play all, Shuffle and a tapped row of the same songs share a queue
    private var shownId: String? = null
    // The items the missing set was last read for: Variety alone changes none of them
    private var readFor: Pair<List<BlendItem>, List<BlendItem>>? = null

    private val onBlend = Observer<SonicBlend> { blend ->
        if (!AccountScope.isCurrent(epoch)) {
            // Another login: its blend, none of the old one's call or songs
            epoch = AccountScope.epoch()
            drop()
            readFor = null
        }
        val items = blend.add to blend.subtract
        if (items != readFor) {
            readFor = items
            readMissing(blend)
        }
    }

    init {
        blend.observeForever(onBlend)
    }

    fun canMake(): Boolean = (blend.value ?: SonicBlend()).sendable(missingData.value.orEmpty()).canMake()

    /**
     * Asks AudioMuse for the blend, without what left the library (read again now: a stale id makes
     * Navidrome refuse the whole call). Does nothing when there's nothing to sound like.
     */
    fun make() {
        if (!canMake()) return
        val asked = blend.value ?: return
        stopCall()
        val generation = ++generation
        statusData.value = BlendStatus.MAKING
        val library = LocalLibrary.get()
        library.read({ BlendLibrary.missing(library.database(), asked, library.libraryFilter()) }, { gone ->
            if (!current(generation)) return@read
            missingData.value = gone
            send(asked.sendable(gone), generation)
        }, {
            // The phone's copy couldn't be read: send it whole, as with no copy at all
            if (!current(generation)) return@read
            send(asked, generation)
        })
    }

    // This Make's, and for the login it was made under: the switch can reach the page after the read
    // that Make was waiting on, and one server's ids are never sent to another
    private fun current(generation: Int): Boolean = generation == this.generation && AccountScope.isCurrent(epoch)

    private fun send(sent: SonicBlend, generation: Int) {
        if (!sent.canMake()) {
            statusData.value = if (songsData.value.isNullOrEmpty()) BlendStatus.EDITING else BlendStatus.RESULTS
            return
        }
        // An answer can come before alchemy returns (AudioMuse not offered): then no call is under way
        var answered = false
        val made = AppContainer.get().sonic().alchemy(sent, ALCHEMY_COUNT, object : SonicMatches {
            override fun onMatches(matches: List<SonicMatch>) {
                if (!current(generation)) return
                answered = true
                call = null
                show(matches, sent.queueName(), generation)
            }

            override fun onUnavailable() {
                if (!current(generation)) return
                answered = true
                call = null
                statusData.value = BlendStatus.UNAVAILABLE
            }
        })
        if (!answered) call = made
    }

    private fun show(matches: List<SonicMatch>, name: String, generation: Int) {
        val library = LocalLibrary.get()
        library.read({ SonicResolve.resolve(library.database(), matches, library.libraryFilter()).songs }, { resolved ->
            shown(resolved, name, generation)
        }, {
            // Not read on the phone: Navidrome's entries as they came
            shown(SonicResolve.resolve(null, matches, null).songs, name, generation)
        })
    }

    private fun shown(resolved: List<Child>, name: String, generation: Int) {
        if (!current(generation)) return
        shownName = name
        shownId = UUID.randomUUID().toString()
        songsData.value = resolved
        statusData.value = if (resolved.isEmpty()) BlendStatus.NO_RESULTS else BlendStatus.RESULTS
    }

    /** Stops the Make under way: back to the songs shown before, or to editing. */
    fun cancel() {
        generation++
        stopCall()
        statusData.value = if (songsData.value.isNullOrEmpty()) BlendStatus.EDITING else BlendStatus.RESULTS
    }

    fun remove(item: BlendItem) = BlendStore.remove(item)

    fun setTemperature(t: Double) = BlendStore.setTemperature(t)

    /** Empties the blend, and drops the songs shown and any Make under way. */
    fun clear() {
        drop()
        BlendStore.clear()
    }

    private fun drop() {
        generation++
        stopCall()
        songsData.value = emptyList()
        shownName = ""
        shownId = null
        statusData.value = BlendStatus.EDITING
    }

    private fun stopCall() {
        call?.cancel()
        call = null
    }

    /** Reads again what of the blend the phone's copy lacks: a sync or another music folder since. */
    fun recheckMissing() {
        blend.value?.let(::readMissing)
    }

    private fun readMissing(blend: SonicBlend) {
        val generation = ++missingGeneration
        val library = LocalLibrary.get()
        library.read({ BlendLibrary.missing(library.database(), blend, library.libraryFilter()) }, { gone ->
            if (generation == missingGeneration) missingData.value = gone
        }, {
            if (generation == missingGeneration) missingData.value = emptySet()
        })
    }

    /** The songs shown now, in AudioMuse's order (for Save as playlist). */
    fun shownSongs(): List<Child> = songsData.value.orEmpty()

    /** Plays the songs shown, in order or shuffled, as the blend's queue. */
    @UnstableApi
    fun playAll(browser: Supplier<ListenableFuture<MediaBrowser>?>, shuffle: Boolean, onStarted: Runnable) {
        // A played list goes through the minimum rating (owner, 2026-11-11)
        val shown = RatingRepository.withMinimum(shownSongs())
        if (shown.isEmpty()) return
        val queue = if (shuffle) shown.shuffled() else shown
        start(browser, queue, 0, onStarted)
    }

    /** A song tapped in [songs], the list as its row offered it (offline, only what can play), as the blend's queue. */
    @UnstableApi
    fun playTapped(browser: Supplier<ListenableFuture<MediaBrowser>?>, songs: List<Child>, index: Int, onStarted: Runnable) {
        if (index !in songs.indices) return
        val tapped = RatingRepository.aroundTapped(songs, index)
        start(browser, tapped.songs, tapped.position, onStarted)
    }

    @UnstableApi
    private fun start(browser: Supplier<ListenableFuture<MediaBrowser>?>, songs: List<Child>, position: Int, onStarted: Runnable) {
        val future = browser.get() ?: return
        MediaManager.startQueue(future, songs, position, QueueSource(QueueSource.Type.ALCHEMY, shownId, shownName))
        onStarted.run()
    }

    /** Looks for songs and artists on the phone (never the server): up to 8 artists, then 20 songs. */
    fun find(text: String) {
        val generation = ++findGeneration
        val words = text.trim()
        if (words.isEmpty()) {
            foundData.value = emptyList()
            return
        }
        val library = LocalLibrary.get()
        library.read({
            val db = library.database() ?: return@read emptyList<BlendItem>()
            val lib = library.libraryFilter()
            val artists = LocalSearch.artists(db, SearchSpec(words, SearchType.ARTISTS), lib, null, FIND_ARTISTS, 0)
            val songs = LocalSearch.songs(db, SearchSpec(words, SearchType.SONGS), lib, null, FIND_SONGS, 0)
            artists.map(MediaActions::blendItem) + songs.map(MediaActions::blendItem)
        }, { items ->
            if (generation == findGeneration) foundData.value = items
        }, {
            if (generation == findGeneration) foundData.value = emptyList()
        })
    }

    override fun onCleared() {
        generation++
        stopCall()
        blend.removeObserver(onBlend)
    }

    companion object {
        /** Songs Make asks AudioMuse for. */
        const val ALCHEMY_COUNT = 50
        private const val FIND_ARTISTS = 8
        private const val FIND_SONGS = 20
    }
}
