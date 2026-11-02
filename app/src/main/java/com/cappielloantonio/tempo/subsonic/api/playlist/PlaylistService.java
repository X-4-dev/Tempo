package com.cappielloantonio.tempo.subsonic.api.playlist;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import java.util.ArrayList;
import retrofit2.Call;
import retrofit2.http.GET;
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

    @GET("deletePlaylist")
    Call<ApiResponse> deletePlaylist(@Query("id") String id);
}
