package com.cappielloantonio.tempo.ui.activity;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.media3.common.util.UnstableApi;
import androidx.navigation.NavController;
import androidx.navigation.NavDestination;
import androidx.navigation.NavOptions;
import androidx.navigation.ui.NavigationUI;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.AppContainer;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.read.LocalStarred;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.ui.fragment.LibraryFragment;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.RatingRegistry;
import com.cappielloantonio.tempo.util.PlaybackSpeed;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.viewmodel.MainViewModel;

import java.util.function.Supplier;

import java.util.Collections;
import java.util.Objects;

import androidx.core.view.OneShotPreDrawListener;

/**
 * The login (code health UI-D, out of MainActivity): where the app opens (the login page, the library
 * setup page until the first Full Scan has finished, or Home), what logging in starts, and what
 * logging out forgets.
 */
@UnstableApi
final class SessionController {
    private final MainActivity activity;
    private final Supplier<MainViewModel> mainViewModel;
    private final PlayerSheetController sheet;
    // Asked again once logged in (goFromLogin)
    private final ServerReachability reachability;
    private boolean librarySetUpWatched = false;

    SessionController(@NonNull MainActivity activity, @NonNull Supplier<MainViewModel> mainViewModel, @NonNull PlayerSheetController sheet,
                      @NonNull ServerReachability reachability) {
        this.activity = activity;
        this.mainViewModel = mainViewModel;
        this.sheet = sheet;
        this.reachability = reachability;
    }

    /** Password login, or token login (a token is only usable with its salt). */
    // Saved details still being checked with the server are no login yet (Preferences.isLoginPending)
    static boolean hasCredentials() {
        if (Preferences.isLoginPending()) return false;
        // The token first: the password is a Keystore call, and this runs on the main thread at every start
        return (Preferences.getToken() != null && Preferences.getSalt() != null) || Preferences.getPassword() != null;
    }

    private NavController nav() {
        return activity.navController;
    }

    /**
     * The bottom navigation follows the pages; until the first Full Scan has finished, Home and
     * Library lead to the library setup page (plan deviation 21); Downloads and the rest work as before.
     */
    void attachNavigation() {
        NavigationUI.setupWithNavController(activity.bind.bottomNavigation, nav());
        activity.bind.bottomNavigation.setOnItemSelectedListener(item -> {
            if (!LocalLibrary.get().isSetUp() && (item.getItemId() == R.id.homeFragment || item.getItemId() == R.id.libraryFragment)) {
                goToLibrarySetup();
                return false;
            }
            return goToTab(item.getItemId());
        });
    }

    /**
     * A tab replaces whatever is above Home, so Back from any tab lands on Home, and from Home leaves
     * the app. NavigationUI pops to the graph's start, the landing page, which has gone by then: it
     * popped nothing, and every tab tap stayed on the back stack.
     */
    private boolean goToTab(int tab) {
        // The page on show stays as it is: the pop below runs first, so single top would rebuild it
        NavDestination shown = nav().getCurrentDestination();
        if (shown != null && shown.getId() == tab) return true;

        // Home isn't there yet on the setup page's stack: Home tapped after the first sync is the
        // root, and any other tab replaces whatever is above the setup page
        boolean homeThere = homeOnTheStack();
        boolean homeBecomesRoot = tab == R.id.homeFragment && !homeThere;
        int root = homeThere ? R.id.homeFragment : R.id.librarySetupFragment;
        nav().navigate(tab, null, new NavOptions.Builder()
                .setLaunchSingleTop(true)
                .setEnterAnim(androidx.navigation.ui.R.animator.nav_default_enter_anim)
                .setExitAnim(androidx.navigation.ui.R.animator.nav_default_exit_anim)
                .setPopEnterAnim(androidx.navigation.ui.R.animator.nav_default_pop_enter_anim)
                .setPopExitAnim(androidx.navigation.ui.R.animator.nav_default_pop_exit_anim)
                .setPopUpTo(homeBecomesRoot ? R.id.nav_graph : root, homeBecomesRoot)
                .build());
        return true;
    }

    private boolean homeOnTheStack() {
        try {
            nav().getBackStackEntry(R.id.homeFragment);
            return true;
        } catch (IllegalArgumentException notThere) {
            return false;
        }
    }

    /** Where the app opens: from the login once there are credentials, else the login page. */
    void start() {
        if (hasCredentials()) {
            goFromLogin();
        } else {
            goToLogin();
        }
    }

    void goFromLogin() {
        mainViewModel.get().isQueueLoaded(queueLoaded -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            sheet.showForQueue(queueLoaded);
        });
        // Star changes made offline, sent once (they were Home's view model's job): init() runs again
        // on every rotation, and a replay still on its way would be sent twice
        mainViewModel.get().replayQueuedFavoritesOnce();
        if (LocalLibrary.get().isSetUp()) {
            goToHome();
        } else if (Boolean.FALSE.equals(LocalLibrary.get().setUp().getValue())) {
            goToLibrarySetup();
        }
        watchLibrarySetUp();
        prefetchLibraryAfterHomeDraws();

        // onCreate/onResume ran before there were credentials, so the server's OpenSubsonic support
        // and extensions (e.g. synced lyrics) were never fetched; without this they only appear
        // after the app is restarted
        reachability.check();
        getOpenSubsonicExtensions();
    }

    /** Logs out: the login, the queues and the view models go, and the login page opens. */
    void quit() {
        resetUserSession();
        MediaManager.reset(activity.getMediaBrowserListenableFuture());
        // The queues belong to the server being left
        MediaManager.forgetAllQueues();
        activity.getViewModelStore().clear();
        activity.viewModelsCleared();
        goToLogin();
    }

    private void goToLogin() {
        sheet.hide();
        sheet.setNavigationVisibility(false);
        sheet.setVisibility(false);

        // From any page ("Server unreachable → Go to login" can come over any of them), and as the
        // only page: nothing of the old login is left to go Back to (v1 review FRAG-1)
        int current = Objects.requireNonNull(nav().getCurrentDestination()).getId();
        if (current == R.id.loginFragment) return;
        nav().navigate(R.id.loginFragment, null, rootOptions());
    }

    private void goToHome() {
        activity.bind.bottomNavigation.setVisibility(View.VISIBLE);
        sheet.publishBottomCover();

        int current = Objects.requireNonNull(nav().getCurrentDestination()).getId();
        if (current == R.id.landingFragment) {
            nav().navigate(R.id.action_landingFragment_to_homeFragment);
        } else if (current == R.id.loginFragment) {
            nav().navigate(R.id.action_loginFragment_to_homeFragment);
        } else if (current == R.id.librarySetupFragment) {
            nav().navigate(R.id.homeFragment, null, rootOptions());
        }
    }

    /** The library setup page (plan deviation 21), as the root: Back leaves the app as from Home. */
    private void goToLibrarySetup() {
        activity.bind.bottomNavigation.setVisibility(View.VISIBLE);
        if (Objects.requireNonNull(nav().getCurrentDestination()).getId() == R.id.librarySetupFragment) return;
        nav().navigate(R.id.librarySetupFragment, null, rootOptions());
    }

    private static NavOptions rootOptions() {
        return new NavOptions.Builder().setPopUpTo(R.id.nav_graph, true).build();
    }

    /**
     * Opens Home once the local library is known to be set up, or the library setup page while its
     * first Full Scan hasn't finished. The state loads just after the library opens; navigating
     * before it would flash the setup page for a synced library. Later changes follow: the first
     * sync finishing opens Home, deleting the local library brings the setup page back.
     */
    private void watchLibrarySetUp() {
        if (librarySetUpWatched) return;
        librarySetUpWatched = true;
        LocalLibrary.get().setUp().observe(activity, setUp -> {
            if (setUp == null || !hasCredentials() || nav().getCurrentDestination() == null) return;
            int current = nav().getCurrentDestination().getId();
            if (setUp) {
                if (current == R.id.landingFragment || current == R.id.loginFragment || current == R.id.librarySetupFragment) goToHome();
            } else {
                goToLibrarySetup();
            }
        });
    }

    /**
     * Loads the Library page's samples, then its music folders' indexes, so their first visit doesn't
     * wait on the network. Sent once Home has drawn, in the background lane: behind Home's own
     * requests and covers, however long those take (it used to wait a fixed 3 s).
     */
    private void prefetchLibraryAfterHomeDraws() {
        View root = activity.bind.getRoot();
        OneShotPreDrawListener.add(root, () -> root.post(() -> {
            // Not while the first sync runs: the samples would read an empty library and be kept
            if (!activity.isDestroyed() && hasCredentials() && LocalLibrary.get().isSetUp()) LibraryFragment.prefetch(activity);
        }));
    }

    private void getOpenSubsonicExtensions() {
        if (hasCredentials()) {
            mainViewModel.get().getOpenSubsonicExtensions().observe(activity, openSubsonicExtensions -> {
                if (openSubsonicExtensions != null) {
                    Preferences.setOpenSubsonicExtensions(openSubsonicExtensions);
                }
            });
        }
    }

    private void resetUserSession() {
        FavoriteRegistry.clear();
        RatingRegistry.clear();
        // Offline star changes wait for the login that made them; only rows with none are dropped (DATA-1)
        AppContainer.get().favorites().forgetUnowned();

        // The local library closes but stays on disk for the next login; the native token goes with the login
        LocalLibrary.get().close();
        LocalStarred.clear();
        String serverId = Preferences.getServerId();
        String user = Preferences.getUser();
        if (serverId != null && user != null) Preferences.clearNativeToken(serverId, user);

        Preferences.setServerId(null);
        Preferences.setSalt(null);
        Preferences.setToken(null);
        Preferences.setPassword(null);
        Preferences.setServer(null);
        Preferences.setLocalAddress(null);
        Preferences.setUser(null);
        Preferences.setServerVersion(null);

        // TODO Enter all settings to be reset
        Preferences.setOpenSubsonic(false);
        Preferences.setOpenSubsonicExtensions(Collections.emptyList());
        Preferences.setPlaybackSpeed(PlaybackSpeed.DEFAULT_SPEED);
        Preferences.setDataSavingMode(false);
        Preferences.setStarredSyncEnabled(false);
        Preferences.setStarredAlbumsSyncEnabled(false);
        Preferences.setStarredArtistsSyncEnabled(false);

        // Signed out: the shared client loses the credentials, requests still on their way are
        // cancelled, and what belonged to the account is cleared (AccountScope, NET-3)
        App.refreshSubsonicClient();
    }
}
