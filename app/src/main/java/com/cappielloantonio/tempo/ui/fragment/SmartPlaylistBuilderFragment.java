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
import androidx.media3.common.util.UnstableApi;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavDestination;
import androidx.navigation.NavOptions;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentSmartPlaylistBuilderBinding;
import com.cappielloantonio.tempo.smartplaylist.Access;
import com.cappielloantonio.tempo.smartplaylist.BuilderState;
import com.cappielloantonio.tempo.smartplaylist.Card;
import com.cappielloantonio.tempo.smartplaylist.CardValue;
import com.cappielloantonio.tempo.smartplaylist.Order;
import com.cappielloantonio.tempo.smartplaylist.Refresh;
import com.cappielloantonio.tempo.smartplaylist.RulesForm;
import com.cappielloantonio.tempo.smartplaylist.RulesReadout;
import com.cappielloantonio.tempo.smartplaylist.RulesWriter;
import com.cappielloantonio.tempo.smartplaylist.SmartFields;
import com.cappielloantonio.tempo.smartplaylist.SmartLabels;
import com.cappielloantonio.tempo.smartplaylist.SmartSuggestions;
import com.cappielloantonio.tempo.smartplaylist.WriteResult;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.ui.adapter.ConditionCardAdapter;
import com.cappielloantonio.tempo.ui.adapter.PickOnlyAdapter;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.viewmodel.SmartPlaylistBuilderViewModel;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Builds or edits a smart playlist on the server (smart playlists spec §4, §6; mockup builder.html
 * panel 3). Playlists the user can't change open with every control off and a line saying why;
 * rules the form can't show are listed instead of the cards.
 */
@UnstableApi
public class SmartPlaylistBuilderFragment extends Fragment implements ConditionCardAdapter.Listener {
    /** The limit menu: none, the sizes offered, then "Other…" (spec §4). */
    private static final List<Integer> LIMITS = Arrays.asList(null, 50, 100, 200, 500, 1000);

    private FragmentSmartPlaylistBuilderBinding bind;
    private MainActivity activity;
    private SmartPlaylistBuilderViewModel viewModel;
    private ConditionCardAdapter adapter;
    private boolean rendering;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();
        bind = FragmentSmartPlaylistBuilderBinding.inflate(inflater, container, false);
        viewModel = new ViewModelProvider(this).get(SmartPlaylistBuilderViewModel.class);

        initBar();
        initName();
        initConditions();
        initMenus();

        viewModel.getLoadFailed().observe(getViewLifecycleOwner(), failed -> {
            if (!Boolean.TRUE.equals(failed)) return;
            Toast.makeText(requireContext().getApplicationContext(), R.string.smart_load_failed, Toast.LENGTH_SHORT).show();
            activity.navController.navigateUp();
        });
        viewModel.getState().observe(getViewLifecycleOwner(), this::render);
        viewModel.getSaveResult().observe(getViewLifecycleOwner(), this::onSaved);
        viewModel.load(getArguments() != null ? getArguments().getString(Constants.SMART_PLAYLIST_ID) : null);

        return bind.getRoot();
    }

    @Override
    public void onStart() {
        super.onStart();
        activity.setBottomNavigationBarVisibility(false);
        activity.setBottomSheetVisibility(false);
    }

    @Override
    public void onStop() {
        super.onStop();
        NavDestination shown = activity.navController.getCurrentDestination();
        if (shown == null || shown.getId() != R.id.smartPlaylistBuilderFragment) activity.setBottomSheetVisibility(true);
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
        bind.builderPublic.setOnCheckedChangeListener((button, checked) -> {
            if (!rendering) viewModel.setPublic(checked);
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
        for (Order order : Order.values()) orders.add(getString(SmartLabels.order(order)));
        menu(bind.builderOrder, orders);
        bind.builderOrder.setOnItemClickListener((parent, view, position, id) -> viewModel.setOrder(Order.values()[position]));

        List<String> limits = new ArrayList<>();
        for (Integer limit : LIMITS) limits.add(SmartLabels.limit(requireContext(), limit));
        limits.add(getString(R.string.smart_limit_other));
        menu(bind.builderLimit, limits);
        bind.builderLimit.setOnItemClickListener((parent, view, position, id) -> {
            if (position < LIMITS.size()) viewModel.setLimit(LIMITS.get(position));
            else askLimit();
        });

        bind.builderRefresh.setOnItemClickListener((parent, view, position, id) -> viewModel.setRefresh(refreshes().get(position)));
    }

    /** Menus pick by position, so they never filter: the text a rotation restores would cut them to one entry. */
    private void menu(AutoCompleteTextView view, List<String> items) {
        view.setAdapter(new PickOnlyAdapter<>(requireContext(), R.layout.item_smart_menu, items));
    }

    /** Whenever opened, daily, weekly, and the playlist's own value when it is another one. */
    private List<Refresh> refreshes() {
        List<Refresh> refreshes = new ArrayList<>(Arrays.asList(Refresh.DEFAULT, Refresh.DAILY, Refresh.WEEKLY));
        BuilderState state = viewModel.getState().getValue();
        if (state != null && !refreshes.contains(state.getForm().getRefresh())) refreshes.add(state.getForm().getRefresh());
        return refreshes;
    }

    // ---- Showing the state ---------------------------------------------------------------------

    private void render(BuilderState state) {
        if (bind == null || state == null) return;
        rendering = true;
        Access access = state.getAccess();
        boolean rulesEditable = access == Access.EDITABLE;
        boolean ownPlaylist = rulesEditable || access == Access.OWN_RULES_LOCKED;
        RulesReadout readout = viewModel.getReadout();
        boolean formShown = state.getRow() == null || (readout != null && readout.getForm() != null);

        bind.builderTitle.setText(state.getRow() == null ? R.string.smart_builder_title_new
                : ownPlaylist ? R.string.smart_builder_title_edit : R.string.smart_builder_title_view);

        String locked = null;
        if (access == Access.NOT_OWNER) locked = getString(R.string.smart_locked_owner, state.getRow().getOwnerName());
        else if (access == Access.FROM_FILE) locked = getString(R.string.smart_locked_file);
        else if (access == Access.OWN_RULES_LOCKED) locked = getString(R.string.smart_locked_rules);
        bind.builderLockedReason.setText(locked);
        bind.builderLockedReason.setVisibility(locked != null ? View.VISIBLE : View.GONE);

        if (!bind.builderNameInput.getText().toString().equals(state.getName())) bind.builderNameInput.setText(state.getName());
        bind.builderNameInput.setEnabled(ownPlaylist);

        int formVisibility = formShown ? View.VISIBLE : View.GONE;
        bind.builderConditions.setVisibility(formVisibility);
        bind.builderAddCondition.setVisibility(formVisibility);
        bind.builderOrderSection.setVisibility(formVisibility);
        bind.builderRefreshLayout.setVisibility(formVisibility);
        bind.builderAllOfLabel.setVisibility(formVisibility);
        bind.builderOutline.setVisibility(formShown ? View.GONE : View.VISIBLE);
        if (!formShown && readout != null) bind.builderOutline.setText(SmartLabels.outline(requireContext(), readout.getOutline()));

        RulesForm form = state.getForm();
        adapter.submit(form.getCards(), rulesEditable);
        bind.builderAddCondition.setEnabled(rulesEditable);
        bind.builderOrder.setText(getString(SmartLabels.order(form.getOrder())), false);
        bind.builderLimit.setText(SmartLabels.limit(requireContext(), form.getLimit()), false);
        List<String> refreshLabels = new ArrayList<>();
        for (Refresh refresh : refreshes()) refreshLabels.add(SmartLabels.refresh(requireContext(), refresh));
        menu(bind.builderRefresh, refreshLabels);
        bind.builderRefresh.setText(SmartLabels.refresh(requireContext(), form.getRefresh()), false);
        for (View view : new View[]{bind.builderOrder, bind.builderOrderLayout, bind.builderLimit, bind.builderLimitLayout, bind.builderRefresh, bind.builderRefreshLayout}) {
            view.setEnabled(rulesEditable);
        }

        bind.builderPublic.setChecked(state.getPublic());
        bind.builderPublic.setEnabled(ownPlaylist);
        bind.builderPrivacyNote.setVisibility(state.showsPrivacyNote() ? View.VISIBLE : View.GONE);
        bind.builderSave.setEnabled(state.canSave());
        rendering = false;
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
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> render(viewModel.getState().getValue()))
                .show();
    }

    // ---- Leaving -------------------------------------------------------------------------------

    private void save() {
        viewModel.save();
    }

    /** A save's answer, taken by whichever page is showing when it comes (one after a rotation too). */
    private void onSaved(@Nullable WriteResult result) {
        BuilderState state = viewModel.getState().getValue();
        if (result == null || bind == null || state == null) return;
        viewModel.saveHandled();
        if (result instanceof WriteResult.Failed) {
            Snackbar.make(bind.getRoot(), getString(R.string.smart_save_failed, ((WriteResult.Failed) result).getReason()), Snackbar.LENGTH_LONG).show();
            return;
        }
        String id = ((WriteResult.Ok) result).getId();
        if (state.getRow() == null && id != null) {
            // Its songs are shown in place of the builder (spec §4)
            Playlist playlist = new Playlist(id);
            playlist.setName(state.getName().trim());
            Bundle bundle = new Bundle();
            bundle.putParcelable(Constants.PLAYLIST_OBJECT, playlist);
            NavOptions instead = new NavOptions.Builder().setPopUpTo(R.id.smartPlaylistBuilderFragment, true).build();
            activity.navController.navigate(R.id.playlistPageFragment, bundle, instead);
        } else {
            activity.navController.navigateUp();
        }
    }

    /** Leaving with changes asks first; leaving without any doesn't. */
    private void confirmLeave() {
        BuilderState state = viewModel.getState().getValue();
        if (state == null || !state.isDirty()) {
            activity.navController.navigateUp();
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.smart_discard_title)
                .setPositiveButton(R.string.smart_discard, (dialog, which) -> activity.navController.navigateUp())
                .setNegativeButton(R.string.smart_keep_editing, null)
                .show();
    }
}
