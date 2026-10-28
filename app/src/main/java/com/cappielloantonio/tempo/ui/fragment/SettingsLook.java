package com.cappielloantonio.tempo.ui.fragment;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.PanelDecoration;

import java.util.ArrayList;
import java.util.List;

/**
 * Settings in the look of Home and Library (UI polish, 2026-10-28): each group of settings on a
 * rounded panel with its title in Indigo above it, the topic list's icons on soft circles, no empty
 * icon gutter on the topic pages, and Material 3 switches. Set in code rather than in the theme,
 * which is defined four times (values, -night, -v35, -night-v35).
 */
final class SettingsLook {
    private SettingsLook() {
    }

    /** Before the list is shown: the rows' layouts. */
    static void apply(PreferenceGroup group, boolean topicList) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (topicList && preference instanceof PreferenceScreen) {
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
     * A panel behind each run of rows, ending at a category title; on the topic list (no titles)
     * every topic is a panel of its own, a little apart from the next (owner, 2026-10-28).
     */
    static final class Panels extends PanelDecoration {
        private final PreferenceGroup screen;
        private final boolean eachRowAlone;

        Panels(Context context, PreferenceGroup screen, boolean eachRowAlone) {
            super(context, context.getResources().getDimensionPixelSize(R.dimen.spacing_xs), context.getResources().getDimensionPixelSize(R.dimen.spacing_xs),
                    context.getResources().getDimensionPixelSize(eachRowAlone ? R.dimen.spacing_sm : R.dimen.spacing_lg));
            this.screen = screen;
            this.eachRowAlone = eachRowAlone;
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
                if (!open || eachRowAlone) {
                    panel++;
                    open = true;
                }
                panels[i] = panel;
            }
            return panels;
        }
    }
}
