package com.cappielloantonio.tempo.smartplaylist

import android.content.Context
import com.cappielloantonio.tempo.R

/** The words the builder and the lists show for fields, matches, orders and rules. */
object SmartLabels {
    private val FIELDS = mapOf(
        "title" to R.string.smart_field_title,
        "artist" to R.string.smart_field_artist,
        "albumartist" to R.string.smart_field_albumartist,
        "album" to R.string.smart_field_album,
        "genre" to R.string.smart_field_genre,
        "mood" to R.string.smart_field_mood,
        "releasetype" to R.string.smart_field_releasetype,
        "compilation" to R.string.smart_field_compilation,
        "year" to R.string.smart_field_year,
        "originalyear" to R.string.smart_field_originalyear,
        "dateadded" to R.string.smart_field_dateadded,
        "rating" to R.string.smart_field_rating,
        "loved" to R.string.smart_field_loved,
        "playcount" to R.string.smart_field_playcount,
        "lastplayed" to R.string.smart_field_lastplayed,
        "dateloved" to R.string.smart_field_dateloved,
        "albumrating" to R.string.smart_field_albumrating,
        "artistloved" to R.string.smart_field_artistloved,
        "duration" to R.string.smart_field_duration,
        "bpm" to R.string.smart_field_bpm,
        "vocals" to R.string.smart_field_vocals,
        "instrument" to R.string.smart_field_instrument,
        // A rule shown as an outline names Navidrome's field: the sound genre is the builder's Genre
        "audiogenre" to R.string.smart_field_genre,
    )

    /** Navidrome's operators, for rules shown as an outline. */
    private val OPS = mapOf(
        "is" to R.string.smart_match_is,
        "isNot" to R.string.smart_op_is_not,
        "contains" to R.string.smart_match_contains,
        "notContains" to R.string.smart_match_not_contains,
        "startsWith" to R.string.smart_match_starts_with,
        "endsWith" to R.string.smart_op_ends_with,
        "gt" to R.string.smart_op_greater_than,
        "lt" to R.string.smart_match_less_than,
        "inTheRange" to R.string.smart_match_between,
        "before" to R.string.smart_match_before,
        "after" to R.string.smart_match_after,
        "inTheLast" to R.string.smart_match_in_the_last,
        "notInTheLast" to R.string.smart_match_not_in_the_last,
        "inPlaylist" to R.string.smart_op_in_playlist,
        "notInPlaylist" to R.string.smart_op_not_in_playlist,
    )

    @JvmStatic
    fun field(context: Context, key: String): String = FIELDS[key]?.let(context::getString) ?: key

    @JvmStatic
    fun group(group: FieldGroup): Int = when (group) {
        FieldGroup.WHAT -> R.string.smart_group_what
        FieldGroup.WHEN -> R.string.smart_group_when
        FieldGroup.LISTENING -> R.string.smart_group_listening
        FieldGroup.SOUND -> R.string.smart_group_sound
    }

    /** A match as it reads after its field: "fewer than" plays but "less than" for BPM; never-played songs count for Last played. */
    @JvmStatic
    fun match(field: SmartField, match: Match): Int = when (match) {
        Match.IS_ANY_OF -> R.string.smart_match_is_any_of
        Match.IS_NONE_OF -> R.string.smart_match_is_none_of
        Match.CONTAINS -> R.string.smart_match_contains
        Match.NOT_CONTAINS -> R.string.smart_match_not_contains
        Match.STARTS_WITH -> R.string.smart_match_starts_with
        Match.IS -> R.string.smart_match_is
        Match.BETWEEN -> R.string.smart_match_between
        Match.AFTER, Match.AFTER_DATE -> R.string.smart_match_after
        Match.BEFORE, Match.BEFORE_DATE -> R.string.smart_match_before
        Match.MORE_THAN -> R.string.smart_match_more_than
        Match.FEWER_THAN -> if (field.key == "bpm") R.string.smart_match_less_than else R.string.smart_match_fewer_than
        Match.AT_LEAST -> R.string.smart_match_at_least
        Match.AT_MOST -> R.string.smart_match_at_most
        Match.LONGER_THAN -> R.string.smart_match_longer_than
        Match.SHORTER_THAN -> R.string.smart_match_shorter_than
        Match.IN_THE_LAST -> R.string.smart_match_in_the_last
        // archive/handoff/SMART_PLAYLISTS.md, check 4: Navidrome counts never-played songs here
        Match.NOT_IN_THE_LAST -> if (field.key == "lastplayed") R.string.smart_match_not_in_the_last_or_never else R.string.smart_match_not_in_the_last
    }

    @JvmStatic
    fun order(order: Order): Int = when (order) {
        Order.RANDOM -> R.string.smart_order_random
        Order.RECENTLY_ADDED -> R.string.smart_order_recently_added
        Order.YEAR_OLDEST -> R.string.smart_order_year_oldest
        Order.YEAR_NEWEST -> R.string.smart_order_year_newest
        Order.MOST_PLAYED -> R.string.smart_order_most_played
        Order.HIGHEST_RATED -> R.string.smart_order_highest_rated
        Order.RECENTLY_PLAYED -> R.string.smart_order_recently_played
        Order.TITLE -> R.string.smart_order_title
        Order.SERVER -> R.string.smart_order_server
    }

    @JvmStatic
    fun limit(context: Context, limit: Int?): String =
        if (limit == null) context.getString(R.string.smart_limit_none) else context.resources.getQuantityString(R.plurals.smart_limit_songs, limit, limit)

    @JvmStatic
    fun refresh(context: Context, refresh: Refresh): String = when (refresh) {
        Refresh.DEFAULT -> context.getString(R.string.smart_refresh_default)
        Refresh.DAILY -> context.getString(R.string.smart_refresh_daily)
        Refresh.WEEKLY -> context.getString(R.string.smart_refresh_weekly)
        else -> context.getString(R.string.smart_refresh_custom, refresh.delay)
    }

    /** Rules that don't fit the form, as indented plain-language lines: "All of:", "    Genre is Tango". */
    @JvmStatic
    fun outline(context: Context, lines: List<OutlineLine>): String = lines.joinToString("\n") { line ->
        val indent = "    ".repeat(line.depth)
        when {
            line.group == "all" -> indent + context.getString(R.string.smart_outline_all)
            line.group == "any" -> indent + context.getString(R.string.smart_outline_any)
            line.field != null -> {
                val op = OPS[line.op]?.let(context::getString) ?: line.op
                indent + listOfNotNull(field(context, line.field), op, line.value).joinToString(" ")
            }
            else -> indent + (line.value ?: "")
        }
    }

    /** A generator's queue saved as a playlist: "<name> <today, short locale date>" (spec §8). */
    @JvmStatic
    @JvmOverloads
    fun savedPlaylistName(name: String, nowMs: Long, locale: java.util.Locale = java.util.Locale.getDefault()): String =
        name + " " + java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, locale).format(java.util.Date(nowMs))

    /** "Genre · Year · 2 exclusions": a smart playlist's line under its name. */
    @JvmStatic
    fun summary(context: Context, summary: Summary): String {
        val parts = summary.fields.map { field(context, it) }.toMutableList()
        if (summary.exclusions > 0) parts += context.resources.getQuantityString(R.plurals.smart_exclusions, summary.exclusions, summary.exclusions)
        return parts.joinToString(" · ")
    }
}
