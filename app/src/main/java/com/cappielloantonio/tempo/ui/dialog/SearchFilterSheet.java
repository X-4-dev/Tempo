package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.TextViewCompat;
import androidx.lifecycle.ViewModelProvider;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.SheetSearchFiltersBinding;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.db.GenreNodeRow;
import com.cappielloantonio.tempo.library.db.GenreRow;
import com.cappielloantonio.tempo.search.GenreChoices;
import com.cappielloantonio.tempo.search.ScopeStore;
import com.cappielloantonio.tempo.search.SearchFilters;
import com.cappielloantonio.tempo.search.SearchSort;
import com.cappielloantonio.tempo.search.SearchSpec;
import com.cappielloantonio.tempo.search.TextMatch;
import com.cappielloantonio.tempo.smartplaylist.SmartFields;
import com.cappielloantonio.tempo.smartplaylist.SmartSuggestions;
import com.cappielloantonio.tempo.smartplaylist.TopValues;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The search's filter sheet (board 5): show-only switches, genres (with a box to find one of
 * hundreds; once the library has sound genres, the families of AudioMuse's genre tree, spec 2026-11-22
 * §5.6), a year range, release types, the Sound group (AudioMuse's moods, vocals, instruments and a BPM
 * range, spec 2026-11-09 T2) and the order. Changes stay in the sheet until Show, which counts what
 * it would show as they're made; Smart playlist keeps them as one.
 */
public class SearchFilterSheet extends BottomSheetDialogFragment {
    public static final String TAG = "SearchFilterSheet";
    private static final String DRAFT = "draft";
    private static final String MOODS_EXPANDED = "moods_expanded";
    private static final String INSTRUMENTS_EXPANDED = "instruments_expanded";
    private static final String OPEN_FAMILY = "open_family";
    /** Genres offered before any are looked for, and at most when looking. */
    private static final int GENRES_SHOWN = 12, GENRES_FOUND = 30;
    private static final long COUNT_DELAY_MS = 150;

    private SheetSearchFiltersBinding bind;
    private SearchViewModel viewModel;
    private SearchSpec draft;
    // Every genre's name, most songs first; null until read
    @Nullable
    private List<String> allGenres;
    // The library's genres with songs, by name, with their song counts; the sound genre tree (empty
    // until the library has switched to sound genres)
    private Map<String, Integer> genreCounts = new HashMap<>();
    private List<GenreNodeRow> genreTree = new ArrayList<>();
    // The genre family showing its subgenres; at most one
    @Nullable
    private String openFamily;
    // AudioMuse's instruments as the server spells them, most songs first; null until read
    @Nullable
    private List<String> allInstruments;
    // More instruments pressed: every instrument shown (owner 2026-11-22)
    private boolean instrumentsExpanded = false;
    private final Handler counting = new Handler(Looper.getMainLooper());
    private int countRequest = 0;
    // The year fields being filled from the draft, not typed in
    private boolean settingYears = false;
    // The moods in the local copy, as stored, most songs first; null until read
    @Nullable
    private List<String> allMoods;
    // More moods pressed: every mood shown, not only the 12 most common (spec 2026-11-22 G4)
    private boolean moodsExpanded = false;
    // The BPM fields being filled from the draft or a preset, not typed in
    private boolean settingBpm = false;
    // The preset chips being checked to follow a typed range
    private boolean checkingPreset = false;

    /** The BPM presets (spec T2): slow under 90, medium 90–120, fast over 120, each as its stored ends. */
    private static final int[] BPM_PRESET_NAMES = {R.string.search_filter_bpm_slow, R.string.search_filter_bpm_mid, R.string.search_filter_bpm_fast};
    private static final Integer[][] BPM_PRESETS = {{null, 89}, {90, 120}, {121, null}};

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
        bind = SheetSearchFiltersBinding.inflate(inflater, container, false);
        viewModel = new ViewModelProvider(requireParentFragment()).get(SearchViewModel.class);
        SearchSpec saved = savedInstanceState != null ? (SearchSpec) savedInstanceState.getSerializable(DRAFT) : null;
        moodsExpanded = savedInstanceState != null && savedInstanceState.getBoolean(MOODS_EXPANDED);
        instrumentsExpanded = savedInstanceState != null && savedInstanceState.getBoolean(INSTRUMENTS_EXPANDED);
        openFamily = savedInstanceState != null ? savedInstanceState.getString(OPEN_FAMILY) : null;
        // Saved with a long scope list by its file's name: read it back (gone: the page's own scope)
        draft = saved != null ? saved.withScope(saved.getScope() != null && saved.getScope().getStored() != null
                ? ScopeStore.resolve(requireContext(), saved.getScope()) : saved.getScope()) : viewModel.current();

        bind.filtersReset.setOnClickListener(v -> {
            draft = new SearchSpec(draft.getText(), draft.getType(), new SearchFilters(), SearchSort.BEST_MATCH, draft.getScope());
            showAll();
        });
        bind.filtersShow.setOnClickListener(v -> {
            viewModel.apply(finished());
            dismiss();
        });
        // A sentence isn't a rule: By sound saves no smart playlist (plan 3)
        bind.filtersSmart.setVisibility(viewModel.isSound() ? View.GONE : View.VISIBLE);
        // Nor an order: By sound keeps AudioMuse's
        bind.filtersSortTitle.setVisibility(viewModel.isSound() ? View.GONE : View.VISIBLE);
        bind.filtersSort.setVisibility(viewModel.isSound() ? View.GONE : View.VISIBLE);
        bind.filtersSmart.setOnClickListener(v -> {
            draft = finished();
            viewModel.apply(draft);
            SearchSmartSheet.newInstance(draft).show(requireParentFragment().getChildFragmentManager(), SearchSmartSheet.TAG);
            dismiss();
        });
        bind.filtersGenreFind.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                showGenres();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        TextWatcher years = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!settingYears) setYears();
            }
        };
        bind.filtersYearFrom.addTextChangedListener(years);
        bind.filtersYearTo.addTextChangedListener(years);

        TextWatcher bpm = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!settingBpm) setBpm();
            }
        };
        bind.filtersBpmFrom.addTextChangedListener(bpm);
        bind.filtersBpmTo.addTextChangedListener(bpm);

        readGenres();
        SmartSuggestions.moodsByCount(names -> {
            allMoods = names;
            if (bind != null) showMoods();
        });
        SmartSuggestions.instruments(names -> {
            allInstruments = names;
            if (bind != null) showInstruments();
        });
        showAll();
        return bind.getRoot();
    }

    /**
     * A year as typed: four digits, or none (an open end). Two digits on the way to four are no
     * year yet, rather than the year 19.
     */
    @Nullable
    public static Integer year(@Nullable CharSequence typed) {
        String text = typed != null ? typed.toString().trim() : "";
        if (text.length() != 4) return null;
        try {
            int year = Integer.parseInt(text);
            return year > 0 ? year : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void setYears() {
        setFilters(copy(f2 -> f2.withYearsAsTyped(year(bind.filtersYearFrom.getText()), year(bind.filtersYearTo.getText()))));
    }

    /** A BPM as typed: 1 to 999, or none (an open end). */
    @Nullable
    public static Integer bpm(@Nullable CharSequence typed) {
        String text = typed != null ? typed.toString().trim() : "";
        if (text.isEmpty() || text.length() > 3) return null;
        try {
            int bpm = Integer.parseInt(text);
            return bpm > 0 ? bpm : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void setBpm() {
        setFilters(copy(f2 -> f2.withBpmAsTyped(bpm(bind.filtersBpmFrom.getText()), bpm(bind.filtersBpmTo.getText()))));
        checkBpmPreset();
    }

    /** The draft as it is applied: a range typed the wrong way round turned round. */
    private SearchSpec finished() {
        return new SearchSpec(draft.getText(), draft.getType(), draft.getFilters().applied(), draft.getSort(), draft.getScope());
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putSerializable(DRAFT, draft.forState());
        outState.putBoolean(MOODS_EXPANDED, moodsExpanded);
        outState.putBoolean(INSTRUMENTS_EXPANDED, instrumentsExpanded);
        outState.putString(OPEN_FAMILY, openFamily);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        counting.removeCallbacksAndMessages(null);
        bind = null;
    }

    private void readGenres() {
        LocalLibrary library = LocalLibrary.get();
        if (library.database() == null) return;
        Integer lib = library.libraryFilter();
        boolean sound = library.soundGenres();
        library.read(() -> {
            List<GenreRow> rows = new ArrayList<>(library.database().browseDao().genres(lib));
            rows.sort((a, b) -> Integer.compare(b.getSongCount(), a.getSongCount()));
            List<String> names = new ArrayList<>();
            Map<String, Integer> counts = new HashMap<>();
            for (GenreRow row : rows) {
                if (row.getName() == null || row.getName().isEmpty()) continue;
                names.add(row.getName());
                if (row.getSongCount() > 0) counts.put(row.getName(), row.getSongCount());
            }
            List<GenreNodeRow> tree = sound ? library.database().browseDao().genreTree() : new ArrayList<>();
            return new GenresRead(names, counts, tree);
        }, read -> {
            allGenres = read.names;
            genreCounts = read.counts;
            genreTree = GenreChoices.usesTree(read.tree, sound) ? read.tree : new ArrayList<>();
            if (bind != null) showGenres();
        }, () -> { });
    }

    /** What the sheet reads of the genres, off the main thread. */
    private static final class GenresRead {
        final List<String> names;
        final Map<String, Integer> counts;
        final List<GenreNodeRow> tree;

        GenresRead(List<String> names, Map<String, Integer> counts, List<GenreNodeRow> tree) {
            this.names = names;
            this.counts = counts;
            this.tree = tree;
        }
    }

    private void showAll() {
        if (bind == null) return;
        SearchFilters f = draft.getFilters();
        ChipGroup only = bind.filtersShowOnly;
        only.removeAllViews();
        addToggle(only, getString(R.string.search_filter_starred), f.getStarred(), on -> setFilters(copy(f2 -> f2.withStarred(on))));
        addToggle(only, getString(R.string.search_filter_downloaded), f.getDownloaded(), on -> setFilters(copy(f2 -> f2.withDownloaded(on))));
        addToggle(only, getString(R.string.search_filter_rated), f.getRatedFourPlus(), on -> setFilters(copy(f2 -> f2.withRatedFourPlus(on))));
        addToggle(only, getString(R.string.search_filter_never_played), f.getNeverPlayed(), on -> setFilters(copy(f2 -> f2.withNeverPlayed(on))));

        settingYears = true;
        bind.filtersYearFrom.setText(f.getYearFrom() != null ? String.valueOf(f.getYearFrom()) : "");
        bind.filtersYearTo.setText(f.getYearTo() != null ? String.valueOf(f.getYearTo()) : "");
        settingYears = false;

        ChipGroup types = bind.filtersReleaseTypes;
        types.removeAllViews();
        for (String type : SmartFields.RELEASE_TYPES) {
            addToggle(types, SearchLabels.releaseType(requireContext(), type), f.getReleaseTypes().contains(type), on -> {
                Set<String> set = new HashSet<>(draft.getFilters().getReleaseTypes());
                if (on) set.add(type); else set.remove(type);
                setFilters(copy(f2 -> f2.withReleaseTypes(set)));
            });
        }

        showMoods();
        showInstruments();
        ChipGroup vocals = bind.filtersVocals;
        vocals.removeAllViews();
        for (String sent : SmartFields.VOCALS) {
            // Stored lower-cased, as the sync stores them
            String value = sent.toLowerCase(Locale.ROOT);
            addToggle(vocals, SearchLabels.vocals(requireContext(), sent), f.getVocals().contains(value), on -> {
                Set<String> set = new HashSet<>(draft.getFilters().getVocals());
                if (on) set.add(value); else set.remove(value);
                setFilters(copy(f2 -> f2.withVocals(set)));
            });
        }
        showBpm();

        showSorts();
        showGenres();
        count();
    }

    /**
     * The moods in the local copy, most songs first: the 12 most common, any chosen, then a More moods
     * chip that shows the rest (spec 2026-11-22 G4); chosen ones it no longer has after them. Hidden
     * with their title when there are none.
     */
    private void showMoods() {
        if (bind == null) return;
        ChipGroup group = bind.filtersMoods;
        group.removeAllViews();
        Set<String> chosen = draft.getFilters().getMoods();
        List<String> byCount = new ArrayList<>();
        if (allMoods != null) {
            for (String name : allMoods) {
                String value = name.toLowerCase(Locale.ROOT);
                if (!byCount.contains(value)) byCount.add(value);
            }
        }
        TopValues.Shown top = TopValues.split(byCount, chosen, moodsExpanded);
        List<String> shown = new ArrayList<>(top.getChips());
        List<String> others = new ArrayList<>(chosen);
        Collections.sort(others);
        for (String value : others) if (!byCount.contains(value)) shown.add(value);
        group.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        bind.filtersMoodsTitle.setVisibility(group.getVisibility());
        for (String value : shown) {
            addToggle(group, SearchLabels.mood(value), chosen.contains(value), on -> {
                Set<String> set = new HashSet<>(draft.getFilters().getMoods());
                if (on) set.add(value); else set.remove(value);
                setFilters(copy(f2 -> f2.withMoods(set)));
            });
        }
        if (top.getMore()) {
            Chip more = chip(group, getString(R.string.search_filter_more_moods));
            more.setCheckable(false);
            more.setOnClickListener(v -> {
                moodsExpanded = true;
                showMoods();
            });
        }
    }

    /**
     * AudioMuse's instruments, most songs first: the 12 most common, any chosen, then a More instruments
     * chip that shows the rest (owner 2026-11-22, as moods); chosen ones it no longer has after them.
     * Hidden with their title when there are none. Chosen as stored (lower-cased), shown as spelled.
     */
    private void showInstruments() {
        if (bind == null) return;
        ChipGroup group = bind.filtersInstruments;
        group.removeAllViews();
        Set<String> chosen = draft.getFilters().getInstruments();
        List<String> byCount = new ArrayList<>();
        Map<String, String> labels = new HashMap<>();
        if (allInstruments != null) {
            for (String label : allInstruments) {
                String value = label.toLowerCase(Locale.ROOT);
                if (labels.containsKey(value)) continue;
                labels.put(value, label);
                byCount.add(value);
            }
        }
        TopValues.Shown top = TopValues.split(byCount, chosen, instrumentsExpanded);
        List<String> shown = new ArrayList<>(top.getChips());
        List<String> others = new ArrayList<>(chosen);
        Collections.sort(others);
        for (String value : others) if (!byCount.contains(value)) shown.add(value);
        group.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        bind.filtersInstrumentsTitle.setVisibility(group.getVisibility());
        for (String value : shown) {
            String label = labels.containsKey(value) ? labels.get(value) : SearchLabels.instrument(value);
            addToggle(group, label, chosen.contains(value), on -> {
                Set<String> set = new HashSet<>(draft.getFilters().getInstruments());
                if (on) set.add(value); else set.remove(value);
                setFilters(copy(f2 -> f2.withInstruments(set)));
            });
        }
        if (top.getMore()) {
            Chip more = chip(group, getString(R.string.search_filter_more_instruments));
            more.setCheckable(false);
            more.setOnClickListener(v -> {
                instrumentsExpanded = true;
                showInstruments();
            });
        }
    }

    /** The BPM presets and fields, from the draft. */
    private void showBpm() {
        SearchFilters f = draft.getFilters();
        ChipGroup group = bind.filtersBpm;
        group.removeAllViews();
        for (int i = 0; i < BPM_PRESETS.length; i++) {
            Integer from = BPM_PRESETS[i][0];
            Integer to = BPM_PRESETS[i][1];
            Chip chip = chip(group, getString(BPM_PRESET_NAMES[i]));
            chip.setTag(i);
            chip.setChecked(isPreset(f, from, to));
            chip.setOnCheckedChangeListener((button, checked) -> {
                // A range typed by hand already is the draft: the chips only follow it
                if (checkingPreset) return;
                SearchFilters now = draft.getFilters();
                if (checked) {
                    setFilters(now.withBpm(from, to));
                } else if (isPreset(now, from, to)) {
                    // Unchecked, not replaced by another preset (single choice): the range goes
                    setFilters(now.withBpm(null, null));
                } else {
                    return;
                }
                fillBpmFields();
            });
        }
        fillBpmFields();
    }

    private static boolean isPreset(SearchFilters f, @Nullable Integer from, @Nullable Integer to) {
        return java.util.Objects.equals(f.getBpmFrom(), from) && java.util.Objects.equals(f.getBpmTo(), to);
    }

    private void fillBpmFields() {
        if (bind == null) return;
        SearchFilters f = draft.getFilters();
        settingBpm = true;
        bind.filtersBpmFrom.setText(f.getBpmFrom() != null ? String.valueOf(f.getBpmFrom()) : "");
        bind.filtersBpmTo.setText(f.getBpmTo() != null ? String.valueOf(f.getBpmTo()) : "");
        settingBpm = false;
    }

    /** A range typed by hand checks the preset it equals, and no other. */
    private void checkBpmPreset() {
        ChipGroup group = bind.filtersBpm;
        SearchFilters f = draft.getFilters();
        checkingPreset = true;
        for (int i = 0; i < group.getChildCount(); i++) {
            Chip chip = (Chip) group.getChildAt(i);
            int preset = (Integer) chip.getTag();
            boolean on = isPreset(f, BPM_PRESETS[preset][0], BPM_PRESETS[preset][1]);
            if (chip.isChecked() != on) chip.setChecked(on);
        }
        checkingPreset = false;
    }

    private void showSorts() {
        ChipGroup sorts = bind.filtersSort;
        sorts.setOnCheckedStateChangeListener(null);
        sorts.removeAllViews();
        SearchSort current = draft.effectiveSort();
        for (SearchSort sort : draft.sorts()) {
            Chip chip = chip(sorts, getString(SearchLabels.sort(sort)));
            chip.setTag(sort);
            chip.setChecked(sort == current);
        }
        sorts.setOnCheckedStateChangeListener((group, ids) -> {
            if (ids.isEmpty()) return;
            Chip chip = group.findViewById(ids.get(0));
            if (chip == null) return;
            draft = new SearchSpec(draft.getText(), draft.getType(), draft.getFilters(), (SearchSort) chip.getTag(), draft.getScope());
            count();
        });
    }

    /**
     * The genres: with sound genres and nothing being looked for, the families (layout A, owner
     * 2026-11-22); else the chosen genres first, then the largest (or, when looking, those whose names
     * match). The chosen ones are named on the Genre title's line either way.
     */
    private void showGenres() {
        if (bind == null) return;
        ChipGroup group = bind.filtersGenres;
        group.removeAllViews();
        bind.filtersGenrePanel.removeAllViews();
        bind.filtersGenrePanel.setVisibility(View.GONE);
        Set<String> chosen = draft.getFilters().getGenres();
        bind.filtersGenreChosen.setText(GenreChoices.summary(chosen));
        String find = bind.filtersGenreFind.getText() != null ? bind.filtersGenreFind.getText().toString().trim() : "";
        if (find.isEmpty() && !genreTree.isEmpty()) {
            showFamilies(chosen);
            return;
        }
        List<String> shown = new ArrayList<>(chosen);
        Collections.sort(shown, String.CASE_INSENSITIVE_ORDER);
        if (allGenres != null) {
            int room = find.isEmpty() ? GENRES_SHOWN : GENRES_FOUND;
            for (String name : allGenres) {
                if (room == 0) break;
                if (chosen.contains(name)) continue;
                if (!find.isEmpty() && !TextMatch.matches(name, find)) continue;
                shown.add(name);
                room--;
            }
        }
        for (String name : shown) addGenre(group, name, name, chosen.contains(name));
    }

    /** The families, a dot on any holding a choice; the open one's subgenres in the panel beneath. */
    private void showFamilies(Set<String> chosen) {
        GenreChoices.Layout layout = GenreChoices.layout(genreTree, genreCounts, chosen, openFamily);
        if (layout.getOpen() == null) openFamily = null;
        ChipGroup group = bind.filtersGenres;
        for (GenreChoices.Chip family : layout.getFamilies()) {
            boolean open = layout.getOpen() != null && layout.getOpen().getName().equals(family.getName());
            Chip chip = chip(group, family.getMarked() ? family.getName() + " •" : family.getName());
            // Checked shows it open or holding a choice; tapping opens or closes it, never chooses
            chip.setCheckedIconVisible(false);
            chip.setChecked(open || family.getMarked());
            // A family with nothing under it here (Children's, Comedy) opens nothing: no arrow
            chip.setCloseIconVisible(family.getHasChildren());
            chip.setCloseIconResource(open ? R.drawable.ic_expand_less_small : R.drawable.ic_expand_more_small);
            chip.setCloseIconContentDescription(getString(open ? R.string.search_filter_genre_family_close
                    : R.string.search_filter_genre_family_open, family.getName()));
            View.OnClickListener toggle = v -> {
                openFamily = open ? null : family.getName();
                if (bind != null) bind.getRoot().post(this::showGenres);
            };
            chip.setOnClickListener(toggle);
            chip.setOnCloseIconClickListener(toggle);
        }
        // Chosen genres the tree doesn't hold, so they can be unchosen
        for (GenreChoices.Chip other : layout.getOthers()) addGenre(group, other.getName(), other.getName(), true);

        GenreChoices.Open open = layout.getOpen();
        if (open == null) return;
        LinearLayout panel = bind.filtersGenrePanel;
        panel.setVisibility(View.VISIBLE);
        ChipGroup subgenres = new ChipGroup(requireContext());
        panel.addView(subgenres);
        addGenre(subgenres, getString(R.string.search_filter_genre_all, open.getName()), open.getName(), open.getOn());
        for (GenreChoices.Chip sub : open.getSubgenres()) addGenre(subgenres, sub.getName(), sub.getName(), sub.getOn());
        int indent = getResources().getDimensionPixelSize(R.dimen.spacing_md);
        for (GenreChoices.Within within : layout.getWithin()) {
            TextView title = new TextView(requireContext());
            TextViewCompat.setTextAppearance(title, R.style.TextBodySecondary);
            title.setText(getString(R.string.search_filter_genre_within, within.getParent()));
            title.setPaddingRelative(indent, indent / 2, 0, 0);
            panel.addView(title);
            ChipGroup specifics = new ChipGroup(requireContext());
            specifics.setPaddingRelative(indent, 0, 0, 0);
            panel.addView(specifics);
            for (GenreChoices.Chip chip : within.getChips()) addGenre(specifics, chip.getName(), chip.getName(), chip.getOn());
        }
    }

    /** A genre chip showing [text] that chooses genre [name]; the genres are redrawn after a change. */
    private void addGenre(ChipGroup group, String text, String name, boolean on) {
        addToggle(group, text, on, checked -> {
            Set<String> set = new HashSet<>(draft.getFilters().getGenres());
            if (checked) set.add(name); else set.remove(name);
            setFilters(copy(f2 -> f2.withGenres(set)));
            if (bind != null) bind.getRoot().post(this::showGenres);
        });
    }

    private interface FilterChange {
        SearchFilters apply(SearchFilters filters);
    }

    private SearchFilters copy(FilterChange change) {
        return change.apply(draft.getFilters());
    }

    private void setFilters(SearchFilters filters) {
        draft = new SearchSpec(draft.getText(), draft.getType(), filters, draft.getSort(), draft.getScope());
        count();
    }

    private Chip chip(ChipGroup group, String text) {
        Chip chip = (Chip) getLayoutInflater().inflate(R.layout.chip_search_type, group, false);
        chip.setId(View.generateViewId());
        chip.setText(text);
        group.addView(chip);
        return chip;
    }

    private void addToggle(ChipGroup group, String text, boolean on, Consumer<Boolean> onChange) {
        Chip chip = chip(group, text);
        chip.setChecked(on);
        chip.setOnCheckedChangeListener((button, checked) -> onChange.accept(checked));
    }

    /** "Show N results" for the draft, once the choices pause. */
    private void count() {
        if (bind == null) return;
        int request = ++countRequest;
        SearchSpec counted = draft;
        counting.removeCallbacksAndMessages(null);
        counting.postDelayed(() -> viewModel.count(counted, n -> {
            if (bind == null || request != countRequest) return;
            bind.filtersShow.setText(n < 0 ? getString(R.string.search_sheet_show_results)
                    : getResources().getQuantityString(R.plurals.search_sheet_show, n, n));
        }), COUNT_DELAY_MS);
    }
}
