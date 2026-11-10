package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.databinding.SheetSearchSmartBinding;
import com.cappielloantonio.tempo.search.SearchRules;
import com.cappielloantonio.tempo.search.SearchSpec;
import com.cappielloantonio.tempo.smartplaylist.Card;
import com.cappielloantonio.tempo.smartplaylist.CardValue;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRefresh;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRules;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRunner;
import com.cappielloantonio.tempo.smartplaylist.GeneratorStore;
import com.cappielloantonio.tempo.smartplaylist.SmartLabels;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.chip.Chip;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Keep this search (board 7): its words and filters as a smart playlist on this phone (a generator,
 * as the builder makes), with what the rules can't hold named. Saving generates it and starts it,
 * as the builder's Save does.
 */
public class SearchSmartSheet extends BottomSheetDialogFragment {
    public static final String TAG = "SearchSmartSheet";
    private static final String SPEC = "spec";
    private static final String LIMIT = "limit";
    /** The limits offered; null is no limit. 100 is chosen at first. */
    private static final List<Integer> LIMITS = Arrays.asList(50, 100, 500, null);

    private SheetSearchSmartBinding bind;
    private SearchSpec spec;
    @Nullable
    private Integer limit = 100;

    public static SearchSmartSheet newInstance(SearchSpec spec) {
        SearchSmartSheet sheet = new SearchSmartSheet();
        Bundle args = new Bundle();
        args.putSerializable(SPEC, spec.forState());
        sheet.setArguments(args);
        return sheet;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.getBehavior().setSkipCollapsed(true);
        return dialog;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        bind = SheetSearchSmartBinding.inflate(inflater, container, false);
        spec = (SearchSpec) requireArguments().getSerializable(SPEC);
        if (savedInstanceState != null) limit = savedInstanceState.containsKey(LIMIT) ? (Integer) savedInstanceState.getSerializable(LIMIT) : null;
        if (savedInstanceState == null) bind.smartName.setText(defaultName(spec));

        for (Integer choice : LIMITS) {
            Chip chip = (Chip) inflater.inflate(R.layout.chip_search_type, bind.smartLimits, false);
            chip.setId(View.generateViewId());
            chip.setText(SmartLabels.limit(requireContext(), choice));
            chip.setChecked(java.util.Objects.equals(choice, limit));
            chip.setOnCheckedChangeListener((button, checked) -> {
                if (!checked) return;
                limit = choice;
                showRules();
            });
            bind.smartLimits.addView(chip);
        }
        bind.smartCancel.setOnClickListener(v -> dismiss());
        bind.smartSave.setOnClickListener(v -> save());
        showRules();
        return bind.getRoot();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (limit != null) outState.putSerializable(LIMIT, limit);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    /** The words, else the first genre, else "Search". */
    private String defaultName(SearchSpec spec) {
        String words = spec.getText().trim();
        if (!words.isEmpty()) return words;
        List<String> genres = new ArrayList<>(spec.getFilters().getGenres());
        if (!genres.isEmpty()) {
            java.util.Collections.sort(genres, String.CASE_INSENSITIVE_ORDER);
            return genres.get(0);
        }
        return getString(R.string.search_smart_default_name);
    }

    private void showRules() {
        SearchRules.Result result = SearchRules.from(spec, limit);
        bind.smartRules.removeAllViews();
        for (Card card : result.form.getCards()) addLine(rule(card), R.drawable.ic_check_circle, androidx.appcompat.R.attr.colorPrimary);
        addLine(getString(R.string.search_smart_order, getString(SmartLabels.order(result.form.getOrder()))), 0, 0);
        for (SearchRules.LeftOut left : result.leftOut) addLine(leftOut(left), R.drawable.ic_close, com.google.android.material.R.attr.colorOnSurfaceVariant);
        if (!result.canSave()) addLine(getString(R.string.search_smart_nothing), 0, 0);
        bind.smartSave.setEnabled(result.canSave());
    }

    /** A rule as the builder words it: "Genre is any of Tango, Pop"; a yes/no field is just its name. */
    private String rule(Card card) {
        String field = SmartLabels.field(requireContext(), card.getField().getKey());
        CardValue value = card.getValue();
        if (value instanceof CardValue.Bool) return field;
        String match = getString(SmartLabels.match(card.getField(), card.getMatch()));
        String shown;
        if (value instanceof CardValue.Texts) {
            List<String> labels = new ArrayList<>();
            for (String text : ((CardValue.Texts) value).getValues()) {
                labels.add(valueLabel(card.getField().getKey(), text));
            }
            shown = String.join(", ", labels);
        } else if (value instanceof CardValue.Text) {
            shown = "“" + ((CardValue.Text) value).getValue() + "”";
        } else if (value instanceof CardValue.Range && card.getField().getKey().equals("bpm")) {
            // The BPM range as the filter chip reads it ("90–120 BPM": the label names the field itself,
            // so no "BPM 90–120 BPM"); an open start is saved as from 1
            long from = ((CardValue.Range) value).getFrom();
            long to = ((CardValue.Range) value).getTo();
            return SearchLabels.bpm(requireContext(), from <= 1 ? null : (int) from, (int) to);
        } else if (value instanceof CardValue.Range) {
            shown = ((CardValue.Range) value).getFrom() + "–" + ((CardValue.Range) value).getTo();
        } else if (value instanceof CardValue.Number) {
            shown = String.valueOf(((CardValue.Number) value).getValue());
        } else {
            shown = String.valueOf(value);
        }
        return field + " " + match + " " + shown;
    }

    /** A chip value of a rule as the sheet's chips show it: release types and vocals translated, moods capitalised. */
    private String valueLabel(String field, String text) {
        switch (field) {
            case "releasetype":
                return SearchLabels.releaseType(requireContext(), text);
            case "vocals":
                return SearchLabels.vocals(requireContext(), text);
            case "mood":
                return SearchLabels.mood(text);
            default:
                return text;
        }
    }

    private String leftOut(SearchRules.LeftOut left) {
        switch (left) {
            case DOWNLOADED:
                return getString(R.string.search_smart_left_downloaded);
            default:
                return getString(R.string.search_smart_left_scope, spec.getScope() != null ? spec.getScope().getTitle() : "");
        }
    }

    private void addLine(String text, int icon, int tintAttr) {
        TextView line = (TextView) getLayoutInflater().inflate(R.layout.item_search_rule, bind.smartRules, false);
        line.setText(text);
        if (icon != 0) {
            line.setCompoundDrawablesRelativeWithIntrinsicBounds(ContextCompat.getDrawable(requireContext(), icon), null, null, null);
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(line, android.content.res.ColorStateList.valueOf(
                    com.google.android.material.color.MaterialColors.getColor(line, tintAttr)));
        }
        bind.smartRules.addView(line);
    }

    private void save() {
        SearchRules.Result result = SearchRules.from(spec, limit);
        if (!result.canSave()) return;
        String typed = bind.smartName.getText() != null ? bind.smartName.getText().toString().trim() : "";
        String name = typed.isEmpty() ? defaultName(spec) : typed;
        String rules = GeneratorRules.write(result.form);
        GeneratorStore store = GeneratorStore.get();
        GeneratorRunner runner = GeneratorRunner.get();
        DatabaseWorker.write(() -> {
            long id = store.create(name, rules, GeneratorRefresh.START);
            if (id != 0) runner.later(r -> r.run(id, GeneratorRunner.Trigger.SAVED_NEW, false));
        });
        Toast.makeText(requireContext(), getString(R.string.search_smart_saved, name), Toast.LENGTH_SHORT).show();
        dismiss();
    }
}
