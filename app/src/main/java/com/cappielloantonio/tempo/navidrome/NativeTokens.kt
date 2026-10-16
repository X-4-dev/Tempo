package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.util.Preferences

/** Where the native API's token is kept between requests. */
interface TokenStore {
    fun get(): String?
    fun set(token: String?)
}

/** The token in Preferences, one per server and user (not in tempo_db: no schema change). */
class PreferencesTokenStore(private val serverId: String, private val user: String) : TokenStore {
    override fun get(): String? = Preferences.getNativeToken(serverId, user)

    override fun set(token: String?) = Preferences.setNativeToken(serverId, user, token)
}
