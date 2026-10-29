package com.cappielloantonio.tempo.util

object Constants {
    const val SHARED_PREF_KEY = "play-shared-preferences"

    // The unified search's arguments (search.SearchSpec and friends, Serializable)
    const val SEARCH_SCOPE = "SEARCH_SCOPE"
    const val SEARCH_TYPE = "SEARCH_TYPE"
    const val SEARCH_PRESET = "SEARCH_PRESET"
    const val SEARCH_OPEN_FILTERS = "SEARCH_OPEN_FILTERS"

    const val ITEM_POSITION = "ITEM_POSITION"

    const val TRACK_OBJECT = "TRACK_OBJECT"
    const val TRACKS_OBJECT = "TRACKS_OBJECT"
    // Songs as their ids only (PlaylistSongIds.put), for lists too big to pass whole
    const val TRACK_IDS = "TRACK_IDS"
    const val ALBUM_OBJECT = "ALBUM_OBJECT"
    const val ARTIST_OBJECT = "ARTIST_OBJECT"
    // The artist browser: the letter to open at, and whether to open with the filter focused
    const val ARTIST_INDEX_LETTER = "ARTIST_INDEX_LETTER"
    const val ARTIST_INDEX_FOCUS_FILTER = "ARTIST_INDEX_FOCUS_FILTER"
    const val GENRE_OBJECT = "GENRE_OBJECT"
    const val PLAYLIST_OBJECT = "PLAYLIST_OBJECT"
    // A new playlist's prefilled name (saving a queue) and the chooser replacing a playlist's songs instead of adding
    const val PLAYLIST_NAME_SUGGESTION = "PLAYLIST_NAME_SUGGESTION"
    const val PLAYLIST_REPLACE_MODE = "PLAYLIST_REPLACE_MODE"
    /** The smart playlist the builder edits; none for a new one. */
    const val SMART_PLAYLIST_ID = "smart_playlist_id"
    // The generator a builder edits (absent: a new one)
    const val GENERATOR_ID = "GENERATOR_ID"
    // A song sheet opened from a playlist page: the playlist and the song's index in all of it (B8)
    const val PLAYLIST_ID = "PLAYLIST_ID"
    const val PLAYLIST_INDEX = "PLAYLIST_INDEX"
    const val PODCAST_OBJECT = "PODCAST_OBJECT"
    const val PODCAST_CHANNEL_OBJECT = "PODCAST_CHANNEL_OBJECT"
    const val INTERNET_RADIO_STATION_OBJECT = "INTERNET_RADIO_STATION_OBJECT"
    const val MUSIC_FOLDER_OBJECT = "MUSIC_FOLDER_OBJECT"
    const val MUSIC_DIRECTORY_OBJECT = "MUSIC_DIRECTORY_OBJECT"
    const val MUSIC_INDEX_OBJECT = "MUSIC_DIRECTORY_OBJECT"
    const val MUSIC_DIRECTORY_ID = "MUSIC_DIRECTORY_ID"

    const val ALBUM_RECENTLY_PLAYED = "ALBUM_RECENTLY_PLAYED"
    const val ALBUM_MOST_PLAYED = "ALBUM_MOST_PLAYED"
    const val ALBUM_RECENTLY_ADDED = "ALBUM_RECENTLY_ADDED"
    const val ALBUM_DOWNLOADED = "ALBUM_DOWNLOADED"
    const val ALBUM_STARRED = "ALBUM_STARRED"
    const val ALBUM_FROM_ARTIST = "ALBUM_FROM_ARTIST"
    const val ALBUM_NEW_RELEASES = "ALBUM_NEW_RELEASES"
    const val ALBUM_ORDER_BY_NAME = "ALBUM_ORDER_BY_NAME"
    const val ALBUM_ORDER_BY_ARTIST = "ALBUM_ORDER_BY_ARTIST"
    const val ALBUM_ORDER_BY_YEAR = "ALBUM_ORDER_BY_YEAR"
    const val ALBUM_ORDER_BY_RANDOM = "ALBUM_ORDER_BY_RANDOM"
    const val ALBUM_ORDER_BY_RECENTLY_ADDED = "ALBUM_ORDER_BY_RECENTLY_ADDED"
    const val ALBUM_ORDER_BY_RECENTLY_PLAYED = "ALBUM_ORDER_BY_RECENTLY_PLAYED"
    const val ALBUM_ORDER_BY_MOST_PLAYED = "ALBUM_ORDER_BY_MOST_PLAYED"
    const val ALBUM_ORDER_BY_MOST_RECENTLY_STARRED = "ALBUM_ORDER_BY_MOST_RECENTLY_STARRED"
    const val ALBUM_ORDER_BY_LEAST_RECENTLY_STARRED = "ALBUM_ORDER_BY_LEAST_RECENTLY_STARRED"

    const val ARTIST_DOWNLOADED = "ARTIST_DOWNLOADED"
    const val ARTIST_STARRED = "ARTIST_STARRED"
    const val ARTIST_ORDER_BY_NAME = "ARTIST_ORDER_BY_NAME"
    const val ARTIST_ORDER_BY_RANDOM = "ARTIST_ORDER_BY_RANDOM"
    const val ARTIST_ORDER_BY_MOST_RECENTLY_STARRED = "ARTIST_ORDER_BY_MOST_RECENTLY_STARRED"
    const val ARTIST_ORDER_BY_LEAST_RECENTLY_STARRED = "ARTIST_ORDER_BY_LEAST_RECENTLY_STARRED"

    const val GENRE_ORDER_BY_NAME = "GENRE_ORDER_BY_NAME"
    const val GENRE_ORDER_BY_RANDOM = "GENRE_ORDER_BY_RANDOM"

    const val PLAYLIST_ALL = "ALL"
    const val PLAYLIST_DOWNLOADED = "DOWNLOADED"
    const val PLAYLIST_ORDER_BY_NAME = "ORDER_BY_NAME"
    const val PLAYLIST_ORDER_BY_RANDOM = "ORDER_BY_RANDOM"

    const val PODCAST_FILTER_BY_DOWNLOAD = "PODCAST_FILTER_BY_DOWNLOAD"
    const val PODCAST_FILTER_BY_ALL = "PODCAST_FILTER_BY_ALL"

    const val MEDIA_TYPE_MUSIC = "music"
    const val MEDIA_TYPE_PODCAST = "podcast"
    const val MEDIA_TYPE_AUDIOBOOK = "audiobook"
    const val MEDIA_TYPE_VIDEO = "video"
    const val MEDIA_TYPE_RADIO = "radio"

    const val MEDIA_RECENTLY_PLAYED = "MEDIA_RECENTLY_PLAYED"
    const val MEDIA_MOST_PLAYED = "MEDIA_MOST_PLAYED"
    const val MEDIA_RECENTLY_ADDED = "MEDIA_RECENTLY_ADDED"
    const val MEDIA_BY_GENRE = "MEDIA_BY_GENRE"
    const val MEDIA_BY_GENRES = "MEDIA_BY_GENRES"
    const val MEDIA_BY_ARTIST = "MEDIA_BY_ARTIST"
    const val MEDIA_BY_YEAR = "MEDIA_BY_YEAR"
    const val MEDIA_STARRED = "MEDIA_STARRED"
    const val MEDIA_DOWNLOADED = "MEDIA_DOWNLOADED"
    const val MEDIA_FROM_ALBUM = "MEDIA_FROM_ALBUM"
    const val MEDIA_MIX = "MEDIA_MIX"
    const val MEDIA_CHRONOLOGY = "MEDIA_CHRONOLOGY"
    // Your top songs' period for its See all page (0 last week, 1 last month, 2 last year)
    const val CHRONOLOGY_PERIOD = "CHRONOLOGY_PERIOD"
    const val MEDIA_BEST_OF = "MEDIA_BEST_OF"
    const val MEDIA_BY_TITLE = "MEDIA_BY_TITLE"
    const val MEDIA_MOST_RECENTLY_STARRED = "MEDIA_MOST_RECENTLY_STARRED"
    const val MEDIA_LEAST_RECENTLY_STARRED = "MEDIA_LEAST_RECENTLY_STARRED"

    const val DOWNLOAD_URI = "rest/download"

    const val DOWNLOAD_TYPE_TRACK = "download_type_track"
    const val DOWNLOAD_TYPE_ALBUM = "download_type_album"
    const val DOWNLOAD_TYPE_ARTIST = "download_type_artist"
    const val DOWNLOAD_TYPE_GENRE = "download_type_genre"
    const val DOWNLOAD_TYPE_YEAR = "download_type_year"

    const val DOWNLOAD_GROUP = "download_group"
    const val DOWNLOAD_GROUP_TITLE = "download_group_title"
    const val DOWNLOAD_GROUP_SUBTITLE = "download_group_subtitle"

    const val SHARE_OBJECT = "share_object"

    const val PLAYABLE_MEDIA_LIMIT = 100
    const val PRE_PLAYABLE_MEDIA = 15

    const val HOME_SECTOR_DISCOVERY = "HOME_SECTOR_DISCOVERY"
    const val HOME_SECTOR_MADE_FOR_YOU = "HOME_SECTOR_MADE_FOR_YOU"
    const val HOME_SECTOR_BEST_OF = "HOME_SECTOR_BEST_OF"
    const val HOME_SECTOR_RADIO_STATION = "HOME_SECTOR_RADIO_STATION"
    const val HOME_SECTOR_TOP_SONGS = "HOME_SECTOR_TOP_SONGS"
    const val HOME_SECTOR_STARRED_TRACKS = "HOME_SECTOR_STARRED_TRACKS"
    const val HOME_SECTOR_STARRED_ALBUMS = "HOME_SECTOR_STARRED_ALBUMS"
    const val HOME_SECTOR_STARRED_ARTISTS = "HOME_SECTOR_STARRED_ARTISTS"
    const val HOME_SECTOR_NEW_RELEASES = "HOME_SECTOR_NEW_RELEASES"
    const val HOME_SECTOR_FLASHBACK = "HOME_SECTOR_FLASHBACK"
    const val HOME_SECTOR_MOST_PLAYED = "HOME_SECTOR_MOST_PLAYED"
    const val HOME_SECTOR_LAST_PLAYED = "HOME_SECTOR_LAST_PLAYED"
    const val HOME_SECTOR_RECENTLY_ADDED = "HOME_SECTOR_RECENTLY_ADDED"
    const val HOME_SECTOR_PINNED_PLAYLISTS = "HOME_SECTOR_PINNED_PLAYLISTS"
    const val HOME_SECTOR_SHARED = "HOME_SECTOR_SHARED"

    const val LIBRARY_SECTOR_ARTISTS_ENTRY = "LIBRARY_SECTOR_ARTISTS_ENTRY"
    const val LIBRARY_SECTOR_ALBUMS = "LIBRARY_SECTOR_ALBUMS"
    const val LIBRARY_SECTOR_ARTISTS = "LIBRARY_SECTOR_ARTISTS"
    const val LIBRARY_SECTOR_GENRES = "LIBRARY_SECTOR_GENRES"
    const val LIBRARY_SECTOR_PLAYLISTS = "LIBRARY_SECTOR_PLAYLISTS"
    const val LIBRARY_SECTOR_SMART_PLAYLISTS = "LIBRARY_SECTOR_SMART_PLAYLISTS"

    // "Play next" shuffle-order fixup: the app inserts the items on the timeline, then
    // asks the service (which owns the ExoPlayer) to move them next in the shuffle order.
    const val CUSTOM_COMMAND_PLAY_NEXT = "com.cappielloantonio.tempo.PLAY_NEXT_FIXUP"
    const val PLAY_NEXT_INSERT_POS = "play_next_insert_pos"
    const val PLAY_NEXT_COUNT = "play_next_count"
    const val PLAY_NEXT_TARGET_COUNT = "play_next_target_count"

    // A switched-to or restored queue's stored shuffle order (int[]), for the songs it names
    // (ArrayList<String> of media ids in timeline order); the service applies it once they're on the player.
    const val CUSTOM_COMMAND_SET_SHUFFLE_ORDER = "com.cappielloantonio.tempo.SET_SHUFFLE_ORDER"
    const val SHUFFLE_ORDER = "shuffle_order"
    const val SHUFFLE_ORDER_IDS = "shuffle_order_ids"
}