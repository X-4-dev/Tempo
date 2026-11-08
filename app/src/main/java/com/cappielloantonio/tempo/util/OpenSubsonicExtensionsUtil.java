package com.cappielloantonio.tempo.util;

import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension;
import com.cappielloantonio.tempo.util.prefs.PrefStore;
import com.google.gson.reflect.TypeToken;

import java.util.List;

public class OpenSubsonicExtensionsUtil {
    private static List<OpenSubsonicExtension> getOpenSubsonicExtensions() {
        if (!Preferences.isOpenSubsonic() || Preferences.getOpenSubsonicExtensions() == null) return null;

        return PrefStore.INSTANCE.getGson().fromJson(
                Preferences.getOpenSubsonicExtensions(),
                new TypeToken<List<OpenSubsonicExtension>>() {
                }.getType()
        );
    }

    private static OpenSubsonicExtension getOpenSubsonicExtension(String extensionName) {
        List<OpenSubsonicExtension> extensions = getOpenSubsonicExtensions();
        if (extensions == null) return null;

        return extensions.stream().filter(openSubsonicExtension -> openSubsonicExtension.getName().equals(extensionName)).findAny().orElse(null);
    }

    public static boolean isSongLyricsExtensionAvailable() {
        return getOpenSubsonicExtension("songLyrics") != null;
    }
}
