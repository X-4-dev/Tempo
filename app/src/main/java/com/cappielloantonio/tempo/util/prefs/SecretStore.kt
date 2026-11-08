package com.cappielloantonio.tempo.util.prefs

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.preference.PreferenceManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException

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
        } catch (e: ProviderException) {
            // How the Keystore reports many of its failures: unchecked
            startAfresh(context, e)
        }

    private fun startAfresh(context: Context, cause: Exception): SharedPreferences {
        Log.w(TAG, "The password store can't be read: starting a new one", cause)
        context.deleteSharedPreferences(FILE)
        deleteMasterKey()
        forgetLogin(PreferenceManager.getDefaultSharedPreferences(context))
        return create(context)
    }

    /**
     * Without its password a login can't sign in to Navidrome again: left in place, the token would
     * keep the app "signed in" while the library sync fails once the session expires.
     */
    @JvmStatic
    fun forgetLogin(settings: SharedPreferences) {
        val editor = settings.edit().remove("token").remove("salt")
        // One per login: native_token_<server>_<user>
        settings.all.keys.filter { it.startsWith("native_token_") }.forEach(editor::remove)
        editor.apply()
    }

    // Left in place, a damaged key would fail the new store the same way
    private fun deleteMasterKey() {
        try {
            KeyStore.getInstance("AndroidKeyStore").run {
                load(null)
                deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            }
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "The password store's key could not be deleted", e)
        } catch (e: IOException) {
            Log.w(TAG, "The password store's key could not be deleted", e)
        }
    }

    /** The value at [key]; null when there is none, or it can't be decrypted (sign in again, no crash). */
    @JvmStatic
    fun read(secrets: SharedPreferences, key: String): String? =
        try {
            secrets.getString(key, null)
        } catch (e: SecurityException) {
            Log.w(TAG, "A stored password can't be decrypted", e)
            null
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
        // The plain copy stays until the encrypted one is on disk
        if (secrets().edit().putString(PASSWORD, password).commit()) settings.edit().remove(PASSWORD).apply()
    }

    /** The saved server's password; empty when there is none. */
    @JvmStatic
    fun serverPassword(secrets: SharedPreferences, serverId: String): String =
        read(secrets, SERVER_PASSWORD + serverId) ?: ""

    /** As [setServerPassword], on disk when it returns: for a caller that next deletes the only other copy. */
    @JvmStatic
    fun moveServerPassword(secrets: SharedPreferences, serverId: String, password: String): Boolean =
        secrets.edit().putString(SERVER_PASSWORD + serverId, password).commit()

    /** @param password null deletes it */
    @JvmStatic
    fun setServerPassword(secrets: SharedPreferences, serverId: String, password: String?) {
        secrets.edit().apply {
            if (password == null) remove(SERVER_PASSWORD + serverId) else putString(SERVER_PASSWORD + serverId, password)
        }.apply()
    }
}
