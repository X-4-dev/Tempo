package com.cappielloantonio.tempo.util

import android.net.Uri
import com.cappielloantonio.tempo.database.dao.DownloadDao
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakeSubsonic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`

/** Where a song is played from offline: its download row's file, or the server's download URL. */
class MusicUtilDownloadUriTest {
    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase
    private lateinit var uris: MockedStatic<Uri>

    // What reached Uri.parse (android.jar's Uri does nothing in unit tests)
    private val parsed = mutableListOf<String>()

    @Before
    fun setUp() {
        server = FakeSubsonic()
        `when`(server.subsonic.url).thenReturn("http://host/rest/")
        `when`(server.subsonic.params).thenReturn(mapOf("u" to "me", "v" to "1.16.1"))
        database = FakeDatabase()
        uris = mockStatic(Uri::class.java)
        uris.`when`<Uri> { Uri.parse(anyString()) }.thenAnswer {
            parsed.add(it.getArgument(0))
            null
        }
    }

    @After
    fun tearDown() {
        uris.close()
        database.close()
        server.close()
    }

    private fun stored(downloadUri: String?) {
        // The downloads are read into memory (DownloadIndex), all at once
        com.cappielloantonio.tempo.repository.DownloadIndex.resetForTesting()
        `when`(database.dao(DownloadDao::class.java).every).thenReturn(listOf(Download("s").apply { this.downloadUri = downloadUri }))
    }

    @Test
    fun aDownloadedSongPlaysFromItsFile() {
        stored("content://media/external/audio/7")

        MusicUtil.getDownloadUri("s")

        assertEquals(listOf("content://media/external/audio/7"), parsed)
    }

    @Test
    fun aSongWithoutADownloadRowIsDownloadedFromTheServer() {
        MusicUtil.getDownloadUri("s")

        assertEquals(listOf("http://host/rest/download?u=me&v=1.16.1&id=s"), parsed)
    }

    @Test
    fun aDownloadRowWithoutAUriFallsBackToTheServer() {
        // A row stored without download_uri (null), which threw
        stored(null)
        MusicUtil.getDownloadUri("s")

        stored("")
        MusicUtil.getDownloadUri("s")

        assertEquals(listOf("http://host/rest/download?u=me&v=1.16.1&id=s", "http://host/rest/download?u=me&v=1.16.1&id=s"), parsed)
    }
}
