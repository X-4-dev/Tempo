package com.cappielloantonio.tempo.ui.fragment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;
import androidx.viewpager2.widget.ViewPager2;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentHomeBinding;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.fragment.pager.HomePager;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@UnstableApi
public class HomeFragment extends Fragment {
    private static final String TAG = "HomeFragment";

    // The tabs' ids in the pager, which stay the same when another tab is hidden
    private static final long TAB_MUSIC = 0;
    private static final long TAB_PODCAST = 1;
    private static final long TAB_RADIO = 2;

    private FragmentHomeBinding bind;
    private MainActivity activity;

    private MaterialToolbar materialToolbar;
    private AppBarLayout appBarLayout;
    private TabLayout tabLayout;
    private TabLayoutMediator tabLayoutMediator;
    private HomePager pager;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();
        bind = FragmentHomeBinding.inflate(inflater, container, false);
        return bind.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        initAppBar();
        initHomePager();
    }

    @Override
    public void onStart() {
        super.onStart();

        activity.setBottomNavigationBarVisibility(true);
        activity.setBottomSheetVisibility(true);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
        pager = null;
    }

    private void initAppBar() {
        appBarLayout = bind.getRoot().findViewById(R.id.toolbar_fragment);
        materialToolbar = bind.getRoot().findViewById(R.id.toolbar);

        activity.setSupportActionBar(materialToolbar);
        Objects.requireNonNull(materialToolbar.getOverflowIcon()).setTint(requireContext().getResources().getColor(R.color.titleTextColor, null));

        tabLayout = new TabLayout(requireContext());
        tabLayout.setTabGravity(TabLayout.GRAVITY_FILL);
        tabLayout.setTabMode(TabLayout.MODE_FIXED);

        appBarLayout.addView(tabLayout);
    }

    private void initHomePager() {
        setUpTabs();

        bind.homeViewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                refreshToolbarLibraryScope();
            }
        });
    }

    /**
     * Sets the tabs from the preferences again, so a tab hidden from its own page goes at once. The
     * other tabs keep their fragments (see {@link HomePager}).
     */
    public void refreshTabs() {
        if (bind == null || pager == null) return;

        pager.setPages(visiblePages());
        // Back to Music, as when the pager was rebuilt: the hidden tab was the one on screen
        bind.homeViewPager.setCurrentItem(0, false);
        refreshTabLayoutVisibility();
    }

    private List<HomePager.Page> visiblePages() {
        List<HomePager.Page> pages = new ArrayList<>();
        pages.add(new HomePager.Page(TAB_MUSIC, HomeTabMusicFragment::new, getString(R.string.home_section_music), R.drawable.ic_home));

        if (Preferences.isPodcastSectionVisible())
            pages.add(new HomePager.Page(TAB_PODCAST, HomeTabPodcastFragment::new, getString(R.string.home_section_podcast), R.drawable.ic_graphic_eq));

        if (Preferences.isRadioSectionVisible())
            pages.add(new HomePager.Page(TAB_RADIO, HomeTabRadioFragment::new, getString(R.string.home_section_radio), R.drawable.ic_play_for_work));

        return pages;
    }

    private void setUpTabs() {
        pager = new HomePager(this);
        pager.setPages(visiblePages());

        bind.homeViewPager.setAdapter(pager);
        bind.homeViewPager.setOffscreenPageLimit(3);
        bind.homeViewPager.setUserInputEnabled(false);

        tabLayoutMediator = new TabLayoutMediator(tabLayout, bind.homeViewPager,
                (tab, position) -> {
                    tab.setText(pager.getPageTitle(position));
                    // tab.setIcon(pager.getPageIcon(position));
                }
        );
        tabLayoutMediator.attach();

        refreshTabLayoutVisibility();
    }

    private void refreshTabLayoutVisibility() {
        tabLayout.setVisibility(Preferences.isPodcastSectionVisible() || Preferences.isRadioSectionVisible() ? View.VISIBLE : View.GONE);
    }

    /**
     * The music library line in the toolbar belongs to the Music tab. Podcast and Radio share the
     * toolbar and are not filtered by library, so the line would name something with nothing to do
     * with what is on screen. Music is always the first page; the other two are optional.
     *
     * The toolbar reads this on every update instead of being pushed the page once, so a page the
     * pager put back on its own cannot leave the line naming the wrong tab.
     */
    public boolean isLibraryScopedTab() {
        return bind != null && bind.homeViewPager.getCurrentItem() == 0;
    }

    private void refreshToolbarLibraryScope() {
        ToolbarFragment toolbarFragment = (ToolbarFragment) getChildFragmentManager().findFragmentById(R.id.toolbar_fragment);
        if (toolbarFragment != null) toolbarFragment.refreshMusicLibraryIndicator();
    }
}
