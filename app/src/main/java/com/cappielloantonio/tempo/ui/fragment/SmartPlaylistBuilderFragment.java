package com.cappielloantonio.tempo.ui.fragment;

import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;
import androidx.media3.common.util.UnstableApi;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavDestination;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentSmartPlaylistBuilderBinding;
import com.cappielloantonio.tempo.smartplaylist.Access;
import com.cappielloantonio.tempo.smartplaylist.BuilderState;
import com.cappielloantonio.tempo.smartplaylist.Card;
import com.cappielloantonio.tempo.smartplaylist.CardValue;
import com.cappielloantonio.tempo.smartplaylist.Order;
import com.cappielloantonio.tempo.smartplaylist.GeneratorBuilderState;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRefresh;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRulesKt;
import com.cappielloantonio.tempo.smartplaylist.RulesForm;
import com.cappielloantonio.tempo.smartplaylist.RulesReadout;
import com.cappielloantonio.tempo.smartplaylist.RulesWriter;
import com.cappielloantonio.tempo.smartplaylist.SmartFields;
import com.cappielloantonio.tempo.smartplaylist.SmartLabels;
import com.cappielloantonio.tempo.smartplaylist.SmartSuggestions;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.adapter.ConditionCardAdapter;
import com.cappielloantonio.tempo.ui.adapter.PickOnlyAdapter;
import com.cappielloantonio.tempo.ui.dialog.SmartPlaylistActions;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.viewmodel.SmartPlaylistBuilderViewModel;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Builds or edits a generator, kept on the device (spec §10.4; mockup builder.html panel 3). A
 * Navidrome smart playlist opens read-only, every control off and a line saying why; its rules the
 * form can't show are listed instead of the cards (§10.6).
 */
@UnstableApi
public class SmartPlaylistBuilderFragment extends Fragment implements ConditionCardAdapter.Listener {
    /** The limit menu: none, the sizes offered, then "Other…" (spec §4). */
    private static final List<Integer> LIMITS = Arrays.asList(null, 50, 100, 200, 500, 1000);

    /** The orders a generator offers (spec §10.4); Navidrome's "as the server sorts" isn't one. */
    private static final List<Order> ORDERS = Arrays.asList(Order.RANDOM, Order.RECENTLY_ADDED, Order.YEAR_OLDEST, Order.YEAR_NEWEST,
            Order.MOST_PLAYED, Order.HIGHEST_RATED, Order.RECENTLY_PLAYED, Order.TITLE);

    private FragmentSmartPlaylistBuilderBinding bind;
    private PlayerHost host;
    private SmartPlaylistBuilderViewModel viewModel;
    private ConditionCardAdapter adapter;
    private boolean rendering;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        host = PlayerHost.of(this);
        bind = FragmentSmartPlaylistBuilderBinding.inflate(inflater, container, false);
        viewModel = new ViewModelProvider(this).get(SmartPlaylistBuilderViewModel.class);

        initBar();
        initName();
        initConditions();
        initMenus();

        viewModel.getLoadFailed().observe(getViewLifecycleOwner(), failed -> {
            if (!Boolean.TRUE.equals(failed)) return;
            Toast.makeText(requireContext().getApplicationContext(), R.string.smart_load_failed, Toast.LENGTH_SHORT).show();
            NavHostFragment.findNavController(SmartPlaylistBuilderFragment.this).navigateUp();
        });
        viewModel.getChanges().observe(getViewLifecycleOwner(), changes -> render());
        viewModel.getDone().observe(getViewLifecycleOwner(), done -> {
            if (Boolean.TRUE.equals(done)) NavHostFragment.findNavController(SmartPlaylistBuilderFragment.this).navigateUp();
        });
        Bundle args = getArguments();
        Long generatorId = args != null && args.containsKey(Constants.GENERATOR_ID) ? Long.valueOf(args.getLong(Constants.GENERATOR_ID)) : null;
        viewModel.load(generatorId, args != null ? args.getString(Constants.SMART_PLAYLIST_ID) : null);

        return bind.getRoot();
    }

    @Override
    public void onStart() {
        super.onStart();
        host.setBottomNavigationBarVisibility(false);
        host.setBottomSheetVisibility(false);
    }

    @Override
    public void onStop() {
        super.onStop();
        NavDestination shown = NavHostFragment.findNavController(SmartPlaylistBuilderFragment.this).getCurrentDestination();
        if (shown == null || shown.getId() != R.id.smartPlaylistBuilderFragment) host.setBottomSheetVisibility(true);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    // ---- Setting up ----------------------------------------------------------------------------

    private void initBar() {
        bind.builderClose.setOnClickListener(v -> confirmLeave());
        bind.builderSave.setOnClickListener(v -> save());
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                confirmLeave();
            }
        });
    }

    private void initName() {
        bind.builderNameInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!rendering) viewModel.setName(s.toString());
            }
        });
    }

    private void initConditions() {
        bind.builderConditions.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new ConditionCardAdapter(this);
        bind.builderConditions.setAdapter(adapter);
        bind.builderAddCondition.setOnClickListener(v -> viewModel.addCard());
    }

    private void initMenus() {
        List<String> orders = new ArrayList<>();
        for (Order order : ORDERS) orders.add(getString(SmartLabels.order(order)));
        menu(bind.builderOrder, orders);
        bind.builderOrder.setOnItemClickListener((parent, view, position, id) -> viewModel.setOrder(ORDERS.get(position)));

        List<String> limits = new ArrayList<>();
        for (Integer limit : LIMITS) limits.add(SmartLabels.limit(requireContext(), limit));
        limits.add(getString(R.string.smart_limit_other));
        menu(bind.builderLimit, limits);
        bind.builderLimit.setOnItemClickListener((parent, view, position, id) -> {
            if (position < LIMITS.size()) viewModel.setLimit(LIMITS.get(position));
            else askLimit();
        });

        List<String> refreshes = new ArrayList<>();
        for (GeneratorRefresh refresh : GeneratorRefresh.values()) refreshes.add(getString(refreshLabel(refresh)));
        menu(bind.builderRefresh, refreshes);
        bind.builderRefresh.setOnItemClickListener((parent, view, position, id) -> viewModel.setGeneratorRefresh(GeneratorRefresh.values()[position]));
    }

    /** Menus pick by position, so they never filter: the text a rotation restores would cut them to one entry. */
    private void menu(AutoCompleteTextView view, List<String> items) {
        view.setAdapter(new PickOnlyAdapter<>(requireContext(), R.layout.item_smart_menu, items));
    }

    private static int refreshLabel(GeneratorRefresh refresh) {
        switch (refresh) {
            case ASK:
                return R.string.generator_refresh_ask;
            case DAILY:
                return R.string.generator_refresh_daily;
            case WEEKLY:
                return R.string.generator_refresh_weekly;
            default:
                return R.string.generator_refresh_start;
        }
    }

    /** "No limit" for the cap too: a generator never makes more than 5,000 songs. */
    private String limitLabel(@Nullable Integer limit) {
        return SmartLabels.limit(requireContext(), limit == null || limit >= GeneratorRulesKt.MAX_LIMIT ? null : limit);
    }

    // ---- Showing the state ---------------------------------------------------------------------

    private void render() {
        if (bind == null) return;
        GeneratorBuilderState generator = viewModel.getGeneratorState();
        BuilderState server = viewModel.getServerState();
        if (generator == null && server == null) return;
        rendering = true;
        if (server != null) renderReadOnly(server);
        else renderGenerator(generator);
        rendering = false;
    }

    private void renderGenerator(GeneratorBuilderState state) {
        bind.builderTitle.setText(state.getGenerator() == null ? R.string.smart_builder_title_new : R.string.smart_builder_title_edit);
        bind.builderLockedReason.setVisibility(View.GONE);
        if (!bind.builderNameInput.getText().toString().equals(state.getName())) bind.builderNameInput.setText(state.getName());
        bind.builderNameInput.setEnabled(true);
        showForm(true);

        RulesForm form = state.getForm();
        adapter.submit(form.getCards(), true);
        bind.builderAddCondition.setEnabled(true);
        bind.builderOrder.setText(getString(SmartLabels.order(form.getOrder())), false);
        bind.builderLimit.setText(limitLabel(form.getLimit()), false);
        bind.builderRefresh.setText(getString(refreshLabel(state.getRefresh())), false);
        setMenusEnabled(true);
        bind.builderSave.setVisibility(View.VISIBLE);
        bind.builderSave.setEnabled(state.canSave());
    }

    /** A Navidrome smart playlist: every control off, Save hidden, and why (spec §10.6). */
    private void renderReadOnly(BuilderState state) {
        bind.builderTitle.setText(R.string.smart_builder_title_view);
        Access access = state.getAccess();
        String locked;
        if (access == Access.NOT_OWNER) locked = getString(R.string.smart_locked_owner, state.getRow().getOwnerName());
        else if (access == Access.FROM_FILE) locked = getString(R.string.smart_locked_file);
        else locked = getString(R.string.smart_locked_other_app);
        bind.builderLockedReason.setText(locked);
        bind.builderLockedReason.setVisibility(View.VISIBLE);

        if (!bind.builderNameInput.getText().toString().equals(state.getName())) bind.builderNameInput.setText(state.getName());
        bind.builderNameInput.setEnabled(false);

        RulesReadout readout = viewModel.getReadout();
        boolean formShown = readout != null && readout.getForm() != null;
        showForm(formShown);
        if (!formShown && readout != null) bind.builderOutline.setText(SmartLabels.outline(requireContext(), readout.getOutline()));

        RulesForm form = state.getForm();
        adapter.submit(form.getCards(), false);
        bind.builderAddCondition.setEnabled(false);
        bind.builderOrder.setText(getString(SmartLabels.order(form.getOrder())), false);
        bind.builderLimit.setText(SmartLabels.limit(requireContext(), form.getLimit()), false);
        bind.builderRefresh.setText(SmartLabels.refresh(requireContext(), form.getRefresh()), false);
        setMenusEnabled(false);
        bind.builderSave.setVisibility(View.GONE);
    }

    private void showForm(boolean formShown) {
        int formVisibility = formShown ? View.VISIBLE : View.GONE;
        bind.builderConditions.setVisibility(formVisibility);
        bind.builderAddCondition.setVisibility(formVisibility);
        bind.builderOrderSection.setVisibility(formVisibility);
        bind.builderRefreshLayout.setVisibility(formVisibility);
        bind.builderAllOfLabel.setVisibility(formVisibility);
        bind.builderOutline.setVisibility(formShown ? View.GONE : View.VISIBLE);
    }

    private void setMenusEnabled(boolean enabled) {
        for (View view : new View[]{bind.builderOrder, bind.builderOrderLayout, bind.builderLimit, bind.builderLimitLayout, bind.builderRefresh, bind.builderRefreshLayout}) {
            view.setEnabled(enabled);
        }
    }

    // ---- Cards ---------------------------------------------------------------------------------

    @Override
    public void onCardChanged(int position, Card card) {
        viewModel.updateCard(position, card);
    }

    @Override
    public void onCardRemoved(int position) {
        viewModel.removeCard(position);
    }

    /** A value for a card's chips: free text, with the library's own values offered (spec §4). */
    @Override
    public void onAddValue(int position, Card card) {
        View content = getLayoutInflater().inflate(R.layout.dialog_smart_value, null);
        AutoCompleteTextView input = content.findViewById(R.id.chip_input);
        String field = card.getField().getKey();
        switch (field) {
            case "genre":
                SmartSuggestions.genres(names -> offer(input, names));
                break;
            case "releasetype":
                offer(input, SmartFields.RELEASE_TYPES);
                break;
            case "artist":
            case "albumartist":
            case "album":
                input.addTextChangedListener(new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                    }

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                    }

                    @Override
                    public void afterTextChanged(Editable s) {
                        if (field.equals("album")) SmartSuggestions.albums(s.toString(), names -> offer(input, names));
                        else SmartSuggestions.artists(s.toString(), names -> offer(input, names));
                    }
                });
                break;
            default:
                break;
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.smart_add_value_title)
                .setView(content)
                .setPositiveButton(R.string.smart_add, (dialog, which) -> {
                    List<String> values = new ArrayList<>(card.getValue() instanceof CardValue.Texts ? ((CardValue.Texts) card.getValue()).getValues() : new ArrayList<>());
                    values.add(input.getText().toString());
                    List<String> clean = RulesWriter.clean(values);
                    if (!clean.isEmpty()) viewModel.updateCard(position, new Card(card.getField(), card.getMatch(), new CardValue.Texts(clean)));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void offer(AutoCompleteTextView input, List<String> names) {
        if (bind == null) return;
        ArrayAdapter<String> suggestions = new ArrayAdapter<>(requireContext(), R.layout.item_smart_menu, names);
        input.setAdapter(suggestions);
        if (input.hasFocus() && input.getText().length() > 0) input.showDropDown();
    }

    @Override
    public void onPickDate(int position, Card card) {
        MaterialDatePicker.Builder<Long> builder = MaterialDatePicker.Builder.datePicker().setTitleText(R.string.smart_pick_date);
        if (card.getValue() instanceof CardValue.Date) {
            builder.setSelection(((CardValue.Date) card.getValue()).getValue().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
        }
        MaterialDatePicker<Long> picker = builder.build();
        picker.addOnPositiveButtonClickListener(millis -> {
            LocalDate date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate();
            viewModel.updateCard(position, new Card(card.getField(), card.getMatch(), new CardValue.Date(date)));
        });
        picker.show(getChildFragmentManager(), "smart_date");
    }

    private void askLimit() {
        View content = getLayoutInflater().inflate(R.layout.dialog_smart_value, null);
        EditText input = content.findViewById(R.id.chip_input);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.smart_builder_limit)
                .setView(content)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    try {
                        int limit = Integer.parseInt(input.getText().toString().trim());
                        if (limit > 0) viewModel.setLimit(limit);
                    } catch (NumberFormatException ignored) {
                        // Nothing typed, or not a number: the limit stays
                    }
                })
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> render())
                .show();
    }

    // ---- Leaving -------------------------------------------------------------------------------

    /**
     * Stores the generator; the builder closes once it is stored. Changed rules of the playing queue
     * ask first (§11.4): Cancel keeps the builder open with the edits.
     */
    private void save() {
        if (!viewModel.saveReplacesThePlayingQueue()) {
            viewModel.save(false);
            return;
        }
        SmartPlaylistActions.confirmReplace(requireContext(), () -> viewModel.save(true));
    }

    /** Leaving with changes asks first; leaving without any (or a read-only playlist) doesn't. */
    private void confirmLeave() {
        GeneratorBuilderState state = viewModel.getGeneratorState();
        if (state == null || !state.isDirty()) {
            NavHostFragment.findNavController(SmartPlaylistBuilderFragment.this).navigateUp();
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.smart_discard_title)
                .setPositiveButton(R.string.smart_discard, (dialog, which) -> NavHostFragment.findNavController(SmartPlaylistBuilderFragment.this).navigateUp())
                .setNegativeButton(R.string.smart_keep_editing, null)
                .show();
    }
}
