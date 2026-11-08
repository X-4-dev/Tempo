package com.cappielloantonio.tempo.util.prefs

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.IOException
import java.security.GeneralSecurityException

/**
 * Passwords, encrypted with a key held by the Android Keystore (v1 review NET-9): the login in use
 * and each saved server's. The key can't leave the phone, so a store that can no longer be read
 * (its key is gone) is started afresh and the user signs in again; passwords never fall back to
 * plain text.
 */
object SecretStore {
    private const val TAG = "SecretStore"
    private const val FILE = "tempo_secrets"
    private const val PASSWORD = "password"
    private const val SERVER_PASSWORD = "server_password_"

    @JvmStatic
    fun open(context: Context): SharedPreferences =
        try {
            create(context)
        } catch (e: GeneralSecurityException) {
            startAfresh(context, e)
        } catch (e: IOException) {
            startAfresh(context, e)
        }

    private fun startAfresh(context: Context, cause: Exception): SharedPreferences {
        Log.w(TAG, "The password store can't be read: starting a new one", cause)
        context.deleteSharedPreferences(FILE)
        return create(context)
    }

    private fun create(context: Context): SharedPreferences =
        EncryptedSharedPreferences.create(
            context,
            FILE,
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )

    /**
     * Moves a password an earlier build saved in the plain settings. [secrets] is only asked for
     * when there is one: opening the store is a Keystore call, not worth making on every start.
     */
    @JvmStatic
    fun movePassword(settings: SharedPreferences, secrets: () -> SharedPreferences) {
        val password = settings.getString(PASSWORD, null) ?: return
        secrets().edit().putString(PASSWORD, password).commit()
        settings.edit().remove(PASSWORD).apply()
    }

    /** The saved server's password; empty when there is none. */
    @JvmStatic
    fun serverPassword(secrets: SharedPreferences, serverId: String): String =
        secrets.getString(SERVER_PASSWORD + serverId, null) ?: ""

    /** @param password null deletes it */
    @JvmStatic
    fun setServerPassword(secrets: SharedPreferences, serverId: String, password: String?) {
        secrets.edit().apply {
            if (password == null) remove(SERVER_PASSWORD + serverId) else putString(SERVER_PASSWORD + serverId, password)
        }.apply()
    }
}
