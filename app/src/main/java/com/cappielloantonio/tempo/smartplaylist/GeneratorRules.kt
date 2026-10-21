package com.cappielloantonio.tempo.smartplaylist

import kotlin.math.min

/** The most songs a generator makes: "No limit" and typed limits stop here (spec §10.4). */
const val MAX_LIMIT = 5000

/** A generator's rules as stored: Navidrome's shape (spec §10.5), with no server settings and the limit capped. */
object GeneratorRules {
    /** No `refreshDelay` (Refresh is the generator's own setting); "No limit" is written as [MAX_LIMIT]. */
    @JvmStatic
    fun write(form: RulesForm): String =
        RulesWriter.write(form.copy(refresh = Refresh.DEFAULT, limit = min(form.limit ?: MAX_LIMIT, MAX_LIMIT))).toString()
}

/** Whether the rules need the user's listening data: a "Your listening" condition, or an order by plays, ratings or last played (spec §12.2). */
fun RulesForm.usesListening(): Boolean =
    cards.any { it.field.personal } || order in setOf(Order.MOST_PLAYED, Order.HIGHEST_RATED, Order.RECENTLY_PLAYED)

/** Whether the start-up listening check is worth its requests (spec §12.2): the Smart playlists section shows and a generator uses listening data. Off the main thread. */
object ListeningGate {
    @JvmStatic
    fun open(): Boolean =
        com.cappielloantonio.tempo.viewmodel.LibraryRearrangementViewModel.isShown(com.cappielloantonio.tempo.util.Constants.LIBRARY_SECTOR_SMART_PLAYLISTS) &&
            GeneratorStore.get().all().any { RulesReader.readGenerator(it.rules).usesListening() }
}
