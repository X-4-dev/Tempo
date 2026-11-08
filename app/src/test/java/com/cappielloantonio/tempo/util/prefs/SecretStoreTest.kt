package com.cappielloantonio.tempo.util.prefs

import com.cappielloantonio.tempo.testing.FakePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** The login's password leaves the plain settings file (v1 review NET-9). */
class SecretStoreTest {
    private val settings = FakePreferences()
    private val secrets = FakePreferences()

    @Test
    fun aPasswordInTheSettingsMovesToTheSecrets() {
        settings.edit().putString("password", "sesame").putString("user", "anna").apply()

        SecretStore.movePassword(settings) { secrets }

        assertEquals("sesame", secrets.getString("password", null))
        assertFalse(settings.contains("password"))
        assertEquals("anna", settings.getString("user", null))
    }

    @Test
    fun withNoPasswordInTheSettingsTheSecretsAreNotOpened() {
        secrets.edit().putString("password", "kept").apply()

        SecretStore.movePassword(settings) { throw AssertionError("opening the store costs a Keystore call") }

        assertEquals("kept", secrets.getString("password", null))
    }

    @Test
    fun aLostStoreEndsTheLoginButKeepsTheOtherSettings() {
        settings.edit().putString("token", "t").putString("salt", "s").putString("native_token_s1_anna", "n").putString("native_token_s2_bob", "m").putString("user", "anna").apply()

        SecretStore.forgetLogin(settings)

        assertFalse(settings.contains("token"))
        assertFalse(settings.contains("salt"))
        assertFalse(settings.contains("native_token_s1_anna"))
        assertFalse(settings.contains("native_token_s2_bob"))
        assertEquals("anna", settings.getString("user", null))
    }

    @Test
    fun eachServerHasItsOwnPassword() {
        SecretStore.setServerPassword(secrets, "a", "one")
        SecretStore.setServerPassword(secrets, "b", "two")

        assertEquals("one", SecretStore.serverPassword(secrets, "a"))
        assertEquals("two", SecretStore.serverPassword(secrets, "b"))

        SecretStore.setServerPassword(secrets, "a", null)
        assertNull(secrets.getString("server_password_a", null))
        assertEquals("", SecretStore.serverPassword(secrets, "a"))
    }
}
