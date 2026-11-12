package com.cappielloantonio.tempo.ui.fragment;

import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentBlendBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.sonic.BlendItem;
import com.cappielloantonio.tempo.sonic.BlendSide;
import com.cappielloantonio.tempo.sonic.SonicBlend;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter;
import com.cappielloantonio.tempo.ui.dialog.BlendPickerSheet;
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.viewmodel.BlendStatus;
import com.cappielloantonio.tempo.viewmodel.BlendViewModel;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * The Blend page (spec 2026-11-09 T5, plan 4; boards 3–9 of the approved mockups): the songs and
 * artists to sound more like and less like, Variety, Make, and AudioMuse's songs under the blend.
 * Only Make asks AudioMuse. Without AudioMuse's Song Alchemy, or offline, Add, Variety and Make
 * hide while the blend stays to look at, trim and clear.
 */
@UnstableApi
public class BlendFragment extends Fragment implements ClickCallback {
    /** Variety's steps: shown n is AudioMuse's temperature n / 2 (owner, 2026-11-11). */
    private static final double STEPS_PER_UNIT = 2.0;

    private FragmentBlendBinding bind;
    private BlendViewModel viewModel;
    private PlayerHost host;
    private SongHorizontalAdapter songs;
    private ListenableFuture<MediaBrowser> browser;
    // Whether the blend can be made now: AudioMuse's Song Alchemy offered, the phone online
    private boolean available;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        host = PlayerHost.of(this);
        bind = FragmentBlendBinding.inflate(inflater, container, false);
        viewModel = new ViewModelProvider(this).get(BlendViewModel.class);
        available = MediaActions.blendAvailable();

        PageChrome.upBar(this, bind.toolbar);
        PageChrome.title(this, bind.toolbar, R.string.blend_title);

        bind.blendAddMore.setOnClickListener(v -> BlendPickerSheet.open(getChildFragmentManager(), BlendSide.ADD));
        bind.blendAddLess.setOnClickListener(v -> BlendPickerSheet.open(getChildFragmentManager(), BlendSide.SUBTRACT));
        bind.blendClear.setOnClickListener(v -> confirmClear());
        bind.blendMake.setOnClickListener(v -> viewModel.make());
        bind.blendCancel.setOnClickListener(v -> viewModel.cancel());
        bind.blendRetry.setOnClickListener(v -> viewModel.make());
        initVariety();
        initResults();

        viewModel.getBlend().observe(getViewLifecycleOwner(), blend -> render());
        viewModel.getMissing().observe(getViewLifecycleOwner(), missing -> render());
        viewModel.getStatus().observe(getViewLifecycleOwner(), status -> render());
        viewModel.getSongs().observe(getViewLifecycleOwner(), shown -> {
            songs.setItems(shown);
            render();
        });
        return bind.getRoot();
    }

    @Override
    public void onStart() {
        super.onStart();
        browser = PlayerConnection.browser(this);
    }

    @Override
    public void onResume() {
        super.onResume();
        offer();
        // The list read at sign-in can miss AudioMuse's engines: read it again (at most once a minute)
        MediaActions.refreshSonicOffers(this::offer);
        // A sync or another music folder since the page last looked
        viewModel.recheckMissing();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void offer() {
        available = MediaActions.blendAvailable();
        render();
    }

    private void initVariety() {
        bind.blendVariety.addOnChangeListener((slider, value, fromUser) -> {
            bind.blendVarietyValue.setText(String.valueOf(Math.round(value)));
            double temperature = value / STEPS_PER_UNIT;
            SonicBlend blend = viewModel.getBlend().getValue();
            if (blend == null || blend.getTemperature() != temperature) viewModel.setTemperature(temperature);
        });
    }

    private void initResults() {
        bind.blendResultsList.setLayoutManager(new LinearLayoutManager(requireContext()));
        songs = new SongHorizontalAdapter(this, true, false, null);
        bind.blendResultsList.setAdapter(songs);
        bind.blendResultsPlay.setOnClickListener(v -> viewModel.playAll(() -> browser, false, host::showMiniPlayer));
        bind.blendResultsShuffle.setOnClickListener(v -> viewModel.playAll(() -> browser, true, host::showMiniPlayer));
        bind.blendResultsSave.setOnClickListener(v -> {
            List<Child> shown = viewModel.shownSongs();
            if (!shown.isEmpty()) PlaylistChooserDialog.open(getParentFragmentManager(), shown);
        });
    }

    private void confirmClear() {
        SonicBlend blend = viewModel.getBlend().getValue();
        if (blend == null || blend.isEmpty()) {
            viewModel.clear();
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setMessage(R.string.blend_clear_confirm)
                .setPositiveButton(R.string.blend_clear, (dialog, which) -> viewModel.clear())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void render() {
        if (bind == null) return;
        SonicBlend blend = viewModel.getBlend().getValue();
        if (blend == null) blend = new SonicBlend();
        Set<BlendItem> missing = viewModel.getMissing().getValue();
        if (missing == null) missing = Collections.emptySet();
        BlendStatus status = viewModel.getStatus().getValue();
        List<Child> shown = viewModel.shownSongs();

        chips(bind.blendMoreChips, blend.getAdd(), missing);
        chips(bind.blendLessChips, blend.getSubtract(), missing);
        bind.blendMoreEmpty.setVisibility(blend.getAdd().isEmpty() ? View.VISIBLE : View.GONE);
        bind.blendLessEmpty.setVisibility(blend.getSubtract().isEmpty() ? View.VISIBLE : View.GONE);
        bind.blendClear.setVisibility(blend.isEmpty() ? View.GONE : View.VISIBLE);

        float steps = (float) Math.round(blend.getTemperature() * STEPS_PER_UNIT);
        if (bind.blendVariety.getValue() != steps) bind.blendVariety.setValue(steps);
        bind.blendVarietyValue.setText(String.valueOf(Math.round(steps)));

        int editable = available ? View.VISIBLE : View.GONE;
        bind.blendAddMore.setVisibility(editable);
        bind.blendAddLess.setVisibility(editable);
        bind.blendVarietyPanel.setVisibility(editable);
        bind.blendMake.setVisibility(editable);
        bind.blendMake.setEnabled(available && status != BlendStatus.MAKING && viewModel.canMake());

        bind.blendHint.setVisibility(available && !viewModel.canMake() && status != BlendStatus.MAKING ? View.VISIBLE : View.GONE);
        bind.blendMaking.setVisibility(available && status == BlendStatus.MAKING ? View.VISIBLE : View.GONE);
        bind.blendUnavailable.setVisibility(!available || status == BlendStatus.UNAVAILABLE ? View.VISIBLE : View.GONE);
        bind.blendRetry.setVisibility(available ? View.VISIBLE : View.GONE);
        bind.blendNone.setVisibility(available && status == BlendStatus.NO_RESULTS ? View.VISIBLE : View.GONE);
        bind.blendResults.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        bind.blendResultsCount.setText(getResources().getQuantityString(R.plurals.search_count_songs, shown.size(), shown.size()));
    }

    /** One side's chips: a song as "title · artist", an artist with the person icon, one gone as not in the library. */
    private void chips(ChipGroup group, List<BlendItem> items, Set<BlendItem> missing) {
        group.removeAllViews();
        for (BlendItem item : items) {
            boolean gone = missing.contains(item);
            Chip chip = new Chip(requireContext());
            String second = gone ? getString(R.string.blend_not_in_library) : item.getSubtitle();
            chip.setText(second != null ? getString(R.string.blend_chip, item.getTitle(), second) : item.getTitle());
            if (item.getKind() == BlendItem.Kind.ARTIST) {
                chip.setChipIconResource(R.drawable.ic_person);
            } else {
                // Board 4: the song's cover, a note until it loads (or if it has none)
                chip.setChipIconResource(R.drawable.ic_placeholder_song);
                chip.setChipIconTint(null);
                loadCover(chip, item);
            }
            chip.setChipIconVisible(true);
            // A long title (or the Greek note) ends in "…" rather than cut
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (gone) chip.setAlpha(0.6f);
            chip.setCloseIconVisible(true);
            chip.setCloseIconContentDescription(getString(R.string.blend_remove, item.getTitle()));
            chip.setOnCloseIconClickListener(v -> viewModel.remove(item));
            group.addView(chip);
        }
    }

    private void loadCover(Chip chip, BlendItem item) {
        if (item.getCoverArt() == null) return;
        CustomGlideRequest.Builder
                .from(requireContext(), item.getCoverArt(), CustomGlideRequest.ResourceType.Song)
                .build()
                .into(new CustomTarget<Drawable>() {
                    @Override
                    public void onResourceReady(@NonNull Drawable cover, @Nullable Transition<? super Drawable> transition) {
                        chip.setChipIcon(cover);
                    }

                    @Override
                    public void onLoadCleared(@Nullable Drawable placeholder) {
                    }
                });
    }

    @Override
    public void onMediaClick(Bundle bundle) {
        List<Child> tracks = bundle.getParcelableArrayList(Constants.TRACKS_OBJECT);
        if (tracks == null) return;
        viewModel.playTapped(() -> browser, tracks, bundle.getInt(Constants.ITEM_POSITION), host::showMiniPlayer);
    }

    @Override
    public void onMediaLongClick(Bundle bundle) {
        NavigationUtil.navigate(this, R.id.songBottomSheetDialog, bundle);
    }
}
