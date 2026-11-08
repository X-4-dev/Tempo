package com.cappielloantonio.tempo.subsonic.api.bookmarks;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import java.util.List;
import retrofit2.Call;
import retrofit2.http.Field;
import retrofit2.http.FormUrlEncoded;
import retrofit2.http.GET;
import retrofit2.http.POST;

public interface BookmarksService {
    @GET("getPlayQueue")
    Call<ApiResponse> getPlayQueue();

    /**
     * A form POST: every song id in the address went over a proxy's header limit (nginx's 8 KB,
     * about 300 songs) and the queue wasn't saved (v1 review NET-4). Navidrome reads the form as
     * it reads the query; the credentials stay in the address.
     */
    @FormUrlEncoded
    @POST("savePlayQueue")
    Call<ApiResponse> savePlayQueue(@Field("id") List<String> ids, @Field("current") String current, @Field("position") long position);
}
