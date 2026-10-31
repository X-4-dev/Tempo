package com.cappielloantonio.tempo.ui.fragment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.TooltipCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.model.Download;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.PanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentDownloadBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.model.DownloadStack;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.DownloadHorizontalAdapter;
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.MappingUtil;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.DownloadViewModel;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@UnstableApi
public class DownloadFragment extends Fragment implements ClickCallback {
    private static final String TAG = "DownloadFragment";

    private FragmentDownloadBinding bind;
    private MainActivity activity;
    private DownloadViewModel downloadViewModel;

    private DownloadHorizontalAdapter downloadHorizontalAdapter;
    private List<Child> downloadedSongs;
    private OnBackPressedCallback backCallback;

    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    private MaterialToolbar materialToolbar;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        bind = FragmentDownloadBinding.inflate(inflater, container, false);
        View view = bind.getRoot();
        downloadViewModel = new ViewModelProvider(requireActivity()).get(DownloadViewModel.class);

        return view;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        initAppBar();
        initBackPressing();
        initDownloadedView();
        initSelection();

        bind.emptyDownloadBrowseButton.setOnClickListener(v -> NavigationUtil.navigate(this, R.id.albumCatalogueFragment, null));
    }

    @Override
    public void onStart() {
        super.onStart();

        initializeMediaBrowser();
        activity.setBottomNavigationBarVisibility(true);
        activity.setBottomSheetVisibility(true);
    }

    @Override
    public void onStop() {
        releaseMediaBrowser();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void initAppBar() {
        materialToolbar = bind.getRoot().findViewById(R.id.toolbar);

        activity.setSupportActionBar(materialToolbar);
        Objects.requireNonNull(materialToolbar.getOverflowIcon()).setTint(requireContext().getResources().getColor(R.color.titleTextColor, null));
    }

    private void initDownloadedView() {
        bind.downloadedRecyclerView.setHasFixedSize(true);
        bind.downloadedRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));

        downloadHorizontalAdapter = new DownloadHorizontalAdapter(this);
        downloadHorizontalAdapter.setOnSelectionChanged(this::showHeader);
        bind.downloadedRecyclerView.setAdapter(downloadHorizontalAdapter);
        // Each group of downloads (an album's songs, an artist's albums) on its own panel, as Home's sections
        bind.downloadedRecyclerView.addItemDecoration(new PanelDecoration(requireContext(),
                getResources().getDimensionPixelSize(R.dimen.spacing_sm), getResources().getDimensionPixelSize(R.dimen.spacing_lg),
                getResources().getDimensionPixelSize(R.dimen.spacing_lg)) {
            @Override
            protected int[] panels(@NonNull RecyclerView parent) {
                int[] panels = new int[downloadHorizontalAdapter.getItemCount()];
                int panel = -1;
                for (int i = 0; i < panels.length; i++) {
                    if (downloadHorizontalAdapter.startsGroup(i)) panel++;
                    panels[i] = panel;
                }
                return panels;
            }
        });

        downloadViewModel.getDownloadedTracks(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), songs -> {
            if (songs != null) {
                downloadedSongs = songs;

                if (songs.isEmpty()) {
                    if (bind != null) {
                        downloadHorizontalAdapter.stopSelecting();
                        bind.emptyDownloadLayout.setVisibility(View.VISIBLE);
                        bind.downloadDownloadedSector.setVisibility(View.GONE);
                        bind.downloadedGroupByImageView.setVisibility(View.GONE);
                    }
                } else {
                    if (bind != null) {
                        bind.emptyDownloadLayout.setVisibility(View.GONE);
                        bind.downloadDownloadedSector.setVisibility(View.VISIBLE);
                        bind.downloadedGroupByImageView.setVisibility(View.VISIBLE);

                        showLevel(false);
                    }
                }

                if (bind != null) bind.loadingProgressBar.setVisibility(View.GONE);
            }
        });

        // Observed once: observing it from the songs' observer added one more observer, and one
        // more back callback, every time the downloads changed
        downloadViewModel.getViewStack().observe(getViewLifecycleOwner(), stack -> showLevel(true));

        bind.downloadedGroupByImageView.setOnClickListener(view -> showPopupMenu(view, R.menu.download_popup_menu));
        bind.downloadedGoBackImageView.setOnClickListener(view -> downloadViewModel.popViewStack());
        bind.shuffleDownloadedTextViewClickable.setOnClickListener(view -> shuffle());
    }

    /** Shows the songs, or groups, of the level last opened; from its top when the level changed. */
    private void showLevel(boolean levelChanged) {
        ArrayList<DownloadStack> stack = downloadViewModel.getViewStack().getValue();
        if (bind == null || downloadedSongs == null || downloadedSongs.isEmpty() || stack == null || stack.isEmpty()) return;

        DownloadStack lastLevel = stack.get(stack.size() - 1);

        switch (lastLevel.getId()) {
            case Constants.DOWNLOAD_TYPE_TRACK:
                downloadHorizontalAdapter.setItems(Constants.DOWNLOAD_TYPE_TRACK, lastLevel.getId(), lastLevel.getView(), downloadedSongs);
                break;
            case Constants.DOWNLOAD_TYPE_ALBUM:
                downloadHorizontalAdapter.setItems(Constants.DOWNLOAD_TYPE_TRACK, lastLevel.getId(), lastLevel.getView(), downloadedSongs);
                break;
            case Constants.DOWNLOAD_TYPE_ARTIST:
                downloadHorizontalAdapter.setItems(Constants.DOWNLOAD_TYPE_ALBUM, lastLevel.getId(), lastLevel.getView(), downloadedSongs);
                break;
            case Constants.DOWNLOAD_TYPE_GENRE:
                downloadHorizontalAdapter.setItems(Constants.DOWNLOAD_TYPE_TRACK, lastLevel.getId(), lastLevel.getView(), downloadedSongs);
                break;
            case Constants.DOWNLOAD_TYPE_YEAR:
                downloadHorizontalAdapter.setItems(Constants.DOWNLOAD_TYPE_TRACK, lastLevel.getId(), lastLevel.getView(), downloadedSongs);
                break;
        }

        if (levelChanged) bind.downloadedRecyclerView.scrollToPosition(0);
        bind.downloadedGroupByImageView.setText(groupLabel(stack.get(0).getId()));
        showHeader();
    }

    /**
     * The header for browsing (back arrow, title, count of downloads, Shuffle, grouping), or, while
     * selecting, for the selection (stop, number picked, count of their songs, the actions).
     */
    private void showHeader() {
        if (bind == null) return;
        ArrayList<DownloadStack> stack = downloadViewModel.getViewStack().getValue();
        int levels = stack != null ? stack.size() : 1;
        boolean selecting = downloadHorizontalAdapter.isSelecting();
        int picked = downloadHorizontalAdapter.getSelectedCount();

        bind.downloadedGoBackImageView.setVisibility(!selecting && levels > 1 ? View.VISIBLE : View.GONE);
        bind.downloadedSelectionCloseImageView.setVisibility(selecting ? View.VISIBLE : View.GONE);
        bind.downloadedTextViewRefreshable.setText(selecting
                ? getResources().getQuantityString(R.plurals.download_select_count, picked, picked)
                : getString(R.string.download_title_section));

        int songs = selecting ? downloadHorizontalAdapter.getSelectedSongs().size() : (downloadedSongs != null ? downloadedSongs.size() : 0);
        UIUtil.showCount(bind.downloadedCountLabel, R.plurals.list_count_songs, songs);

        bind.shuffleDownloadedTextViewClickable.setVisibility(selecting ? View.GONE : View.VISIBLE);
        bind.downloadedGroupByImageView.setVisibility(selecting ? View.GONE : View.VISIBLE);
        for (View action : new View[]{bind.downloadedSelectionPlayNextButton, bind.downloadedSelectionAddToPlaylistButton, bind.downloadedSelectionRemoveButton}) {
            action.setVisibility(selecting ? View.VISIBLE : View.GONE);
            action.setEnabled(picked > 0);
        }

        if (backCallback != null) backCallback.setEnabled(selecting || levels > 1);
    }

    private void initSelection() {
        bind.downloadedSelectionCloseImageView.setOnClickListener(v -> downloadHorizontalAdapter.stopSelecting());
        for (View action : new View[]{bind.downloadedSelectionPlayNextButton, bind.downloadedSelectionAddToPlaylistButton, bind.downloadedSelectionRemoveButton}) {
            TooltipCompat.setTooltipText(action, action.getContentDescription());
        }

        bind.downloadedSelectionPlayNextButton.setOnClickListener(v -> {
            List<Child> songs = downloadHorizontalAdapter.getSelectedSongs();
            if (songs.isEmpty()) return;
            MediaManager.enqueue(mediaBrowserListenableFuture, songs, true);
            activity.setBottomSheetInPeek(true);
            downloadHorizontalAdapter.stopSelecting();
        });

        bind.downloadedSelectionAddToPlaylistButton.setOnClickListener(v -> {
            List<Child> songs = downloadHorizontalAdapter.getSelectedSongs();
            if (songs.isEmpty()) return;
            PlaylistChooserDialog.open(requireActivity().getSupportFragmentManager(), songs);
            downloadHorizontalAdapter.stopSelecting();
        });

        // Asked first: the songs would have to be downloaded again
        bind.downloadedSelectionRemoveButton.setOnClickListener(v -> {
            List<Child> songs = downloadHorizontalAdapter.getSelectedSongs();
            if (songs.isEmpty()) return;
            new MaterialAlertDialogBuilder(requireContext())
                    .setMessage(getResources().getQuantityString(R.plurals.download_select_remove_confirm, songs.size(), songs.size()))
                    .setPositiveButton(R.string.downloaded_bottom_sheet_remove, (dialog, which) -> {
                        List<MediaItem> mediaItems = MappingUtil.mapDownloads(songs);
                        List<Download> downloads = songs.stream().map(Download::new).collect(Collectors.toList());
                        DownloadUtil.getDownloadTracker(requireContext()).remove(mediaItems, downloads);
                        downloadHorizontalAdapter.stopSelecting();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
    }

    private void shuffle() {
        List<Child> songs = downloadHorizontalAdapter.getShuffling();

        if (songs != null && !songs.isEmpty()) {
            Collections.shuffle(songs);
            MediaManager.startQueue(mediaBrowserListenableFuture, songs, 0, downloadsSource());
            activity.setBottomSheetInPeek(true);
        }
    }

    // Back stops selecting, then goes up the levels opened; on the first level it is the app's own
    private void initBackPressing() {
        backCallback = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                if (downloadHorizontalAdapter.isSelecting()) {
                    downloadHorizontalAdapter.stopSelecting();
                } else {
                    downloadViewModel.popViewStack();
                }
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), backCallback);
    }

    private void showPopupMenu(View view, int menuResource) {
        PopupMenu popup = new PopupMenu(requireContext(), view);
        popup.getMenuInflater().inflate(menuResource, popup.getMenu());

        popup.setOnMenuItemClickListener(menuItem -> {
            if (menuItem.getItemId() == R.id.menu_download_group_by_track) {
                downloadViewModel.initViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_TRACK, null));
                Preferences.setDefaultDownloadViewType(Constants.DOWNLOAD_TYPE_TRACK);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_download_group_by_album) {
                downloadViewModel.initViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_ALBUM, null));
                Preferences.setDefaultDownloadViewType(Constants.DOWNLOAD_TYPE_ALBUM);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_download_group_by_artist) {
                downloadViewModel.initViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_ARTIST, null));
                Preferences.setDefaultDownloadViewType(Constants.DOWNLOAD_TYPE_ARTIST);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_download_group_by_genre) {
                downloadViewModel.initViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_GENRE, null));
                Preferences.setDefaultDownloadViewType(Constants.DOWNLOAD_TYPE_GENRE);
                return true;
            } else if (menuItem.getItemId() == R.id.menu_download_group_by_year) {
                downloadViewModel.initViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_YEAR, null));
                Preferences.setDefaultDownloadViewType(Constants.DOWNLOAD_TYPE_YEAR);
                return true;
            }

            return false;
        });

        popup.show();
    }

    /** The grouping's name, as the group menu has it ("Album"), for the button that opens it. */
    private String groupLabel(String type) {
        switch (type) {
            case Constants.DOWNLOAD_TYPE_ALBUM:
                return getString(R.string.menu_group_by_album);
            case Constants.DOWNLOAD_TYPE_ARTIST:
                return getString(R.string.menu_group_by_artist);
            case Constants.DOWNLOAD_TYPE_GENRE:
                return getString(R.string.menu_group_by_genre);
            case Constants.DOWNLOAD_TYPE_YEAR:
                return getString(R.string.menu_group_by_year);
            default:
                return getString(R.string.menu_group_by_track);
        }
    }

    private void initializeMediaBrowser() {
        mediaBrowserListenableFuture = MediaManager.connectBrowser(requireContext());
    }

    private void releaseMediaBrowser() {
        MediaManager.release(mediaBrowserListenableFuture);
    }

    @Override
    public void onYearClick(Bundle bundle) {
        downloadViewModel.pushViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_YEAR, bundle.getString(Constants.DOWNLOAD_TYPE_YEAR)));
    }

    @Override
    public void onGenreClick(Bundle bundle) {
        downloadViewModel.pushViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_GENRE, bundle.getString(Constants.DOWNLOAD_TYPE_GENRE)));
    }

    @Override
    public void onArtistClick(Bundle bundle) {
        downloadViewModel.pushViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_ARTIST, bundle.getString(Constants.DOWNLOAD_TYPE_ARTIST)));
    }

    @Override
    public void onAlbumClick(Bundle bundle) {
        downloadViewModel.pushViewStack(new DownloadStack(Constants.DOWNLOAD_TYPE_ALBUM, bundle.getString(Constants.DOWNLOAD_TYPE_ALBUM)));
    }

    private QueueSource downloadsSource() {
        return new QueueSource(QueueSource.Type.DOWNLOADS, null, getString(R.string.queue_name_downloads));
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        MediaManager.startQueue(mediaBrowserListenableFuture, bundle.getParcelableArrayList(Constants.TRACKS_OBJECT), bundle.getInt(Constants.ITEM_POSITION), downloadsSource());
        activity.setBottomSheetInPeek(true);
    }

    @Override
    public void onMediaLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.songBottomSheetDialog, bundle);
    }

    @Override
    public void onDownloadGroupLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.downloadBottomSheetDialog, bundle);
    }
}
