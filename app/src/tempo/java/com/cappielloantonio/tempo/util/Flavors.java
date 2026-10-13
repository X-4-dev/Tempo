package com.cappielloantonio.tempo.util;

import android.content.Context;
import android.util.Log;
import android.view.Menu;

import com.cappielloantonio.tempo.R;
import com.google.android.gms.cast.framework.CastButtonFactory;
import com.google.android.gms.cast.framework.CastContext;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;

public class Flavors {
    // Play services can be there yet fail to load the Cast module (while it updates, or an old
    // version): getSharedInstance then threw, at the start of every activity. No Cast button then.
    public static void initializeCastContext(Context context) {
        try {
            if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS)
                CastContext.getSharedInstance(context);
        } catch (RuntimeException e) {
            Log.w("Flavors", "Cast unavailable", e);
        }
    }

    public static void setUpMediaRouteButton(Context context, Menu menu) {
        try {
            CastButtonFactory.setUpMediaRouteButton(context, menu, R.id.media_route_menu_item);
        } catch (RuntimeException e) {
            Log.w("Flavors", "Cast button unavailable", e);
        }
    }
}
