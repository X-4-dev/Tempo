package com.cappielloantonio.tempo.util;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.R;

/**
 * Starts activities of other apps. Without one to handle the intent (no browser, or a device that
 * lacks a settings screen) startActivity threw ActivityNotFoundException, and a link the server
 * left out threw in Uri.parse.
 */
public final class IntentUtil {
    private static final String TAG = "IntentUtil";

    private IntentUtil() {}

    /** Opens {@code url} in a browser: nothing for a missing address, a toast when no app can. */
    public static void openUrl(@Nullable Context context, @Nullable String url) {
        if (context == null || url == null || url.trim().isEmpty()) return;
        start(context, new Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())));
    }

    /** Starts {@code intent}; false, after a toast, when no app handles it. */
    public static boolean start(@Nullable Context context, Intent intent) {
        if (context == null) return false;
        try {
            context.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "No activity for " + intent, e);
            Toast.makeText(context, R.string.intent_no_app, Toast.LENGTH_SHORT).show();
            return false;
        }
    }
}
