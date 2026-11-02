package com.cappielloantonio.tempo.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.splashscreen.SplashScreen;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.NavOptions;
import androidx.navigation.ui.NavigationUI;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.library.LocalLibrary;
import com.cappielloantonio.tempo.library.read.LocalStarred;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.repository.SystemRepository;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.broadcast.receiver.ConnectivityStatusBroadcastReceiver;
import com.cappielloantonio.tempo.databinding.ActivityMainBinding;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.ui.activity.base.BaseActivity;
import com.cappielloantonio.tempo.ui.dialog.ConnectionAlertDialog;
import com.cappielloantonio.tempo.ui.dialog.ServerUnreachableDialog;
import com.cappielloantonio.tempo.ui.fragment.LibraryFragment;
import com.cappielloantonio.tempo.ui.fragment.PlayerBottomSheetFragment;
import com.cappielloantonio.tempo.ui.player.PlayerColors;
import com.cappielloantonio.tempo.ui.player.PlayerTintApplier;
import com.cappielloantonio.tempo.library.StartUpWork;
import com.cappielloantonio.tempo.util.BottomBars;
import com.cappielloantonio.tempo.util.FavoriteRegistry;
import com.cappielloantonio.tempo.util.PlaybackSpeed;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.ServerAddressCheck;
import com.cappielloantonio.tempo.util.ShareLinks;
import com.cappielloantonio.tempo.viewmodel.MainViewModel;
import com.cappielloantonio.tempo.viewmodel.PlayerTintViewModel;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.color.MaterialColors;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.Collections;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

@UnstableApi
public class MainActivity extends BaseActivity {
    private static final String TAG = "MainActivityLogs";

    public ActivityMainBinding bind;
    private MainViewModel mainViewModel;

    private FragmentManager fragmentManager;
    private NavHostFragment navHostFragment;
    private BottomNavigationView bottomNavigationView;
    private boolean librarySetUpWatched = false;
    public NavController navController;
    private BottomSheetBehavior bottomSheetBehavior;
    // Whether the mini-player is up (collapsed or open), for publishBottomCover
    private boolean playerShown;
    private Drawable windowBackground;
    private PlayerTintViewModel playerTintViewModel;

    ConnectivityStatusBroadcastReceiver connectivityStatusBroadcastReceiver;

    private final Handler addressCheckHandler = new Handler(Looper.getMainLooper());
    private final ServerAddressCheck serverAddressCheck = new ServerAddressCheck(addressCheckHandler::postDelayed);
    private boolean addressCheckInFlight;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);

        super.onCreate(savedInstanceState);

        bind = ActivityMainBinding.inflate(getLayoutInflater());
        View view = bind.getRoot();
        setContentView(view);
        // The theme's, given back when the player closes (the player tints the window, see updateSystemBars)
        windowBackground = getWindow().getDecorView().getBackground();

        mainViewModel = new ViewModelProvider(this).get(MainViewModel.class);
        // Every page ends just above the bottom navigation and the mini-player (publishBottomCover)
        BottomBars.install(this, mainViewModel.getBottomCover());
        observeShareLinks();

        // A new song's colours reach the bars too while the player is open
        playerTintViewModel = new ViewModelProvider(this).get(PlayerTintViewModel.class);
        playerTintViewModel.getColors().observe(this, colors -> {
            if (bottomSheetBehavior != null && bottomSheetBehavior.getState() == BottomSheetBehavior.STATE_EXPANDED) updateSystemBars(true);
        });

        connectivityStatusBroadcastReceiver = new ConnectivityStatusBroadcastReceiver(this);
        connectivityStatusReceiverManager(true);

        // init() fetches the OpenSubsonic extensions (goFromLogin) when there are credentials;
        // asking here as well sent the request twice on every start
        init();
        checkConnectionType();
        // After the first frame, once nothing loads: the listening check, then the generators whose refresh
        // is due (StartUpWork). Not again when the activity is re-created.
        if (savedInstanceState == null) getWindow().getDecorView().post(() -> StartUpWork.get().afterStartUp());
        // Not again when re-created: the link would play once more on every rotation
        // nor when reopened from Recents, which hands back the intent that started the task
        if (savedInstanceState == null
                && (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) {
            openShareLink(getIntent());
        }
    }

    // A share link while Tempo runs (singleTask brings this activity back instead of starting another)
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openShareLink(intent);
    }

    // A share link (ShareLinks), opened or sent to Tempo from the Share menu, plays the share's songs
    private void openShareLink(Intent intent) {
        if (intent == null) return;
        String id;
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            id = ShareLinks.shareId(intent.getData().getPath());
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            id = ShareLinks.shareIdInText(intent.getStringExtra(Intent.EXTRA_TEXT));
            if (id == null) {
                Toast.makeText(this, R.string.share_link_not_a_share, Toast.LENGTH_SHORT).show();
                return;
            }
        } else {
            return;
        }
        if (id == null) return;

        if (!hasCredentials()) {
            Toast.makeText(this, R.string.share_link_login, Toast.LENGTH_SHORT).show();
            return;
        }

        mainViewModel.openShareLink(id);
    }

    // The share link's answer, in the activity on display when it comes (a rotation while it loads
    // re-creates the activity), and only once started: the media browser is released while stopped.
    // Not when it waited long for that (MainViewModel.isStale)
    private void observeShareLinks() {
        mainViewModel.getShareLinkAnswer().observe(this, answer -> {
            if (answer == null) return;
            mainViewModel.shareLinkHandled();
            if (mainViewModel.isStale(answer)) return;
            if (answer.share == null) {
                Toast.makeText(this, R.string.share_link_not_found, Toast.LENGTH_SHORT).show();
                return;
            }
            // The answer's songs as they are: never sent back to a loader
            startShareQueue(answer.share);
        });
    }

    /** Plays a share from the Shares section (getShares) from its first song, as its own queue. */
    public void playShare(@NonNull Share share) {
        if (share.getEntries() == null) return;
        // getShares lists an album share's albums, not their songs, and an album's id can't be
        // streamed: their songs come from the server, then play as a share link's answer does
        if (share.getEntries().stream().anyMatch(Child::isDir)) {
            mainViewModel.openShare(share);
            return;
        }
        startShareQueue(share);
    }

    private void startShareQueue(@NonNull Share share) {
        if (share.getEntries() == null || share.getEntries().isEmpty()) return;
        String name = share.getDescription() != null && !share.getDescription().trim().isEmpty()
                ? share.getDescription()
                : getString(R.string.home_title_shares);
        MediaManager.startQueue(getMediaBrowserListenableFuture(), share.getEntries(), 0,
                new QueueSource(QueueSource.Type.SHARE, share.getId(), name));
        setBottomSheetInPeek(true);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Before initService, so the queue restore can wait for the address check this starts.
        // onResume's ping then finds it outstanding and sends nothing.
        pingServer();
        initService();
    }

    @Override
    protected void onResume() {
        super.onResume();
        pingServer();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        addressCheckHandler.removeCallbacksAndMessages(null);
        connectivityStatusReceiverManager(false);
        bind = null;
    }

    @Override
    public void onBackPressed() {
        if (bottomSheetBehavior.getState() == BottomSheetBehavior.STATE_EXPANDED)
            collapseBottomSheetDelayed();
        else
            super.onBackPressed();
    }

    public void init() {
        fragmentManager = getSupportFragmentManager();

        initBottomSheet();
        initNavigation();

        if (hasCredentials()) {
            goFromLogin();
        } else {
            goToLogin();
        }
    }

    // Password login, or token login (a token is only usable with its salt)
    private static boolean hasCredentials() {
        return Preferences.getPassword() != null || (Preferences.getToken() != null && Preferences.getSalt() != null);
    }

    // BOTTOM SHEET/NAVIGATION
    private void initBottomSheet() {
        bottomSheetBehavior = BottomSheetBehavior.from(findViewById(R.id.player_bottom_sheet));
        bottomSheetBehavior.addBottomSheetCallback(bottomSheetCallback);
        // After a rotation the player comes back with the activity, on the page it was on: a new
        // one in its place opened on the cover again
        if (fragmentManager.findFragmentByTag("PlayerBottomSheet") == null) {
            fragmentManager.beginTransaction().replace(R.id.player_bottom_sheet, new PlayerBottomSheetFragment(), "PlayerBottomSheet").commit();
        }

        checkBottomSheetAfterStateChanged();
    }

    public void setBottomSheetInPeek(Boolean isVisible) {
        if (isVisible) {
            bottomSheetBehavior.setState(BottomSheetBehavior.STATE_COLLAPSED);
        } else {
            bottomSheetBehavior.setState(BottomSheetBehavior.STATE_HIDDEN);
        }
        playerShown = isVisible;
        publishBottomCover();
    }

    public void setBottomSheetVisibility(boolean visibility) {
        if (visibility) {
            findViewById(R.id.player_bottom_sheet).setVisibility(View.VISIBLE);
        } else {
            findViewById(R.id.player_bottom_sheet).setVisibility(View.GONE);
        }
        publishBottomCover();
    }

    /**
     * Tells the pages how much of the screen's foot is covered: the bottom navigation, or the
     * mini-player's peek (which takes in the navigation) while there is a player, so Home and
     * Library end just above them.
     */
    private void publishBottomCover() {
        int cover = 0;
        if (bottomNavigationView != null && bottomNavigationView.getVisibility() == View.VISIBLE) {
            cover = bottomNavigationView.getLayoutParams().height;
        }
        if (playerShown && findViewById(R.id.player_bottom_sheet).getVisibility() == View.VISIBLE) {
            cover = Math.max(cover, bottomSheetBehavior.getPeekHeight());
        }
        mainViewModel.setBottomCover(cover);
    }

    private void checkBottomSheetAfterStateChanged() {
        final Handler handler = new Handler();
        final Runnable runnable = () -> mainViewModel.isQueueLoaded(queueLoaded -> {
            if (isFinishing() || isDestroyed()) return;
            // After a rotation the sheet comes back open: it stays open, with what opening it does
            // (the bars tinted, the mini-player and the bottom navigation out of the way)
            if (queueLoaded && bottomSheetBehavior.getState() == BottomSheetBehavior.STATE_EXPANDED) {
                bottomSheetCallback.onSlide(findViewById(R.id.player_bottom_sheet), 1f);
                updateSystemBars(true);
                playerShown = true;
                publishBottomCover();
            } else {
                setBottomSheetInPeek(queueLoaded);
            }
        });
        handler.postDelayed(runnable, 100);
    }

    public void collapseBottomSheetDelayed() {
        final Handler handler = new Handler();
        final Runnable runnable = () -> bottomSheetBehavior.setState(BottomSheetBehavior.STATE_COLLAPSED);
        handler.postDelayed(runnable, 100);
    }

    public void expandBottomSheet() {
        bottomSheetBehavior.setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    public void setBottomSheetDraggableState(Boolean isDraggable) {
        bottomSheetBehavior.setDraggable(isDraggable);
    }

    private final BottomSheetBehavior.BottomSheetCallback bottomSheetCallback =
            new BottomSheetBehavior.BottomSheetCallback() {
                int navigationHeight;

                @Override
                public void onStateChanged(@NonNull View view, int state) {
                    PlayerBottomSheetFragment playerBottomSheetFragment = (PlayerBottomSheetFragment) getSupportFragmentManager().findFragmentByTag("PlayerBottomSheet");

                    switch (state) {
                        case BottomSheetBehavior.STATE_HIDDEN:
                            updateSystemBars(false);
                            resetMusicSession();
                            playerShown = false;
                            publishBottomCover();
                            break;
                        case BottomSheetBehavior.STATE_COLLAPSED:
                            updateSystemBars(false);
                            if (playerBottomSheetFragment != null)
                                playerBottomSheetFragment.goBackToFirstPage();
                            playerShown = true;
                            publishBottomCover();
                            break;
                        case BottomSheetBehavior.STATE_EXPANDED:
                            updateSystemBars(true);
                            break;
                        case BottomSheetBehavior.STATE_SETTLING:
                        case BottomSheetBehavior.STATE_DRAGGING:
                        case BottomSheetBehavior.STATE_HALF_EXPANDED:
                            break;
                    }
                }

                @Override
                public void onSlide(@NonNull View view, float slideOffset) {
                    animateBottomSheet(slideOffset);
                    animateBottomNavigation(slideOffset, navigationHeight);
                }
            };

    /**
     * The status and navigation bars take the player's colours while it is open, and the app's
     * surface again once it is collapsed (UI refresh §4).
     */
    private void updateSystemBars(boolean playerOpen) {
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        PlayerColors colors = playerTintViewModel != null ? playerTintViewModel.getColors().getValue() : null;
        if (playerOpen && colors != null) {
            PlayerTintApplier.systemBars(getWindow(), colors, dark);
            return;
        }

        int surface = MaterialColors.getColor(bind.getRoot(), com.google.android.material.R.attr.colorSurface);
        getWindow().setBackgroundDrawable(windowBackground);
        getWindow().setStatusBarColor(surface);
        getWindow().setNavigationBarColor(surface);
        WindowInsetsControllerCompat bars = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!dark);
        bars.setAppearanceLightNavigationBars(!dark);
    }

    private void animateBottomSheet(float slideOffset) {
        PlayerBottomSheetFragment playerBottomSheetFragment = (PlayerBottomSheetFragment) getSupportFragmentManager().findFragmentByTag("PlayerBottomSheet");
        if (playerBottomSheetFragment != null) {
            float condensedSlideOffset = Math.max(0.0f, Math.min(0.2f, slideOffset - 0.2f)) / 0.2f;
            playerBottomSheetFragment.getPlayerHeader().setAlpha(1 - condensedSlideOffset);
            playerBottomSheetFragment.getPlayerHeader().setVisibility(condensedSlideOffset > 0.99 ? View.GONE : View.VISIBLE);
        }
    }

    private void animateBottomNavigation(float slideOffset, int navigationHeight) {
        if (slideOffset < 0) return;

        if (navigationHeight == 0) {
            navigationHeight = bind.bottomNavigation.getHeight();
        }

        float slideY = navigationHeight - navigationHeight * (1 - slideOffset);

        bind.bottomNavigation.setTranslationY(slideY);
    }

    private void initNavigation() {
        bottomNavigationView = findViewById(R.id.bottom_navigation);
        navHostFragment = (NavHostFragment) fragmentManager.findFragmentById(R.id.nav_host_fragment);
        navController = Objects.requireNonNull(navHostFragment).getNavController();

        /*
         * In questo modo intercetto il cambio schermata tramite navbar e se il bottom sheet è aperto,
         * lo chiudo
         */
        navController.addOnDestinationChangedListener((controller, destination, arguments) -> {
            if (bottomSheetBehavior.getState() == BottomSheetBehavior.STATE_EXPANDED && (
                    destination.getId() == R.id.homeFragment ||
                            destination.getId() == R.id.libraryFragment ||
                            destination.getId() == R.id.downloadFragment ||
                            destination.getId() == R.id.albumCatalogueFragment ||
                            destination.getId() == R.id.artistCatalogueFragment ||
                            destination.getId() == R.id.genreCatalogueFragment ||
                            destination.getId() == R.id.playlistCatalogueFragment)
            ) {
                bottomSheetBehavior.setState(BottomSheetBehavior.STATE_COLLAPSED);
            }
        });

        NavigationUI.setupWithNavController(bottomNavigationView, navController);
        // Until the first Full Scan has finished, Home and Library lead to the library setup page (plan
        // deviation 21); Downloads and the rest work as before
        bottomNavigationView.setOnItemSelectedListener(item -> {
            if (!LocalLibrary.get().isSetUp() && (item.getItemId() == R.id.homeFragment || item.getItemId() == R.id.libraryFragment)) {
                goToLibrarySetup();
                return false;
            }
            return NavigationUI.onNavDestinationSelected(item, navController);
        });
    }

    public void setBottomNavigationBarVisibility(boolean visibility) {
        if (visibility) {
            bottomNavigationView.setVisibility(View.VISIBLE);
        } else {
            bottomNavigationView.setVisibility(View.GONE);
        }
        publishBottomCover();
    }

    private void initService() {
        // The restored queue's stream URLs carry the server address, so they are not built from
        // one that is still being tested
        serverAddressCheck.runWhenSettled(
                () -> MediaManager.check(getMediaBrowserListenableFuture()),
                ServerAddressCheck.PROBE_TIMEOUT_MS + 1000);

        getMediaBrowserListenableFuture().addListener(() -> {
            try {
                getMediaBrowserListenableFuture().get().addListener(new Player.Listener() {
                    @Override
                    public void onIsPlayingChanged(boolean isPlaying) {
                        if (isPlaying && bottomSheetBehavior.getState() == BottomSheetBehavior.STATE_HIDDEN) {
                            setBottomSheetInPeek(true);
                        }
                    }
                });
                // If a session is already active on (re)connect — e.g. still playing after the app
                // was swiped away — peek the bar. onIsPlayingChanged won't fire here since playback
                // didn't change state.
                if (getMediaBrowserListenableFuture().get().getCurrentMediaItem() != null
                        && bottomSheetBehavior.getState() == BottomSheetBehavior.STATE_HIDDEN) {
                    setBottomSheetInPeek(true);
                }
            } catch (CancellationException e) {
                // Released (onStop) before it connected: get() threw this unchecked, past the catch below
                Log.d(TAG, "Browser released before connecting");
            } catch (ExecutionException | InterruptedException e) {
                e.printStackTrace();
            }
        }, MoreExecutors.directExecutor());
    }

    private void goToLogin() {
        bottomSheetBehavior.setState(BottomSheetBehavior.STATE_HIDDEN);
        setBottomNavigationBarVisibility(false);
        setBottomSheetVisibility(false);

        if (Objects.requireNonNull(navController.getCurrentDestination()).getId() == R.id.landingFragment) {
            navController.navigate(R.id.action_landingFragment_to_loginFragment);
        } else if (Objects.requireNonNull(navController.getCurrentDestination()).getId() == R.id.settingsFragment) {
            navController.navigate(R.id.action_settingsFragment_to_loginFragment);
        } else if (Objects.requireNonNull(navController.getCurrentDestination()).getId() == R.id.homeFragment) {
            navController.navigate(R.id.action_homeFragment_to_loginFragment);
        }
    }

    /**
     * Loads the Library page's samples, then its music folders' indexes, so their first visit doesn't
     * wait on the network. Sent once Home has drawn, in the background lane: behind Home's own
     * requests and covers, however long those take (it used to wait a fixed 3 s).
     */
    private void prefetchLibraryAfterHomeDraws() {
        View root = bind.getRoot();
        OneShotPreDrawListener.add(root, () -> root.post(() -> {
            // Not while the first sync runs: the samples would read an empty library and be kept
            if (!isDestroyed() && hasCredentials() && LocalLibrary.get().isSetUp()) LibraryFragment.prefetch(this);
        }));
    }

    private void goToHome() {
        bottomNavigationView.setVisibility(View.VISIBLE);
        publishBottomCover();

        int current = Objects.requireNonNull(navController.getCurrentDestination()).getId();
        if (current == R.id.landingFragment) {
            navController.navigate(R.id.action_landingFragment_to_homeFragment);
        } else if (current == R.id.loginFragment) {
            navController.navigate(R.id.action_loginFragment_to_homeFragment);
        } else if (current == R.id.librarySetupFragment) {
            navController.navigate(R.id.homeFragment, null, rootOptions());
        }
    }

    /** The library setup page (plan deviation 21), as the root: Back leaves the app as from Home. */
    private void goToLibrarySetup() {
        bottomNavigationView.setVisibility(View.VISIBLE);
        if (Objects.requireNonNull(navController.getCurrentDestination()).getId() == R.id.librarySetupFragment) return;
        navController.navigate(R.id.librarySetupFragment, null, rootOptions());
    }

    private NavOptions rootOptions() {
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
        LocalLibrary.get().setUp().observe(this, setUp -> {
            if (setUp == null || !hasCredentials() || navController.getCurrentDestination() == null) return;
            int current = navController.getCurrentDestination().getId();
            if (setUp) {
                if (current == R.id.landingFragment || current == R.id.loginFragment || current == R.id.librarySetupFragment) goToHome();
            } else {
                goToLibrarySetup();
            }
        });
    }

    public void goFromLogin() {
        mainViewModel.isQueueLoaded(queueLoaded -> {
            if (isFinishing() || isDestroyed()) return;
            // The answer comes after the activity is drawn: a player opened by then (or reopened by a
            // rotation) stays open
            if (queueLoaded && bottomSheetBehavior.getState() == BottomSheetBehavior.STATE_EXPANDED) return;
            setBottomSheetInPeek(queueLoaded);
        });
        // Star changes made offline, sent once (they were Home's view model's job): init() runs again
        // on every rotation, and a replay still on its way would be sent twice
        mainViewModel.replayQueuedFavoritesOnce();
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
        pingServer();
        getOpenSubsonicExtensions();
    }

    public void quit() {
        resetUserSession();
        resetMusicSession();
        // The queues belong to the server being left
        MediaManager.forgetAllQueues();
        resetViewModel();
        goToLogin();
    }

    private void resetUserSession() {
        FavoriteRegistry.clear();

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

    private void resetMusicSession() {
        MediaManager.reset(getMediaBrowserListenableFuture());
    }

    private void hideMusicSession() {
        MediaManager.hide(getMediaBrowserListenableFuture());
    }

    private void resetViewModel() {
        this.getViewModelStore().clear();
    }

    // CONNECTION
    private void connectivityStatusReceiverManager(boolean isActive) {
        if (isActive) {
            IntentFilter filter = new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION);
            registerReceiver(connectivityStatusBroadcastReceiver, filter);
        } else {
            unregisterReceiver(connectivityStatusBroadcastReceiver);
        }
    }

    private void pingServer() {
        String localAddress = Preferences.getLocalAddress();
        boolean localConfigured = localAddress != null && !localAddress.isEmpty();

        ServerAddressCheck.Action action = ServerAddressCheck.decide(
                hasCredentials(),
                addressCheckInFlight,
                localConfigured,
                localConfigured && Preferences.isInUseServerAddressLocal(),
                Preferences.isServerSwitchable());

        switch (action) {
            case PROBE_LOCAL:
                probeLocalAddress();
                break;
            case PING_IN_USE:
                pingInUseAddress();
                break;
            default:
                break;
        }
    }

    // The local address is tested through its own client and becomes the one in use only once it
    // answers. Switching onto it first to find out sent every request to an address with no route
    // while away from home, and a queue restored meanwhile was built with dead stream URLs.
    private void probeLocalAddress() {
        addressCheckInFlight = true;
        serverAddressCheck.begin();

        mainViewModel.probeLocalAddress(response -> {
            addressCheckInFlight = false;
            // Stamped on the answer, not when sent: the window outlives the activity and a probe
            // does not, so stamping at send could leave a recreated activity unable to probe
            Preferences.setServerSwitchableTimer();

            if (response != null) {
                if (refuseIfNotNavidrome(response)) return;
                if (!Preferences.isInUseServerAddressLocal()) {
                    Preferences.switchInUseServerAddress();
                    App.refreshSubsonicClient();
                }
                Preferences.setOpenSubsonic(response.getOpenSubsonic() != null && response.getOpenSubsonic());
                serverAddressCheck.settle();
            } else {
                if (Preferences.isInUseServerAddressLocal()) {
                    Preferences.switchInUseServerAddress();
                    App.refreshSubsonicClient();
                }
                serverAddressCheck.settle();
                // The local address is out of reach; ask the public one itself
                pingInUseAddress();
            }
        });
    }

    private void pingInUseAddress() {
        addressCheckInFlight = true;

        mainViewModel.ping().observe(this, subsonicResponse -> {
            addressCheckInFlight = false;

            if (subsonicResponse == null) {
                if (Preferences.showServerUnreachableDialog()) {
                    ServerUnreachableDialog dialog = new ServerUnreachableDialog();
                    dialog.show(getSupportFragmentManager(), null);
                }
            } else {
                if (refuseIfNotNavidrome(subsonicResponse)) return;
                Preferences.setOpenSubsonic(subsonicResponse.getOpenSubsonic() != null && subsonicResponse.getOpenSubsonic());
            }
        });
    }

    /**
     * Tempo works with Navidrome only: a saved server that turns out to be something else says so
     * and logs out (plan deviation 14). Otherwise keeps the server's version.
     */
    private boolean refuseIfNotNavidrome(SubsonicResponse response) {
        String refusal = SystemRepository.notNavidromeMessage(this, response);
        if (refusal == null) {
            Preferences.setServerVersion(response.getServerVersion());
            return false;
        }
        Toast.makeText(getApplicationContext(), refusal, Toast.LENGTH_LONG).show();
        quit();
        return true;
    }

    private void getOpenSubsonicExtensions() {
        if (hasCredentials()) {
            mainViewModel.getOpenSubsonicExtensions().observe(this, openSubsonicExtensions -> {
                if (openSubsonicExtensions != null) {
                    Preferences.setOpenSubsonicExtensions(openSubsonicExtensions);
                }
            });
        }
    }

    private void checkConnectionType() {
        if (Preferences.isWifiOnly()) {
            ConnectivityManager connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo networkInfo = connectivityManager.getActiveNetworkInfo();

            if (networkInfo != null && networkInfo.getType() != ConnectivityManager.TYPE_WIFI) {
                ConnectionAlertDialog dialog = new ConnectionAlertDialog();
                dialog.show(getSupportFragmentManager(), null);
            }
        }
    }
}