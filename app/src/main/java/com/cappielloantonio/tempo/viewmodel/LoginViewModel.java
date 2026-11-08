package com.cappielloantonio.tempo.viewmodel;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.AppContainer;
import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.model.Server;
import com.cappielloantonio.tempo.repository.ServerRepository;

import java.util.List;

public class LoginViewModel extends AndroidViewModel {
    private final ServerRepository serverRepository;

    private Server toEdit = null;

    // A proven login, waiting for the login page to go on from it. The check can answer after the
    // screen turned: this view model is the activity's and outlives that, the page that asked doesn't
    private final MutableLiveData<Boolean> loginDone = new MutableLiveData<>(false);

    public LoginViewModel(@NonNull Application application) {
        this(application, AppContainer.get().servers());
    }

    /** With its repositories given (code health VM-1): the app's from {@link AppContainer}, a test's mocks. */
    LoginViewModel(@NonNull Application application, ServerRepository serverRepository) {
        super(application);

        this.serverRepository = serverRepository;
    }

    /** True once a login is proven and until the page shown then has gone on from it. */
    @NonNull
    public LiveData<Boolean> getLoginDone() {
        return loginDone;
    }

    /** The server's check proved the login (any thread). */
    public void loginDone() {
        loginDone.postValue(true);
    }

    /** The login page has gone on from it. */
    public void loginHandled() {
        loginDone.setValue(false);
    }

    @NonNull
    public LiveData<List<Server>> getServerList() {
        return serverRepository.getLiveServer();
    }

    public void addServer(@NonNull Server server) {
        // An edited server keeps its id: at a new address it may be another Navidrome, so its local
        // library goes (plan deviation 19). A new local address, name, user or password keeps it.
        if (toEdit != null && toEdit.getServerId().equals(server.getServerId())
                && !LocalLibrary.sameAddress(toEdit.getAddress(), server.getAddress())) {
            LocalLibrary.get().deleteServer(server.getServerId());
            serverRepository.forgetQueuedStars(server.getServerId());
        }
        serverRepository.insert(server);
    }

    public void deleteServer(@Nullable Server server) {
        Server deleted = server != null ? server : toEdit;
        if (deleted == null) return;
        serverRepository.delete(deleted);
        LocalLibrary.get().deleteServer(deleted.getServerId());
    }

    public void setServerToEdit(Server server) {
        toEdit = server;
    }

    @Nullable
    public Server getServerToEdit() {
        return toEdit;
    }
}
