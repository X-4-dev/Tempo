package com.cappielloantonio.tempo.glide;

import androidx.annotation.NonNull;

import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.HttpException;
import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;
import com.bumptech.glide.signature.ObjectKey;
import com.bumptech.glide.util.ContentLengthInputStream;
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient;
import com.cappielloantonio.tempo.util.Preferences;

import java.io.IOException;
import java.io.InputStream;

import okhttp3.Call;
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
        if (CoverArtSize.isCoverArtUrl(model)) {
            model = CoverArtSize.forRequest(model, width, height, Preferences.getImageSize(), options.get(CoverArtSize.PLAIN_ADDRESS));
        }
        return new LoadData<>(new ObjectKey(model), new IPv6StreamFetcher(model));
    }

    private static class IPv6StreamFetcher implements DataFetcher<InputStream> {
        private final String model;
        private volatile Call call;
        private ResponseBody body;
        private InputStream stream;

        IPv6StreamFetcher(String model) {
            this.model = model;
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

            call = SubsonicHttpClient.getImageClient().newCall(request);
            try {
                Response response = call.execute();
                body = response.body();
                if (!response.isSuccessful()) {
                    callback.onLoadFailed(new HttpException("Request failed with status code: " + response.code(), response.code()));
                    return;
                }

                stream = ContentLengthInputStream.obtain(body.byteStream(), body.contentLength());
                callback.onDataReady(stream);
            } catch (IOException e) {
                callback.onLoadFailed(e);
            }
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
