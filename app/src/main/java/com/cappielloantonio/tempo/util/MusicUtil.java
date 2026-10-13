package com.cappielloantonio.tempo.util;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.SystemClock;
import android.text.Html;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.repository.DownloadRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;

import java.text.CharacterIterator;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.StringCharacterIterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

public class MusicUtil {
    private static final String TAG = "MusicUtil";

    public static Uri getStreamUri(String id) {
        Map<String, String> params = App.getSubsonicClientInstance(false).getParams();

        StringBuilder uri = new StringBuilder();

        uri.append(App.getSubsonicClientInstance(false).getUrl());
        uri.append("stream");

        if (params.containsKey("u") && params.get("u") != null)
            uri.append("?u=").append(Util.encode(params.get("u")));
        if (params.containsKey("p") && params.get("p") != null)
            uri.append("&p=").append(params.get("p"));
        if (params.containsKey("s") && params.get("s") != null)
            uri.append("&s=").append(params.get("s"));
        if (params.containsKey("t") && params.get("t") != null)
            uri.append("&t=").append(params.get("t"));
        if (params.containsKey("v") && params.get("v") != null)
            uri.append("&v=").append(params.get("v"));
        if (params.containsKey("c") && params.get("c") != null)
            uri.append("&c=").append(params.get("c"));

        if (!Preferences.isServerPrioritized())
            uri.append("&maxBitRate=").append(getBitratePreference());
        if (!Preferences.isServerPrioritized())
            uri.append("&format=").append(getTranscodingFormatPreference());
        if (Preferences.askForEstimateContentLength())
            uri.append("&estimateContentLength=true");

        uri.append("&id=").append(id);

        Log.d(TAG, "getStreamUri: " + Util.redactCredentials(uri.toString()));

        return Uri.parse(uri.toString());
    }

    public static Uri getDownloadUri(String id) {
        StringBuilder uri = new StringBuilder();

        Download download = new DownloadRepository().getDownload(id);

        if (download == null || download.getDownloadUri().isEmpty()) {
            Map<String, String> params = App.getSubsonicClientInstance(false).getParams();

            uri.append(App.getSubsonicClientInstance(false).getUrl());
            uri.append("download");

            if (params.containsKey("u") && params.get("u") != null)
                uri.append("?u=").append(Util.encode(params.get("u")));
            if (params.containsKey("p") && params.get("p") != null)
                uri.append("&p=").append(params.get("p"));
            if (params.containsKey("s") && params.get("s") != null)
                uri.append("&s=").append(params.get("s"));
            if (params.containsKey("t") && params.get("t") != null)
                uri.append("&t=").append(params.get("t"));
            if (params.containsKey("v") && params.get("v") != null)
                uri.append("&v=").append(params.get("v"));
            if (params.containsKey("c") && params.get("c") != null)
                uri.append("&c=").append(params.get("c"));

            uri.append("&id=").append(id);
        } else {
            uri.append(download.getDownloadUri());
        }

        Log.d(TAG, "getDownloadUri: " + Util.redactCredentials(uri.toString()));

        return Uri.parse(uri.toString());
    }

    public static Uri getTranscodedDownloadUri(String id) {
        Map<String, String> params = App.getSubsonicClientInstance(false).getParams();

        StringBuilder uri = new StringBuilder();

        uri.append(App.getSubsonicClientInstance(false).getUrl());
        uri.append("stream");

        if (params.containsKey("u") && params.get("u") != null)
            uri.append("?u=").append(Util.encode(params.get("u")));
        if (params.containsKey("p") && params.get("p") != null)
            uri.append("&p=").append(params.get("p"));
        if (params.containsKey("s") && params.get("s") != null)
            uri.append("&s=").append(params.get("s"));
        if (params.containsKey("t") && params.get("t") != null)
            uri.append("&t=").append(params.get("t"));
        if (params.containsKey("v") && params.get("v") != null)
            uri.append("&v=").append(params.get("v"));
        if (params.containsKey("c") && params.get("c") != null)
            uri.append("&c=").append(params.get("c"));

        if (!Preferences.isServerPrioritizedInTranscodedDownload())
            uri.append("&maxBitRate=").append(getBitratePreferenceForDownload());
        if (!Preferences.isServerPrioritizedInTranscodedDownload())
            uri.append("&format=").append(getTranscodingFormatPreferenceForDownload());

        uri.append("&id=").append(id);

        Log.d(TAG, "getTranscodedDownloadUri: " + Util.redactCredentials(uri.toString()));

        return Uri.parse(uri.toString());
    }


    public static String getReadableDurationString(Long duration, boolean millis) {
        long lenght = duration != null ? duration : 0;

        long minutes;
        long seconds;

        if (millis) {
            minutes = (lenght / 1000) / 60;
            seconds = (lenght / 1000) % 60;
        } else {
            minutes = lenght / 60;
            seconds = lenght % 60;
        }

        if (minutes < 60) {
            return String.format(Locale.getDefault(), "%01d:%02d", minutes, seconds);
        } else {
            long hours = minutes / 60;
            minutes = minutes % 60;
            return String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds);
        }
    }

    public static String getReadableDurationString(Integer duration, boolean millis) {
        long lenght = duration != null ? duration : 0;
        return getReadableDurationString(lenght, millis);
    }

    public static String getReadableAudioQualityString(Child child) {
        if (!Preferences.showAudioQuality()) return "";

        return formatAudioQuality(child.getBitrate(), child.getBitDepth(), child.getSamplingRate(), child.getSuffix());
    }

    /**
     * The quality badge, e.g. "• 1411kbps • 16/44 flac" or "• 320kbps • 44.1kHz mp3": the bitrate,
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

        return "• " +
                (hasBitrate ? bitrate + "kbps" : "") +
                (hasBitrate && !detail.isEmpty() ? " • " : "") +
                detail;
    }

    public static String getReadablePodcastDurationString(long duration) {
        long minutes = duration / 60;

        if (minutes < 60) {
            return String.format(Locale.getDefault(), "%01d min", minutes);
        } else {
            long hours = minutes / 60;
            minutes = minutes % 60;
            return String.format(Locale.getDefault(), "%d h %02d min", hours, minutes);
        }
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
            return getReadableString(string)
                    .replaceAll("&#34;", "\"")
                    .replaceAll("&#39;", "'")
                    .replaceAll("&amp;", "'")
                    .replaceAll("<a\\s+([^>]+)>((?:.(?!</a>))*.)</a>", "");
        }

        return "";
    }

    public static String getReadableLyrics(String string) {
        if (string != null) {
            return string
                    .replaceAll("&#34;", "\"")
                    .replaceAll("&#39;", "'")
                    .replaceAll("&amp;", "'")
                    .replaceAll("&#xA;", "\n");
        }

        return "";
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

        return String.format("%.1f %ciB", value / 1024.0, ci.current());
    }

    public static String passwordHexEncoding(String plainPassword) {
        return "enc:" + plainPassword.chars().mapToObj(Integer::toHexString).collect(Collectors.joining());
    }

    // One second memo of the active network transport. Every stream URL asks for the bitrate
    // and the format, which made four getActiveNetwork binder calls per song when mapping a queue.
    private static final int TRANSPORT_NONE = -1;
    private static final int TRANSPORT_OTHER = -2;
    private static final long NETWORK_CACHE_TTL_MS = 1000;
    private static volatile int cachedTransport = TRANSPORT_NONE;
    private static volatile long cachedTransportAt = -1;

    private static int getActiveTransport() {
        long now = SystemClock.elapsedRealtime();
        if (cachedTransportAt >= 0 && now - cachedTransportAt < NETWORK_CACHE_TTL_MS) return cachedTransport;

        Network network = getConnectivityManager().getActiveNetwork();
        NetworkCapabilities caps = network == null ? null : getConnectivityManager().getNetworkCapabilities(network);

        int transport;
        if (network == null || caps == null) transport = TRANSPORT_NONE;
        else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transport = NetworkCapabilities.TRANSPORT_WIFI;
        else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transport = NetworkCapabilities.TRANSPORT_CELLULAR;
        else transport = TRANSPORT_OTHER;

        cachedTransport = transport;
        cachedTransportAt = now;
        return transport;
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

    /** Whether a queue item is a song (not a podcast episode or a radio station). */
    public static boolean isMusic(@Nullable MediaMetadata metadata) {
        return isOfType(metadata, Constants.MEDIA_TYPE_MUSIC);
    }

    /** Whether a queue item is an internet radio station. */
    public static boolean isRadio(@Nullable MediaMetadata metadata) {
        return isOfType(metadata, Constants.MEDIA_TYPE_RADIO);
    }

    private static boolean isOfType(@Nullable MediaMetadata metadata, String type) {
        return metadata != null && metadata.extras != null && type.equals(metadata.extras.getString("type"));
    }

    /**
     * The line under a playing item's title. A radio station has no artist, so it shows the
     * station's address rather than "null" (batch 1, Tempus 6e070dfe).
     */
    public static CharSequence getArtistLine(Context context, MediaMetadata metadata) {
        if (metadata.artist != null) return metadata.artist;
        return isRadio(metadata) ? metadata.extras.getString("uri", context.getString(R.string.label_placeholder)) : "";
    }

    /** Whether a radio station has an address to show in place of the artist. */
    public static boolean isRadioWithAddress(MediaMetadata metadata) {
        return isRadio(metadata) && metadata.extras.getString("uri") != null;
    }

    /** Whether the current item plays from a content: or file: uri on the device, not from the server. */
    @OptIn(markerClass = UnstableApi.class)
    public static boolean isCurrentTrackLocal(Player player) {
        if (player == null || player.getCurrentMediaItem() == null) return false;
        Uri currentUri = player.getCurrentMediaItem().requestMetadata.mediaUri;
        if (currentUri == null) return false;
        String scheme = currentUri.getScheme();
        return "content".equals(scheme) || "file".equals(scheme);
    }

    /**
     * The audio format being decoded: the selected audio track's, or the first audio track's
     * before one is marked selected (on the first load). Null when there is no audio track yet.
     */
    @OptIn(markerClass = UnstableApi.class)
    public static Format getCurrentAudioFormat(Player player) {
        if (player == null) return null;
        Format firstAudio = null;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int i = 0; i < group.length; i++) {
                if (group.isTrackSelected(i)) return group.getTrackFormat(i);
                if (firstAudio == null) firstAudio = group.getTrackFormat(i);
            }
        }
        return firstAudio;
    }

    public static String getBitratePreference() {
        int transport = getActiveTransport();
        if (getTranscodingFormatPreference().equals("raw") || transport == TRANSPORT_NONE)
            return "0";
        if (transport == NetworkCapabilities.TRANSPORT_CELLULAR)
            return Preferences.getMaxBitrateMobile();
        return Preferences.getMaxBitrateWifi();
    }

    public static String getTranscodingFormatPreference() {
        int transport = getActiveTransport();
        if (transport == TRANSPORT_NONE) return "raw";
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

    public static List<Child> limitPlayableMedia(List<Child> toLimit, int position) {
        if (!toLimit.isEmpty() && toLimit.size() > Constants.PLAYABLE_MEDIA_LIMIT) {
            int from = position < Constants.PRE_PLAYABLE_MEDIA ? 0 : position - Constants.PRE_PLAYABLE_MEDIA;
            int to = Math.min(from + Constants.PLAYABLE_MEDIA_LIMIT, toLimit.size());

            return toLimit.subList(from, to);
        }

        return toLimit;
    }

    public static int getPlayableMediaPosition(List<Child> toLimit, int position) {
        if (!toLimit.isEmpty() && toLimit.size() > Constants.PLAYABLE_MEDIA_LIMIT) {
            return Math.min(position, Constants.PRE_PLAYABLE_MEDIA);
        }

        return position;
    }

    private static ConnectivityManager getConnectivityManager() {
        return (ConnectivityManager) App.getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    public static void ratingFilter(List<Child> toFilter) {
        if (toFilter == null || toFilter.isEmpty()) return;

        List<Child> filtered = toFilter
                .stream()
                .filter(child -> (child.getUserRating() != null && child.getUserRating() >= Preferences.getMinStarRatingAccepted()) || (child.getUserRating() == null))
                .collect(Collectors.toList());

        toFilter.clear();

        toFilter.addAll(filtered);
    }
}