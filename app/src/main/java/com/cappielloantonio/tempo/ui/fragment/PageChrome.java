package com.cappielloantonio.tempo.ui.fragment;

import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;

import androidx.annotation.MenuRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.MenuProvider;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.navigation.fragment.NavHostFragment;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.util.UIUtil;

import java.util.Objects;

import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * A page's bar (code health UI-B5): its toolbar as the activity's action bar, with an up arrow that
 * goes back, its title, and its menu as a {@link MenuProvider} that lives while the page's view is
 * resumed (in place of the deprecated setHasOptionsMenu and the toolbar block sixteen pages repeated).
 */
public final class PageChrome {
    private PageChrome() {
    }

    /** The toolbar as the activity's action bar, with no up arrow (the tabs, the login page). */
    public static void bar(@NonNull Fragment page, @NonNull Toolbar toolbar) {
        ((AppCompatActivity) page.requireActivity()).setSupportActionBar(toolbar);
    }

    /** A tab's bar (Home, Library, Downloads): no up arrow, its overflow (⋮) in the title's colour. */
    public static void tabBar(@NonNull Fragment page, @NonNull Toolbar toolbar) {
        bar(page, toolbar);
        Objects.requireNonNull(toolbar.getOverflowIcon()).setTint(page.requireContext().getResources().getColor(R.color.titleTextColor, null));
    }

    /**
     * The toolbar as the activity's action bar with an up arrow, which hides the keyboard and goes
     * back. {@code showHome} as the page had it (the artist page didn't).
     */
    public static void upBar(@NonNull Fragment page, @NonNull Toolbar toolbar) {
        upBar(page, toolbar, true);
    }

    public static void upBar(@NonNull Fragment page, @NonNull Toolbar toolbar, boolean showHome) {
        bar(page, toolbar);
        ActionBar actionBar = ((AppCompatActivity) page.requireActivity()).getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
            if (showHome) actionBar.setDisplayShowHomeEnabled(true);
        }
        toolbar.setNavigationOnClickListener(v -> {
            UIUtil.hideKeyboard(v);
            NavHostFragment.findNavController(page).navigateUp();
        });
    }

    /** The page's title in its bar, kept when the activity is re-created (UIUtil.setPageTitle). */
    public static void title(@NonNull Fragment page, @NonNull Toolbar toolbar, @Nullable CharSequence title) {
        UIUtil.setPageTitle((AppCompatActivity) page.requireActivity(), toolbar, title);
    }

    public static void title(@NonNull Fragment page, @NonNull Toolbar toolbar, @StringRes int title) {
        title(page, toolbar, page.getString(title));
    }

    /** The page's menu, {@code onSelected} answering whether it took the item. Call once its view is made. */
    public static void menu(@NonNull Fragment page, @MenuRes int menu, @NonNull Predicate<MenuItem> onSelected) {
        menu(page, menu, null, onSelected);
    }

    /** As {@link #menu(Fragment, int, Predicate)}, with {@code onCreated} run on each new menu (to show or hide items). */
    public static void menu(@NonNull Fragment page, @MenuRes int menu, @Nullable Consumer<Menu> onCreated, @NonNull Predicate<MenuItem> onSelected) {
        page.requireActivity().addMenuProvider(new MenuProvider() {
            @Override
            public void onCreateMenu(@NonNull Menu items, @NonNull MenuInflater inflater) {
                inflater.inflate(menu, items);
                if (onCreated != null) onCreated.accept(items);
            }

            @Override
            public boolean onMenuItemSelected(@NonNull MenuItem item) {
                return onSelected.test(item);
            }
        }, page.getViewLifecycleOwner(), Lifecycle.State.RESUMED);
    }
}
