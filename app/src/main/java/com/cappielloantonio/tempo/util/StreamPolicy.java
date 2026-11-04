package com.cappielloantonio.tempo.util;

import android.net.NetworkCapabilities;

import com.cappielloantonio.tempo.model.Download;

import java.util.Locale;

/**
 * Which format and bitrate a stream or download asks for, and how a transcode is labelled
 * (code health ARCH-3).
 */
public final class StreamPolicy {
    private StreamPolicy() {
    }

    // The network's transport now (NetworkMonitor, code health NET-4); a stream asks once when it opens
    private static int getActiveTransport() {
        return NetworkMonitor.state().getTransport();
    }

    /**
     * A client transcode leaves a Download row's inherited metadata describing the source, not the
     * file on disk: give it the transcode's format, and its bitrate ceiling when one is set. Sample
     * rate and bit depth are cleared, since a lossy transcode no longer has the source's. Call
     * before the row is inserted (B21, Tempus be9576fc, #502).
     */
    public static void applyTranscodedDownloadMetadata(Download download) {
        if (download == null) return;
        if (!Preferences.preferTranscodedDownload() || Preferences.isServerPrioritizedInTranscodedDownload())
            return;

        String format = getTranscodingFormatPreferenceForDownload();
        if (format == null || format.equals("raw")) return;

        download.setSuffix(format);
        // Moves with the suffix, since the track info dialog shows it
        String mime = audioMimeTypeForFormat(format);
        if (mime != null) download.setContentType(mime);
        download.setSamplingRate(null);
        download.setBitDepth(null);

        // The configured ceiling; "0" means no limit, so the real bitrate is unknown
        Integer bitrate = null;
        try {
            int parsed = Integer.parseInt(getBitratePreferenceForDownload());
            if (parsed > 0) bitrate = parsed;
        } catch (NumberFormatException ignored) {
        }
        download.setBitrate(bitrate);
    }

    /** The mime type of a transcode format; null for one not known here, so callers keep theirs. */
    public static String audioMimeTypeForFormat(String format) {
        if (format == null) return null;
        switch (format.toLowerCase(Locale.ROOT)) {
            case "opus":
                return "audio/opus";
            case "aac":
                return "audio/aac";
            case "mp3":
                return "audio/mpeg";
            case "flac":
                return "audio/flac";
            default:
                return null;
        }
    }

    /**
     * A short label ("flac", "aac") for a decoder's sample mime type ("audio/flac",
     * "audio/mp4a-latm"), to show the format actually playing rather than the one requested
     * (B21, Tempus 29c9d79b). Null for a null mime.
     */
    public static String audioFormatLabel(String sampleMimeType) {
        if (sampleMimeType == null) return null;
        String mime = sampleMimeType.toLowerCase(Locale.ROOT);
        if (mime.contains("flac")) return "flac";
        if (mime.contains("opus")) return "opus";
        if (mime.contains("vorbis")) return "vorbis";
        if (mime.contains("mp4a") || mime.contains("aac")) return "aac";
        if (mime.contains("mpeg") || mime.contains("mp3")) return "mp3";
        if (mime.contains("alac")) return "alac";
        // eac3 before ac3, which it contains
        if (mime.contains("eac3")) return "eac3";
        if (mime.contains("ac3")) return "ac3";
        if (mime.contains("pcm") || mime.contains("raw") || mime.contains("wav")) return "wav";
        if (mime.contains("ogg")) return "ogg";
        int slash = mime.indexOf('/');
        return slash >= 0 && slash < mime.length() - 1 ? mime.substring(slash + 1) : mime;
    }

    /**
     * Whether the decoded codec differs from the source. The source suffix is often a container
     * (m4a, ogg) that holds the decoded codec (aac, vorbis), which is not a transcode
     * (Tempus 29c9d79b). False when either is unknown.
     */
    public static boolean isTranscodedFormat(String decodedLabel, String sourceSuffix) {
        if (decodedLabel == null || decodedLabel.isEmpty()) return false;
        if (sourceSuffix == null || sourceSuffix.isEmpty()) return false;
        if (decodedLabel.equalsIgnoreCase(sourceSuffix)) return false;
        switch (sourceSuffix.toLowerCase(Locale.ROOT)) {
            case "m4a":
            case "m4b":
            case "mp4":
                return !decodedLabel.equals("aac") && !decodedLabel.equals("alac");
            case "ogg":
            case "oga":
                return !decodedLabel.equals("vorbis") && !decodedLabel.equals("opus") && !decodedLabel.equals("flac");
            default:
                return true;
        }
    }

    public static String getBitratePreference() {
        return getBitratePreference(getActiveTransport());
    }

    /** For [transport] (NetworkMonitor), read once by a caller that also asks the format. */
    public static String getBitratePreference(int transport) {
        if (getTranscodingFormatPreference(transport).equals("raw") || transport == NetworkMonitor.TRANSPORT_NONE)
            return "0";
        if (transport == NetworkCapabilities.TRANSPORT_CELLULAR)
            return Preferences.getMaxBitrateMobile();
        return Preferences.getMaxBitrateWifi();
    }

    public static String getTranscodingFormatPreference() {
        return getTranscodingFormatPreference(getActiveTransport());
    }

    public static String getTranscodingFormatPreference(int transport) {
        if (transport == NetworkMonitor.TRANSPORT_NONE) return "raw";
        if (transport == NetworkCapabilities.TRANSPORT_CELLULAR)
            return Preferences.getAudioTranscodeFormatMobile();
        return Preferences.getAudioTranscodeFormatWifi();
    }

    public static String getBitratePreferenceForDownload() {
        String audioTranscodeFormat = getTranscodingFormatPreferenceForDownload();

        if (audioTranscodeFormat.equals("raw"))
            return "0";

        return Preferences.getBitrateTranscodedDownload();
    }

    public static String getTranscodingFormatPreferenceForDownload() {
        return Preferences.getAudioTranscodeFormatTranscodedDownload();
    }
}
