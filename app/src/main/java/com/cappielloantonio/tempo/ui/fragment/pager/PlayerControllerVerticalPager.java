package com.cappielloantonio.tempo.ui.fragment.pager;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import com.cappielloantonio.tempo.ui.fragment.PlayerControllerFragment;
import com.cappielloantonio.tempo.ui.fragment.PlayerQueueFragment;

@OptIn(markerClass = UnstableApi.class)
public class PlayerControllerVerticalPager extends FragmentStateAdapter {
    private final Fragment host;

    public PlayerControllerVerticalPager(@NonNull Fragment fragment) {
        super(fragment);

        this.host = fragment;
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        if (position == 1) return new PlayerQueueFragment();
        return new PlayerControllerFragment();
    }

    @Override
    public int getItemCount() {
        return 2;
    }

    /**
     * The page's fragment, found where FragmentStateAdapter keeps it ("f" + item id), so a page
     * brought back after a rotation is found too, not only one this adapter created.
     */
    public Fragment getRegisteredFragment(int position) {
        return host.getChildFragmentManager().findFragmentByTag("f" + getItemId(position));
    }
}
