package com.cappielloantonio.tempo.ui.activity;

import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.FragmentManager;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ActivityMainBinding;
import com.cappielloantonio.tempo.ui.fragment.PlayerBottomSheetFragment;
import com.cappielloantonio.tempo.ui.player.PlayerColors;
import com.cappielloantonio.tempo.ui.player.PlayerTintApplier;
import com.cappielloantonio.tempo.viewmodel.MainViewModel;
import com.cappielloantonio.tempo.viewmodel.PlayerTintViewModel;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.color.MaterialColors;

import java.util.function.Supplier;

/**
 * The player's bottom sheet (code health UI-D, out of MainActivity): hidden, the mini player's peek,
 * or open; the bottom navigation sliding away as it opens; the system bars in the player's colours
 * while it is open; and how much of the screen's foot the pages must leave free.
 */
@UnstableApi
final class PlayerSheetController {
    static final String TAG = "PlayerBottomSheet";

    private final AppCompatActivity activity;
    private final ActivityMainBinding bind;
    private final Supplier<MainViewModel> mainViewModel;
    // The colours followed (follow): taken again after logging out cleared the activity's view models
    private PlayerTintViewModel playerTintViewModel;
    // The theme's, given back when the player closes (the player tints the window, see updateSystemBars)
    private final Drawable windowBackground;
    // What hiding the sheet ends: the queue's session
    private final Runnable onHidden;

    private BottomSheetBehavior<View> behavior;
    // Whether the mini-player is up (collapsed or open), for publishBottomCover
    private boolean playerShown;
    // The bottom navigation counts once it is set up (MainActivity.initNavigation)
    private boolean navigationReady;

    PlayerSheetController(@NonNull AppCompatActivity activity, @NonNull ActivityMainBinding bind, @NonNull Supplier<MainViewModel> mainViewModel,
                          @NonNull Runnable onHidden) {
        this.activity = activity;
        this.bind = bind;
        this.mainViewModel = mainViewModel;
        this.windowBackground = activity.getWindow().getDecorView().getBackground();
        this.onHidden = onHidden;

    }

    /** Follows these colours (the player's): a new song's reach the bars too while the player is open. */
    void follow(@NonNull PlayerTintViewModel tint) {
        if (playerTintViewModel != null) playerTintViewModel.getColors().removeObservers(activity);
        playerTintViewModel = tint;
        tint.getColors().observe(activity, colors -> {
            if (behavior != null && behavior.getState() == BottomSheetBehavior.STATE_EXPANDED) updateSystemBars(true);
        });
    }

    /** A new player in the sheet, whose screens take the activity's view models as they are now. */
    void replacePlayer(FragmentManager fragmentManager) {
        if (fragmentManager.isStateSaved()) return;
        fragmentManager.beginTransaction().replace(R.id.player_bottom_sheet, new PlayerBottomSheetFragment(), TAG).commit();
    }

    /** Puts the player in its sheet, and the sheet as it was before a rotation once the queue is known. */
    void attach(FragmentManager fragmentManager) {
        behavior = BottomSheetBehavior.from(bind.playerBottomSheet);
        behavior.addBottomSheetCallback(callback);
        // After a rotation the player comes back with the activity, on the page it was on: a new
        // one in its place opened on the cover again
        if (fragmentManager.findFragmentByTag(TAG) == null) {
            fragmentManager.beginTransaction().replace(R.id.player_bottom_sheet, new PlayerBottomSheetFragment(), TAG).commit();
        }

        restoreAfterStateChanged();
    }

    void navigationReady() {
        navigationReady = true;
    }

    boolean isExpanded() {
        return behavior.getState() == BottomSheetBehavior.STATE_EXPANDED;
    }

    boolean isHidden() {
        return behavior.getState() == BottomSheetBehavior.STATE_HIDDEN;
    }

    void setInPeek(boolean isVisible) {
        behavior.setState(isVisible ? BottomSheetBehavior.STATE_COLLAPSED : BottomSheetBehavior.STATE_HIDDEN);
        playerShown = isVisible;
        publishBottomCover();
    }

    /** The queue is known (after logging in): the mini player shows for one, unless the player was opened meanwhile. */
    void showForQueue(boolean queueLoaded) {
        // The answer comes after the activity is drawn: a player opened by then (or reopened by a
        // rotation) stays open
        if (queueLoaded && isExpanded()) return;
        setInPeek(queueLoaded);
    }

    void setVisibility(boolean visibility) {
        bind.playerBottomSheet.setVisibility(visibility ? View.VISIBLE : View.GONE);
        publishBottomCover();
    }

    void setNavigationVisibility(boolean visibility) {
        bind.bottomNavigation.setVisibility(visibility ? View.VISIBLE : View.GONE);
        publishBottomCover();
    }

    void hide() {
        behavior.setState(BottomSheetBehavior.STATE_HIDDEN);
    }

    void collapseDelayed() {
        new Handler(Looper.getMainLooper()).postDelayed(() -> behavior.setState(BottomSheetBehavior.STATE_COLLAPSED), 100);
    }

    void collapse() {
        behavior.setState(BottomSheetBehavior.STATE_COLLAPSED);
    }

    void expand() {
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    void setDraggable(boolean isDraggable) {
        behavior.setDraggable(isDraggable);
    }

    /**
     * Tells the pages how much of the screen's foot is covered: the bottom navigation, or the
     * mini-player's peek (which takes in the navigation) while there is a player, so Home and
     * Library end just above them.
     */
    void publishBottomCover() {
        int cover = 0;
        if (navigationReady && bind.bottomNavigation.getVisibility() == View.VISIBLE) {
            cover = bind.bottomNavigation.getLayoutParams().height;
        }
        if (playerShown && bind.playerBottomSheet.getVisibility() == View.VISIBLE) {
            cover = Math.max(cover, behavior.getPeekHeight());
        }
        mainViewModel.get().setBottomCover(cover);
    }

    private void restoreAfterStateChanged() {
        new Handler(Looper.getMainLooper()).postDelayed(() -> mainViewModel.get().isQueueLoaded(queueLoaded -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            // After a rotation the sheet comes back open: it stays open, with what opening it does
            // (the bars tinted, the mini-player and the bottom navigation out of the way)
            if (queueLoaded && isExpanded()) {
                callback.onSlide(bind.playerBottomSheet, 1f);
                updateSystemBars(true);
                playerShown = true;
                publishBottomCover();
            } else {
                setInPeek(queueLoaded);
            }
        }), 100);
    }

    private PlayerBottomSheetFragment player() {
        return (PlayerBottomSheetFragment) activity.getSupportFragmentManager().findFragmentByTag(TAG);
    }

    private final BottomSheetBehavior.BottomSheetCallback callback = new BottomSheetBehavior.BottomSheetCallback() {
        int navigationHeight;

        @Override
        public void onStateChanged(@NonNull View view, int state) {
            PlayerBottomSheetFragment player = player();

            switch (state) {
                case BottomSheetBehavior.STATE_HIDDEN:
                    updateSystemBars(false);
                    onHidden.run();
                    playerShown = false;
                    publishBottomCover();
                    break;
                case BottomSheetBehavior.STATE_COLLAPSED:
                    updateSystemBars(false);
                    if (player != null) player.goBackToFirstPage();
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
            animateSheet(slideOffset);
            animateNavigation(slideOffset, navigationHeight);
        }
    };

    /**
     * The status and navigation bars take the player's colours while it is open, and the app's
     * surface again once it is collapsed (UI refresh §4).
     */
    private void updateSystemBars(boolean playerOpen) {
        boolean dark = (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        PlayerColors colors = playerTintViewModel != null ? playerTintViewModel.getColors().getValue() : null;
        if (playerOpen && colors != null) {
            PlayerTintApplier.systemBars(activity.getWindow(), colors, dark);
            return;
        }

        int surface = MaterialColors.getColor(bind.getRoot(), com.google.android.material.R.attr.colorSurface);
        activity.getWindow().setBackgroundDrawable(windowBackground);
        activity.getWindow().setStatusBarColor(surface);
        activity.getWindow().setNavigationBarColor(surface);
        WindowInsetsControllerCompat bars = new WindowInsetsControllerCompat(activity.getWindow(), activity.getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!dark);
        bars.setAppearanceLightNavigationBars(!dark);
    }

    private void animateSheet(float slideOffset) {
        PlayerBottomSheetFragment player = player();
        if (player != null) {
            float condensedSlideOffset = Math.max(0.0f, Math.min(0.2f, slideOffset - 0.2f)) / 0.2f;
            player.getPlayerHeader().setAlpha(1 - condensedSlideOffset);
            player.getPlayerHeader().setVisibility(condensedSlideOffset > 0.99 ? View.GONE : View.VISIBLE);
        }
    }

    private void animateNavigation(float slideOffset, int navigationHeight) {
        if (slideOffset < 0) return;

        if (navigationHeight == 0) {
            navigationHeight = bind.bottomNavigation.getHeight();
        }

        float slideY = navigationHeight - navigationHeight * (1 - slideOffset);

        bind.bottomNavigation.setTranslationY(slideY);
    }
}
