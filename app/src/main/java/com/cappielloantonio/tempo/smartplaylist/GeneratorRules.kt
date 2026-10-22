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

/** Whether the rules read the user's listening data: a "Your listening" condition, or an order by plays, ratings or last played (spec §12.2). */
fun RulesForm.usesListening(): Boolean =
    cards.any { it.field.personal } || order in setOf(Order.MOST_PLAYED, Order.HIGHEST_RATED, Order.RECENTLY_PLAYED)

/** Whether the rules read song ratings: a Rating condition or the order by rating. Only these need the listening check's daily ratings pass (spec §12.2). */
fun RulesForm.usesRatings(): Boolean =
    cards.any { it.field.key == "rating" } || order == Order.HIGHEST_RATED

/** Whether a shown generator reads song ratings, so the daily ratings pass is worth its requests. Off the main thread. */
object RatingsGate {
    @JvmStatic
    fun open(): Boolean =
        com.cappielloantonio.tempo.viewmodel.LibraryRearrangementViewModel.isShown(com.cappielloantonio.tempo.util.Constants.LIBRARY_SECTOR_SMART_PLAYLISTS) &&
            GeneratorStore.get().all().any { RulesReader.readGenerator(it.rules).usesRatings() }
}
