package com.cappielloantonio.tempo.glide;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;

import androidx.annotation.DrawableRes;
import androidx.recyclerview.widget.RecyclerView;
import androidx.annotation.Nullable;

import com.bumptech.glide.Priority;
import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.resource.bitmap.CenterCrop;
import com.bumptech.glide.load.resource.bitmap.RoundedCorners;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;
import com.bumptech.glide.request.RequestOptions;
import com.bumptech.glide.signature.ObjectKey;
import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.Util;
import com.google.android.material.elevation.SurfaceColors;

import java.util.Map;

public class CustomGlideRequest {
    private static final String TAG = "CustomGlideRequest";

    public static final int CORNER_RADIUS = Preferences.isCornerRoundingEnabled() ? Preferences.getRoundedCornerSize() : 1;

    public static final DiskCacheStrategy DEFAULT_DISK_CACHE_STRATEGY = DiskCacheStrategy.ALL;

    public enum ResourceType {
        Unknown,
        Album,
        Artist,
        Folder,
        Directory,
        Playlist,
        Podcast,
        Radio,
        Song,
    }

    /**
     * Glide tells whether loading a cover into a view that already shows it, or is loading it, is the
     * same request by comparing the options, placeholders included, with equals(). A new Drawable
     * never equals the last one, so every redraw (the album page draws its album from the list, then
     * again from getAlbum) cancelled the load under way and started it again: the cover was fetched
     * twice. The placeholders here compare equal when they draw the same thing.
     */
    public static RequestOptions createRequestOptions(Context context, String item, ResourceType type) {
        RequestOptions options = new RequestOptions()
                .placeholder(new SurfaceColorDrawable(SurfaceColors.SURFACE_5.getColor(context)))
                .diskCacheStrategy(DEFAULT_DISK_CACHE_STRATEGY)
                .signature(new ObjectKey(item != null ? item : 0))
                .transform(new CenterCrop(), new RoundedCorners(CustomGlideRequest.CORNER_RADIUS));

        int placeholder = getPlaceholder(type);
        if (placeholder == 0) {
            Drawable surface = new SurfaceColorDrawable(SurfaceColors.SURFACE_5.getColor(context));
            return options.fallback(surface).error(surface);
        }
        // Resource ids, which Glide resolves as AppCompatResources.getDrawable did
        return options.fallback(placeholder).error(placeholder);
    }

    /**
     * Album, song, playlist and podcast art is square (see {@link CoverArtSize#SQUARE}; podcast
     * directories require square art, and the player shows an episode as a song); artist photos
     * and folder images may not be.
     */
    static boolean isSquare(ResourceType type) {
        return type == ResourceType.Album || type == ResourceType.Song || type == ResourceType.Playlist
                || type == ResourceType.Podcast;
    }

    @DrawableRes
    private static int getPlaceholder(ResourceType type) {
        switch (type) {
            case Album:
                return R.drawable.ic_placeholder_album;
            case Artist:
                return R.drawable.ic_placeholder_artist;
            case Folder:
                return R.drawable.ic_placeholder_folder;
            case Directory:
                return R.drawable.ic_placeholder_directory;
            case Playlist:
                return R.drawable.ic_placeholder_playlist;
            case Podcast:
                return R.drawable.ic_placeholder_podcast;
            case Radio:
                return R.drawable.ic_placeholder_radio;
            case Song:
                return R.drawable.ic_placeholder_song;
            default:
            case Unknown:
                return 0;
        }
    }

    /** A ColorDrawable equal to another of the same colour; see {@link #createRequestOptions}. */
    static final class SurfaceColorDrawable extends ColorDrawable {
        SurfaceColorDrawable(int color) {
            super(color);
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof SurfaceColorDrawable && ((SurfaceColorDrawable) other).getColor() == getColor();
        }

        @Override
        public int hashCode() {
            return getColor();
        }
    }

    public static String createUrl(String item, int size) {
        return createUrl(item, size, false);
    }

    /** @param square true to ask for a square cover (see {@link CoverArtSize#SQUARE}); only sent with a size */
    public static String createUrl(String item, int size, boolean square) {
        Map<String, String> params = App.getSubsonicClientInstance(false).getParams();

        StringBuilder uri = new StringBuilder();

        uri.append(App.getSubsonicClientInstance(false).getUrl());
        uri.append("getCoverArt");

        if (params.containsKey("u") && params.get("u") != null)
            uri.append("?u=").append(Util.encode(params.get("u")));
        if (params.containsKey("p") && params.get("p") != null)
            uri.append("&p=").append(params.get("p"));
        if (params.containsKey("s") && params.get("s") != null)
            uri.append("&s=").append(params.get("s"));
        if (params.containsKey("t") && params.get("t") != null)
            uri.append("&t=").append(params.get("t"));
        if (params.containsKey("v") && params.get("v") != null)
            uri.append("&v=").append(params.get("v"));
        if (params.containsKey("c") && params.get("c") != null)
            uri.append("&c=").append(params.get("c"));
        if (size != -1)
            uri.append("&size=").append(size);

        uri.append("&id=").append(item);
        if (square && size != -1) uri.append('&').append(CoverArtSize.SQUARE_PARAM);

        Log.d(TAG, "createUrl() " + Util.redactCredentials(uri.toString()));

        return uri.toString();
    }

    /**
     * A round photo (artist avatars). The crossfade keeps the stand-in drawn under the photo, so
     * the stand-ins are round too: the square ones showed as squares behind each round photo.
     * For a request from {@link Builder}, use {@link Builder#round()}, which rounds its fallback too.
     */
    static RequestBuilder<Drawable> circle(Context context, RequestBuilder<Drawable> request) {
        GradientDrawable oval = new GradientDrawable();
        oval.setShape(GradientDrawable.OVAL);
        oval.setColor(SurfaceColors.SURFACE_5.getColor(context));
        return request.circleCrop().placeholder(oval).error(oval).fallback(oval);
    }

    public static class Builder {
        private final RequestManager requestManager;
        private final Context context;
        private String item;
        private final boolean square;
        private final boolean artistPhoto;
        private Priority priority = Priority.NORMAL;
        private boolean round;

        private Builder(RequestManager requestManager, Context context, String item, ResourceType type) {
            this.requestManager = requestManager;
            this.context = context;
            // Asked for with the size the view gets (CoverArtSize.forRequest), never in the plain
            // address: that stays the address loaded before, for the fallback below
            this.square = isSquare(type);
            this.artistPhoto = type == ResourceType.Artist;

            if (item != null && !Preferences.isDataSavingMode()) {
                this.item = createUrl(item, Preferences.getImageSize());
            }

            requestManager.applyDefaultRequestOptions(createRequestOptions(context, item, type));
        }

        public static Builder from(Context context, String item, ResourceType type) {
            return new Builder(Glide.with(context), context, item, type);
        }

        /** For a cover in a list: at the list's priority ({@link CoverPriority}). */
        public static Builder from(RecyclerView.ViewHolder holder, String item, ResourceType type) {
            Builder builder = new Builder(Glide.with(holder.itemView.getContext()), holder.itemView.getContext(), item, type);
            builder.priority = CoverPriority.of(holder.getBindingAdapter());
            return builder;
        }

        /**
         * For a cover a list preloads ({@link CoverPreloader}): the request its row makes, at the
         * list's priority, on its page's Glide (paused and cleared with the page).
         */
        static Builder from(RecyclerView list, String item, ResourceType type) {
            Builder builder = new Builder(Glide.with(list), list.getContext(), item, type);
            builder.priority = CoverPriority.of(list.getAdapter());
            return builder;
        }

        /**
         * A round photo ({@link CustomGlideRequest#circle}), its fallback to the plain address
         * included: a photo that came, or failed, by that fallback was drawn square in a round list.
         */
        public Builder round() {
            round = true;
            return this;
        }

        public RequestBuilder<Drawable> build() {
            RequestBuilder<Drawable> builder = requestManager
                    .load(item)
                    .priority(priority)
                    .set(CoverArtSize.SQUARE, square)
                    .set(CoverRetry.ARTIST_PHOTO, artistPhoto)
                    .transition(DrawableTransitionOptions.withCrossFade());
            if (round) builder = circle(context, builder);
            if (item == null || !CoverArtSize.isCoverArtUrl(item)) return builder;
            return builder.error(plain());
        }

        /**
         * A cover asked for at the view's size can fail where the plain address would not: a slow
         * server may take longer to resize it than the image client waits for the first byte. So a
         * failure tries the plain address, as loaded before. The retry listens to this last request,
         * so a cover both failed for is asked for once more (an artist photo, a few more times).
         */
        RequestBuilder<Drawable> plain() {
            RequestBuilder<Drawable> plain = requestManager.load(item).set(CoverArtSize.PLAIN_ADDRESS, true)
                    .set(CoverRetry.ARTIST_PHOTO, artistPhoto)
                    .addListener(artistPhoto ? CoverRetry.forArtistPhoto(requestManager) : new CoverRetry(requestManager));
            return round ? circle(context, plain) : plain;
        }
    }
}
