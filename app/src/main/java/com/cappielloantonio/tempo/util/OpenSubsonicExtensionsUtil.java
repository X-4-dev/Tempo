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

    // AudioMuse, through Navidrome (spec 2026-11-09 §4.6). Read once per session: an engine that
    // goes off later shows up as a failed call

    /** Song mixes and paths: advertised whenever the AudioMuse plugin is loaded. */
    public static boolean isSonicSimilarityAvailable() {
        return getOpenSubsonicExtension("sonicSimilarity") != null;
    }

    public static boolean isAudioMuseClapAvailable() {
        return getOpenSubsonicExtension("audioMuseClap") != null;
    }

    public static boolean isAudioMuseAlchemyAvailable() {
        return getOpenSubsonicExtension("audioMuseAlchemy") != null;
    }

    public static boolean isAudioMuseLlmAvailable() {
        return getOpenSubsonicExtension("audioMuseLlm") != null;
    }

    /**
     * Describe and Ask (plan 5): either text engine. They call the LLM, and AudioMuse falls back to
     * CLAP itself when its LLM fails, so neither hides for the LLM alone.
     */
    public static boolean isAudioMuseTextAvailable() {
        return isAudioMuseClapAvailable() || isAudioMuseLlmAvailable();
    }

    /** The artist radio behind the Artist mix. */
    public static boolean isAudioMuseRadioAvailable() {
        return getOpenSubsonicExtension("audioMuseRadio") != null;
    }
}
