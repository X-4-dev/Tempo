package com.cappielloantonio.tempo.glide;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.bumptech.glide.GlideBuilder;
import com.bumptech.glide.annotation.GlideModule;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory;
import com.bumptech.glide.load.engine.executor.GlideExecutor;
import com.bumptech.glide.Registry;
import com.bumptech.glide.module.AppGlideModule;
import com.bumptech.glide.request.RequestOptions;
import com.cappielloantonio.tempo.util.Preferences;

import java.io.InputStream;

@GlideModule
public class CustomGlideModule extends AppGlideModule {
    @Override
    public void applyOptions(@NonNull Context context, GlideBuilder builder) {
        int diskCacheSize = Preferences.getImageCacheSize() * 1024 * 1024;
        builder.setDiskCache(new InternalCacheDiskCacheFactory(context, "cache", diskCacheSize));
        builder.setDefaultRequestOptions(new RequestOptions().format(DecodeFormat.PREFER_RGB_565));
        // Glide's "Load failed for [model]" warning prints the full cover-art URL, including the
        // Subsonic token and salt; only let errors through
        builder.setLogLevel(Log.ERROR);
        // A cover is downloaded on one of these threads, waiting for its answer, so their number is
        // how many covers come at once. Glide's own count, min(4, cores), was 2 on a two-core device;
        // on the shared HTTP/2 connection more cost no new connections. The server resizes 4 at once
        // and answers the ones it has resized before at once.
        builder.setSourceExecutor(GlideExecutor.newSourceBuilder().setThreadCount(COVER_DOWNLOADS).build());
    }

    static final int COVER_DOWNLOADS = 6;

    @Override
    public void registerComponents(@NonNull Context context, @NonNull Glide glide, @NonNull Registry registry) {
        registry.replace(String.class, InputStream.class, new IPv6StringLoader.Factory());
    }
}
