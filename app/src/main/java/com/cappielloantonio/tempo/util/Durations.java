package com.cappielloantonio.tempo.util;

import java.util.Locale;

/**
 * The one duration formatter (code health ARCH-3), for {@link MediaText}, the sleep timer and the
 * smart playlist's Length field. Two shapes, as each screen showed before.
 */
public final class Durations {
    private Durations() {
    }

    /** "m:ss" under an hour, "h:mm:ss" from one: song and list lengths. */
    public static String clock(long seconds) {
        long minutes = seconds / 60;
        long secs = seconds % 60;
        if (minutes < 60) {
            return String.format(Locale.getDefault(), "%01d:%02d", minutes, secs);
        }
        return String.format(Locale.getDefault(), "%d:%02d:%02d", minutes / 60, minutes % 60, secs);
    }

    /** "m:ss" with the minutes uncapped ("90:00"): the sleep timer's countdown, a typed length. */
    public static String minutesSeconds(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
