package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.fragment.app.DialogFragment;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.DialogTrackInfoBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.LibraryDatabase;
import com.cappielloantonio.tempo.library.read.TrackAudio;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.StreamPolicy;
import com.cappielloantonio.tempo.util.MediaText;
import com.cappielloantonio.tempo.util.SongUri;
import android.net.Uri;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;


public class TrackInfoDialog extends DialogFragment {
    private DialogTrackInfoBinding bind;

    private static final String METADATA = "media_metadata";

    private MediaMetadata mediaMetadata = MediaMetadata.EMPTY;

    // For the fragment manager, which re-creates a dialog left open across a rotation or a theme
    // change with no arguments: it threw when the song was a constructor argument
    public TrackInfoDialog() {}

    @OptIn(markerClass = UnstableApi.class)
    public static TrackInfoDialog newInstance(MediaMetadata mediaMetadata) {
        Bundle args = new Bundle();
        // Without any embedded cover, which the dialog doesn't show: kept in the arguments, a cover
        // read from the file's tags (often hundreds of KB) would go into the saved state and could
        // exceed the binder's limit. Today's queue items all carry a cover URL, and Media3 then
        // keeps the item's artwork rather than the file's, so this guards a future item without one
        args.putBundle(METADATA, mediaMetadata.buildUpon().setArtworkData(null, null).build().toBundle());
        TrackInfoDialog dialog = new TrackInfoDialog();
        dialog.setArguments(args);
        return dialog;
    }

    @OptIn(markerClass = UnstableApi.class)
    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Bundle metadata = getArguments() != null ? getArguments().getBundle(METADATA) : null;
        if (metadata != null) mediaMetadata = MediaMetadata.fromBundle(metadata);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        bind = DialogTrackInfoBinding.inflate(getLayoutInflater());

        return new MaterialAlertDialogBuilder(requireActivity())
                .setView(bind.getRoot())
                .setPositiveButton(R.string.track_info_dialog_positive_button, (dialog, id) -> dialog.cancel())
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();

        setTrackInfo();
        setTrackTranscodingInfo();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void setTrackInfo() {
        bind.trakTitleInfoTextView.setText(mediaMetadata.title);
        bind.trakArtistInfoTextView.setText(MediaText.getArtistLine(mediaMetadata));

        if (mediaMetadata.extras != null) {
            CustomGlideRequest.Builder
                    .from(requireContext(), mediaMetadata.extras.getString("coverArtId", ""), CustomGlideRequest.ResourceType.Song)
                    .build()
                    .into(bind.trackCoverInfoImageView);

            bind.titleValueSector.setText(mediaMetadata.extras.getString("title", getString(R.string.label_placeholder)));
            bind.albumValueSector.setText(mediaMetadata.extras.getString("album", getString(R.string.label_placeholder)));
            bind.artistValueSector.setText(mediaMetadata.extras.getString("artist", getString(R.string.label_placeholder)));
            bind.trackNumberValueSector.setText(mediaMetadata.extras.getInt("track", 0) != 0 ? String.valueOf(mediaMetadata.extras.getInt("track", 0)) : getString(R.string.label_placeholder));
            bind.yearValueSector.setText(mediaMetadata.extras.getInt("year", 0) != 0 ? String.valueOf(mediaMetadata.extras.getInt("year", 0)) : getString(R.string.label_placeholder));
            bind.genreValueSector.setText(mediaMetadata.extras.getString("genre", getString(R.string.label_placeholder)));
            setAudioRows(mediaMetadata.extras.getString("id"));
            bind.sizeValueSector.setText(mediaMetadata.extras.getLong("size", 0) != 0 ? MediaText.getReadableByteCount(mediaMetadata.extras.getLong("size", 0)) : getString(R.string.label_placeholder));
            bind.contentTypeValueSector.setText(mediaMetadata.extras.getString("contentType", getString(R.string.label_placeholder)));
            bind.suffixValueSector.setText(mediaMetadata.extras.getString("suffix", getString(R.string.label_placeholder)));
            bind.transcodedContentTypeValueSector.setText(mediaMetadata.extras.getString("transcodedContentType", getString(R.string.label_placeholder)));
            bind.transcodedSuffixValueSector.setText(mediaMetadata.extras.getString("transcodedSuffix", getString(R.string.label_placeholder)));
            bind.durationValueSector.setText(mediaMetadata.extras.getInt("duration", 0) != 0 ? MediaText.getReadableDurationString(mediaMetadata.extras.getInt("duration", 0), false) : getString(R.string.label_placeholder));
            bind.bitrateValueSector.setText(mediaMetadata.extras.getInt("bitrate", 0) != 0 ? mediaMetadata.extras.getInt("bitrate", 0) + " kbps" : getString(R.string.label_placeholder));
            bind.samplingRateValueSector.setText(mediaMetadata.extras.getInt("samplingRate", 0) != 0 ? mediaMetadata.extras.getInt("samplingRate", 0) + " Hz" : getString(R.string.label_placeholder));
            bind.bitDepthValueSector.setText(mediaMetadata.extras.getInt("bitDepth", 0) != 0 ? mediaMetadata.extras.getInt("bitDepth", 0) + " bits" : getString(R.string.label_placeholder));
            bind.pathValueSector.setText(mediaMetadata.extras.getString("path", getString(R.string.label_placeholder)));
            bind.discNumberValueSector.setText(mediaMetadata.extras.getInt("discNumber", 0) != 0 ? String.valueOf(mediaMetadata.extras.getInt("discNumber", 0)) : getString(R.string.label_placeholder));
        }
    }

    private void setTrackTranscodingInfo() {
        StringBuilder info = new StringBuilder();

        boolean prioritizeServerTranscoding = Preferences.isServerPrioritized();

        String transcodingExtension = StreamPolicy.getTranscodingFormatPreference();
        String transcodingBitrate = Integer.parseInt(StreamPolicy.getBitratePreference()) != 0 ? Integer.parseInt(StreamPolicy.getBitratePreference()) + "kbps" : "Original";

        // A download plays from its file on the device (content: or file:), or from the server's
        // download address when its row has no file; only the second used to count
        String uri = mediaMetadata.extras != null ? mediaMetadata.extras.getString("uri", "") : "";
        // A queue item's tempo://song/ address, as the player resolves it (code health PB-4)
        if (!uri.isEmpty()) uri = SongUri.resolve(requireContext(), Uri.parse(uri)).toString();
        if (uri.contains(Constants.DOWNLOAD_URI) || uri.startsWith("content:") || uri.startsWith("file:")) {
            info.append(getString(R.string.track_info_summary_downloaded_file));

            bind.trakTranscodingInfoTextView.setText(info);
            return;
        }

        if (prioritizeServerTranscoding) {
            info.append(getString(R.string.track_info_summary_server_prioritized));

            bind.trakTranscodingInfoTextView.setText(info);
            return;
        }

        if (!prioritizeServerTranscoding && transcodingExtension.equals("raw") && transcodingBitrate.equals("Original")) {
            info.append(getString(R.string.track_info_summary_original_file));

            bind.trakTranscodingInfoTextView.setText(info);
            return;
        }

        if (!prioritizeServerTranscoding && !transcodingExtension.equals("raw") && transcodingBitrate.equals("Original")) {
            info.append(getString(R.string.track_info_summary_transcoding_codec, transcodingExtension));

            bind.trakTranscodingInfoTextView.setText(info);
            return;
        }

        if (!prioritizeServerTranscoding && transcodingExtension.equals("raw") && !transcodingBitrate.equals("Original")) {
            info.append(getString(R.string.track_info_summary_transcoding_bitrate, transcodingBitrate));

            bind.trakTranscodingInfoTextView.setText(info);
            return;
        }

        if (!prioritizeServerTranscoding && !transcodingExtension.equals("raw") && !transcodingBitrate.equals("Original")) {
            info.append(getString(R.string.track_info_summary_full_transcode, transcodingExtension, transcodingBitrate));

            bind.trakTranscodingInfoTextView.setText(info);
        }
    }

    /**
     * AudioMuse's rows (spec 2026-11-22 §5.5), read from the local copy so they agree with the filters
     * and work offline: the placeholder until the read answers, and for any value the song doesn't
     * have (or a song not in the local copy).
     */
    private void setAudioRows(@Nullable String songId) {
        String none = getString(R.string.label_placeholder);
        for (android.widget.TextView row : new android.widget.TextView[]{bind.genreSongValueSector, bind.moodsValueSector,
                bind.instrumentsValueSector, bind.vocalsValueSector, bind.tempoValueSector}) {
            row.setText(none);
        }
        LibraryDatabase db = LocalLibrary.get().database();
        if (songId == null || db == null) return;
        LocalLibrary.get().read(() -> TrackAudio.read(db, songId), audio -> {
            if (bind == null || audio == null || getContext() == null) return;
            bind.genreSongValueSector.setText(orNone(audio.getGenreSong()));
            bind.moodsValueSector.setText(orNone(String.join(", ", audio.getMoods())));
            bind.instrumentsValueSector.setText(orNone(String.join(", ", audio.getInstruments())));
            bind.vocalsValueSector.setText(audio.getVocals() == null ? none : SearchLabels.vocals(requireContext(), audio.getVocals()));
            bind.tempoValueSector.setText(audio.getBpm() == null ? none : getString(R.string.search_filter_bpm_one, audio.getBpm()));
        }, () -> {});
    }

    private String orNone(@Nullable String text) {
        return text == null || text.isEmpty() ? getString(R.string.label_placeholder) : text;
    }
}
