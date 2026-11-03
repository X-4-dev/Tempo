package com.cappielloantonio.tempo.subsonic.api.searching;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

public interface SearchingService {
    @GET("search2")
    Call<ApiResponse> search2(@Query("query") String query, @Query("songCount") int songCount, @Query("albumCount") int albumCount, @Query("artistCount") int artistCount);

    @GET("search3")
    Call<ApiResponse> search3InFolder(@Query("query") String query, @Query("songCount") int songCount, @Query("albumCount") int albumCount, @Query("artistCount") int artistCount, @Query("musicFolderId") String musicFolderId);

}
