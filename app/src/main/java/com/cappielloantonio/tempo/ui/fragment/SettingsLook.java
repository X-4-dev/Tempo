package com.cappielloantonio.tempo.ui.fragment;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.SwitchPreferenceCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.PanelDecoration;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;

/**
 * Settings in the look of Home and Library (UI polish, 2026-10-28): each group of settings on a
 * rounded panel with its title in the accent colour above it, the topic list on one panel with plain
 * icons (2026-10-31), no empty icon gutter on the topic pages, and Material 3 switches. Set in code
 * rather than in the theme, which is defined four times (values, -night, -v35, -night-v35).
 */
final class SettingsLook {
    private SettingsLook() {
    }

    /** Before the list is shown: the rows' layouts. */
    static void apply(PreferenceGroup group, boolean topicList) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            // The topic list's rows: its topics, and Library statistics among them
            if (topicList && !(preference instanceof PreferenceCategory)) {
                preference.setLayoutResource(R.layout.preference_topic);
                continue;
            }
            if (preference instanceof PreferenceCategory) {
                preference.setLayoutResource(R.layout.preference_category_tempo);
                apply((PreferenceGroup) preference, topicList);
                continue;
            }
            preference.setIconSpaceReserved(false);
            if (preference instanceof SwitchPreferenceCompat) {
                preference.setWidgetLayoutResource(R.layout.preference_widget_material_switch);
            }
        }
    }

    /**
     * The rows as the list shows them: visible ones, a category followed by its rows (a nested
     * screen is one row), the order the preference library's adapter uses.
     */
    static List<Preference> rows(PreferenceGroup group) {
        List<Preference> rows = new ArrayList<>();
        addRows(group, rows);
        return rows;
    }

    private static void addRows(PreferenceGroup group, List<Preference> rows) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (!preference.isVisible()) continue;
            rows.add(preference);
            if (preference instanceof PreferenceCategory) addRows((PreferenceGroup) preference, rows);
        }
    }

    /**
     * A panel behind each run of rows, ending at a category title. The topic list (no titles) is one
     * panel with a line between topics (owner, 2026-10-31; each topic was a panel of its own).
     */
    static final class Panels extends PanelDecoration {
        private final PreferenceGroup screen;
        private final boolean lines;
        private final Paint linePaint = new Paint();
        private final Rect text = new Rect();

        Panels(Context context, PreferenceGroup screen, boolean topicList) {
            super(context, context.getResources().getDimensionPixelSize(R.dimen.spacing_xs), context.getResources().getDimensionPixelSize(R.dimen.spacing_xs),
                    context.getResources().getDimensionPixelSize(R.dimen.spacing_lg));
            this.screen = screen;
            this.lines = topicList;
            float density = context.getResources().getDisplayMetrics().density;
            linePaint.setStrokeWidth(Math.max(1f, density / 2));
        }

        @Override
        public void onDraw(@NonNull Canvas canvas, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
            super.onDraw(canvas, parent, state);
            if (!lines) return;
            linePaint.setColor(MaterialColors.getColor(parent, com.google.android.material.R.attr.colorOutlineVariant));
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (parent.getChildAdapterPosition(child) <= 0) continue;
                // From the topic's text to the row's end padding, wherever the row's layout puts them
                View title = child.findViewById(android.R.id.title);
                if (!(child instanceof ViewGroup) || title == null) continue;
                title.getDrawingRect(text);
                ((ViewGroup) child).offsetDescendantRectToMyCoords(title, text);
                float y = child.getTop() + child.getTranslationY();
                canvas.drawLine(child.getLeft() + text.left, y, child.getRight() - child.getPaddingRight(), y, linePaint);
            }
        }

        @Override
        protected int[] panels(@NonNull RecyclerView parent) {
            List<Preference> rows = rows(screen);
            int[] panels = new int[rows.size()];
            int panel = -1;
            boolean open = false;
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i) instanceof PreferenceCategory) {
                    panels[i] = -1;
                    open = false;
                    continue;
                }
                if (!open) {
                    panel++;
                    open = true;
                }
                panels[i] = panel;
            }
            return panels;
        }
    }
}
