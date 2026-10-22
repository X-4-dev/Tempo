package com.cappielloantonio.tempo;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.read.LocalStarred;
import com.cappielloantonio.tempo.helper.ThemeHelper;
import com.cappielloantonio.tempo.repository.StarredLoader;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRunner;
import com.cappielloantonio.tempo.smartplaylist.ListeningGate;
import com.cappielloantonio.tempo.library.sync.ListeningCheckWorker;
import com.cappielloantonio.tempo.subsonic.Subsonic;
import com.cappielloantonio.tempo.subsonic.SubsonicPreferences;
import com.cappielloantonio.tempo.util.FreshStart;
import com.cappielloantonio.tempo.util.Preferences;

public class App extends Application {
    private static App instance;
    private static Context context;
    private static Subsonic subsonic;
    private static SharedPreferences preferences;

    @Override
    public void onCreate() {
        super.onCreate();

        // First: an update that resets the app must do so before anything reads a preference or opens a database
        FreshStart.runIfDue(getApplicationContext());

        SharedPreferences sharedPreferences = PreferenceManager.getDefaultSharedPreferences(getApplicationContext());
        String themePref = sharedPreferences.getString(Preferences.THEME, ThemeHelper.DEFAULT_MODE);
        ThemeHelper.applyTheme(themePref);

        instance = new App();
        context = getApplicationContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);

        // Before any request: no screen or service may start on an untested local address
        Preferences.startOnPublicAddress();

        // Generations that waited for the library run when its songs are ready, without starting playback.
        // Set before the library opens: reading its state runs them too when the songs are ready already
        LocalLibrary.get().setOnSongsReady(() -> GeneratorRunner.get().later(GeneratorRunner::libraryReady));

        // A saved login's local library (a new login opens it once it has succeeded, in LoginFragment)
        LocalLibrary.get().activate(Preferences.getServerId(), Preferences.getUser());
        // The start-up listening check only runs for generators that use listening data
        ListeningCheckWorker.setGate(ListeningGate::open);
    }

    public static App getInstance() {
        if (instance == null) {
            instance = new App();
        }

        return instance;
    }

    public static Context getContext() {
        if (context == null) {
            context = getInstance();
        }

        return context;
    }

    public static Subsonic getSubsonicClientInstance(boolean override) {
        if (subsonic == null || override) {
            replaceSubsonicClient();
        }
        return subsonic;
    }
    
    /**
     * A client for the server's public address, whichever address is in use. Shares made through
     * the shared client would carry the local address when that is the one in use.
     */
    public static Subsonic getSubsonicPublicClientInstance() {
        return getSubsonicClientFor(Preferences.getServer());
    }

    /**
     * A client for {@code server} with the stored credentials. It changes no preference and is not
     * the shared client, so an address can be tested without making it the one in use.
     */
    public static Subsonic getSubsonicClientFor(String server) {
        SubsonicPreferences preferences = getSubsonicPreferences();
        preferences.setServerUrl(server);
        return new Subsonic(preferences);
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

    private static void replaceSubsonicClient() {
        boolean hadClient = subsonic != null;
        subsonic = getSubsonicClient();

        // Starred items loaded for the previous server or account must not be shown for this one.
        // Only once the new client is in place: invalidating resends a waiting load, which asks for
        // the client again, so before it that load went to the old server, or, with no client yet,
        // back in here without end.
        if (hadClient) StarredLoader.getInstance().invalidate();
        if (hadClient) LocalStarred.clear();
    }

    private static Subsonic getSubsonicClient() {
        SubsonicPreferences preferences = getSubsonicPreferences();

        if (preferences.getAuthentication() != null) {
            if (preferences.getAuthentication().getPassword() != null)
                Preferences.setPassword(preferences.getAuthentication().getPassword());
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
        String password = Preferences.getPassword();
        String token = Preferences.getToken();
        String salt = Preferences.getSalt();
        boolean isLowSecurity = Preferences.isLowScurity();

        SubsonicPreferences preferences = new SubsonicPreferences();
        preferences.setServerUrl(server);
        preferences.setUsername(username);
        preferences.setAuthentication(password, token, salt, isLowSecurity);

        return preferences;
    }
}
