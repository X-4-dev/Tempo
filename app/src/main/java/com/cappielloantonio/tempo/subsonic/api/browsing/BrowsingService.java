package com.cappielloantonio.tempo.subsonic.api.browsing;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

public interface BrowsingService {
    @GET("getArtist")
    Call<ApiResponse> getArtist(@Query("id") String id);

    @GET("getAlbum")
    Call<ApiResponse> getAlbum(@Query("id") String id);

    @GET("getSong")
    Call<ApiResponse> getSong(@Query("id") String id);

    @GET("getAlbumInfo2")
    Call<ApiResponse> getAlbumInfo2(@Query("id") String id);

}
