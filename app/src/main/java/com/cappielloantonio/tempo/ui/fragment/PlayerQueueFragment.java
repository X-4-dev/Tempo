package com.cappielloantonio.tempo.ui.fragment;

import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.databinding.InnerFragmentPlayerQueueBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.adapter.PlayerSongQueueAdapter;
import com.cappielloantonio.tempo.ui.player.MiniPlayerBar;
import com.cappielloantonio.tempo.ui.player.PlayerColors;
import com.cappielloantonio.tempo.ui.player.PlayerTintApplier;
import com.cappielloantonio.tempo.viewmodel.PlayerTintViewModel;
import com.cappielloantonio.tempo.ui.dialog.QueueActions;
import com.cappielloantonio.tempo.ui.fragment.bottomsheetdialog.ManageQueuesBottomSheet;
import com.cappielloantonio.tempo.ui.player.QueueChips;
import com.cappielloantonio.tempo.model.QueueSummary;
import com.cappielloantonio.tempo.model.SongColumns;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.viewmodel.PlayerBottomSheetViewModel;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

@UnstableApi
public class PlayerQueueFragment extends Fragment implements ClickCallback {
    private static final String TAG = "PlayerQueueFragment";

    private InnerFragmentPlayerQueueBinding bind;

    private PlayerBottomSheetViewModel playerBottomSheetViewModel;
    private ListenableFuture<MediaBrowser> mediaBrowserListenableFuture;

    private PlayerSongQueueAdapter playerSongQueueAdapter;
    private PlayerColors shownColors;
    // The bar at the page's bottom: what's playing, play/pause, next
    private MiniPlayerBar miniPlayer;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        bind = InnerFragmentPlayerQueueBinding.inflate(inflater, container, false);
        View view = bind.getRoot();

        playerBottomSheetViewModel = new ViewModelProvider(requireActivity()).get(PlayerBottomSheetViewModel.class);

        initQueueRecyclerView();
        initQueueChips();
        initMiniPlayer();
        initTint();

        return view;
    }

    // ---- Queues: the chip row ------------------------------------------------------------------

    private List<QueueSummary> shownQueues = Collections.emptyList();
    @Nullable
    private String shownCurrentId;

    private void initQueueChips() {
        playerBottomSheetViewModel.getQueues().observe(getViewLifecycleOwner(), queues -> {
            shownQueues = queues != null ? queues : Collections.emptyList();
            renderChips();
        });
        playerBottomSheetViewModel.getCurrentQueueId().observe(getViewLifecycleOwner(), id -> {
            boolean changed = !Objects.equals(id, shownCurrentId);
            shownCurrentId = id;
            renderChips();
            if (changed) scrollToPlayingSong();
        });
    }

    private void renderChips() {
        if (bind == null) return;
        bind.playerQueueChipsScroll.setVisibility(QueueChips.showRow(shownQueues) ? View.VISIBLE : View.GONE);
        bind.playerCleanQueueButton.setVisibility(currentSummary() != null ? View.VISIBLE : View.GONE);

        ChipGroup group = bind.playerQueueChips;
        group.removeAllViews();
        LayoutInflater inflater = getLayoutInflater();

        // First, in view at the row's start however many queues follow it
        Chip manage = (Chip) inflater.inflate(R.layout.item_queue_chip, group, false);
        manage.setId(View.generateViewId());
        manage.setText(R.string.queue_manage);
        manage.setCheckable(false);
        manage.setOnClickListener(v -> new ManageQueuesBottomSheet().show(getChildFragmentManager(), ManageQueuesBottomSheet.TAG));
        group.addView(manage);

        for (QueueChips.Chip queue : QueueChips.chips(shownQueues, shownCurrentId, (name, count) -> getString(R.string.queue_chip, name, count))) {
            Chip chip = (Chip) inflater.inflate(R.layout.item_queue_chip, group, false);
            chip.setId(View.generateViewId());
            chip.setText(queue.getLabel());
            chip.setChecked(queue.getChecked());
            // ✦ for a smart playlist's queue, else the pin when pinned
            if (queue.getGenerator() || queue.getPinned()) {
                chip.setChipIconResource(queue.getGenerator() ? R.drawable.ic_tune : R.drawable.ic_pin);
                chip.setChipIconVisible(true);
            }
            chip.setOnClickListener(v -> {
                if (!queue.getId().equals(shownCurrentId)) MediaManager.switchQueue(activityBrowser(), queue.getId());
            });
            chip.setOnLongClickListener(v -> {
                QueueSummary summary = summaryOf(queue.getId());
                if (summary != null) {
                    QueueActions.show(v, requireActivity(), activityBrowser(), summary, queue.getChecked(), this::closePlayer);
                }
                return true;
            });
            group.addView(chip);
        }
    }

    @Nullable
    private QueueSummary summaryOf(String id) {
        for (QueueSummary queue : shownQueues) {
            if (queue.info.getId().equals(id)) return queue;
        }
        return null;
    }

    @Nullable
    private QueueSummary currentSummary() {
        return shownCurrentId != null ? summaryOf(shownCurrentId) : null;
    }

    // Commands that outlive this page (switch, delete, save) go through the activity's browser
    private ListenableFuture<MediaBrowser> activityBrowser() {
        return PlayerHost.of(this).getMediaBrowserListenableFuture();
    }

    private void closePlayer() {
        PlayerHost host = PlayerHost.from(getActivity());
        if (host != null) host.setBottomSheetInPeek(false);
    }

    // A tap on the bar (not its buttons) goes back to Now Playing, on the cover
    private void initMiniPlayer() {
        miniPlayer = new MiniPlayerBar(bind.playerQueueMiniPlayer);
        // Above the shuffle button (6dp, 8dp hovered), which slides down past the bar as it hides:
        // under it, not over its buttons. No shadow: the bar stays flat, as on Home
        View bar = bind.playerQueueMiniPlayer.getRoot();
        bar.setElevation(8 * getResources().getDisplayMetrics().density);
        bar.setOutlineProvider(null);
        bind.playerQueueMiniPlayer.getRoot().setOnClickListener(view -> {
            if (getParentFragment() instanceof PlayerBottomSheetFragment) {
                ((PlayerBottomSheetFragment) getParentFragment()).goBackToFirstPage();
            }
        });
    }

    /** The queue page takes the cover's wash, as the rest of the player (UI refresh §4). */
    private void initTint() {
        PlayerTintViewModel tint = new ViewModelProvider(requireActivity()).get(PlayerTintViewModel.class);
        tint.getColors().observe(getViewLifecycleOwner(), colors -> {
            if (bind == null || colors == null) return;
            PlayerColors from = shownColors != null ? shownColors : colors;
            shownColors = colors;
            PlayerTintApplier.animate(from, colors, step -> {
                if (bind == null) return;
                PlayerTintApplier.background(bind.getRoot(), step);
                PlayerTintApplier.miniPlayer(bind.playerQueueMiniPlayer.getRoot(), step);
            });
            PlayerTintApplier.queue(bind.playerQueueRecyclerView, colors);
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        initializeBrowser();
        bindMediaController();
    }

    @Override
    public void onResume() {
        super.onResume();
        setMediaBrowserListenableFuture();
        updateNowPlayingItem();
        scrollToPlayingSong();
    }

    // Opening the queue shows the song playing now (Tempus #247), once the controller is connected:
    // waiting on the main thread for it soft-locked the screen (Tempus 3721484d)
    private void scrollToPlayingSong() {
        ListenableFuture<MediaBrowser> future = mediaBrowserListenableFuture;
        if (future == null) return;
        future.addListener(() -> {
            if (bind == null || future.isCancelled()) return;
            try {
                int index = MediaManager.playingRow(future.get(), playerSongQueueAdapter.getItems());
                if (index >= 0) bind.playerQueueRecyclerView.scrollToPosition(index);
            } catch (Exception e) {
                Log.e(TAG, "scrollToPlayingSong: no controller", e);
            }
        }, ContextCompat.getMainExecutor(requireContext()));
    }

    @Override
    public void onStop() {
        // No ticks while the page isn't shown
        miniPlayer.stop();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        miniPlayer.stop();
        bind = null;
    }

    private void initializeBrowser() {
        mediaBrowserListenableFuture = PlayerConnection.browser(this);
    }

    private void bindMediaController() {
        PlayerConnection.listen(this, mediaBrowserListenableFuture, mediaBrowser -> {
            initShuffleButton(mediaBrowser);
            initCleanButton();
            // The rows follow track changes while the page is started
            return playerSongQueueAdapter.playingListener();
        });
        PlayerConnection.listen(this, mediaBrowserListenableFuture, miniPlayer::connect);
    }

    private void setMediaBrowserListenableFuture() {
        playerSongQueueAdapter.setMediaBrowserListenableFuture(mediaBrowserListenableFuture);
    }

    private void initQueueRecyclerView() {
        bind.playerQueueRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.playerQueueRecyclerView.setHasFixedSize(true);

        playerSongQueueAdapter = new PlayerSongQueueAdapter(this);
        bind.playerQueueRecyclerView.setAdapter(playerSongQueueAdapter);
        playerBottomSheetViewModel.getQueueSong().observe(getViewLifecycleOwner(), queue -> {
            if (queue != null) {
                playerSongQueueAdapter.setItems(SongColumns.toChildren(queue));
            }
        });

        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, ItemTouchHelper.LEFT) {
            int originalPosition = -1;
            int fromPosition = -1;
            int toPosition = -1;

            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                if (originalPosition == -1) {
                    originalPosition = viewHolder.getBindingAdapterPosition();
                }

                fromPosition = viewHolder.getBindingAdapterPosition();
                toPosition = target.getBindingAdapterPosition();
                // A row being laid out again has no position, and moving it threw
                if (fromPosition == RecyclerView.NO_POSITION || toPosition == RecyclerView.NO_POSITION) return false;

                /*
                 * Per spostare un elemento nella coda devo:
                 *    - Spostare graficamente la traccia da una posizione all'altra con Collections.swap()
                 *    - Spostare nel db la traccia, tramite QueueRepository
                 *    - Notificare il Service dell'avvenuto spostamento con MusicPlayerRemote.moveSong()
                 *
                 * In onMove prendo la posizione di inizio e fine, ma solo al rilascio dell'elemento procedo allo spostamento
                 * In questo modo evito che ad ogni cambio di posizione vada a riscrivere nel db
                 * Al rilascio dell'elemento chiamo il metodo clearView()
                 */

                // A move, as notifyItemMoved says: a fast drag can pass rows, and nothing redraws them
                // after: the queue read back matches the list, so its diff finds no change
                List<Child> songs = playerSongQueueAdapter.getItems();
                songs.add(toPosition, songs.remove(fromPosition));
                recyclerView.getAdapter().notifyItemMoved(fromPosition, toPosition);

                return false;
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);

                if (originalPosition != -1 && fromPosition != -1 && toPosition != -1) {
                    MediaManager.swap(mediaBrowserListenableFuture, playerSongQueueAdapter.getItems(), originalPosition, toPosition);
                }

                originalPosition = -1;
                fromPosition = -1;
                toPosition = -1;
            }

            // The song playing can't be removed, so its row doesn't move sideways (PB-11)
            @Override
            public int getSwipeDirs(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                ListenableFuture<MediaBrowser> future = mediaBrowserListenableFuture;
                int position = viewHolder.getBindingAdapterPosition();
                if (position != RecyclerView.NO_POSITION && future != null && future.isDone() && !future.isCancelled()) {
                    try {
                        if (!MediaManager.removable(future.get(), playerSongQueueAdapter.getItems(), position)) return 0;
                    } catch (Exception e) {
                        Log.w(TAG, "getSwipeDirs: no controller", e);
                    }
                }
                return super.getSwipeDirs(recyclerView, viewHolder);
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                int position = viewHolder.getBindingAdapterPosition();
                if (position == RecyclerView.NO_POSITION) return;
                MediaManager.remove(mediaBrowserListenableFuture, playerSongQueueAdapter.getItems(), position);
                viewHolder.getBindingAdapter().notifyDataSetChanged();
            }
        }).attachToRecyclerView(bind.playerQueueRecyclerView);
    }

    private void initShuffleButton(MediaBrowser mediaBrowser) {
        bind.playerShuffleQueueFab.setOnClickListener(view -> {
            // The row after the playing song: offline the player holds only some rows (PB-2)
            int startPosition = MediaManager.playingRow(mediaBrowser, playerSongQueueAdapter.getItems()) + 1;
            int endPosition = playerSongQueueAdapter.getItems().size() - 1;

            if (startPosition < endPosition) {
                ArrayList<Integer> pool = new ArrayList<>();

                for (int i = startPosition; i <= endPosition; i++) {
                    pool.add(i);
                }

                while (pool.size() >= 2) {
                    int fromPosition = (int) (Math.random() * (pool.size()));
                    int positionA = pool.get(fromPosition);
                    pool.remove(fromPosition);

                    int toPosition = (int) (Math.random() * (pool.size()));
                    int positionB = pool.get(toPosition);
                    pool.remove(toPosition);

                    Collections.swap(playerSongQueueAdapter.getItems(), positionA, positionB);
                }

                // Drawn here: the queue read back matches the list, so its diff finds no change
                playerSongQueueAdapter.notifyItemRangeChanged(startPosition, endPosition - startPosition + 1);
                MediaManager.shuffle(mediaBrowserListenableFuture, playerSongQueueAdapter.getItems(), startPosition, endPosition);
            }
        });
    }

    /**
     * Deletes the current queue (asking first when it's long). The player moves on, paused, to the
     * most recently used other queue; with none left it stops and the player closes.
     */
    private void initCleanButton() {
        bind.playerCleanQueueButton.setOnClickListener(view -> {
            QueueSummary current = currentSummary();
            if (current == null) return;
            // Taken now: the dialog can outlive this page's attachment (requireActivity then threw)
            androidx.fragment.app.FragmentActivity activity = requireActivity();
            PlayerHost host = PlayerHost.of(this);
            QueueActions.confirmDelete(activity, host.getMediaBrowserListenableFuture(), current,
                    () -> host.setBottomSheetInPeek(false));
        });
    }

    private void updateNowPlayingItem() {
        playerSongQueueAdapter.notifyDataSetChanged();
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        MediaManager.playFromQueue(mediaBrowserListenableFuture, bundle.getParcelableArrayList(Constants.TRACKS_OBJECT), bundle.getInt(Constants.ITEM_POSITION));
    }
}