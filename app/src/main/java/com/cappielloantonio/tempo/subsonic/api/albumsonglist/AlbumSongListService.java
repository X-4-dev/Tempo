package com.cappielloantonio.tempo.subsonic.api.albumsonglist;

import com.cappielloantonio.tempo.subsonic.base.ApiResponse;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

public interface AlbumSongListService {
    @GET("getAlbumList2")
    Call<ApiResponse> getAlbumList2InFolder(@Query("type") String type, @Query("size") int size, @Query("offset") int offset, @Query("fromYear") Integer fromYear, @Query("toYear") Integer toYear, @Query("musicFolderId") String musicFolderId);

    @GET("getStarred2")
    Call<ApiResponse> getStarred2();




}
