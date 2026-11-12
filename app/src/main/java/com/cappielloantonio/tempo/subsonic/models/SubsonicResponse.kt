package com.cappielloantonio.tempo.subsonic.models

import androidx.annotation.Keep

@Keep
class SubsonicResponse {
    var error: Error? = null
    var artistInfo2: ArtistInfo2? = null
    var albumInfo: AlbumInfo? = null
    var starred2: Starred2? = null
    var starred: Starred? = null
    var shares: Shares? = null
    var playQueue: PlayQueue? = null
    var bookmarks: Bookmarks? = null
    var lyrics: Lyrics? = null
    var songsByGenre: Songs? = null
    var randomSongs: Songs? = null
    var albumList2: AlbumList2? = null
    var user: User? = null
    var playlist: PlaylistWithSongs? = null
    var playlists: Playlists? = null
    var song: Child? = null
    var album: AlbumWithSongsID3? = null
    var artist: ArtistWithAlbumsID3? = null
    var artists: ArtistsID3? = null
    var genres: Genres? = null
    var musicFolders: MusicFolders? = null
    var status: String? = null
    var version: String? = null
    var type: String? = null
    var serverVersion: String? = null
    var openSubsonic: Boolean? = null
    var openSubsonicExtensions: List<OpenSubsonicExtension>? = null
    var lyricsList: LyricsList? = null
    var sonicMatch: List<SonicMatch>? = null

    /** The prompt playlist's name, `createPromptPlaylist`: the prompt, whitespace collapsed, at most 60 runes. */
    var name: String? = null

    /** AudioMuse's text-search suggestions (`getSonicTextSuggestions`, `audioMuseClap`): `[]` when it has none. */
    var suggestion: List<String>? = null
}