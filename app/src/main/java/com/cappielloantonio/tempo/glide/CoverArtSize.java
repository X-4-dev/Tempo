package com.cappielloantonio.tempo.glide;

import com.bumptech.glide.load.Option;

/*
 * Picks the getCoverArt size for the view an image is loaded into. Without it every thumbnail
 * downloaded the original artwork (often several hundred KB) to show it at a few hundred pixels.
 * Sizes are rounded up to a few steps so the server and Glide caches are shared between views.
 */
public final class CoverArtSize {
    /** Matches the "size" values meaning "original" in the image resolution setting. */
    public static final int ORIGINAL = -1;

    private static final int[] STEPS = {300, 600, 1200};

    private CoverArtSize() {
    }

    /**
     * @param width   target width in pixels, or Glide's SIZE_ORIGINAL when unknown
     * @param height  target height in pixels, or Glide's SIZE_ORIGINAL when unknown
     * @param maxSize the image resolution setting, which stays the largest size requested
     */
    public static int forTarget(int width, int height, int maxSize) {
        if (width <= 0 || height <= 0) return maxSize;

        int size = ORIGINAL;
        int longest = Math.max(width, height);
        for (int step : STEPS) {
            if (step >= longest) {
                size = step;
                break;
            }
        }

        if (maxSize == ORIGINAL) return size;
        if (size == ORIGINAL) return maxSize;
        return Math.min(size, maxSize);
    }

    /**
     * Set on a request to load the address as given. Data saving falls back to it, because covers
     * cached before sizing existed are stored under the plain address.
     */
    public static final Option<Boolean> PLAIN_ADDRESS =
            Option.memory("com.cappielloantonio.tempo.glide.CoverArtSize.PlainAddress", false);

    /**
     * Set on a request for a cover that is square anyway (CustomGlideRequest.isSquare): it asks
     * for {@link #SQUARE_PARAM}, the shape the server precaches its UI covers in. Not for artist
     * photos: the server pads a non-square image to a square with transparent bars, where the
     * round avatars crop it. The one place a cover is marked square; an address that already asks
     * (the player's tint, which loads by address) keeps asking when resized.
     */
    public static final Option<Boolean> SQUARE =
            Option.memory("com.cappielloantonio.tempo.glide.CoverArtSize.Square", false);

    /** Only sent with a size: the server's square resize of an original-size request is empty. */
    static final String SQUARE_PARAM = com.cappielloantonio.tempo.util.MediaUrls.SQUARE_PARAM;

    /**
     * The address to load for a request of the given target size.
     *
     * @param plainAddress true to keep the address as is (see {@link #PLAIN_ADDRESS}).
     * @param square       true to ask for a square cover (see {@link #SQUARE}); an address that
     *                     already asks for one keeps asking.
     */
    public static String forRequest(String url, int width, int height, int maxSize, boolean plainAddress, boolean square) {
        // A target of unknown size keeps the size its caller put in the address, such as the
        // widget's, which is limited by how large a bitmap a widget may hold.
        if (plainAddress || width <= 0 || height <= 0 || !isCoverArtUrl(url)) return url;
        return withSize(url, forTarget(width, height, maxSize), square || asksSquare(url));
    }

    public static boolean isCoverArtUrl(String url) {
        return url.contains("/getCoverArt?");
    }

    /** The address with this size, asking for a square cover when square and the size isn't original. */
    public static String withSize(String url, int size, boolean square) {
        int query = url.indexOf('?');
        StringBuilder result = new StringBuilder(url.substring(0, query + 1));

        for (String param : url.substring(query + 1).split("&")) {
            if (param.isEmpty() || param.startsWith("size=") || param.equals(SQUARE_PARAM)) continue;
            if (result.length() > query + 1) result.append('&');
            result.append(param);
        }

        if (size != ORIGINAL) {
            result.append("&size=").append(size);
            if (square) result.append('&').append(SQUARE_PARAM);
        }
        return result.toString();
    }

    private static boolean asksSquare(String url) {
        int query = url.indexOf('?');
        for (String param : url.substring(query + 1).split("&")) {
            if (param.equals(SQUARE_PARAM)) return true;
        }
        return false;
    }
}
