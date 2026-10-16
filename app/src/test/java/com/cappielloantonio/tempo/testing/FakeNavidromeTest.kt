package com.cappielloantonio.tempo.testing

import com.google.gson.JsonArray
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class FakeNavidromeTest {
    private val fake = FakeNavidrome()
    private val client = OkHttpClient()

    @After
    fun tearDown() {
        fake.close()
    }

    private fun get(pathAndQuery: String): Response = client.newCall(
        Request.Builder().url(fake.baseUrl + pathAndQuery).header("x-nd-authorization", "Bearer ${fake.token}").build()
    ).execute()

    private fun ids(response: Response): List<String> = response.use {
        (JsonParser.parseString(it.body.string()) as JsonArray).map { row -> row.asJsonObject["id"].asString }
    }

    @Test
    fun servesSlicesInListOrderWithTheTotal() {
        listOf("s1", "s2", "s3", "s4", "s5").forEach { fake.songs += fake.song(it, "a1") }

        val response = get("/api/song?_start=1&_end=3")

        assertEquals("5", response.header("X-Total-Count"))
        assertEquals(listOf("s2", "s3"), ids(response))
    }

    @Test
    fun filtersByAlbumIdAndId() {
        fake.songs += listOf(fake.song("s1", "a1"), fake.song("s2", "a2"), fake.song("s3", "a3"))
        fake.albums += listOf(fake.album("a1"), fake.album("a2"), fake.album("a3"))

        assertEquals(listOf("s1", "s3"), ids(get("/api/song?album_id=a1&album_id=a3&_start=0&_end=10")))
        assertEquals(listOf("a2", "a3"), ids(get("/api/album?id=a3&id=a2&_start=0&_end=10")))
    }

    @Test
    fun sortsAlbumsByImportedAtNewestFirst() {
        fake.albums += listOf(
            fake.album("a1", importedAt = "2026-10-01T00:00:00Z"),
            fake.album("a2", importedAt = "2026-10-03T00:00:00Z"),
            fake.album("a3", importedAt = "2026-10-02T00:00:00Z"),
        )

        assertEquals(listOf("a2", "a3", "a1"), ids(get("/api/album?_sort=importedAt&_order=DESC&_start=0&_end=10")))
    }

    @Test
    fun everyAnswerCarriesTheToken() {
        fake.genres += fake.genre("g1", "Rock")

        get("/api/genre").use { assertEquals(fake.token, it.header("X-Nd-Authorization")) }
        get("/api/song?_start=0&_end=1").use { assertEquals(fake.token, it.header("X-Nd-Authorization")) }
    }

    @Test
    fun aRequestWithoutTheTokenIsRefused() {
        val response = client.newCall(Request.Builder().url(fake.baseUrl + "/api/song?_start=0&_end=1").build()).execute()

        response.use { assertEquals(401, it.code) }
    }
}
