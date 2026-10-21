package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.cappielloantonio.tempo.model.GeneratorRow;
import com.cappielloantonio.tempo.model.QueueInfo;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.smartplaylist.BuilderState;
import com.cappielloantonio.tempo.smartplaylist.Card;
import com.cappielloantonio.tempo.smartplaylist.GeneratorBuilderState;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRefresh;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRulesKt;
import com.cappielloantonio.tempo.smartplaylist.GeneratorRunner;
import com.cappielloantonio.tempo.smartplaylist.GeneratorStore;
import com.cappielloantonio.tempo.smartplaylist.Match;
import com.cappielloantonio.tempo.smartplaylist.Order;
import com.cappielloantonio.tempo.smartplaylist.RulesForm;
import com.cappielloantonio.tempo.smartplaylist.RulesReader;
import com.cappielloantonio.tempo.smartplaylist.RulesReadout;
import com.cappielloantonio.tempo.smartplaylist.SmartAccess;
import com.cappielloantonio.tempo.smartplaylist.SmartFields;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * The builder (spec §10.4–10.6): a generator made or edited on the device, or a Navidrome smart
 * playlist shown read-only. Kept across rotation; the edits live in {@link GeneratorBuilderState}.
 */
public class SmartPlaylistBuilderViewModel extends AndroidViewModel {
    private final MutableLiveData<Long> changes = new MutableLiveData<>(0L);
    private final MutableLiveData<Boolean> loadFailed = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> done = new MutableLiveData<>(false);
    private final Executor main = new Handler(Looper.getMainLooper())::post;

    @Nullable
    private GeneratorBuilderState generatorState;
    // The generator's queue when the builder opened: a rules change to the playing queue asks first
    @Nullable
    private String generatorQueueId;
    @Nullable
    private BuilderState serverState;
    @Nullable
    private RulesReadout readout;
    private boolean started;
    private boolean saving;

    public SmartPlaylistBuilderViewModel(@NonNull Application application) {
        super(application);
    }

    /** Reads what to show, once per view model: a generator, a Navidrome smart playlist, or neither (a new generator). */
    public void load(@Nullable Long generatorId, @Nullable String smartPlaylistId) {
        if (started) return;
        started = true;
        if (smartPlaylistId != null) {
            SmartPlaylistRepository.get().fetch(smartPlaylistId, row -> {
                if (row == null) {
                    loadFailed.setValue(true);
                    return;
                }
                readout = RulesReader.read(row.getRules());
                serverState = new BuilderState(row, SmartAccess.of(row, Preferences.getUser(), readout), readout);
                changed();
            });
            return;
        }
        if (generatorId == null) {
            generatorState = new GeneratorBuilderState(null, RulesForm.NEW, GeneratorRefresh.START);
            changed();
            return;
        }
        GeneratorStore store = GeneratorStore.get();
        long id = generatorId;
        DatabaseWorker.write(() -> {
            GeneratorRow row = store.get(id);
            QueueInfo queue = row == null ? null : AppDatabase.getInstance().queueListDao().findBySource(QueueSource.Type.GENERATOR.name(), String.valueOf(id));
            main.execute(() -> {
                if (row == null) {
                    loadFailed.setValue(true);
                    return;
                }
                generatorState = new GeneratorBuilderState(row, RulesReader.readGenerator(row.getRules()), GeneratorRefresh.of(row.getRefresh()));
                generatorQueueId = queue != null ? queue.getId() : null;
                changed();
            });
        });
    }

    /** Set again after every change, so the page redraws. */
    public LiveData<Long> getChanges() {
        return changes;
    }

    public LiveData<Boolean> getLoadFailed() {
        return loadFailed;
    }

    /** True once a save has landed: the builder closes (a page re-created by a rotation too). */
    public LiveData<Boolean> getDone() {
        return done;
    }

    /** The generator being made or edited; null for a Navidrome smart playlist or before it is read. */
    @Nullable
    public GeneratorBuilderState getGeneratorState() {
        return generatorState;
    }

    /** The Navidrome smart playlist shown, read-only; null for a generator. */
    @Nullable
    public BuilderState getServerState() {
        return serverState;
    }

    /** A Navidrome smart playlist's rules as read, for the outline of rules the form can't show. */
    @Nullable
    public RulesReadout getReadout() {
        return readout;
    }

    public void setName(String name) {
        if (generatorState == null || generatorState.getName().equals(name)) return;
        generatorState.setName(name);
        changed();
    }

    public void setGeneratorRefresh(GeneratorRefresh refresh) {
        if (generatorState == null || generatorState.getRefresh() == refresh) return;
        generatorState.setRefresh(refresh);
        changed();
    }

    public void setOrder(Order order) {
        RulesForm form = form();
        if (form != null) setForm(new RulesForm(form.getCards(), order, form.getLimit(), form.getRefresh()));
    }

    /** Null is "No limit"; a typed number stops at 5,000 (spec §10.4). */
    public void setLimit(@Nullable Integer limit) {
        RulesForm form = form();
        Integer capped = limit == null ? null : Math.min(limit, GeneratorRulesKt.MAX_LIMIT);
        if (form != null) setForm(new RulesForm(form.getCards(), form.getOrder(), capped, form.getRefresh()));
    }

    /** A new card: Genre is any of, empty. */
    public void addCard() {
        addCard(new Card(SmartFields.byKey("genre"), Match.IS_ANY_OF, null));
    }

    public void addCard(Card card) {
        RulesForm form = form();
        if (form == null) return;
        List<Card> cards = new ArrayList<>(form.getCards());
        cards.add(card);
        setCards(form, cards);
    }

    public void updateCard(int position, Card card) {
        RulesForm form = form();
        if (form == null || position < 0 || position >= form.getCards().size()) return;
        List<Card> cards = new ArrayList<>(form.getCards());
        cards.set(position, card);
        setCards(form, cards);
    }

    public void removeCard(int position) {
        RulesForm form = form();
        if (form == null || position < 0 || position >= form.getCards().size()) return;
        List<Card> cards = new ArrayList<>(form.getCards());
        cards.remove(position);
        setCards(form, cards);
    }

    /** Whether a save replaces the playing queue, which asks first (§11.4): the rules changed and its queue is current. */
    public boolean saveReplacesThePlayingQueue() {
        GeneratorBuilderState state = generatorState;
        return state != null && state.getGenerator() != null && state.rulesChanged()
                && generatorQueueId != null && generatorQueueId.equals(Preferences.getCurrentQueueId());
    }

    /**
     * Stores the generator. A new one is generated and started; changed rules regenerate its queue
     * ({@code confirmed}: the user answered Replace for the playing queue); a new name or refresh is
     * only stored, a new name renaming its queue too. Then the builder closes ({@link #getDone}).
     */
    public void save(boolean confirmed) {
        GeneratorBuilderState state = generatorState;
        if (state == null || saving || !state.canSave()) return;
        saving = true;
        GeneratorStore store = GeneratorStore.get();
        GeneratorRunner runner = GeneratorRunner.get();
        String name = state.getName().trim();
        String rules = state.rulesJson();
        GeneratorRefresh refresh = state.getRefresh();
        GeneratorRow generator = state.getGenerator();

        if (generator == null) {
            DatabaseWorker.write(() -> {
                long id = store.create(name, rules, refresh);
                if (id != 0) runner.later(r -> r.run(id, GeneratorRunner.Trigger.SAVED_NEW, false));
                main.execute(() -> done.setValue(true));
            });
            return;
        }

        long id = generator.getId();
        boolean regenerate = state.rulesChanged();
        GeneratorRow updated = generator.copy(id, generator.getServerId(), generator.getUser(), name, rules, refresh.name(),
                generator.getGeneratedAt(), generator.getWaiting());
        DatabaseWorker.write(() -> {
            store.update(updated);
            if (regenerate) runner.later(r -> r.run(id, GeneratorRunner.Trigger.SAVED_EDIT, confirmed));
            main.execute(() -> done.setValue(true));
        });
        if (!name.equals(generator.getName())) {
            QueueSource source = new QueueSource(QueueSource.Type.GENERATOR, String.valueOf(id), name);
            MediaManager.runInBackground(() -> MediaManager.getQueueManager().renameFromSource(source));
        }
    }

    @Nullable
    private RulesForm form() {
        return generatorState != null ? generatorState.getForm() : null;
    }

    private void setCards(RulesForm form, List<Card> cards) {
        setForm(new RulesForm(cards, form.getOrder(), form.getLimit(), form.getRefresh()));
    }

    private void setForm(RulesForm form) {
        if (generatorState == null) return;
        generatorState.setForm(form);
        changed();
    }

    private void changed() {
        Long now = changes.getValue();
        changes.setValue(now == null ? 1L : now + 1);
    }
}
