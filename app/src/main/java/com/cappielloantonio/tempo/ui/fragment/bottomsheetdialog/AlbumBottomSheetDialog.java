package com.cappielloantonio.tempo.ui.fragment.bottomsheetdialog;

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
import com.cappielloantonio.tempo.interfaces.MediaCallback;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.repository.AlbumRepository;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.dialog.ActionSheet;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.LiveDataUtils;
import com.cappielloantonio.tempo.util.MusicUtil;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.AlbumBottomSheetViewModel;
import com.cappielloantonio.tempo.viewmodel.LibraryViewModel;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.util.ArrayList;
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
        // Remove all once the songs are known and one of them is downloaded
        withSongs(songs -> {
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

    /** The album's songs, once read (the sheet stays open until then). */
    private void withSongs(Consumer<List<Child>> use) {
        LiveDataUtils.observeFirst(albumBottomSheetViewModel.getAlbumTracks(), getViewLifecycleOwner(), songs -> {
            if (songs != null) use.accept(songs);
        });
    }

    private QueueSource albumSource() {
        return new QueueSource(QueueSource.Type.ALBUM, album.getId(), album.getName() != null ? album.getName() : "");
    }

    private boolean onAction(MenuItem item) {
        acting = true;
        int id = item.getItemId();
        if (id == R.id.sheet_instant_mix) {
            instantMix();
        } else if (id == R.id.sheet_shuffle) {
            withSongs(songs -> {
                MediaActions.shuffle(requireActivity(), songs, albumSource());
                dismiss();
            });
        } else if (id == R.id.sheet_play_next) {
            withSongs(songs -> {
                MediaActions.playNext(requireActivity(), songs);
                dismiss();
            });
        } else if (id == R.id.sheet_add_to_queue) {
            withSongs(songs -> {
                MediaActions.addToQueue(requireActivity(), songs);
                dismiss();
            });
        } else if (id == R.id.sheet_download) {
            withSongs(songs -> {
                MediaActions.download(requireContext(), songs);
                dismiss();
            });
        } else if (id == R.id.sheet_add_to_playlist) {
            // The whole album into a playlist (Tempus 8ac059bb, B9)
            withSongs(songs -> {
                MediaActions.addToPlaylist(requireActivity(), songs);
                dismiss();
            });
        } else if (id == R.id.sheet_remove_download) {
            withSongs(songs -> {
                MediaActions.removeDownloads(requireContext(), songs);
                dismiss();
            });
        } else if (id == R.id.sheet_share) {
            LiveDataUtils.observeFirst(albumBottomSheetViewModel.shareAlbum(), getViewLifecycleOwner(), shared -> {
                if (shared != null) {
                    MediaActions.copyLink(requireContext(), shared.getUrl());
                    libraryViewModel.refreshShares(requireActivity());
                } else {
                    // Through the application: from the sheet, it went as the sheet closed
                    Toast.makeText(requireContext().getApplicationContext(), R.string.share_create_failed, Toast.LENGTH_SHORT).show();
                }
                dismiss();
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

    // The server's mix for the album, started when it answers
    private void instantMix() {
        new AlbumRepository().getInstantMix(album, 20, new MediaCallback() {
            @Override
            public void onError(Exception exception) {
                // Said and closed, as the song's and artist's mixes do: the tap seemed to do nothing
                android.util.Log.w("AlbumBottomSheetDialog", "Instant mix failed", exception);
                if (!isAdded()) return;
                Toast.makeText(requireContext(), R.string.album_error_retrieving_mix, Toast.LENGTH_SHORT).show();
                dismiss();
            }

            @Override
            @SuppressWarnings("unchecked")
            public void onLoadMedia(List<?> media) {
                // The sheet was closed before the mix came: requireActivity() threw
                if (!isAdded()) return;

                ArrayList<Child> songs = (ArrayList<Child>) media;
                MusicUtil.ratingFilter(songs);
                if (!songs.isEmpty()) {
                    MediaActions.play(requireActivity(), songs,
                            new QueueSource(QueueSource.Type.MIX_ALBUM, album.getId(), getString(R.string.queue_name_mix, album.getName())));
                } else {
                    Toast.makeText(requireContext(), R.string.album_error_retrieving_mix, Toast.LENGTH_SHORT).show();
                }
                dismiss();
            }
        });
    }
}
