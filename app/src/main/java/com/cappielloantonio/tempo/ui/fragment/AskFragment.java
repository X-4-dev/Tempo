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
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentAskBinding;
import com.cappielloantonio.tempo.databinding.ItemAskResultsHeadBinding;
import com.cappielloantonio.tempo.databinding.ItemAskTopBinding;
import com.cappielloantonio.tempo.helper.recyclerview.PanelDecoration;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.sonic.SonicRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;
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
 *
 * The page is one list (device check 2026-11-12): its top (the box, Make queue, a status row), then
 * the results heading and the songs on one panel. So a short screen scrolls the whole page, and the
 * songs (up to 200) are built a screenful at a time.
 */
@UnstableApi
public class AskFragment extends Fragment implements ClickCallback {
    // The box's text across a rotation and a process death: a list doesn't save its rows' state
    private static final String KEY_TEXT = "ask_text";

    // And while the page is on the back stack (an album, then Back): the fragment stays, its view goes
    @Nullable
    private String keptText;

    private FragmentAskBinding bind;
    private ItemAskTopBinding top;
    private ItemAskResultsHeadBinding head;
    private OneRow headRow;
    private AskViewModel viewModel;
    private PlayerHost host;
    private SongHorizontalAdapter songs;
    private ListenableFuture<MediaBrowser> browser;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        host = PlayerHost.of(this);
        bind = FragmentAskBinding.inflate(inflater, container, false);
        // Before its rows are made: they take the list's layout params, which need its layout manager
        bind.askList.setLayoutManager(new LinearLayoutManager(requireContext()));
        top = ItemAskTopBinding.inflate(inflater, bind.askList, false);
        head = ItemAskResultsHeadBinding.inflate(inflater, bind.askList, false);
        viewModel = new ViewModelProvider(this).get(AskViewModel.class);

        PageChrome.upBar(this, bind.toolbar);
        PageChrome.title(this, bind.toolbar, R.string.ask_title);

        initInput(savedInstanceState);
        top.askMake.setOnClickListener(v -> make());
        top.askCancel.setOnClickListener(v -> viewModel.cancel());
        top.askRetry.setOnClickListener(v -> viewModel.retry());
        initList();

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
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        String text = top != null ? text() : keptText;
        if (text != null) outState.putString(KEY_TEXT, text);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        keptText = text();
        bind = null;
        top = null;
        head = null;
        headRow = null;
    }

    // Wraps over up to six lines with a Done key (a multi-line box would show Enter instead): the
    // raw input type keeps the soft keyboard's action while the box still wraps (board 5)
    private void initInput(@Nullable Bundle saved) {
        top.askInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(SonicRepository.PROMPT_MAX)});
        top.askInput.setRawInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        top.askInput.setHorizontallyScrolling(false);
        top.askInput.setMaxLines(6);
        String text = keptText != null ? keptText : saved != null ? saved.getString(KEY_TEXT) : null;
        if (text != null) top.askInput.setText(text);
        top.askInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            make();
            return true;
        });
        top.askInput.addTextChangedListener(new TextWatcher() {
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

    private void initList() {
        songs = new SongHorizontalAdapter(this, true, false, null);
        headRow = new OneRow(head.getRoot());
        ConcatAdapter page = new ConcatAdapter(new OneRow(top.getRoot()), headRow, songs);
        bind.askList.setAdapter(page);
        // The heading and the songs on one panel; the top's own panels are its views' (board 7)
        bind.askList.addItemDecoration(new PanelDecoration(requireContext(),
                getResources().getDimensionPixelSize(R.dimen.spacing_lg), getResources().getDimensionPixelSize(R.dimen.spacing_lg),
                getResources().getDimensionPixelSize(R.dimen.spacing_md)) {
            @Override
            protected int[] panels(@NonNull RecyclerView parent) {
                int[] panels = new int[page.getItemCount()];
                for (int i = 0; i < panels.length; i++) panels[i] = i == 0 ? -1 : 0;
                return panels;
            }
        });

        head.askResultsPlay.setOnClickListener(v -> viewModel.playAll(() -> browser, false, host::showMiniPlayer));
        head.askResultsShuffle.setOnClickListener(v -> viewModel.playAll(() -> browser, true, host::showMiniPlayer));
        head.askResultsSave.setOnClickListener(v -> {
            List<Child> shown = viewModel.shownSongs();
            // The name is the suggested playlist name (board 8)
            if (!shown.isEmpty()) PlaylistChooserDialog.open(getParentFragmentManager(), shown, null, viewModel.shownTitle());
        });
    }

    private String text() {
        return top.askInput.getText() != null ? top.askInput.getText().toString() : "";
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
        if (keyboard != null) keyboard.hideSoftInputFromWindow(top.askInput.getWindowToken(), 0);
        top.askInput.clearFocus();
    }

    private void render() {
        if (bind == null) return;
        AskStatus status = viewModel.getStatus().getValue();
        boolean offline = NetworkUtil.isOffline();
        List<Child> shown = viewModel.shownSongs();

        top.askCounter.setText(getString(R.string.ask_counter, text().length(), SonicRepository.PROMPT_MAX));
        top.askMake.setEnabled(canMake());

        // A call under way keeps its row offline too: it then fails, and says so
        top.askMaking.setVisibility(status == AskStatus.ASKING ? View.VISIBLE : View.GONE);
        top.askUnavailable.setVisibility((offline && status != AskStatus.ASKING) || status == AskStatus.UNAVAILABLE ? View.VISIBLE : View.GONE);
        top.askRetry.setVisibility(offline ? View.GONE : View.VISIBLE);
        top.askNone.setVisibility(!offline && status == AskStatus.NO_RESULTS ? View.VISIBLE : View.GONE);
        head.askResults.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        headRow.show(!shown.isEmpty());
        head.askResultsTitle.setText(viewModel.shownTitle());
        head.askResultsCount.setText(getResources().getQuantityString(R.plurals.search_count_songs, shown.size(), shown.size()));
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

    /** One row of the page's own, always the same view (its state is the page's), shown or not. */
    private static final class OneRow extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final View view;
        private boolean shown = true;

        OneRow(View view) {
            this.view = view;
        }

        void show(boolean show) {
            if (show == shown) return;
            shown = show;
            if (show) notifyItemInserted(0);
            else notifyItemRemoved(0);
        }

        @Override
        public int getItemCount() {
            return shown ? 1 : 0;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            // A row taken off the list and put back keeps its view: let go of the old parent first
            if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
            return new RecyclerView.ViewHolder(view) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        }
    }
}
