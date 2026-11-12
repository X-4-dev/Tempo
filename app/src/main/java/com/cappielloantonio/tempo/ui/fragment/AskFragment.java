package com.cappielloantonio.tempo.ui.fragment;

import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentAskBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.sonic.SonicRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.activity.base.PlayerConnection;
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter;
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.viewmodel.AskStatus;
import com.cappielloantonio.tempo.viewmodel.AskViewModel;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.List;

/**
 * The Ask page (spec 2026-11-09 T6, plan 5; boards 4–10 of the approved mockups): a sentence, Make
 * queue (the one AudioMuse call, its LLM), and the songs it answered under their name, to play as a
 * queue or save as a playlist. Make queue never hides for the LLM: a failure says so with Try again.
 * Offline it's disabled, and what's shown still plays. Everything lasts for the visit only.
 */
@UnstableApi
public class AskFragment extends Fragment implements ClickCallback {
    private FragmentAskBinding bind;
    private AskViewModel viewModel;
    private PlayerHost host;
    private SongHorizontalAdapter songs;
    private ListenableFuture<MediaBrowser> browser;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        host = PlayerHost.of(this);
        bind = FragmentAskBinding.inflate(inflater, container, false);
        viewModel = new ViewModelProvider(this).get(AskViewModel.class);

        PageChrome.upBar(this, bind.toolbar);
        PageChrome.title(this, bind.toolbar, R.string.ask_title);

        initInput();
        bind.askMake.setOnClickListener(v -> make());
        bind.askCancel.setOnClickListener(v -> viewModel.cancel());
        bind.askRetry.setOnClickListener(v -> viewModel.retry());
        initResults();

        viewModel.getStatus().observe(getViewLifecycleOwner(), status -> render());
        viewModel.getTitle().observe(getViewLifecycleOwner(), title -> render());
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
        // Online again, or gone offline, since the page last looked
        render();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    // Wraps over up to six lines with a Done key (a multi-line box would show Enter instead): the
    // raw input type keeps the soft keyboard's action while the box still wraps (board 5)
    private void initInput() {
        bind.askInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(SonicRepository.PROMPT_MAX)});
        bind.askInput.setRawInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        bind.askInput.setHorizontallyScrolling(false);
        bind.askInput.setMaxLines(6);
        bind.askInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            make();
            return true;
        });
        bind.askInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                render();
            }
        });
    }

    private String text() {
        return bind.askInput.getText() != null ? bind.askInput.getText().toString() : "";
    }

    private void make() {
        if (bind == null) return;
        if (!canMake()) {
            // Gone offline with the page open: the tap says why instead of doing nothing
            render();
            return;
        }
        viewModel.ask(text());
        hideKeyboard();
    }

    private boolean canMake() {
        return !NetworkUtil.isOffline() && viewModel.canAsk(text()) && viewModel.getStatus().getValue() != AskStatus.ASKING;
    }

    private void hideKeyboard() {
        android.view.inputmethod.InputMethodManager keyboard = requireContext().getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(bind.askInput.getWindowToken(), 0);
        bind.askInput.clearFocus();
    }

    private void initResults() {
        bind.askResultsList.setLayoutManager(new LinearLayoutManager(requireContext()));
        songs = new SongHorizontalAdapter(this, true, false, null);
        bind.askResultsList.setAdapter(songs);
        bind.askResultsPlay.setOnClickListener(v -> viewModel.playAll(() -> browser, false, host::showMiniPlayer));
        bind.askResultsShuffle.setOnClickListener(v -> viewModel.playAll(() -> browser, true, host::showMiniPlayer));
        bind.askResultsSave.setOnClickListener(v -> {
            List<Child> shown = viewModel.shownSongs();
            // The name is the suggested playlist name (board 8)
            if (!shown.isEmpty()) PlaylistChooserDialog.open(getParentFragmentManager(), shown, null, viewModel.shownTitle());
        });
    }

    private void render() {
        if (bind == null) return;
        AskStatus status = viewModel.getStatus().getValue();
        boolean offline = NetworkUtil.isOffline();
        List<Child> shown = viewModel.shownSongs();

        bind.askCounter.setText(getString(R.string.ask_counter, text().length(), SonicRepository.PROMPT_MAX));
        bind.askMake.setEnabled(canMake());

        // A call under way keeps its row offline too: it then fails, and says so
        bind.askMaking.setVisibility(status == AskStatus.ASKING ? View.VISIBLE : View.GONE);
        bind.askUnavailable.setVisibility((offline && status != AskStatus.ASKING) || status == AskStatus.UNAVAILABLE ? View.VISIBLE : View.GONE);
        bind.askRetry.setVisibility(offline ? View.GONE : View.VISIBLE);
        bind.askNone.setVisibility(!offline && status == AskStatus.NO_RESULTS ? View.VISIBLE : View.GONE);
        bind.askResults.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        bind.askResultsTitle.setText(viewModel.shownTitle());
        bind.askResultsCount.setText(getResources().getQuantityString(R.plurals.search_count_songs, shown.size(), shown.size()));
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
