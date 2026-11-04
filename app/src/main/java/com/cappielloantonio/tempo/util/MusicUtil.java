package com.cappielloantonio.tempo.util;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.models.Child;

import java.util.List;

/**
 * What the player is playing and how much of a list it is given. Text for the screen is
 * {@link MediaText}, the transcode choice {@link StreamPolicy}, addresses {@link MediaUrls}, and
 * the minimum-rating filter {@code RatingRepository.filterByMinimum} (code health ARCH-3).
 */
public class MusicUtil {
    /** Whether a queue item is a song from the server. */
    public static boolean isMusic(@Nullable MediaMetadata metadata) {
        return metadata != null && metadata.extras != null && Constants.MEDIA_TYPE_MUSIC.equals(metadata.extras.getString("type"));
    }

    /** Whether the current item plays from a content: or file: uri on the device, not from the server. */
    @OptIn(markerClass = UnstableApi.class)
    public static boolean isCurrentTrackLocal(Player player) {
        if (player == null || player.getCurrentMediaItem() == null) return false;
        Uri currentUri = player.getCurrentMediaItem().requestMetadata.mediaUri;
        if (currentUri == null) return false;
        // A queue item's tempo://song/ address (PB-4): only a download can be on the device, so
        // a song that isn't one needs no stream URL built to say so
        String id = SongUri.idOf(currentUri);
        if (id != null) {
            if (!SongUri.playsDownload(App.getContext(), id)) return false;
            currentUri = MediaUrls.download(id);
        }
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
}
