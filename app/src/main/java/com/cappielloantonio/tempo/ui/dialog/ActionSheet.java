package com.cappielloantonio.tempo.ui.dialog;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.MenuRes;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import com.cappielloantonio.tempo.R;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.color.MaterialColors;

/**
 * What a ⋮ opens anywhere: a bottom sheet in the song sheet's style rather than a popup menu or a
 * dialog (UI polish, 2026-10-28). A header names what the actions apply to; every visible item of a
 * menu becomes a row with its icon, a divider separates the menu's groups, and the group
 * {@code sheet_group_danger} (Delete) is drawn in the error colour. A row closes the sheet, then runs.
 * A plain dialog, not a fragment: like the popup menus it replaces, it is not restored after a rotation.
 */
public final class ActionSheet {
    private ActionSheet() {
    }

    /** A menu resource inflated without being shown, so callers can hide or disable items first. */
    public static Menu menu(Context context, @MenuRes int menuRes) {
        PopupMenu holder = new PopupMenu(context, new View(context));
        holder.inflate(menuRes);
        return holder.getMenu();
    }

    /**
     * @param art fills the header's 56dp image (a cover, an icon); null leaves the header text-only
     */
    public static BottomSheetDialog show(Context context, CharSequence title, @Nullable CharSequence subtitle,
                                         @Nullable Consumer<ImageView> art, Menu menu, MenuItem.OnMenuItemClickListener onItem) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LayoutInflater inflater = LayoutInflater.from(context);
        View content = inflater.inflate(R.layout.bottom_sheet_actions, null, false);

        ((TextView) content.findViewById(R.id.action_sheet_title)).setText(title);
        TextView subtitleView = content.findViewById(R.id.action_sheet_subtitle);
        subtitleView.setVisibility(subtitle != null && subtitle.length() > 0 ? View.VISIBLE : View.GONE);
        subtitleView.setText(subtitle);
        ImageView artView = content.findViewById(R.id.action_sheet_art);
        if (art != null) {
            artView.setVisibility(View.VISIBLE);
            art.accept(artView);
        }

        ViewGroup rows = content.findViewById(R.id.action_sheet_items);
        int danger = MaterialColors.getColor(content, androidx.appcompat.R.attr.colorError);
        int iconSize = Math.round(24 * context.getResources().getDisplayMetrics().density);
        Integer lastGroup = null;
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            if (!item.isVisible()) continue;
            if (lastGroup != null && lastGroup != item.getGroupId()) rows.addView(divider(context));
            lastGroup = item.getGroupId();

            TextView row = (TextView) inflater.inflate(R.layout.item_sheet_action, rows, false);
            row.setText(item.getTitle());
            // Every icon at 24dp, whatever its own size (ic_shuffle is 20dp), so the labels line up
            android.graphics.drawable.Drawable icon = item.getIcon();
            if (icon != null) {
                icon = icon.mutate();
                icon.setBounds(0, 0, iconSize, iconSize);
            }
            row.setCompoundDrawablesRelative(icon, null, null, null);
            if (item.getGroupId() == R.id.sheet_group_danger) {
                row.setTextColor(danger);
                row.setCompoundDrawableTintList(ColorStateList.valueOf(danger));
            }
            row.setEnabled(item.isEnabled());
            row.setAlpha(item.isEnabled() ? 1f : 0.38f);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                onItem.onMenuItemClick(item);
            });
            rows.addView(row);
        }

        dialog.setContentView(content);
        dialog.show();
        return dialog;
    }

    /** Header art for things without a cover: their icon on the quiet tile the smart playlist rows use. */
    public static Consumer<ImageView> tile(@DrawableRes int icon) {
        return art -> {
            art.setBackgroundResource(R.drawable.bg_smart_tile);
            art.setScaleType(ImageView.ScaleType.CENTER);
            art.setImageResource(icon);
            art.setImageTintList(ColorStateList.valueOf(MaterialColors.getColor(art, com.google.android.material.R.attr.colorOnSurfaceVariant)));
        };
    }

    private static View divider(Context context) {
        View line = new View(context, null, 0, R.style.Divider);
        // The Divider style's half a dp, at least a pixel; the style gives the colour
        int height = Math.max(1, Math.round(0.5f * context.getResources().getDisplayMetrics().density));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height);
        int gap = context.getResources().getDimensionPixelSize(R.dimen.spacing_sm);
        params.setMargins(0, gap, 0, gap);
        line.setLayoutParams(params);
        return line;
    }
}
