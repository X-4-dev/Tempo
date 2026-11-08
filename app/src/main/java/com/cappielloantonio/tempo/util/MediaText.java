package com.cappielloantonio.tempo.util;

import android.content.Context;
import android.text.Html;

import androidx.media3.common.MediaMetadata;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.subsonic.models.Child;

import java.text.CharacterIterator;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.StringCharacterIterator;
import java.util.Locale;

/** Media text for the screen: lengths, the quality badge, track numbers, server text (code health ARCH-3). */
public final class MediaText {
    private MediaText() {
    }

    public static String getReadableDurationString(Long duration, boolean millis) {
        long length = duration != null ? duration : 0;
        return Durations.clock(millis ? length / 1000 : length);
    }

    public static String getReadableDurationString(Integer duration, boolean millis) {
        long length = duration != null ? duration : 0;
        return getReadableDurationString(length, millis);
    }

    public static String getReadableAudioQualityString(Child child) {
        if (!Preferences.showAudioQuality()) return "";

        return formatAudioQuality(child.getBitrate(), child.getBitDepth(), child.getSamplingRate(), child.getSuffix());
    }

    /**
     * The quality badge, e.g. "· 1411kbps · 16/44 flac" or "· 320kbps · 44.1kHz mp3": the bitrate,
     * then bit depth/sample rate (or either alone) and the format, each part left out when
     * unknown (B21, Tempus 181af686 and be9576fc). A transcode with no bitrate ceiling still shows
     * its format. Empty when neither the bitrate nor the format is known.
     */
    static String formatAudioQuality(Integer bitrate, Integer bitDepth, Integer samplingRate, String suffix) {
        boolean hasBitrate = bitrate != null && bitrate != 0;
        boolean hasSuffix = suffix != null && !suffix.isEmpty();
        if (!hasBitrate && !hasSuffix) return "";

        boolean hasSamplingRate = samplingRate != null && samplingRate != 0;
        boolean hasBitDepth = bitDepth != null && bitDepth != 0;
        String detail = hasBitDepth && hasSamplingRate
                ? bitDepth + "/" + samplingRate / 1000
                : hasBitDepth ? bitDepth + "b"
                : hasSamplingRate ? new DecimalFormat("0.#", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(samplingRate / 1000.0) + "kHz" : "";

        if (hasSuffix) {
            detail = detail.isEmpty() ? suffix : detail + " " + suffix;
        }

        return "· " +
                (hasBitrate ? bitrate + "kbps" : "") +
                (hasBitrate && !detail.isEmpty() ? " · " : "") +
                detail;
    }

    public static String getReadableTrackNumber(Context context, Integer trackNumber) {
        if (trackNumber != null) {
            return String.valueOf(trackNumber);
        }

        return context.getString(R.string.label_placeholder);
    }

    public static String getReadableString(String string) {
        if (string != null) {
            return Html.fromHtml(string, Html.FROM_HTML_MODE_COMPACT).toString();
        }

        return "";
    }

    public static String forceReadableString(String string) {
        if (string != null) {
            return decodeEntities(getReadableString(string))
                    .replaceAll("<a\\s+([^>]+)>((?:.(?!</a>))*.)</a>", "");
        }

        return "";
    }

    public static String getReadableLyrics(String string) {
        if (string != null) {
            return decodeEntities(string.replace("&#xA;", "\n"));
        }

        return "";
    }

    /**
     * The entities lyrics and notes come with, decoded. {@code &amp;} is an ampersand (it was turned
     * into an apostrophe: "Rock ' Roll", v1 review UTIL-4), and it goes last, so within this one
     * pass {@code &amp;#39;} reads as the text {@code &#39;}. {@link #forceReadableString} runs it
     * after {@code Html.fromHtml} on purpose: notes and bios (Last.fm) often come encoded twice.
     */
    static String decodeEntities(String string) {
        return string
                .replace("&#34;", "\"")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&");
    }

    public static String getReadableByteCount(long bytes) {
        long absB = bytes == Long.MIN_VALUE ? Long.MAX_VALUE : Math.abs(bytes);

        if (absB < 1024) {
            return bytes + " B";
        }

        long value = absB;

        CharacterIterator ci = new StringCharacterIterator("KMGTPE");

        for (int i = 40; i >= 0 && absB > 0xfffccccccccccccL >> i; i -= 10) {
            value >>= 10;
            ci.next();
        }

        value *= Long.signum(bytes);

        // MB, GB as people read them, though counted in 1024s like the rest of the app (2026-10-30)
        return String.format("%.1f %cB", value / 1024.0, ci.current());
    }

    /** The line under a playing item's title: its artist, or nothing rather than "null". */
    public static CharSequence getArtistLine(MediaMetadata metadata) {
        return metadata.artist != null ? metadata.artist : "";
    }
}
