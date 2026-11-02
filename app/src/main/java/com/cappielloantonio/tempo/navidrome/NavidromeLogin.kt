package com.cappielloantonio.tempo.navidrome

import com.cappielloantonio.tempo.util.AppExecutors
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.util.Util
import okhttp3.OkHttpClient
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.function.Consumer

/**
 * Signs in to Navidrome's own API once the Subsonic login has succeeded, and keeps the token for
 * the library sync. A failure blocks the login, with the server's reason.
 */
object NavidromeLogin {
    @VisibleForTesting
    @JvmStatic
    var client: OkHttpClient by lazySettable { SubsonicHttpClient.nativeClient }

    @VisibleForTesting
    @JvmStatic
    var worker: Executor = AppExecutors.io()

    @VisibleForTesting
    @JvmStatic
    var mainThread: Executor = Executor { Handler(Looper.getMainLooper()).post(it) }

    /** Tests point the login at a fake Navidrome. */
    @VisibleForTesting
    @JvmStatic
    var addressOverride: String? = null

    /**
     * Logs in off the main thread; answers on it with null on success (the token then stored for
     * [serverId] and [user]) or the reason it failed.
     */
    @JvmStatic
    fun signIn(serverId: String, user: String, password: String?, address: String?, onDone: Consumer<String?>) {
        val target = addressOverride ?: address
        val api = client
        worker.execute {
            var token: String? = null
            val failure = try {
                token = NativeApi(
                    client = api,
                    baseUrl = { target },
                    credentials = { Credentials(user, password ?: "") },
                    tokens = object : TokenStore {
                        override fun get(): String? = null
                        override fun set(token: String?) {}
                    },
                    subsonicParams = { emptyMap() },
                    serverVersion = { null },
                ).login()
                null
            } catch (e: NativeApiException.Retryable) {
                Util.redactCredentials(e.cause?.message ?: e.message)
            } catch (e: NativeApiException) {
                e.message
            } catch (e: RuntimeException) {
                Util.redactCredentials(e.toString())
            }
            // Preferences are written on the main thread, as everywhere else
            mainThread.execute {
                if (failure == null) PreferencesTokenStore(serverId, user).set(token)
                onDone.accept(failure)
            }
        }
    }

    /** A var whose first read builds its value (the shared native client needs the app to have started). */
    private fun <T : Any> lazySettable(initial: () -> T) = object : kotlin.properties.ReadWriteProperty<Any?, T> {
        private var value: T? = null
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>): T = value ?: initial().also { value = it }
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: T) {
            this.value = value
        }
    }
}
