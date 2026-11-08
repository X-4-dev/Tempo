package com.cappielloantonio.tempo.util.prefs

import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension

/** The server and account: addresses, credentials, what the server told us (code health ARCH-2). */
object ServerPrefs {
    private const val SERVER = "server"
    private const val USER = "user"
    private const val PASSWORD = "password"
    private const val TOKEN = "token"
    private const val SALT = "salt"
    private const val SERVER_ID = "server_id"
    private const val OPEN_SUBSONIC = "open_subsonic"
    private const val OPEN_SUBSONIC_EXTENSIONS = "open_subsonic_extensions"
    private const val LOCAL_ADDRESS = "local_address"
    private const val IN_USE_SERVER_ADDRESS = "in_use_server_address"
    private const val NEXT_SERVER_SWITCH = "next_server_switch"
    private const val SERVER_UNREACHABLE = "server_unreachable"
    private const val SIGN_IN_AGAIN_ASKED = "sign_in_again_asked"
    private const val ACTIVE_MUSIC_FOLDER_ID = "active_music_folder_id"
    private const val NATIVE_TOKEN = "native_token"
    private const val SERVER_VERSION = "server_version"
    private const val LOGIN_PENDING = "login_pending"

    const val MUSIC_FOLDER_ALL = "default"

    var server by nullableStringPref(SERVER)
    var user by nullableStringPref(USER)
    var storedPassword by secretStringPref(PASSWORD)
    var token by nullableStringPref(TOKEN)
    var salt by nullableStringPref(SALT)
    var serverId by nullableStringPref(SERVER_ID)
    var isOpenSubsonic by booleanPref(OPEN_SUBSONIC, false)
    var openSubsonicExtensions by nullableStringPref(OPEN_SUBSONIC_EXTENSIONS)
    var localAddress by nullableStringPref(LOCAL_ADDRESS)
    var serverVersion by nullableStringPref(SERVER_VERSION)

    /**
     * The saved login is being checked with the server: its details are stored first (the request
     * reads them), so they aren't a login yet. A rotation or a killed app meanwhile opens the login
     * page, not Home (SessionController.hasCredentials).
     */
    var loginPending by booleanPref(LOGIN_PENDING, false)

    private var storedInUseAddress by nullableStringPref(IN_USE_SERVER_ADDRESS)
    private val nextSwitch = Stamp(NEXT_SERVER_SWITCH, 15_000)
    private val unreachableAsked = Stamp(SERVER_UNREACHABLE, 86_400_000)
    private val signInAgainAsked = Stamp(SIGN_IN_AGAIN_ASKED, 86_400_000)

    val password: String? get() = storedPassword

    fun setOpenSubsonicExtensions(extensions: List<OpenSubsonicExtension>) {
        openSubsonicExtensions = PrefStore.gson.toJson(extensions)
    }

    var inUseServerAddress: String?
        get() = storedInUseAddress?.takeIf { it.isNotBlank() } ?: server
        set(value) {
            storedInUseAddress = value
        }

    fun switchInUseServerAddress() {
        storedInUseAddress = if (inUseServerAddress == server) localAddress else server
    }

    /**
     * Called once per process start. The address in use is not trusted across a restart: if the
     * local one was in use when the app was last open, starting there away from home sent every
     * request to an address with no route until it timed out. Start on the public address and let
     * the first probe, due at once, move to the local one if it answers.
     */
    fun startOnPublicAddress() {
        PrefStore.edit {
            remove(IN_USE_SERVER_ADDRESS)
            nextSwitch.clear(this)
        }
    }

    fun isServerSwitchable(): Boolean = nextSwitch.hasPassed() && !server.isNullOrEmpty() && !localAddress.isNullOrEmpty()

    fun setServerSwitchableTimer() = nextSwitch.mark()

    fun showServerUnreachableDialog(): Boolean = unreachableAsked.hasPassed()

    fun setServerUnreachableDatetime() = unreachableAsked.mark()

    /** Whether the "sign in again" question may be asked: not within a day of a "Not now" (NET-6). */
    fun showSignInAgainDialog(): Boolean = signInAgainAsked.hasPassed()

    fun setSignInAgainAsked() = signInAgainAsked.mark()

    /**
     * A folder id means nothing on a server that did not issue it, so each server keeps its own.
     *
     * [ACTIVE_MUSIC_FOLDER_ID] stays the ListPreference's key and holds only what that widget is
     * displaying. It is a separate store, and the two agree only because the settings screen
     * copies this value into the widget on every resume.
     */
    private fun activeMusicFolderKey(): String? {
        val id = serverId ?: return null
        return ACTIVE_MUSIC_FOLDER_ID + "_" + id
    }

    /**
     * Null means every library, the default and the behaviour before this setting existed. The
     * ListPreference stores the sentinel "default" for it, same as the language preference.
     */
    var activeMusicFolderId: String?
        get() {
            val key = activeMusicFolderKey() ?: return null
            val stored = PrefStore.prefs.getString(key, MUSIC_FOLDER_ALL)
            return if (stored == null || stored == MUSIC_FOLDER_ALL) null else stored
        }
        set(value) {
            val key = activeMusicFolderKey() ?: return
            PrefStore.edit { putString(key, value ?: MUSIC_FOLDER_ALL) }
        }

    /** Navidrome native API token (JWT) for this server and user; null when none. */
    fun nativeToken(serverId: String, user: String): String? = PrefStore.prefs.getString(nativeTokenKey(serverId, user), null)

    fun setNativeToken(serverId: String, user: String, token: String?) {
        PrefStore.edit { putString(nativeTokenKey(serverId, user), token) }
    }

    fun clearNativeToken(serverId: String, user: String) {
        PrefStore.edit { remove(nativeTokenKey(serverId, user)) }
    }

    /** Every user's native token for this server (the server is being deleted). */
    fun clearNativeTokens(serverId: String) {
        val prefix = NATIVE_TOKEN + "_" + serverId + "_"
        val keys = PrefStore.prefs.all.keys.filter { it.startsWith(prefix) }
        PrefStore.edit { keys.forEach { remove(it) } }
    }

    private fun nativeTokenKey(serverId: String, user: String): String = NATIVE_TOKEN + "_" + serverId + "_" + user
}
