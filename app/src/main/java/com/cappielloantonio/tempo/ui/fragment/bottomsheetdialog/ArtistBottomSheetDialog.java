package com.cappielloantonio.tempo.ui.fragment.bottomsheetdialog;

import com.cappielloantonio.tempo.AppContainer;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ToggleButton;

import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.sonic.BlendSide;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.dialog.ActionSheet;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.repository.RatingRepository;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.ArtistBottomSheetViewModel;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

/**
 * An artist's sheet: its header (photo, name, the star), then the rows of {@code R.menu.sheet_artist}
 * (code health UI-B3). Play next, Add to queue and Add to playlist take all the artist's songs, album
 * by album (B9, Tempus c8c28d44).
 */
@UnstableApi
public class ArtistBottomSheetDialog extends BottomSheetDialogFragment {
    private ArtistBottomSheetViewModel artistBottomSheetViewModel;
    private ArtistID3 artist;
    private ViewGroup rows;
    // One fetch of all the songs at a time: their rows are disabled until it answers
    private boolean fetchingSongs;

    @Nullable
    @Override
    public View onCreateView(LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_artist_dialog, container, false);

        Bundle args = getArguments();
        if (args == null || (artist = args.getParcelable(Constants.ARTIST_OBJECT)) == null || UIUtil.hasLostArguments(args)) {
            dismissAllowingStateLoss();
            return view;
        }

        artistBottomSheetViewModel = new ViewModelProvider(requireActivity()).get(ArtistBottomSheetViewModel.class);
        artistBottomSheetViewModel.setArtist(artist);

        initHeader(view);
        rows = view.findViewById(R.id.option_linear_layout);
        showRows();
        return view;
    }

    private void initHeader(View view) {
        ImageView coverArtist = view.findViewById(R.id.artist_cover_image_view);
        CustomGlideRequest.Builder
                .from(requireContext(), artist.getCoverArtId(), CustomGlideRequest.ResourceType.Artist)
                .build()
                .into(coverArtist);

        TextView nameArtist = view.findViewById(R.id.song_title_text_view);
        nameArtist.setText(artist.getName());
        nameArtist.setSelected(true);

        ToggleButton favoriteToggle = view.findViewById(R.id.button_favorite);
        favoriteToggle.setChecked(FavoriteRegistry.resolve(FavoriteRegistry.Kind.ARTIST, artist.getId(), artist.getStarred() != null));
        favoriteToggle.setOnClickListener(v -> artistBottomSheetViewModel.setFavorite(requireContext()));
    }

    private void showRows() {
        Context context = requireContext();
        Menu menu = ActionSheet.menu(context, R.menu.sheet_artist);
        menu.findItem(R.id.sheet_play_next).setEnabled(!fetchingSongs);
        menu.findItem(R.id.sheet_add_to_queue).setEnabled(!fetchingSongs);
        menu.findItem(R.id.sheet_add_to_playlist).setEnabled(!fetchingSongs);
        boolean blend = MediaActions.blendAvailable();
        menu.findItem(R.id.sheet_blend_add).setVisible(blend);
        menu.findItem(R.id.sheet_blend_subtract).setVisible(blend);
        rows.removeAllViews();
        ActionSheet.addRows(context, rows, menu, null, this::onAction);
    }

    private boolean onAction(MenuItem item) {
        // The rows are built again (dimmed) while the songs load: none of them starts anything else then
        if (fetchingSongs) return true;
        int id = item.getItemId();
        if (id == R.id.sheet_instant_mix) {
            // The mix outlives the sheet, which closes at once
            MediaActions.artistMix(requireActivity(), artist);
            dismiss();
        } else if (id == R.id.sheet_blend_add || id == R.id.sheet_blend_subtract) {
            MediaActions.addToBlend(requireContext().getApplicationContext(), MediaActions.blendItem(artist),
                    id == R.id.sheet_blend_add ? BlendSide.ADD : BlendSide.SUBTRACT);
            dismiss();
        } else if (id == R.id.sheet_shuffle) {
            // Taken at the tap: the songs can come after the screen turned and this sheet went
            MediaActions.Later later = MediaActions.later(requireActivity());
            Context app = later.app();
            QueueSource source = new QueueSource(QueueSource.Type.ARTIST_SHUFFLE, artist.getId(),
                    getString(R.string.queue_name_artist_shuffle, artist.getName()));
            LiveDataUtils.observeFirst(AppContainer.get().artists().getRandomSong(artist, 50), songs -> {
                RatingRepository.filterByMinimum(songs);
                if (!songs.isEmpty()) {
                    later.play(songs, source);
                } else {
                    Toast.makeText(app, R.string.artist_error_retrieving_tracks, Toast.LENGTH_SHORT).show();
                }
                close();
            });
        } else if (id == R.id.sheet_play_next || id == R.id.sheet_add_to_queue || id == R.id.sheet_add_to_playlist) {
            allSongs(id);
        }
        return true;
    }

    private void allSongs(int action) {
        if (fetchingSongs) return;
        fetchingSongs = true;
        showRows();
        Toast.makeText(requireContext(), R.string.artist_bottom_sheet_loading_tracks, Toast.LENGTH_SHORT).show();

        // Taken at the tap: a large artist's songs can come after the screen turned and this sheet went
        MediaActions.Later later = MediaActions.later(requireActivity());
        Context app = later.app();
        LiveDataUtils.observeFirst(AppContainer.get().artists().getArtistAllSongs(artist.getId()), songs -> {
            if (songs == null || songs.isEmpty()) {
                Toast.makeText(app, R.string.artist_error_retrieving_tracks, Toast.LENGTH_SHORT).show();
            } else if (action == R.id.sheet_add_to_playlist) {
                later.addToPlaylist(songs);
            } else if (action == R.id.sheet_play_next) {
                later.playNext(songs);
            } else {
                later.addToQueue(songs);
            }
            close();
        });
    }

    // Closes the sheet if it is still shown (not after a rotation took it away)
    private void close() {
        if (isAdded()) dismiss();
    }
}
