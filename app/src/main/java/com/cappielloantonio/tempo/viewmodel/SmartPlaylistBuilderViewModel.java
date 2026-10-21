package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.smartplaylist.Access;
import com.cappielloantonio.tempo.smartplaylist.BuilderState;
import com.cappielloantonio.tempo.smartplaylist.Card;
import com.cappielloantonio.tempo.smartplaylist.Match;
import com.cappielloantonio.tempo.smartplaylist.Order;
import com.cappielloantonio.tempo.smartplaylist.PlaylistChanges;
import com.cappielloantonio.tempo.smartplaylist.Refresh;
import com.cappielloantonio.tempo.smartplaylist.RulesForm;
import com.cappielloantonio.tempo.smartplaylist.RulesReader;
import com.cappielloantonio.tempo.smartplaylist.RulesReadout;
import com.cappielloantonio.tempo.smartplaylist.SmartAccess;
import com.cappielloantonio.tempo.smartplaylist.SmartFields;
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository;
import com.cappielloantonio.tempo.smartplaylist.WriteResult;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The smart playlist builder (smart playlists spec §4): the playlist read from the server, the
 * edits made to it, and the save. Kept across rotation; the rules live in {@link BuilderState}.
 */
public class SmartPlaylistBuilderViewModel extends AndroidViewModel {
    private final MutableLiveData<BuilderState> state = new MutableLiveData<>();
    private final MutableLiveData<Boolean> loadFailed = new MutableLiveData<>(false);
    private final MutableLiveData<WriteResult> saveResult = new MutableLiveData<>(null);
    @Nullable
    private String createdId;
    private RulesReadout readout;
    private boolean started;
    private boolean saving;

    public SmartPlaylistBuilderViewModel(@NonNull Application application) {
        super(application);
    }

    /** Reads the playlist to edit (none: a new one), once per view model. */
    public void load(@Nullable String id) {
        if (started) return;
        started = true;
        if (id == null) {
            state.setValue(new BuilderState(null, Access.EDITABLE, null));
            return;
        }
        SmartPlaylistRepository.get().fetch(id, row -> {
            if (row == null) {
                loadFailed.setValue(true);
                return;
            }
            readout = RulesReader.read(row.getRules());
            state.setValue(new BuilderState(row, SmartAccess.of(row, Preferences.getUser(), readout), readout));
        });
    }

    /** Null until loaded; set again after every change, so the page redraws. */
    public LiveData<BuilderState> getState() {
        return state;
    }

    public LiveData<Boolean> getLoadFailed() {
        return loadFailed;
    }

    /** The playlist's rules as read, for the outline of rules the form can't show; null for a new one. */
    @Nullable
    public RulesReadout getReadout() {
        return readout;
    }

    public void setName(String name) {
        BuilderState current = state.getValue();
        if (current == null || current.getName().equals(name)) return;
        current.setName(name);
        state.setValue(current);
    }

    public void setPublic(boolean isPublic) {
        BuilderState current = state.getValue();
        if (current == null || current.getPublic() == isPublic) return;
        current.setPublic(isPublic);
        state.setValue(current);
    }

    public void setOrder(Order order) {
        RulesForm form = form();
        if (form != null) setForm(new RulesForm(form.getCards(), order, form.getLimit(), form.getRefresh()));
    }

    public void setLimit(@Nullable Integer limit) {
        RulesForm form = form();
        if (form != null) setForm(new RulesForm(form.getCards(), form.getOrder(), limit, form.getRefresh()));
    }

    public void setRefresh(Refresh refresh) {
        RulesForm form = form();
        if (form != null) setForm(new RulesForm(form.getCards(), form.getOrder(), form.getLimit(), refresh));
    }

    /** A new card: Genre is any of, empty (spec §4, my call). */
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

    /**
     * How the last save ended, until the page has acted on it ({@link #saveHandled}). Kept here, not
     * handed to the page that asked, so an answer that comes after a rotation reaches the new page.
     */
    public LiveData<WriteResult> getSaveResult() {
        return saveResult;
    }

    public void saveHandled() {
        saveResult.setValue(null);
    }

    /**
     * Creates or updates the playlist; the answer comes as {@link #getSaveResult}. An edit that
     * changed nothing sends nothing and answers at once; a tap while saving, or after the playlist
     * was created, sends nothing more.
     */
    public void save() {
        BuilderState current = state.getValue();
        if (current == null || saving || !current.canSave()) return;
        if (createdId != null) {
            saveResult.setValue(new WriteResult.Ok(createdId));
            return;
        }
        saving = true;
        Consumer<WriteResult> done = result -> {
            saving = false;
            if (current.getRow() == null && result instanceof WriteResult.Ok) createdId = ((WriteResult.Ok) result).getId();
            saveResult.setValue(result);
        };

        SmartPlaylistRepository repository = SmartPlaylistRepository.get();
        if (current.getRow() == null) {
            repository.create(current.getName().trim(), current.getPublic(), current.rulesToCreate(), done);
            return;
        }
        PlaylistChanges changes = current.changes();
        if (changes.isEmpty()) {
            done.accept(new WriteResult.Ok(current.getRow().getId()));
        } else {
            repository.update(current.getRow().getId(), changes, done);
        }
    }

    @Nullable
    private RulesForm form() {
        BuilderState current = state.getValue();
        return current != null && current.getAccess() == Access.EDITABLE ? current.getForm() : null;
    }

    private void setCards(RulesForm form, List<Card> cards) {
        setForm(new RulesForm(cards, form.getOrder(), form.getLimit(), form.getRefresh()));
    }

    private void setForm(RulesForm form) {
        BuilderState current = state.getValue();
        if (current == null) return;
        current.setForm(form);
        state.setValue(current);
    }
}
