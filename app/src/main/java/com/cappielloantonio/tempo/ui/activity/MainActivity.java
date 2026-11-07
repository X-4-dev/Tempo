package com.cappielloantonio.tempo.ui.activity;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.splashscreen.SplashScreen;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaBrowser;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ActivityMainBinding;
import com.cappielloantonio.tempo.library.StartUpWork;
import com.cappielloantonio.tempo.service.MediaManager;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.ui.activity.base.BaseActivity;
import com.cappielloantonio.tempo.ui.dialog.ConnectionAlertDialog;
import com.cappielloantonio.tempo.util.BottomBars;
import com.cappielloantonio.tempo.util.NetworkMonitor;
import com.cappielloantonio.tempo.util.ReleaseLists;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.viewmodel.MainViewModel;
import com.cappielloantonio.tempo.viewmodel.PlayerTintViewModel;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

/**
 * The one activity. Its parts are their own classes (code health UI-D): the player's sheet
 * ({@link PlayerSheetController}), the server check ({@link ServerReachability}), share links
 * ({@link ShareLinkHandler}) and the login ({@link SessionController}). The pages reach them through
 * {@link PlayerHost}, which this is.
 */
@UnstableApi
public class MainActivity extends BaseActivity implements PlayerHost {
    private static final String TAG = "MainActivityLogs";

    public ActivityMainBinding bind;
    public NavController navController;

    // The activity's view models, taken again after logging out cleared them (viewModelsCleared)
    private MainViewModel mainViewModel;
    private PlayerTintViewModel playerTintViewModel;
    private PlayerSheetController sheet;
    private ShareLinkHandler shareLinks;
    private SessionController session;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);

        super.onCreate(savedInstanceState);

        bind = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(bind.getRoot());

        takeViewModels();
        // Every page ends just above the bottom navigation and the mini-player (publishBottomCover)
        BottomBars.install(this, () -> mainViewModel.getBottomCover());
        ReleaseLists.install(this);

        sheet = new PlayerSheetController(this, bind, this::mainViewModel, () -> MediaManager.reset(getMediaBrowserListenableFuture()));
        sheet.follow(playerTintViewModel);
        shareLinks = new ShareLinkHandler(this, this::mainViewModel, this::getMediaBrowserListenableFuture, () -> setBottomSheetInPeek(true));
        shareLinks.observe();
        // The restored queue's stream URLs carry the server address, so they are not built from
        // one that is still being tested
        ServerReachability reachability = new ServerReachability(this, this::mainViewModel, this::quit, () -> MediaManager.check(getMediaBrowserListenableFuture()));
        getLifecycle().addObserver(reachability);
        session = new SessionController(this, this::mainViewModel, sheet, reachability);

        // The offline line follows the network (NetworkMonitor, code health NET-4)
        NetworkMonitor.getLive().observe(this, network ->
                bind.offlineModeTextView.setVisibility(network.getOnline() ? View.GONE : View.VISIBLE));

        // init() fetches the OpenSubsonic extensions (goFromLogin) when there are credentials;
        // asking here as well sent the request twice on every start
        init();
        // Not again on a rotation: the dialog left open is restored (FRAG-3)
        if (savedInstanceState == null) checkConnectionType();
        // After the first frame, once nothing loads: the listening check, then the generators whose refresh
        // is due (StartUpWork). Not again when the activity is re-created.
        if (savedInstanceState == null) getWindow().getDecorView().post(() -> StartUpWork.get().afterStartUp());
        // Not again when re-created: the link would play once more on every rotation
        // nor when reopened from Recents, which hands back the intent that started the task
        if (savedInstanceState == null
                && (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) {
            shareLinks.open(getIntent());
        }
    }

    private void takeViewModels() {
        mainViewModel = new ViewModelProvider(this).get(MainViewModel.class);
        playerTintViewModel = new ViewModelProvider(this).get(PlayerTintViewModel.class);
    }

    MainViewModel mainViewModel() {
        return mainViewModel;
    }

    /**
     * Logging out cleared the activity's view models (SessionController.quit): the activity's parts
     * follow the new ones, and the player is made again so its screens take them too. Kept, the old
     * ones went on being followed while the pages and the player wrote to the new ones.
     */
    void viewModelsCleared() {
        takeViewModels();
        sheet.follow(playerTintViewModel);
        shareLinks.observe();
        sheet.replacePlayer(getSupportFragmentManager());
    }

    // A share link while Tempo runs (singleTask brings this activity back instead of starting another)
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        shareLinks.open(intent);
    }

    /** Plays a share from the Shares section (getShares) from its first song, as its own queue. */
    @Override
    public void playShare(@NonNull Share share) {
        shareLinks.play(share);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // The server check (ServerReachability) follows the lifecycle: it checks on start, and
        // the queue is restored once that check has settled
        peekWhilePlaying();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bind = null;
    }

    @Override
    public void onBackPressed() {
        if (sheet.isExpanded())
            sheet.collapseDelayed();
        else
            super.onBackPressed();
    }

    public void init() {
        sheet.attach(getSupportFragmentManager());
        initNavigation();
        session.start();
    }

    // ---- The player's sheet (PlayerSheetController) ----

    @Override
    public void setBottomSheetInPeek(boolean isVisible) {
        sheet.setInPeek(isVisible);
    }

    @Override
    public void setBottomSheetVisibility(boolean visibility) {
        sheet.setVisibility(visibility);
    }

    @Override
    public void collapseBottomSheetDelayed() {
        sheet.collapseDelayed();
    }

    @Override
    public void expandBottomSheet() {
        sheet.expand();
    }

    @Override
    public void setBottomSheetDraggableState(boolean isDraggable) {
        sheet.setDraggable(isDraggable);
    }

    @Override
    public void setBottomNavigationBarVisibility(boolean visibility) {
        sheet.setNavigationVisibility(visibility);
    }

    private void initNavigation() {
        NavHostFragment navHostFragment = (NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment);
        navController = Objects.requireNonNull(navHostFragment).getNavController();
        sheet.navigationReady();

        // Going to a top-level page closes the open player
        navController.addOnDestinationChangedListener((controller, destination, arguments) -> {
            int id = destination.getId();
            if (sheet.isExpanded() && (id == R.id.homeFragment || id == R.id.libraryFragment || id == R.id.downloadFragment
                    || id == R.id.albumCatalogueFragment || id == R.id.artistCatalogueFragment
                    || id == R.id.genreCatalogueFragment || id == R.id.playlistCatalogueFragment)) {
                sheet.collapse();
            }
        });

        session.attachNavigation();
    }

    // Playing with the mini player hidden (started from the notification, or still playing after the
    // app was swiped away) brings it up
    private void peekWhilePlaying() {
        // This start's browser: asked again later, a failed one would be connected anew
        ListenableFuture<MediaBrowser> browser = getMediaBrowserListenableFuture();
        browser.addListener(() -> {
            try {
                browser.get().addListener(new Player.Listener() {
                    @Override
                    public void onIsPlayingChanged(boolean isPlaying) {
                        if (isPlaying && sheet.isHidden()) {
                            setBottomSheetInPeek(true);
                        }
                    }
                });
                // If a session is already active on (re)connect — e.g. still playing after the app
                // was swiped away — peek the bar. onIsPlayingChanged won't fire here since playback
                // didn't change state.
                if (browser.get().getCurrentMediaItem() != null && sheet.isHidden()) {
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

    @NonNull
    @Override
    public View playerSheet() {
        return bind.playerBottomSheet;
    }

    // ---- The login (SessionController) ----

    @Override
    public void goFromLogin() {
        session.goFromLogin();
    }

    @Override
    public void quit() {
        session.quit();
    }

    private void checkConnectionType() {
        if (Preferences.isWifiOnly()) {
            NetworkMonitor.State network = NetworkMonitor.state(this);

            if (network.getNetwork() != null && !network.isWifi()) {
                showOnce(new ConnectionAlertDialog(), ConnectionAlertDialog.TAG);
            }
        }
    }
}
