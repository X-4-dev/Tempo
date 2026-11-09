package com.cappielloantonio.tempo.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.LocaleList;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.preference.PreferenceManager;

/**
 * The in-app language (Settings, {@code AppCompatDelegate.setApplicationLocales}) for contexts that
 * aren't activities: the application and the services. From Android 13 the system applies it to the
 * whole process. On Android 11 and 12 AppCompat applies it only to its activities, so the
 * application's and the services' strings stayed in the phone's language: queue names saved that
 * way ("Manual queue", "Mix: …", "Shuffle: …"), the share sheet's "no expiry", toasts and
 * notifications (v1 review UTIL-3).
 *
 * <p>Each such context keeps a {@link Holder} and answers {@link Holder#resources} from
 * {@code getResources()}, which {@code getString} and the rest read.
 */
public final class AppLocale {
    // The Settings list that sets the language; "default" or no value is the phone's language
    private static final String LANGUAGE_KEY = "language";
    private static final String SYSTEM = "default";

    private AppLocale() {
    }

    /**
     * The chosen language's tags, else null for the phone's language. AppCompat knows them once it
     * has been told or an activity has read its store; before that (a service started with no
     * screen) the Settings value, which is saved with them.
     */
    @Nullable
    @VisibleForTesting
    static String chosenTags(SharedPreferences settings) {
        LocaleListCompat chosen = AppCompatDelegate.getApplicationLocales();
        if (!chosen.isEmpty()) return chosen.toLanguageTags();
        String stored = settings.getString(LANGUAGE_KEY, null);
        return stored == null || stored.isEmpty() || SYSTEM.equals(stored) ? null : stored;
    }

    /** One per context: the resources in the chosen language, made again only when it or the configuration changes. */
    public static final class Holder {
        private String tags;
        private Configuration madeFor;
        private Resources localized;
        // Looked up once: every getString of the context comes through here
        private volatile SharedPreferences settings;

        /** {@code plain} (the context's own resources) in the in-app language. */
        public Resources resources(@Nullable Context base, Resources plain) {
            return resources(base, plain, Build.VERSION.SDK_INT);
        }

        @VisibleForTesting
        Resources resources(@Nullable Context base, Resources plain, int sdk) {
            // Not before the context is attached; from Android 13 the system does it
            if (base == null || plain == null || sdk >= Build.VERSION_CODES.TIRAMISU) return plain;
            SharedPreferences read = settings;
            if (read == null) settings = read = PreferenceManager.getDefaultSharedPreferences(base);
            return forTags(base, plain, chosenTags(read));
        }

        @VisibleForTesting
        synchronized Resources forTags(Context base, Resources plain, @Nullable String chosen) {
            if (chosen == null) return plain;
            Configuration now = plain.getConfiguration();
            // Kept while the language and the rest of the configuration (night mode, size) stay
            if (localized != null && chosen.equals(tags) && now.equals(madeFor)) return localized;

            LocaleList locales = LocaleList.forLanguageTags(chosen);
            if (locales.isEmpty() || locales.equals(now.getLocales())) {
                localized = plain;
            } else {
                Configuration config = new Configuration(now);
                config.setLocales(locales);
                localized = base.createConfigurationContext(config).getResources();
            }
            tags = chosen;
            madeFor = new Configuration(now);
            return localized;
        }
    }
}
