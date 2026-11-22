package com.cappielloantonio.tempo.smartplaylist

import com.cappielloantonio.tempo.library.LocalLibrary

/** The builder's field headings (spec §4). */
enum class FieldGroup { WHAT, WHEN, LISTENING, SOUND }

/** What a card's value input is. */
enum class ValueKind { TEXT, CHIPS, NUMBER, RANGE, DAYS, DATE, STARS, BOOLEAN, DURATION, DURATION_RANGE }

/** How a card matches; [op] is Navidrome's operator, null where it depends on the values (any of / none of). */
enum class Match(val op: String?) {
    IS_ANY_OF(null), IS_NONE_OF(null), CONTAINS("contains"), NOT_CONTAINS("notContains"), STARTS_WITH("startsWith"),
    IS("is"), BETWEEN("inTheRange"), AFTER("gt"), BEFORE("lt"), MORE_THAN("gt"), FEWER_THAN("lt"),
    AT_LEAST("gt"), AT_MOST("lt"), LONGER_THAN("gt"), SHORTER_THAN("lt"),
    IN_THE_LAST("inTheLast"), NOT_IN_THE_LAST("notInTheLast"), AFTER_DATE("after"), BEFORE_DATE("before"),
}

/**
 * A field the builder offers: its rule key (Navidrome's, checked on the owner's server image, archive/handoff/SMART_PLAYLISTS.md),
 * the matches it offers in order, and the value each one takes. [personal] fields are evaluated for the playlist's owner.
 */
class SmartField(
    val key: String,
    val group: FieldGroup,
    val matches: List<Match>,
    val kinds: Map<Match, ValueKind>,
    val personal: Boolean = false,
) {
    override fun toString() = key
}

/**
 * The 20 fields of spec §4, AudioMuse's vocals (spec 2026-11-09 T2) and instruments (spec 2026-11-22
 * G2): 22, in the builder's order. "genre" is AudioMuse's sound genre once the library has switched
 * ([serverKey]: Navidrome's `audiogenre`).
 */
object SmartFields {
    /** Album type's ready-made chips. */
    @JvmField
    val RELEASE_TYPES = listOf("album", "ep", "single", "compilation", "live")

    /**
     * Vocals' chips: AudioMuse's values, sent as written (Navidrome matches them without case, spec
     * 2026-11-09 §4.5); stored lower-cased locally.
     */
    @JvmField
    val VOCALS = listOf("Female", "Male", "Instrumental")

    private fun field(key: String, group: FieldGroup, vararg matches: Pair<Match, ValueKind>, personal: Boolean = false) =
        SmartField(key, group, matches.map { it.first }, matches.toMap(), personal)

    private val chips = arrayOf(Match.IS_ANY_OF to ValueKind.CHIPS, Match.IS_NONE_OF to ValueKind.CHIPS, Match.CONTAINS to ValueKind.TEXT)
    private val years = arrayOf(Match.IS to ValueKind.NUMBER, Match.BETWEEN to ValueKind.RANGE, Match.AFTER to ValueKind.NUMBER, Match.BEFORE to ValueKind.NUMBER)

    @JvmField
    val ALL: List<SmartField> = listOf(
        field("title", FieldGroup.WHAT, Match.CONTAINS to ValueKind.TEXT, Match.NOT_CONTAINS to ValueKind.TEXT, Match.STARTS_WITH to ValueKind.TEXT, Match.IS to ValueKind.TEXT),
        field("artist", FieldGroup.WHAT, *chips),
        field("albumartist", FieldGroup.WHAT, *chips),
        field("album", FieldGroup.WHAT, Match.IS_ANY_OF to ValueKind.CHIPS, Match.CONTAINS to ValueKind.TEXT),
        field("genre", FieldGroup.WHAT, *chips),
        field("mood", FieldGroup.WHAT, *chips),
        field("releasetype", FieldGroup.WHAT, Match.IS_ANY_OF to ValueKind.CHIPS, Match.IS_NONE_OF to ValueKind.CHIPS),
        field("compilation", FieldGroup.WHAT, Match.IS to ValueKind.BOOLEAN),
        field("year", FieldGroup.WHEN, *years),
        field("originalyear", FieldGroup.WHEN, *years),
        field("dateadded", FieldGroup.WHEN, Match.IN_THE_LAST to ValueKind.DAYS, Match.NOT_IN_THE_LAST to ValueKind.DAYS, Match.AFTER_DATE to ValueKind.DATE, Match.BEFORE_DATE to ValueKind.DATE),
        field("rating", FieldGroup.LISTENING, Match.IS to ValueKind.STARS, Match.AT_LEAST to ValueKind.STARS, Match.AT_MOST to ValueKind.STARS, personal = true),
        field("loved", FieldGroup.LISTENING, Match.IS to ValueKind.BOOLEAN, personal = true),
        field("playcount", FieldGroup.LISTENING, Match.IS to ValueKind.NUMBER, Match.MORE_THAN to ValueKind.NUMBER, Match.FEWER_THAN to ValueKind.NUMBER, personal = true),
        field("lastplayed", FieldGroup.LISTENING, Match.IN_THE_LAST to ValueKind.DAYS, Match.NOT_IN_THE_LAST to ValueKind.DAYS, personal = true),
        field("dateloved", FieldGroup.LISTENING, Match.IN_THE_LAST to ValueKind.DAYS, personal = true),
        field("albumrating", FieldGroup.LISTENING, Match.AT_LEAST to ValueKind.STARS, Match.AT_MOST to ValueKind.STARS, personal = true),
        field("artistloved", FieldGroup.LISTENING, Match.IS to ValueKind.BOOLEAN, personal = true),
        field("duration", FieldGroup.SOUND, Match.LONGER_THAN to ValueKind.DURATION, Match.SHORTER_THAN to ValueKind.DURATION, Match.BETWEEN to ValueKind.DURATION_RANGE),
        field("bpm", FieldGroup.SOUND, Match.IS to ValueKind.NUMBER, Match.BETWEEN to ValueKind.RANGE, Match.MORE_THAN to ValueKind.NUMBER, Match.FEWER_THAN to ValueKind.NUMBER),
        // "is any of" only: Navidrome's "is" reads back as it (RulesReader)
        field("vocals", FieldGroup.SOUND, Match.IS_ANY_OF to ValueKind.CHIPS),
        field("instrument", FieldGroup.SOUND, Match.IS_ANY_OF to ValueKind.CHIPS, Match.IS_NONE_OF to ValueKind.CHIPS),
    )

    /** Navidrome's field for AudioMuse's sound genres (spec 2026-11-22 §3). */
    const val SOUND_GENRE = "audiogenre"

    private val byKey = ALL.associateBy { it.key }

    /** The field of [key] in rules: a sound genre rule is read as Genre, the builder's one field for genres. */
    @JvmStatic
    fun byKey(key: String): SmartField? = byKey[if (key == SOUND_GENRE) "genre" else key]

    /**
     * The field name Navidrome's rules use for [key]: once the open library has switched to sound
     * genres, Genre is `audiogenre` (spec 2026-11-22 §5.4); before, the file genre.
     */
    @JvmStatic
    fun serverKey(key: String): String = if (key == "genre" && LocalLibrary.soundGenresNow()) SOUND_GENRE else key
}
