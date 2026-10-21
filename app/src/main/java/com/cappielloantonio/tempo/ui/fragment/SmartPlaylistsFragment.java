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
import com.cappielloantonio.tempo.databinding.FragmentSmartPlaylistsBinding;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRow;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.SmartPlaylistAdapter;
import com.cappielloantonio.tempo.ui.dialog.SmartPlaylistActions;
import com.cappielloantonio.tempo.util.NavigationUtil;

/** Every smart playlist the user can see, with a button to make a new one (smart playlists spec §2). */
@UnstableApi
public class SmartPlaylistsFragment extends Fragment implements SmartPlaylistAdapter.Listener {
    private FragmentSmartPlaylistsBinding bind;
    private MainActivity activity;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();
        bind = FragmentSmartPlaylistsBinding.inflate(inflater, container, false);

        bind.toolbar.setNavigationOnClickListener(v -> activity.navController.navigateUp());
        bind.smartPlaylistsNew.setOnClickListener(v -> NavigationUtil.navigate(this, R.id.smartPlaylistBuilderFragment, null));

        SmartPlaylistAdapter adapter = new SmartPlaylistAdapter(this);
        bind.smartPlaylistsRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.smartPlaylistsRecyclerView.setAdapter(adapter);
        SmartPlaylistRepository.get().list().observe(getViewLifecycleOwner(), rows -> {
            if (bind == null) return;
            adapter.setItems(rows != null ? rows : java.util.Collections.emptyList());
            Integer message = rows == null ? Integer.valueOf(R.string.smart_section_failed) : rows.isEmpty() ? Integer.valueOf(R.string.smart_section_empty) : null;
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
    public void onSmartPlaylistClick(SmartPlaylistRow row) {
        SmartPlaylistActions.open(this, row);
    }

    @Override
    public void onSmartPlaylistLongClick(SmartPlaylistRow row) {
        SmartPlaylistActions.openRules(this, row.getId());
    }

    @Override
    public void onSmartPlaylistMore(SmartPlaylistRow row, View anchor) {
        SmartPlaylistActions.showMenu(this, anchor, row);
    }
}
