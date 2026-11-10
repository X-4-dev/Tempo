package com.cappielloantonio.tempo.subsonic.api.sonic;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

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
}
