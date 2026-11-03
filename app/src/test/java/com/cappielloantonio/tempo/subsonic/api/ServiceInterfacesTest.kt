package com.cappielloantonio.tempo.subsonic.api

import com.cappielloantonio.tempo.subsonic.api.albumsonglist.AlbumSongListService
import com.cappielloantonio.tempo.subsonic.api.bookmarks.BookmarksService
import com.cappielloantonio.tempo.subsonic.api.browsing.BrowsingService
import com.cappielloantonio.tempo.subsonic.api.mediaannotation.MediaAnnotationService
import com.cappielloantonio.tempo.subsonic.api.mediaretrieval.MediaRetrievalService
import com.cappielloantonio.tempo.subsonic.api.open.OpenService
import com.cappielloantonio.tempo.subsonic.api.playlist.PlaylistService
import com.cappielloantonio.tempo.subsonic.api.searching.SearchingService
import com.cappielloantonio.tempo.subsonic.api.sharing.SharingService
import com.cappielloantonio.tempo.subsonic.api.system.SystemService
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.http.GET
import retrofit2.http.POST

/**
 * Every method of a Retrofit service is an endpoint. A Java default method on one works on the JVM
 * (so every unit test passed), but in the R8 release build its body was moved off the interface and
 * Retrofit's proxy took it for an endpoint without an HTTP annotation: Home crashed on start with
 * "HTTP method annotation is required" (emulator check J1, 2026-11-03). Helpers go in [InFolder].
 */
class ServiceInterfacesTest {
    private val services = listOf(
        AlbumSongListService::class.java, BookmarksService::class.java, BrowsingService::class.java,
        MediaAnnotationService::class.java, MediaRetrievalService::class.java, OpenService::class.java,
        PlaylistService::class.java, SearchingService::class.java, SharingService::class.java, SystemService::class.java,
    )

    @Test
    fun noServiceHasADefaultMethod() {
        val defaults = services.flatMap { s -> s.declaredMethods.filter { it.isDefault }.map { "${s.simpleName}.${it.name}" } }
        assertEquals(emptyList<String>(), defaults)
    }

    @Test
    fun everyServiceMethodNamesItsHttpMethod() {
        val bare = services.flatMap { s ->
            s.declaredMethods.filter { !it.isSynthetic && it.getAnnotation(GET::class.java) == null && it.getAnnotation(POST::class.java) == null }
                .map { "${s.simpleName}.${it.name}" }
        }
        assertEquals(emptyList<String>(), bare)
    }
}
