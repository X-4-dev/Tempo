package com.cappielloantonio.tempo.subsonic

import okhttp3.CookieJar
import okhttp3.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SubsonicHttpClientTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val base by lazy { SubsonicHttpClient.build(folder.root) }

    @Test
    fun clientsShareOneConnectionPool() {
        assertSame(SubsonicHttpClient.derive(base).connectionPool, SubsonicHttpClient.derive(base).connectionPool)
    }

    @Test
    fun clientsShareOneCache() {
        assertSame(SubsonicHttpClient.derive(base).cache, SubsonicHttpClient.derive(base).cache)
    }

    @Test
    fun eachClientKeepsItsOwnDispatcher() {
        assertNotSame(SubsonicHttpClient.derive(base).dispatcher, SubsonicHttpClient.derive(base).dispatcher)
    }

    @Test
    fun coversAndStreamsShareTheApiConnectionPool() {
        val connections = SubsonicHttpClient.connections()
        val api = SubsonicHttpClient.derive(SubsonicHttpClient.build(folder.root, connections))

        assertSame(api.connectionPool, SubsonicHttpClient.images(connections).connectionPool)
        assertSame(api.connectionPool, SubsonicHttpClient.media(connections).connectionPool)
    }

    @Test
    fun everyClientGoesThroughTheConnectionGate() {
        val connections = SubsonicHttpClient.connections()
        val gate = connections.interceptors.single()
        val networkGate = connections.networkInterceptors.single()

        for (client in listOf(
            SubsonicHttpClient.build(folder.root, connections),
            SubsonicHttpClient.images(connections),
        )) {
            // First, so a call waits before the API's logging and offline cache handle it
            assertSame(gate, client.interceptors.first())
            assertSame(networkGate, client.networkInterceptors.single())
        }
    }

    @Test
    fun streamsStayOnHttp1AndOffTheGate() {
        val media = SubsonicHttpClient.media(SubsonicHttpClient.connections())

        // HTTP/2 would let the server run up to 16 MB ahead of the player, thrown away on a skip
        assertEquals(listOf(Protocol.HTTP_1_1), media.protocols)
        // Its HTTP/1.1 connections would otherwise turn the gate off for the API
        assertTrue(media.interceptors.isEmpty())
        assertTrue(media.networkInterceptors.isEmpty())
    }

    @Test
    fun coversKeepTheirShortTimeoutsAndNoApiInterceptors() {
        val images = SubsonicHttpClient.images(SubsonicHttpClient.connections())

        assertEquals(2500, images.connectTimeoutMillis)
        assertEquals(2500, images.readTimeoutMillis)
        assertEquals(0, images.callTimeoutMillis)
        assertEquals(1, images.interceptors.size)
        assertNull(images.cache)
    }

    @Test
    fun streamsHaveNoCallTimeoutAndKeepCookies() {
        val media = SubsonicHttpClient.media(SubsonicHttpClient.connections())

        // A stream is read for as long as the song plays; the API's two-minute limit would cut it
        assertEquals(0, media.callTimeoutMillis)
        assertEquals(8000, media.connectTimeoutMillis)
        assertEquals(8000, media.readTimeoutMillis)
        assertNotSame(CookieJar.NO_COOKIES, media.cookieJar)
        assertNull(media.cache)
    }

    @Test
    fun clientsKeepTheBaseInterceptorsAndTimeouts() {
        val client = SubsonicHttpClient.derive(base)

        assertEquals(base.interceptors, client.interceptors)
        assertEquals(base.readTimeoutMillis, client.readTimeoutMillis)
        assertEquals(base.callTimeoutMillis, client.callTimeoutMillis)
    }
}
