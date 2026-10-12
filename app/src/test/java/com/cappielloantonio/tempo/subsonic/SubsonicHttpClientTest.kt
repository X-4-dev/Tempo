package com.cappielloantonio.tempo.subsonic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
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
    fun clientsKeepTheBaseInterceptorsAndTimeouts() {
        val client = SubsonicHttpClient.derive(base)

        assertEquals(base.interceptors, client.interceptors)
        assertEquals(base.readTimeoutMillis, client.readTimeoutMillis)
        assertEquals(base.callTimeoutMillis, client.callTimeoutMillis)
    }
}
