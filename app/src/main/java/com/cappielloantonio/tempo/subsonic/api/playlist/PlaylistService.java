package com.cappielloantonio.tempo.subsonic.api.playlist;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import java.util.ArrayList;
import retrofit2.Call;
import retrofit2.http.GET;
import java.util.List;
import retrofit2.http.Field;
import retrofit2.http.FormUrlEncoded;
import retrofit2.http.POST;
import retrofit2.http.Query;

public interface PlaylistService {
    @GET("getPlaylists")
    Call<ApiResponse> getPlaylists();

    @GET("getPlaylist")
    Call<ApiResponse> getPlaylist(@Query("id") String id);

    @GET("createPlaylist")
    Call<ApiResponse> createPlaylist(@Query("playlistId") String playlistId, @Query("name") String name, @Query("songId") ArrayList<String> songsId);

    @GET("updatePlaylist")
    Call<ApiResponse> updatePlaylist(@Query("playlistId") String playlistId, @Query("name") String name, @Query("public") Boolean isPublic, @Query("songIdToAdd") ArrayList<String> songIdToAdd, @Query("songIndexToRemove") ArrayList<Integer> songIndexToRemove);

    /**
     * Removes the songs at {@code indexes} (all of them, to empty it), in a form: one parameter per
     * song went over a proxy's address limit past about 350 songs (v1 review NET-5). Navidrome reads
     * the form for every endpoint, as for savePlayQueue (NET-4).
     */
    @FormUrlEncoded
    @POST("updatePlaylist")
    Call<ApiResponse> removeAllSongs(@Field("playlistId") String playlistId, @Field("songIndexToRemove") List<Integer> indexes);

    @GET("deletePlaylist")
    Call<ApiResponse> deletePlaylist(@Query("id") String id);
}
