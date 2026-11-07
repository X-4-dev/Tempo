package com.cappielloantonio.tempo.ui.fragment;

import com.cappielloantonio.tempo.AppContainer;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.ui.adapter.ServerAdapter;
import com.cappielloantonio.tempo.databinding.FragmentLoginBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.interfaces.SystemCallback;
import com.cappielloantonio.tempo.model.Server;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.navidrome.NavidromeLogin;
import com.cappielloantonio.tempo.repository.SystemRepository;
import com.cappielloantonio.tempo.ui.activity.PlayerHost;
import com.cappielloantonio.tempo.ui.dialog.ServerSignupDialog;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.viewmodel.LoginViewModel;

import java.util.Objects;

@UnstableApi
public class LoginFragment extends Fragment implements ClickCallback {
    private static final String TAG = "LoginFragment";

    private FragmentLoginBinding bind;
    private PlayerHost host;
    private LoginViewModel loginViewModel;

    private ServerAdapter serverAdapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        host = PlayerHost.of(this);

        loginViewModel = new ViewModelProvider(requireActivity()).get(LoginViewModel.class);
        bind = FragmentLoginBinding.inflate(inflater, container, false);
        View view = bind.getRoot();

        initAppBar();
        initServerListView();

        // The login the server proved, possibly while an earlier page asked (the screen turned)
        loginViewModel.getLoginDone().observe(getViewLifecycleOwner(), done -> {
            if (!Boolean.TRUE.equals(done)) return;
            loginViewModel.loginHandled();
            host.goFromLogin();
        });

        return view;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        bind = null;
    }

    private void initAppBar() {
        PageChrome.bar(this, bind.toolbar);
        PageChrome.menu(this, R.menu.login_page_menu, this::onMenuItem);

        bind.appBarLayout.addOnOffsetChangedListener((appBarLayout, verticalOffset) -> {
            if (bind == null) return;

            if ((bind.serverInfoSector.getHeight() + verticalOffset) < (2 * ViewCompat.getMinimumHeight(bind.toolbar))) {
                bind.toolbar.setTitle(R.string.login_title);
            } else {
                bind.toolbar.setTitle(R.string.empty_string);
            }
        });
    }

    private void initServerListView() {
        bind.serverListRecyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
        bind.serverListRecyclerView.setHasFixedSize(true);

        serverAdapter = new ServerAdapter(this);
        bind.serverListRecyclerView.setAdapter(serverAdapter);
        loginViewModel.getServerList().observe(getViewLifecycleOwner(), servers -> {
            if (!servers.isEmpty()) {
                if (bind != null) bind.noServerAddedTextView.setVisibility(View.GONE);
                if (bind != null) bind.serverListRecyclerView.setVisibility(View.VISIBLE);
                serverAdapter.setItems(servers);
            } else {
                if (bind != null) bind.noServerAddedTextView.setVisibility(View.VISIBLE);
                if (bind != null) bind.serverListRecyclerView.setVisibility(View.GONE);
            }
        });
    }

    private boolean onMenuItem(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_add) {
            ServerSignupDialog dialog = new ServerSignupDialog();
            dialog.show(requireActivity().getSupportFragmentManager(), null);
            return true;
        }

        return false;
    }

    @Override
    public void onServerClick(Bundle bundle) {
        Server server = bundle.getParcelable("server_object");
        saveServerPreference(server.getServerId(), server.getAddress(), server.getLocalAddress(), server.getUsername(), server.getPassword());
        // Not a login until the server says so: a rotation or a killed app meanwhile stays here
        Preferences.setLoginPending(true);

        checkLogin(server, loginViewModel, requireContext().getApplicationContext());
    }

    /**
     * Asks the server whether the login holds. The answers can come after the screen turned and this
     * page went: static, so they don't keep it alive, with what they need given now; a proven login
     * goes through the activity's view model to the login page shown then.
     */
    private static void checkLogin(Server server, LoginViewModel viewModel, Context app) {
        SystemRepository systemRepository = AppContainer.get().system();
        systemRepository.checkUserCredential(new SystemCallback() {
            @Override
            public void onError(Exception exception) {
                failLogin(app, exception.getMessage());
            }

            @Override
            public void onSuccess(String token, String salt) {
                // Then Navidrome's own API, for the library sync: a refusal there blocks the login too
                NavidromeLogin.signIn(server.getServerId(), server.getUsername(), server.getPassword(), Preferences.getInUseServerAddress(), failure -> {
                    if (failure == null) {
                        // Only a proven login gets a local library file (plan deviation 18)
                        Preferences.setLoginPending(false);
                        LocalLibrary.get().activate(server.getServerId(), server.getUsername());
                        viewModel.loginDone();
                    } else {
                        failLogin(app, failure);
                    }
                });
            }
        });
    }

    private static void failLogin(Context app, String message) {
        Preferences.setLoginPending(false);
        Preferences.switchInUseServerAddress();
        resetServerPreference();
        // Through the application: the answer can come after the page has gone (Back pressed, or
        // the screen turned, while it waited), and the reason still shows
        Toast.makeText(app, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onServerLongClick(Bundle bundle) {
        ServerSignupDialog dialog = new ServerSignupDialog();
        dialog.setArguments(bundle);
        dialog.show(requireActivity().getSupportFragmentManager(), null);
    }

    private void saveServerPreference(String serverId, String server, String localAddress, String user, String password) {
        // Logout leaves the in-use address behind, so a login to another server would talk to the
        // previous one. Written only when the stored address belongs to another server: tapping
        // the same one again has to keep the flip onError made, which is how a second attempt
        // reaches the local address. The server id cannot be the test, because onError clears it.
        String inUseAddress = Preferences.getInUseServerAddress();
        boolean addressIsThisServers = Objects.equals(inUseAddress, server)
                || Objects.equals(inUseAddress, localAddress);

        Preferences.setServerId(serverId);
        Preferences.setServer(server);
        Preferences.setLocalAddress(localAddress);
        if (!addressIsThisServers) Preferences.setInUseServerAddress(server);
        Preferences.setUser(user);
        Preferences.setPassword(password);

        App.getSubsonicClientInstance(true);
    }

    private static void resetServerPreference() {
        Preferences.setServerId(null);
        Preferences.setServer(null);
        Preferences.setUser(null);
        Preferences.setPassword(null);
        Preferences.setToken(null);
        Preferences.setSalt(null);

        App.getSubsonicClientInstance(true);
    }
}
