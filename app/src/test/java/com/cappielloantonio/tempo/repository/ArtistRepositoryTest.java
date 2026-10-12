package com.cappielloantonio.tempo.repository;

import static org.junit.Assert.assertEquals;

import com.cappielloantonio.tempo.subsonic.models.AlbumID3;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class ArtistRepositoryTest {

    private static AlbumID3 albumBy(String artistId) {
        AlbumID3 album = new AlbumID3();
        album.setArtistId(artistId);
        return album;
    }

    @Test
    public void sampleIdsKeepAlbumOrder() {
        List<AlbumID3> albums = Arrays.asList(albumBy("b"), albumBy("a"), albumBy("c"));

        assertEquals(Arrays.asList("b", "a", "c"), ArtistRepository.sampleArtistIds(albums, 10));
    }

    @Test
    public void sampleIdsDropDuplicateArtists() {
        List<AlbumID3> albums = Arrays.asList(albumBy("a"), albumBy("b"), albumBy("a"));

        assertEquals(Arrays.asList("a", "b"), ArtistRepository.sampleArtistIds(albums, 10));
    }

    @Test
    public void sampleIdsSkipAlbumsWithoutArtist() {
        List<AlbumID3> albums = Arrays.asList(albumBy(null), albumBy(""), albumBy("a"));

        assertEquals(Collections.singletonList("a"), ArtistRepository.sampleArtistIds(albums, 10));
    }

    @Test
    public void sampleIdsStopAtSize() {
        List<AlbumID3> albums = Arrays.asList(albumBy("a"), albumBy("b"), albumBy("c"));

        assertEquals(Arrays.asList("a", "b"), ArtistRepository.sampleArtistIds(albums, 2));
    }

    @Test
    public void sampleIdsOfNoAlbumsIsEmpty() {
        assertEquals(Collections.emptyList(), ArtistRepository.sampleArtistIds(null, 10));
    }
}
