package com.cappielloantonio.tempo.util;

import android.os.Bundle;
import android.util.Log;

import androidx.annotation.IdRes;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.NavAction;
import androidx.navigation.NavBackStackEntry;
import androidx.navigation.NavController;
import androidx.navigation.NavDestination;
import androidx.navigation.fragment.NavHostFragment;

import java.util.Objects;

/**
 * Navigation that a second tap can't break. A tap that arrives after the first one already
 * navigated (a double tap, or two items tapped together) used to either crash, for an action of the
 * page it was tapped on ({@code IllegalArgumentException}: the action is unknown to the page now
 * shown), or open the same page or sheet a second time, with its requests sent again.
 */
public final class NavigationUtil {
    private static final String TAG = "NavigationUtil";

    private NavigationUtil() {}

    /** Navigates from {@code from}'s page; nothing if the fragment has already left the graph. */
    public static void navigate(Fragment from, @IdRes int resId, @Nullable Bundle args) {
        NavController navController;
        try {
            navController = NavHostFragment.findNavController(from);
        } catch (IllegalStateException e) {
            // A sheet dismissed by the first tap, or a page whose view has gone
            Log.w(TAG, "Not navigating: " + from + " is no longer in the navigation graph");
            return;
        }
        navigate(navController, resId, args);
    }

    public static void navigate(@Nullable NavController navController, @IdRes int resId) {
        navigate(navController, resId, null);
    }

    public static void navigate(@Nullable NavController navController, @IdRes int resId, @Nullable Bundle args) {
        if (navController == null) return;
        NavDestination current = navController.getCurrentDestination();
        if (current == null) return;

        NavAction action = current.getAction(resId);
        if (action == null && navController.getGraph().findNode(resId) == null) {
            // An action of the page the tap was made on, which is no longer the one shown
            Log.w(TAG, "Not navigating: " + resId + " can't be reached from " + current.getId());
            return;
        }

        int destination = action != null ? action.getDestinationId() : resId;
        if (current.getId() == destination && sameArguments(navController.getCurrentBackStackEntry(), args)) {
            // The page or sheet this would open is the one just opened, for the same item
            return;
        }

        try {
            navController.navigate(resId, args);
        } catch (IllegalArgumentException | IllegalStateException e) {
            Log.w(TAG, "Navigation to " + resId + " failed", e);
        }
    }

    // The same item: list adapters put the object they show in the arguments, so a second tap on
    // the same row passes the same object
    @SuppressWarnings("deprecation")
    private static boolean sameArguments(@Nullable NavBackStackEntry entry, @Nullable Bundle args) {
        Bundle shown = entry != null ? entry.getArguments() : null;
        if (args == null || args.isEmpty()) return true;
        if (shown == null) return false;
        for (String key : args.keySet()) {
            if (!shown.containsKey(key) || !Objects.equals(args.get(key), shown.get(key))) return false;
        }
        return true;
    }
}
