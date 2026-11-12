package com.cappielloantonio.tempo.subsonic.api.sonic;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import java.util.List;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

/**
 * AudioMuse's live calls through Navidrome (spec 2026-11-09 §4.6). Each answers {@code sonicMatch}:
 * songs with their similarity, in the server's order. Endpoints only (see ServiceInterfacesTest).
 */
public interface SonicService {
    /** Songs like {@code id}, from the admin's chosen engine ({@code sonicSimilarity}). */
    @GET("getSonicSimilarTracks")
    Call<ApiResponse> getSonicSimilarTracks(@Query("id") String id, @Query("count") int count);

    /** A path of songs from one song to another ({@code sonicSimilarity}). */
    @GET("findSonicPath")
    Call<ApiResponse> findSonicPath(@Query("startSongId") String startSongId, @Query("endSongId") String endSongId, @Query("count") int count);

    /** The plugin's artist radio for an artist id ({@code audioMuseRadio}). */
    @GET("getSonicArtistRadio")
    Call<ApiResponse> getSonicArtistRadio(@Query("id") String id, @Query("count") int count);

    /** Songs that sound like {@code query}, from AudioMuse's CLAP text search ({@code audioMuseClap}); count at most 200. */
    @GET("searchSonicText")
    Call<ApiResponse> searchSonicText(@Query("query") String query, @Query("count") int count);

    /** Loads AudioMuse's text model ahead of a search; the answer carries nothing ({@code audioMuseClap}). */
    @GET("warmupSonicText")
    Call<ApiResponse> warmupSonicText();

    /** Example searches, as {@code suggestion} ({@code audioMuseClap}). */
    @GET("getSonicTextSuggestions")
    Call<ApiResponse> getSonicTextSuggestions();

    /**
     * A song list from a sentence, by AudioMuse's LLM ({@code audioMuseLlm}): {@code sonicMatch} and the
     * playlist's {@code name}. Count 1–200; Navidrome waits up to 130 s for it.
     */
    @GET("createPromptPlaylist")
    Call<ApiResponse> createPromptPlaylist(@Query("prompt") String prompt, @Query("count") int count);

    /**
     * Song Alchemy ({@code audioMuseAlchemy}): songs like the added songs and artists and unlike the
     * subtracted ones. Each list sends its ids as a repeated parameter (none when empty); at least one add.
     */
    @GET("createSonicAlchemy")
    Call<ApiResponse> createSonicAlchemy(@Query("addSong") List<String> addSong, @Query("addArtist") List<String> addArtist,
                                         @Query("subtractSong") List<String> subtractSong, @Query("subtractArtist") List<String> subtractArtist,
                                         @Query("count") int count, @Query("temperature") double temperature);
}
