package com.cappielloantonio.tempo.subsonic.api;

import com.cappielloantonio.tempo.subsonic.api.albumsonglist.AlbumSongListService;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.util.Preferences;

import retrofit2.Call;

/**
 * Requests in the music folder chosen in Settings (all of them when none is). They were default
 * methods on the services, which R8 broke in release builds: every method of a Retrofit service
 * must be an endpoint (ServiceInterfacesTest).
 */
public final class InFolder {
    private InFolder() {
    }

    public static Call<ApiResponse> getAlbumList2(AlbumSongListService service, String type, int size, int offset, Integer fromYear, Integer toYear) {
        return service.getAlbumList2InFolder(type, size, offset, fromYear, toYear, Preferences.getActiveMusicFolderId());
    }
}
