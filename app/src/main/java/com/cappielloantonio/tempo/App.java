package com.cappielloantonio.tempo;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.helper.ThemeHelper;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRunner;
import com.cappielloantonio.tempo.subsonic.Subsonic;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
import com.cappielloantonio.tempo.subsonic.SubsonicPreferences;
import com.cappielloantonio.tempo.util.AccountScope;
import com.cappielloantonio.tempo.util.AppLocale;
import com.cappielloantonio.tempo.util.DebugChecks;
import com.cappielloantonio.tempo.util.FreshStart;
import com.cappielloantonio.tempo.util.Preferences;

public class App extends Application implements androidx.work.Configuration.Provider {
    private static App instance;
    private static Context context;
    private SharedPreferences secrets;
    // Read from the queue thread, workers and OkHttp's threads while the main thread replaces it
    private static volatile Subsonic subsonic;
    // The server and user the shared client was made for: another pair is another account (NET-2)
    private static String subsonicAccount;
    private static SharedPreferences preferences;

    /**
     * WorkManager's configuration, read when it is first used (on-demand initialisation): its
     * start-up initializer is removed in the manifest, which took 59 ms before the first frame
     * (code health PERF-3). The defaults, as before.
     */
    @NonNull
    @Override
    public androidx.work.Configuration getWorkManagerConfiguration() {
        return new androidx.work.Configuration.Builder().build();
    }

    private final AppLocale.Holder locale = new AppLocale.Holder();

    /**
     * In the in-app language on Android 11 and 12 too, where AppCompat applies it only to its
     * activities: queue names, toasts, notifications and the workers' texts read their strings
     * here (v1 review UTIL-3).
     */
    @Override
    public Resources getResources() {
        return locale.resources(getBaseContext(), super.getResources());
    }

    @Override
    public void onCreate() {
        super.onCreate();

        // First: whatever start-up code reads a setting finds this application (v1 review UTIL-8)
        instance = this;
        context = getApplicationContext();

        // Debug builds log main-thread disk and network use, and leaks (T-8); first, so start-up's own is counted
        if (BuildConfig.DEBUG) DebugChecks.install();

        // First: an update that resets the app must do so before anything reads a preference or opens a database
        FreshStart.runIfDue(getApplicationContext());

        SharedPreferences sharedPreferences = PreferenceManager.getDefaultSharedPreferences(getApplicationContext());
        String themePref = sharedPreferences.getString(Preferences.THEME, ThemeHelper.DEFAULT_MODE);
        ThemeHelper.applyTheme(themePref);

        // The download table, read into memory off the main thread before anything looks a file up (DATA-8)
        com.cappielloantonio.tempo.repository.DownloadIndex.load();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);

        // Before anything reads the password: an earlier build kept these in plain text (v1 review NET-9)
        com.cappielloantonio.tempo.util.prefs.SecretStore.movePassword(preferences, this::getSecrets);
        com.cappielloantonio.tempo.repository.ServerRepository.movePasswords();

        // Before any request: no screen or service may start on an untested local address
        Preferences.startOnPublicAddress();
        // Leaving or reaching home moves between the local and public addresses with no screen open (NET-2)
        com.cappielloantonio.tempo.subsonic.ServerAddress.start(context);

        // Generations that waited for the library run when its songs are ready, without starting playback.
        // Set before the library opens: reading its state runs them too when the songs are ready already
        LocalLibrary.get().setOnSongsReady(() -> GeneratorRunner.get().later(GeneratorRunner::libraryReady));

        // A saved login's local library (a new login opens it once it has succeeded, in LoginFragment).
        // Not one still being checked when the app was killed: unproven, it gets no library file
        if (!Preferences.isLoginPending()) LocalLibrary.get().activate(Preferences.getServerId(), Preferences.getUser());

        // The build type's own start-up work: a release build clears what a debug build left (LIB-X1)
        DebugTools.onAppStart(context);
    }

    public static App getInstance() {
        if (instance == null) throw new IllegalStateException("App.getInstance() before Application.onCreate");
        return instance;
    }

    public static Context getContext() {
        if (context == null) return getInstance();
        return context;
    }

    public static Subsonic getSubsonicClientInstance(boolean override) {
        Subsonic shared = subsonic;
        if (shared == null || override) return replaceSubsonicClient(override);
        return shared;
    }
    
    /**
     * A client for the server's public address, whichever address is in use. Shares made through
     * the shared client would carry the local address when that is the one in use.
     */
    public static Subsonic getSubsonicPublicClientInstance() {
        // Kept while the public address and the shared client (replaced on every login, logout and
        // switch, so with the same credentials) stay the same: each share built one (NET-1)
        String server = Preferences.getServer();
        Subsonic shared = getSubsonicClientInstance(false);
        PublicClient kept = publicClient;
        if (kept != null && kept.shared == shared && java.util.Objects.equals(kept.server, server)) return kept.subsonic;
        Subsonic made = getSubsonicClientFor(server);
        publicClient = new PublicClient(server, shared, made);
        return made;
    }

    private static final class PublicClient {
        final String server;
        final Subsonic shared;
        final Subsonic subsonic;

        PublicClient(String server, Subsonic shared, Subsonic subsonic) {
            this.server = server;
            this.shared = shared;
            this.subsonic = subsonic;
        }
    }

    private static volatile PublicClient publicClient;

    /**
     * A client for {@code server} with the stored credentials. It changes no preference and is not
     * the shared client, so an address can be tested without making it the one in use.
     */
    public static Subsonic getSubsonicClientFor(String server) {
        SubsonicPreferences preferences = getSubsonicPreferences();
        preferences.setServerUrl(server);
        return new Subsonic(preferences);
    }

    /** Passwords, encrypted. Opened on first use: it costs a Keystore call. */
    public synchronized SharedPreferences getSecrets() {
        if (secrets == null) secrets = com.cappielloantonio.tempo.util.prefs.SecretStore.open(context);
        return secrets;
    }

    public SharedPreferences getPreferences() {
        if (preferences == null) {
            preferences = PreferenceManager.getDefaultSharedPreferences(context);
        }

        return preferences;
    }

    public static void refreshSubsonicClient() {
        replaceSubsonicClient();
    }

    private static synchronized Subsonic replaceSubsonicClient() {
        return replaceSubsonicClient(true);
    }

    // Under the lock: with override false, a client another thread made meanwhile is kept
    private static synchronized Subsonic replaceSubsonicClient(boolean override) {
        if (!override && subsonic != null) return subsonic;
        boolean hadClient = subsonic != null;
        String account = Preferences.getServerId() + "|" + Preferences.getUser();
        boolean accountChanged = hadClient && !account.equals(subsonicAccount);
        Subsonic replacement = getSubsonicClient();
        subsonic = replacement;
        subsonicAccount = account;

        // Another server or user (code health NET-2, NET-3): requests on their way for the old one
        // are cancelled, their late answers dropped, and its caches cleared (AccountScope). Only
        // once the new client is in place: clearing resends a waiting starred load, which asks for
        // the client again. An address switch (local <-> public) is the same account: nothing is
        // cleared, as the starred lists and loves were, each time.
        if (accountChanged) {
            SubsonicHttpClient.cancelAll();
            AccountScope.switched();
        }
        return replacement;
    }

    private static Subsonic getSubsonicClient() {
        SubsonicPreferences preferences = getSubsonicPreferences();

        if (preferences.getAuthentication() != null) {
            if (preferences.getAuthentication().getToken() != null)
                Preferences.setToken(preferences.getAuthentication().getToken());
            if (preferences.getAuthentication().getSalt() != null)
                Preferences.setSalt(preferences.getAuthentication().getSalt());
        }

        return new Subsonic(preferences);
    }

    @NonNull
    private static SubsonicPreferences getSubsonicPreferences() {
        String server = Preferences.getInUseServerAddress();
        String username = Preferences.getUser();
        String token = Preferences.getToken();
        String salt = Preferences.getSalt();
        // Only when it will be used (a stored token wins): reading it costs a Keystore call on the main thread
        String password = token != null && salt != null ? null : Preferences.getPassword();

        SubsonicPreferences preferences = new SubsonicPreferences();
        preferences.setServerUrl(server);
        preferences.setUsername(username);
        preferences.setAuthentication(password, token, salt);

        return preferences;
    }
}
