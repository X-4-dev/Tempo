package com.cappielloantonio.tempo.subsonic.api.browsing;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.util.Preferences;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

public interface BrowsingService {
    @GET("getMusicFolders")
    Call<ApiResponse> getMusicFolders();

    @GET("getIndexes")
    Call<ApiResponse> getIndexes(@Query("musicFolderId") String musicFolderId, @Query("ifModifiedSince") Long ifModifiedSince);

    @GET("getMusicDirectory")
    Call<ApiResponse> getMusicDirectory(@Query("id") String id);

    @GET("getGenres")
    Call<ApiResponse> getGenres();

    @GET("getArtists")
    Call<ApiResponse> getArtistsInFolder(@Query("musicFolderId") String musicFolderId);

    @GET("getArtist")
    Call<ApiResponse> getArtist(@Query("id") String id);

    @GET("getAlbum")
    Call<ApiResponse> getAlbum(@Query("id") String id);

    @GET("getSong")
    Call<ApiResponse> getSong(@Query("id") String id);

    @GET("getArtistInfo")
    Call<ApiResponse> getArtistInfo(@Query("id") String id);

    @GET("getArtistInfo2")
    Call<ApiResponse> getArtistInfo2(@Query("id") String id);

    @GET("getAlbumInfo")
    Call<ApiResponse> getAlbumInfo(@Query("id") String id);

    @GET("getAlbumInfo2")
    Call<ApiResponse> getAlbumInfo2(@Query("id") String id);

    @GET("getSimilarSongs")
    Call<ApiResponse> getSimilarSongs(@Query("id") String id, @Query("count") int count);

    @GET("getSimilarSongs2")
    Call<ApiResponse> getSimilarSongs2(@Query("id") String id, @Query("count") int count);

    @GET("getTopSongs")
    Call<ApiResponse> getTopSongs(@Query("artist") String artist, @Query("count") int count);

    /** In the music folder chosen in Settings (all of them when none is). */
    default Call<ApiResponse> getArtists() {
        return getArtistsInFolder(Preferences.getActiveMusicFolderId());
    }
}
