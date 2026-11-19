package com.cappielloantonio.tempo.ui.activity;

import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.repository.SystemRepository;
import com.cappielloantonio.tempo.service.TailscaleOffNotice;
import com.cappielloantonio.tempo.subsonic.ServerAddress;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.ui.dialog.ServerUnreachableDialog;
import com.cappielloantonio.tempo.ui.dialog.SignInAgainDialog;
import com.cappielloantonio.tempo.ui.dialog.TailscaleOffDialog;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.ServerAddressCheck;
import com.cappielloantonio.tempo.util.TailscaleStatus;
import com.cappielloantonio.tempo.viewmodel.MainViewModel;

import java.util.function.Supplier;

/**
 * Whether the server answers (code health UI-D, out of MainActivity), checked as the activity starts
 * and comes back: the local address tried first when there is one, the one in use otherwise. A server
 * that doesn't answer asks the user once (ServerUnreachableDialog); one that isn't Navidrome logs out.
 * A lifecycle observer of the activity: it checks on start and on resume, and stops on destroy.
 */
@UnstableApi
final class ServerReachability implements DefaultLifecycleObserver {
    private final AppCompatActivity activity;
    private final Supplier<MainViewModel> mainViewModel;
    private final Runnable logOut;
    // Run once each start's address check has settled (the restored queue's stream URLs carry the address)
    private final Runnable onStartSettled;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ServerAddressCheck addressCheck = new ServerAddressCheck(handler::postDelayed);
    private boolean inFlight;

    ServerReachability(@NonNull AppCompatActivity activity, @NonNull Supplier<MainViewModel> mainViewModel, @NonNull Runnable logOut, @NonNull Runnable onStartSettled) {
        this.activity = activity;
        this.mainViewModel = mainViewModel;
        this.logOut = logOut;
        this.onStartSettled = onStartSettled;
    }

    @Override
    public void onCreate(@NonNull LifecycleOwner owner) {
        // Playback stopped by Tailscale being off (PlaybackRecovery): asked here too, quiet hour or not.
        // Not asked over another server question: answered as seen, so a rotation doesn't bring it back
        TailscaleOffNotice.getPlaybackStopped().observe(activity, stopped -> {
            if (!Boolean.TRUE.equals(stopped)) return;
            // This very question, restored by a rotation and not answered yet: it stays up (marking it
            // answered would close it through its own observer)
            Fragment up = activity.getSupportFragmentManager().findFragmentByTag(TailscaleOffDialog.TAG);
            if (up instanceof TailscaleOffDialog && ((TailscaleOffDialog) up).getAsksAboutPlayback()) return;
            if (aServerQuestionIsUp(activity.getSupportFragmentManager())) TailscaleOffNotice.acknowledge();
            else askAboutTailscale(TailscaleOffDialog.ORIGIN_PLAYBACK);
        });
    }

    @Override
    public void onStart(@NonNull LifecycleOwner owner) {
        // First, so what waits for the address check waits for the one this starts. onResume's
        // check then finds it outstanding and sends nothing.
        check();
        addressCheck.runWhenSettled(onStartSettled, ServerAddressCheck.PROBE_TIMEOUT_MS + 1000);
    }

    @Override
    public void onResume(@NonNull LifecycleOwner owner) {
        check();
    }

    @Override
    public void onDestroy(@NonNull LifecycleOwner owner) {
        handler.removeCallbacksAndMessages(null);
    }

    /** Checks the server now, unless a check is under way or none is due. */
    void check() {
        String localAddress = Preferences.getLocalAddress();
        boolean localConfigured = localAddress != null && !localAddress.isEmpty();

        ServerAddressCheck.Action action = ServerAddressCheck.decide(
                SessionController.hasCredentials(),
                inFlight,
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
    // answers (ServerAddress, which also follows network changes while no activity is open: NET-2).
    private void probeLocalAddress() {
        inFlight = true;
        addressCheck.begin();

        ServerAddress.decide(response -> {
            inFlight = false;
            // The activity went while the probe ran: its successor checks for itself
            if (activity.getLifecycle().getCurrentState() == Lifecycle.State.DESTROYED) return;

            if (response != null) {
                if (askToSignInAgainIfRejected(response)) {
                    addressCheck.settle();
                    return;
                }
                if (refuseIfNotNavidrome(response)) {
                    // Logged out: the queue's restore waiting on this check is for the login just left
                    addressCheck.abandon();
                    return;
                }
                Preferences.setOpenSubsonic(response.getOpenSubsonic() != null && response.getOpenSubsonic());
                addressCheck.settle();
            } else {
                addressCheck.settle();
                // The local address is out of reach; ask the public one itself
                pingInUseAddress();
            }
        });
    }

    private void pingInUseAddress() {
        inFlight = true;

        mainViewModel.get().ping().observe(activity, subsonicResponse -> {
            inFlight = false;

            if (subsonicResponse == null) {
                if (Preferences.showServerUnreachableDialog()) {
                    // Online with Tailscale off: say that, not just "unreachable" (Tailscale-off alert spec)
                    if (TailscaleStatus.blocksServer(activity)) askAboutTailscale(TailscaleOffDialog.ORIGIN_OPENING);
                    else askAboutTheServer();
                }
            } else {
                if (askToSignInAgainIfRejected(subsonicResponse)) return;
                if (refuseIfNotNavidrome(subsonicResponse)) return;
                Preferences.setOpenSubsonic(subsonicResponse.getOpenSubsonic() != null && subsonicResponse.getOpenSubsonic());
            }
        });
    }

    /**
     * The question about an unreachable server, once: not over one still up (back from another app,
     * a second check asked again), nor once the activity's state is saved (it couldn't be shown).
     */
    private void askAboutTheServer() {
        FragmentManager fragments = activity.getSupportFragmentManager();
        if (fragments.isStateSaved() || aServerQuestionIsUp(fragments)) return;
        new ServerUnreachableDialog().showNow(fragments, ServerUnreachableDialog.TAG);
    }

    /** "Tailscale is off", once, under the same guards as the question about the server. */
    void askAboutTailscale(int origin) {
        FragmentManager fragments = activity.getSupportFragmentManager();
        if (fragments.isStateSaved() || aServerQuestionIsUp(fragments)) return;
        TailscaleOffDialog.newInstance(origin).showNow(fragments, TailscaleOffDialog.TAG);
    }

    // Either question up: a second one, of either kind, isn't put over it
    private static boolean aServerQuestionIsUp(FragmentManager fragments) {
        return fragments.findFragmentByTag(ServerUnreachableDialog.TAG) != null
                || fragments.findFragmentByTag(TailscaleOffDialog.TAG) != null;
    }

    /**
     * A server that refuses the saved login (its password changed) answers every request with an
     * error, and only the library's sync status said so (v1 review NET-6): asks to sign in again,
     * once (not again within a day of "Not now", nor over one already up). True when refused.
     */
    private boolean askToSignInAgainIfRejected(SubsonicResponse response) {
        if (!SystemRepository.isRejectedLogin(response)) return false;
        FragmentManager fragments = activity.getSupportFragmentManager();
        if (Preferences.showSignInAgainDialog() && !fragments.isStateSaved() && fragments.findFragmentByTag(SignInAgainDialog.TAG) == null) {
            new SignInAgainDialog().showNow(fragments, SignInAgainDialog.TAG);
        }
        return true;
    }

    /**
     * Tempo works with Navidrome only: a saved server that turns out to be something else says so
     * and logs out (plan deviation 14). Otherwise keeps the server's version.
     */
    private boolean refuseIfNotNavidrome(SubsonicResponse response) {
        String refusal = SystemRepository.notNavidromeMessage(activity, response);
        if (refusal == null) {
            Preferences.setServerVersion(response.getServerVersion());
            return false;
        }
        Toast.makeText(activity.getApplicationContext(), refusal, Toast.LENGTH_LONG).show();
        logOut.run();
        return true;
    }
}
