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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.dialog.ActionSheet;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.repository.RatingRepository;
import com.cappielloantonio.tempo.sonic.SonicAnswer;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.AlbumBottomSheetViewModel;
import com.cappielloantonio.tempo.viewmodel.LibraryViewModel;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.util.List;
import java.util.function.Consumer;

/**
 * An album's sheet: its header (cover, name, artist, the star), then the rows of
 * {@code R.menu.sheet_album} (code health UI-B3). Most rows act on the album's songs, read when tapped.
 */
@UnstableApi
public class AlbumBottomSheetDialog extends BottomSheetDialogFragment {
    private LibraryViewModel libraryViewModel;
    private AlbumBottomSheetViewModel albumBottomSheetViewModel;
    private AlbumID3 album;
    private ViewGroup rows;
    // Whether one of the album's songs is downloaded: Remove all shows then
    private boolean anyDownloaded;
    // A row was tapped: the rows aren't built again (they'd take a second tap) while it waits
    private boolean acting;

    @Nullable
    @Override
    public View onCreateView(LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_album_dialog, container, false);

        Bundle args = getArguments();
        if (args == null || (album = args.getParcelable(Constants.ALBUM_OBJECT)) == null || UIUtil.hasLostArguments(args)) {
            dismissAllowingStateLoss();
            return view;
        }

        libraryViewModel = new ViewModelProvider(requireActivity()).get(LibraryViewModel.class);
        albumBottomSheetViewModel = new ViewModelProvider(requireActivity()).get(AlbumBottomSheetViewModel.class);
        albumBottomSheetViewModel.setAlbum(album);

        initHeader(view);
        rows = view.findViewById(R.id.option_linear_layout);
        showRows();
        return view;
    }

    @Override
    public void onViewCreated(View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (album == null) return;
        // Remove all once the songs are known and one of them is downloaded. Only the sheet's own
        // rows: tied to its view (withSongs isn't, for the actions)
        LiveDataUtils.observeFirst(albumBottomSheetViewModel.getAlbumTracks(), getViewLifecycleOwner(), songs -> {
            if (songs == null) return;
            boolean any = MediaActions.anyDownloaded(requireContext(), songs);
            if (any == anyDownloaded || acting) return;
            anyDownloaded = any;
            showRows();
        });
    }

    private void initHeader(View view) {
        ImageView coverAlbum = view.findViewById(R.id.album_cover_image_view);
        CustomGlideRequest.Builder
                .from(requireContext(), album.getCoverArtId(), CustomGlideRequest.ResourceType.Album)
                .build()
                .into(coverAlbum);

        TextView titleAlbum = view.findViewById(R.id.album_title_text_view);
        titleAlbum.setText(album.getName());
        titleAlbum.setSelected(true);

        TextView artistAlbum = view.findViewById(R.id.album_artist_text_view);
        artistAlbum.setText(album.getArtist());

        ToggleButton favoriteToggle = view.findViewById(R.id.button_favorite);
        favoriteToggle.setChecked(FavoriteRegistry.resolve(FavoriteRegistry.Kind.ALBUM, album.getId(), album.getStarred() != null));
        favoriteToggle.setOnClickListener(v -> albumBottomSheetViewModel.setFavorite(requireContext()));
    }

    private void showRows() {
        Context context = requireContext();
        Menu menu = ActionSheet.menu(context, R.menu.sheet_album);
        menu.findItem(R.id.sheet_remove_download).setVisible(anyDownloaded);
        menu.findItem(R.id.sheet_share).setVisible(Preferences.isSharingEnabled());
        rows.removeAllViews();
        ActionSheet.addRows(context, rows, menu, null, this::onAction);
    }

    /**
     * The album's songs, once read (the sheet stays open until then). Not tied to the sheet: the
     * screen can turn meanwhile, and the action still happens (it uses what onAction took at the tap).
     */
    private void withSongs(Consumer<List<Child>> use) {
        LiveDataUtils.observeFirst(albumBottomSheetViewModel.getAlbumTracks(), songs -> {
            if (songs != null) use.accept(songs);
        });
    }

    // Closes the sheet if it is still shown (not after a rotation took it away)
    private void close() {
        if (isAdded()) dismiss();
    }

    private QueueSource albumSource() {
        return new QueueSource(QueueSource.Type.ALBUM, album.getId(), album.getName() != null ? album.getName() : "");
    }

    private boolean onAction(MenuItem item) {
        acting = true;
        int id = item.getItemId();
        // Taken at the tap: the answers below can come after the screen turned and this sheet went
        MediaActions.Later later = MediaActions.later(requireActivity());
        Context app = later.app();
        QueueSource source = albumSource();
        if (id == R.id.sheet_instant_mix) {
            instantMix();
        } else if (id == R.id.sheet_shuffle) {
            // A played list goes through the minimum rating (owner, 2026-11-12: albums too)
            withSongs(songs -> {
                later.shuffle(RatingRepository.withMinimum(songs), source);
                close();
            });
        } else if (id == R.id.sheet_play_next) {
            withSongs(songs -> {
                later.playNext(songs);
                close();
            });
        } else if (id == R.id.sheet_add_to_queue) {
            withSongs(songs -> {
                later.addToQueue(songs);
                close();
            });
        } else if (id == R.id.sheet_download) {
            withSongs(songs -> {
                MediaActions.download(app, songs);
                close();
            });
        } else if (id == R.id.sheet_add_to_playlist) {
            // The whole album into a playlist (Tempus 8ac059bb, B9)
            withSongs(songs -> {
                later.addToPlaylist(songs);
                close();
            });
        } else if (id == R.id.sheet_remove_download) {
            withSongs(songs -> {
                MediaActions.removeDownloads(app, songs);
                close();
            });
        } else if (id == R.id.sheet_share) {
            // The share is made on the server whatever happens to the screen: its link still goes on the clipboard
            LiveDataUtils.observeFirst(albumBottomSheetViewModel.shareAlbum(), shared -> {
                if (shared != null) {
                    MediaActions.copyLink(app, shared.getUrl());
                    libraryViewModel.refreshShares();
                } else {
                    Toast.makeText(app, R.string.share_create_failed, Toast.LENGTH_SHORT).show();
                }
                close();
            });
        } else if (id == R.id.sheet_go_to_artist) {
            LiveDataUtils.observeFirst(albumBottomSheetViewModel.getArtist(), getViewLifecycleOwner(), artist -> {
                if (artist != null) {
                    Bundle bundle = new Bundle();
                    bundle.putParcelable(Constants.ARTIST_OBJECT, artist);
                    NavigationUtil.navigate(this, R.id.artistPageFragment, bundle);
                } else {
                    Toast.makeText(requireContext(), R.string.album_error_retrieving_artist, Toast.LENGTH_SHORT).show();
                }
                dismiss();
            });
        }
        return true;
    }

    // The album's mix from AudioMuse (spec 2026-11-09 T3), played when it answers; nothing plays when it can't
    private void instantMix() {
        // Taken at the tap: the mix can come after the sheet closed or the screen turned, and still plays
        MediaActions.Later later = MediaActions.later(requireActivity());
        Context app = later.app();
        QueueSource source = new QueueSource(QueueSource.Type.MIX_ALBUM, album.getId(), getString(R.string.queue_name_mix, album.getName()));
        AppContainer.get().sonic().albumMix(album.getId(), MediaActions.INSTANT_MIX_SIZE, new SonicAnswer() {
            @Override
            public void onSongs(@NonNull List<Child> media) {
                List<Child> songs = RatingRepository.withMinimum(media);
                if (!songs.isEmpty()) {
                    later.play(songs, source);
                } else {
                    Toast.makeText(app, R.string.album_error_retrieving_mix, Toast.LENGTH_SHORT).show();
                }
                close();
            }

            @Override
            public void onUnavailable() {
                MediaActions.mixUnavailable(app);
                close();
            }
        });
    }
}
