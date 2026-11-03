package com.cappielloantonio.tempo.glide;

import androidx.annotation.NonNull;

import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;
import com.bumptech.glide.signature.ObjectKey;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
import com.cappielloantonio.tempo.util.MediaUrls;
import com.cappielloantonio.tempo.util.Preferences;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Fetches cover art with the API's OkHttp client (SubsonicHttpClient.imageClient), which keeps IPv6
 * addresses as they are (Glide's own fetcher encoded them wrongly), follows redirects, including
 * from http to https, and shares the API's connections.
 */
public class IPv6StringLoader implements ModelLoader<String, InputStream> {
    @Override
    public boolean handles(@NonNull String model) {
        return model.startsWith("http://") || model.startsWith("https://");
    }

    @Override
    public LoadData<InputStream> buildLoadData(@NonNull String model, int width, int height, @NonNull Options options) {
        if (!handles(model)) {
            return null;
        }
        boolean sized = CoverArtSize.isCoverArtUrl(model) && !options.get(CoverArtSize.PLAIN_ADDRESS);
        if (CoverArtSize.isCoverArtUrl(model)) {
            model = CoverArtSize.forRequest(model, width, height, Preferences.getImageSize(), options.get(CoverArtSize.PLAIN_ADDRESS), options.get(CoverArtSize.SQUARE));
        }
        // Cached by what the cover is, not by its full address: the host, credentials and salt in it
        // changed on every local <-> public switch, which fetched every cover again (GL-3)
        String key = MediaUrls.cacheKey(model, Preferences.getServerId());
        ObjectKey sourceKey = new ObjectKey(key != null ? key : model);
        if (options.get(CoverRetry.ARTIST_PHOTO)) {
            return new LoadData<>(sourceKey, new IPv6StreamFetcher(model, SubsonicHttpClient.getArtistPhotoClient(), true));
        }
        return new LoadData<>(sourceKey, new IPv6StreamFetcher(model, SubsonicHttpClient.getImageClient(), false,
                sized ? SubsonicHttpClient.getSlowCoverClient() : null));
    }

    static class IPv6StreamFetcher implements DataFetcher<InputStream> {
        // Read whole before Glide gets it (see loadData); a sized cover is far smaller
        private static final int BUFFERED_BYTES = 4 * 1024 * 1024;
        private static final int ERROR_REPLY_BYTES = 64 * 1024;

        private final String model;
        private final OkHttpClient client;
        private final boolean async;
        private final OkHttpClient patient;
        private volatile Call call;
        private volatile ResponseBody body;
        private volatile InputStream stream;

        IPv6StreamFetcher(String model, OkHttpClient client) {
            this(model, client, false);
        }

        /** @param async true to wait for the answer off Glide's download thread (artist photos) */
        IPv6StreamFetcher(String model, OkHttpClient client, boolean async) {
            this(model, client, async, null);
        }

        /**
         * @param patient for a cover asked for at its view's size: the client that asks once more, waiting
         *     longer, when the first answer took longer than {@code client} waits (code health PERF-2).
         *     A cover the server was still resizing then failed, and Glide's fallback downloaded the
         *     original instead (370–680 KB where the sized one is 50–200 KB): a genre page's first
         *     covers took about 20 s to fill on the emulator (2026-11-02).
         */
        IPv6StreamFetcher(String model, OkHttpClient client, boolean async, OkHttpClient patient) {
            this.model = model;
            this.client = client;
            this.async = async;
            this.patient = patient;
        }

        private static boolean timedOut(IOException e) {
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t instanceof java.io.InterruptedIOException) return true;
            }
            return false;
        }

        @Override
        public void loadData(@NonNull Priority priority, @NonNull DataCallback<? super InputStream> callback) {
            Request request;
            try {
                request = new Request.Builder().url(model).build();
            } catch (IllegalArgumentException e) {
                callback.onLoadFailed(new IOException("Not a valid address", e));
                return;
            }

            call = client.newCall(request);
            if (!async) {
                try {
                    deliver(call.execute(), callback);
                } catch (IOException e) {
                    if (patient != null && timedOut(e) && !call.isCanceled()) {
                        // Once more, waiting longer, off this download thread: the server usually
                        // has the resized cover by then (see the constructor)
                        enqueue(patient.newCall(request), callback);
                        return;
                    }
                    callback.onLoadFailed(CoverFailures.forException(e, call.isCanceled()));
                }
                return;
            }
            enqueue(call, callback);
        }

        private void enqueue(Call next, DataCallback<? super InputStream> callback) {
            call = next;
            // An artist photo may keep us waiting for a while (SubsonicHttpClient.artistPhotoClient):
            // it waits on OkHttp's threads, so Glide's few download threads (CustomGlideModule) go
            // on loading the other covers. Glide takes the answer on whatever thread it comes.
            next.enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call failed, @NonNull IOException e) {
                    callback.onLoadFailed(CoverFailures.forException(e, failed.isCanceled()));
                }

                @Override
                public void onResponse(@NonNull Call answered, @NonNull Response response) {
                    try {
                        deliver(response, callback);
                    } catch (IOException e) {
                        onFailure(answered, e);
                    }
                }
            });
        }

        private void deliver(Response response, DataCallback<? super InputStream> callback) throws IOException {
            body = response.body();
            // A failure isn't cached: the view shows our placeholder, and CoverRetry asks once
            // more for the ones that may pass by themselves (CoverFailures)
            if (!response.isSuccessful()) {
                callback.onLoadFailed(CoverFailures.forStatus(response));
                return;
            }
            if (response.cacheControl().noStore()) {
                callback.onLoadFailed(CoverFailures.standIn());
                return;
            }
            if (CoverFailures.isErrorReply(body.contentType())) {
                byte[] reply = readUpTo(body.byteStream(), ERROR_REPLY_BYTES);
                callback.onLoadFailed(CoverFailures.forErrorReply(new String(reply, StandardCharsets.UTF_8)));
                return;
            }

            // Read here, not as Glide decodes: a connection that dropped part way failed in the
            // decoder, which can draw the part it got as a cover that is then cached. Larger
            // originals stream the rest, as before.
            InputStream source = body.byteStream();
            byte[] head = readUpTo(source, BUFFERED_BYTES);
            stream = head.length < BUFFERED_BYTES
                    ? new ByteArrayInputStream(head)
                    : new SequenceInputStream(new ByteArrayInputStream(head), source);
            callback.onDataReady(stream);
        }

        private static byte[] readUpTo(InputStream source, int limit) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int read;
            while (out.size() < limit && (read = source.read(buffer, 0, Math.min(buffer.length, limit - out.size()))) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }

        @Override
        public void cleanup() {
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                }
            }
            if (body != null) {
                body.close();
            }
        }

        @Override
        public void cancel() {
            // A cover scrolled away before it arrived stops downloading, where HttpURLConnection
            // read it to the end for nothing
            Call current = call;
            if (current != null) {
                current.cancel();
            }
        }

        @NonNull
        @Override
        public Class<InputStream> getDataClass() {
            return InputStream.class;
        }

        @NonNull
        @Override
        public DataSource getDataSource() {
            return DataSource.REMOTE;
        }
    }

    public static class Factory implements ModelLoaderFactory<String, InputStream> {
        @NonNull
        @Override
        public ModelLoader<String, InputStream> build(@NonNull MultiModelLoaderFactory multiFactory) {
            return new IPv6StringLoader();
        }

        @Override
        public void teardown() {
            // No-op
        }
    }
}
