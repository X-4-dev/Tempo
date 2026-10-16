package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.model.Server;
import com.cappielloantonio.tempo.repository.ServerRepository;

import java.util.List;

public class LoginViewModel extends AndroidViewModel {
    private final ServerRepository serverRepository;

    private Server toEdit = null;

    public LoginViewModel(@NonNull Application application) {
        super(application);

        serverRepository = new ServerRepository();
    }

    public LiveData<List<Server>> getServerList() {
        return serverRepository.getLiveServer();
    }

    public void addServer(Server server) {
        // An edited server keeps its id: at a new address it may be another Navidrome, so its local
        // library goes (plan deviation 19). A new local address, name, user or password keeps it.
        if (toEdit != null && toEdit.getServerId().equals(server.getServerId())
                && !LocalLibrary.sameAddress(toEdit.getAddress(), server.getAddress())) {
            LocalLibrary.get().deleteServer(server.getServerId());
        }
        serverRepository.insert(server);
    }

    public void deleteServer(Server server) {
        Server deleted = server != null ? server : toEdit;
        if (deleted == null) return;
        serverRepository.delete(deleted);
        LocalLibrary.get().deleteServer(deleted.getServerId());
    }

    public void setServerToEdit(Server server) {
        toEdit = server;
    }

    public Server getServerToEdit() {
        return toEdit;
    }
}
