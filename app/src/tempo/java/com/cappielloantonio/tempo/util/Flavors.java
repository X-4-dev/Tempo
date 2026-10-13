package com.cappielloantonio.tempo.util;

import android.content.Context;
import android.view.Menu;

import com.cappielloantonio.tempo.R;
import com.google.android.gms.cast.framework.CastButtonFactory;
import com.google.android.gms.cast.framework.CastContext;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;

public class Flavors {
    public static void initializeCastContext(Context context) {
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS)
            CastContext.getSharedInstance(context);
    }

    public static void setUpMediaRouteButton(Context context, Menu menu) {
        CastButtonFactory.setUpMediaRouteButton(context, menu, R.id.media_route_menu_item);
    }
}
