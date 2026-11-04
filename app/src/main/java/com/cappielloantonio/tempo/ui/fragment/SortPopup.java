package com.cappielloantonio.tempo.ui.fragment;

import android.view.Menu;
import android.view.MenuItem;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.IdRes;
import androidx.annotation.MenuRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * A page's Sort button (code health UI-B5: six pages each built the same popup): a tap opens the
 * page's sort menu; an order picked is named on the button ("Year", "Most played", as the See all
 * mock showed) and handed to the page. Set up with {@link #on}, the orders, then {@link #attach()}.
 */
public final class SortPopup {
    private final TextView button;
    private final IntSupplier menu;
    private final Map<Integer, String> orders = new LinkedHashMap<>();
    private Consumer<String> onSort = order -> {
    };
    @Nullable
    private Consumer<CharSequence> onChosen;
    @Nullable
    private Consumer<Menu> prepare;

    private SortPopup(TextView button, IntSupplier menu) {
        this.button = button;
        this.menu = menu;
    }

    /** The Sort button {@code button}, opening {@code menu}. */
    public static SortPopup on(@NonNull TextView button, @MenuRes int menu) {
        return new SortPopup(button, () -> menu);
    }

    /** As {@link #on(TextView, int)}, the menu chosen when the button is tapped. */
    public static SortPopup on(@NonNull TextView button, @NonNull IntSupplier menu) {
        return new SortPopup(button, menu);
    }

    /** The menu item {@code item} sorts by {@code order}. */
    public SortPopup order(@IdRes int item, @NonNull String order) {
        orders.put(item, order);
        return this;
    }

    /** What the page does with the order picked. */
    public SortPopup onSort(@NonNull Consumer<String> onSort) {
        this.onSort = onSort;
        return this;
    }

    /** Told the name of any item picked (before onSort), to keep it. */
    public SortPopup onChosen(@NonNull Consumer<CharSequence> onChosen) {
        this.onChosen = onChosen;
        return this;
    }

    /** Runs on the menu before it shows (to rename an item). */
    public SortPopup prepare(@NonNull Consumer<Menu> prepare) {
        this.prepare = prepare;
        return this;
    }

    public void attach() {
        button.setOnClickListener(v -> show());
    }

    private void show() {
        PopupMenu popup = new PopupMenu(button.getContext(), button);
        popup.getMenuInflater().inflate(menu.getAsInt(), popup.getMenu());
        if (prepare != null) prepare.accept(popup.getMenu());
        popup.setOnMenuItemClickListener(this::pick);
        popup.show();
    }

    private boolean pick(MenuItem item) {
        button.setText(item.getTitle());
        if (onChosen != null) onChosen.accept(item.getTitle());
        String order = orders.get(item.getItemId());
        if (order == null) return false;
        onSort.accept(order);
        return true;
    }
}
