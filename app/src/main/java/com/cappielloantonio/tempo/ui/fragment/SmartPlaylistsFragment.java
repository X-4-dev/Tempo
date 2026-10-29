package com.cappielloantonio.tempo.ui.fragment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.ListPanelDecoration;
import com.cappielloantonio.tempo.databinding.FragmentSmartPlaylistsBinding;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository;
import com.cappielloantonio.tempo.smartplaylist.GeneratorStore;
import com.cappielloantonio.tempo.smartplaylist.SmartListItem;
import com.cappielloantonio.tempo.smartplaylist.SmartLists;
import com.cappielloantonio.tempo.repository.QueueRepository;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.SmartPlaylistAdapter;
import com.cappielloantonio.tempo.ui.dialog.SmartPlaylistActions;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.UIUtil;

/** Every generator, then every Navidrome smart playlist the user can see, with a button to make a new generator (spec §10.2). */
@UnstableApi
public class SmartPlaylistsFragment extends Fragment implements SmartPlaylistAdapter.Listener {
    private FragmentSmartPlaylistsBinding bind;
    private MainActivity activity;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();
        bind = FragmentSmartPlaylistsBinding.inflate(inflater, container, false);

        bind.toolbar.setNavigationOnClickListener(v -> activity.navController.navigateUp());
        bind.appBarLayout.addOnOffsetChangedListener((appBarLayout, verticalOffset) -> {
            if (bind == null) return;
            bind.toolbar.setTitle(UIUtil.isHeaderScrolledAway(bind.smartPlaylistsInfoSector, verticalOffset) ? getString(R.string.smart_section_title) : null);
        });
        bind.smartPlaylistsNew.setOnClickListener(v -> NavigationUtil.navigate(this, R.id.smartPlaylistBuilderFragment, null));

        SmartPlaylistAdapter adapter = new SmartPlaylistAdapter(this);
        bind.smartPlaylistsRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        ListPanelDecoration.apply(bind.smartPlaylistsRecyclerView, getResources().getDimensionPixelSize(R.dimen.spacing_md));
        bind.smartPlaylistsRecyclerView.setAdapter(adapter);
        SmartLists.live(GeneratorStore.get().live(), new QueueRepository().getQueuesLive(), SmartPlaylistRepository.get().list()).observe(getViewLifecycleOwner(), shown -> {
            if (bind == null) return;
            adapter.setItems(shown.getItems());
            UIUtil.showCount(bind.smartPlaylistsCountLabel, R.plurals.list_count_playlists, shown.getItems().size());
            Integer message = shown.getServerFailed() ? Integer.valueOf(R.string.smart_section_failed) : shown.getItems().isEmpty() ? Integer.valueOf(R.string.smart_section_empty) : null;
            bind.smartPlaylistsMessage.setVisibility(message != null ? View.VISIBLE : View.GONE);
            if (message != null) bind.smartPlaylistsMessage.setText(message);
        });

        return bind.getRoot();
    }

    @Override
    public void onStart() {
        super.onStart();
        activity.setBottomNavigationBarVisibility(true);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    @Override
    public void onSmartItemClick(SmartListItem item) {
        SmartPlaylistActions.tap(this, item);
    }

    @Override
    public void onSmartItemLongClick(SmartListItem item) {
        SmartPlaylistActions.longPress(this, item);
    }

    @Override
    public void onSmartItemMore(SmartListItem item, View anchor) {
        SmartPlaylistActions.showMenu(this, anchor, item);
    }
}
