package com.cappielloantonio.tempo.subsonic.api.sharing;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

public interface SharingService {
    @GET("getShares")
    Call<ApiResponse> getShares();

    @GET("createShare")
    Call<ApiResponse> createShare(@Query("id") String id, @Query("description") String description, @Query("expires") Long expires);

    @GET("updateShare")
    Call<ApiResponse> updateShare(@Query("id") String id, @Query("description") String description, @Query("expires") Long expires);

    @GET("deleteShare")
    Call<ApiResponse> deleteShare(@Query("id") String id);
}
