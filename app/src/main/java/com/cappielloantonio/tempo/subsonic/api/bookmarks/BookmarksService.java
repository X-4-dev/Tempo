package com.cappielloantonio.tempo.subsonic.api.bookmarks;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import java.util.List;
import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

public interface BookmarksService {
    @GET("getPlayQueue")
    Call<ApiResponse> getPlayQueue();

    @GET("savePlayQueue")
    Call<ApiResponse> savePlayQueue(@Query("id") List<String> ids, @Query("current") String current, @Query("position") long position);
}
