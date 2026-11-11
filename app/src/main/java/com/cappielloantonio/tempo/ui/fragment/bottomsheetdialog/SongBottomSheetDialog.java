package com.cappielloantonio.tempo.ui.fragment.bottomsheetdialog;

import com.cappielloantonio.tempo.sonic.BlendSide;
import com.cappielloantonio.tempo.sonic.SonicJourney;
import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.util.OpenSubsonicExtensionsUtil;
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
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.dialog.ActionSheet;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.LibraryViewModel;
import com.cappielloantonio.tempo.viewmodel.PlaylistPageViewModel;
import com.cappielloantonio.tempo.viewmodel.SongBottomSheetViewModel;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.util.Collections;

/**
 * A song's sheet: its header (cover, title, artist, the star; a long press on the star rates it),
 * then the rows of {@code R.menu.sheet_song} (code health UI-B3), each done through {@link MediaActions}.
 */
@UnstableApi
public class SongBottomSheetDialog extends BottomSheetDialogFragment {
    private LibraryViewModel libraryViewModel;
    private SongBottomSheetViewModel songBottomSheetViewModel;
    private PlaylistPageViewModel playlistPageViewModel;
    private Child song;

    @Nullable
    @Override
    public View onCreateView(LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_song_dialog, container, false);

        Bundle args = getArguments();
        if (args == null || (song = args.getParcelable(Constants.TRACK_OBJECT)) == null || UIUtil.hasLostArguments(args)) {
            dismissAllowingStateLoss();
            return view;
        }

        libraryViewModel = new ViewModelProvider(requireActivity()).get(LibraryViewModel.class);
        songBottomSheetViewModel = new ViewModelProvider(requireActivity()).get(SongBottomSheetViewModel.class);
        playlistPageViewModel = new ViewModelProvider(requireActivity()).get(PlaylistPageViewModel.class);
        songBottomSheetViewModel.setSong(song);

        initHeader(view);
        initRows(view);

        return view;
    }

    private void initHeader(View view) {
        ImageView coverSong = view.findViewById(R.id.song_cover_image_view);
        CustomGlideRequest.Builder
                .from(requireContext(), song.getCoverArtId(), CustomGlideRequest.ResourceType.Song)
                .build()
                .into(coverSong);

        TextView titleSong = view.findViewById(R.id.song_title_text_view);
        titleSong.setText(song.getTitle());
        titleSong.setSelected(true);

        TextView artistSong = view.findViewById(R.id.song_artist_text_view);
        artistSong.setText(song.getArtist());

        ToggleButton favoriteToggle = view.findViewById(R.id.button_favorite);
        favoriteToggle.setChecked(FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, song.getId(), song.getStarred() != null));
        favoriteToggle.setOnClickListener(v -> songBottomSheetViewModel.setFavorite(requireContext()));
        favoriteToggle.setOnLongClickListener(v -> {
            MediaActions.rate(requireActivity(), song);
            dismiss();
            return true;
        });
    }

    private void initRows(View view) {
        Context context = requireContext();
        Menu menu = ActionSheet.menu(context, R.menu.sheet_song);
        // Downloaded or on its way: one queued or stuck can be removed here too (Download queued it again)
        boolean downloaded = DownloadUtil.getDownloadTracker(context).isDownloadedOrPending(song.getId());
        // Bug fix (UI-B3): Download stayed shown next to Remove for a downloaded song
        menu.findItem(R.id.sheet_download).setVisible(!downloaded);
        menu.findItem(R.id.sheet_remove_download).setVisible(downloaded);
        menu.findItem(R.id.sheet_remove_from_playlist).setVisible(playlistIndex() >= 0);
        menu.findItem(R.id.sheet_share).setVisible(Preferences.isSharingEnabled());
        menu.findItem(R.id.sheet_go_to_album).setVisible(song.getAlbumId() != null);
        menu.findItem(R.id.sheet_go_to_artist).setVisible(song.getArtistId() != null);
        // AudioMuse's live features show only while they can work (spec 2026-11-09 §5.4)
        boolean sonic = OpenSubsonicExtensionsUtil.isSonicSimilarityAvailable() && !NetworkUtil.isOffline();
        Child journeyStart = SonicJourney.getStart();
        boolean journeyHere = sonic && journeyStart != null && !journeyStart.getId().equals(song.getId());
        menu.findItem(R.id.sheet_sounds_like).setVisible(sonic);
        menu.findItem(R.id.sheet_journey_from).setVisible(sonic);
        menu.findItem(R.id.sheet_journey_to).setVisible(journeyHere);
        if (journeyHere) menu.findItem(R.id.sheet_journey_to).setTitle(getString(R.string.song_bottom_sheet_journey_to, journeyStart.getTitle()));
        boolean blend = MediaActions.blendAvailable();
        menu.findItem(R.id.sheet_blend_add).setVisible(blend);
        menu.findItem(R.id.sheet_blend_subtract).setVisible(blend);
        ActionSheet.addRows(context, view.findViewById(R.id.option_linear_layout), menu, null, this::onAction);
    }

    /** Opened from a playlist page: the song's index in that whole playlist (B8), or -1. */
    private int playlistIndex() {
        String playlistId = requireArguments().getString(Constants.PLAYLIST_ID);
        int index = requireArguments().getInt(Constants.PLAYLIST_INDEX, -1);
        boolean fromThatPlaylist = playlistId != null && index >= 0
                && playlistPageViewModel.getPlaylist() != null && playlistId.equals(playlistPageViewModel.getPlaylist().getId());
        return fromThatPlaylist ? index : -1;
    }

    private boolean onAction(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.sheet_instant_mix) {
            // AudioMuse answers after this sheet has closed: the seed and the songs like it play then
            MediaActions.instantMix(requireActivity(), song);
        } else if (id == R.id.sheet_sounds_like) {
            Bundle bundle = new Bundle();
            bundle.putString(Constants.MEDIA_SOUNDS_LIKE_SONG, Constants.MEDIA_SOUNDS_LIKE_SONG);
            bundle.putParcelable(Constants.TRACK_OBJECT, song);
            NavigationUtil.navigate(this, R.id.songListPageFragment, bundle);
        } else if (id == R.id.sheet_journey_from) {
            SonicJourney.setStart(song);
            Toast.makeText(requireContext().getApplicationContext(), R.string.journey_pick_end, Toast.LENGTH_LONG).show();
        } else if (id == R.id.sheet_journey_to) {
            Child from = SonicJourney.getStart();
            SonicJourney.setStart(null);
            if (from != null) MediaActions.journey(requireActivity(), from, song);
        } else if (id == R.id.sheet_blend_add || id == R.id.sheet_blend_subtract) {
            MediaActions.addToBlend(requireContext().getApplicationContext(), MediaActions.blendItem(song),
                    id == R.id.sheet_blend_add ? BlendSide.ADD : BlendSide.SUBTRACT);
        } else if (id == R.id.sheet_play_next) {
            MediaActions.playNext(requireActivity(), song);
        } else if (id == R.id.sheet_add_to_queue) {
            MediaActions.addToQueue(requireActivity(), song);
        } else if (id == R.id.sheet_rate) {
            MediaActions.rate(requireActivity(), song);
        } else if (id == R.id.sheet_download) {
            MediaActions.download(requireContext(), song);
        } else if (id == R.id.sheet_remove_download) {
            MediaActions.removeDownloads(requireContext(), Collections.singletonList(song));
        } else if (id == R.id.sheet_add_to_playlist) {
            MediaActions.addToPlaylist(requireActivity(), Collections.singletonList(song));
        } else if (id == R.id.sheet_remove_from_playlist) {
            Context app = requireContext().getApplicationContext();
            playlistPageViewModel.removeSong(playlistIndex(), () ->
                    Toast.makeText(app, R.string.playlist_chooser_dialog_toast_remove_success, Toast.LENGTH_SHORT).show());
        } else if (id == R.id.sheet_go_to_album) {
            // Closes once the album is known: its page needs it
            LiveDataUtils.observeFirst(songBottomSheetViewModel.getAlbum(), getViewLifecycleOwner(), album -> {
                if (album != null) {
                    Bundle bundle = new Bundle();
                    bundle.putParcelable(Constants.ALBUM_OBJECT, album);
                    NavigationUtil.navigate(this, R.id.albumPageFragment, bundle);
                } else {
                    Toast.makeText(requireContext(), R.string.song_bottom_sheet_error_retrieving_album, Toast.LENGTH_SHORT).show();
                }
                dismiss();
            });
            return true;
        } else if (id == R.id.sheet_go_to_artist) {
            LiveDataUtils.observeFirst(songBottomSheetViewModel.getArtist(), getViewLifecycleOwner(), artist -> {
                if (artist != null) {
                    Bundle bundle = new Bundle();
                    bundle.putParcelable(Constants.ARTIST_OBJECT, artist);
                    NavigationUtil.navigate(this, R.id.artistPageFragment, bundle);
                } else {
                    Toast.makeText(requireContext(), R.string.song_bottom_sheet_error_retrieving_artist, Toast.LENGTH_SHORT).show();
                }
                dismiss();
            });
            return true;
        } else if (id == R.id.sheet_share) {
            // The share is made on the server whatever happens to the screen: its link still goes on
            // the clipboard after a rotation (the application's context, taken at the tap)
            Context app = requireContext().getApplicationContext();
            LiveDataUtils.observeFirst(songBottomSheetViewModel.shareTrack(), shared -> {
                if (shared != null) {
                    MediaActions.copyLink(app, shared.getUrl());
                    libraryViewModel.refreshShares();
                } else {
                    Toast.makeText(app, R.string.share_create_failed, Toast.LENGTH_SHORT).show();
                }
                if (isAdded()) dismiss();
            });
            return true;
        }
        dismiss();
        return true;
    }
}
