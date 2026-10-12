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
import com.cappielloantonio.tempo.util.Preferences;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class IPv6StringLoader implements ModelLoader<String, InputStream> {
    private static final int DEFAULT_TIMEOUT_MS = 2500;
    private static final int MAX_REDIRECTS = 5;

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
        private InputStream stream;
        private HttpURLConnection connection;

        IPv6StreamFetcher(String model) {
            this.model = model;
        }

        @Override
        public void loadData(@NonNull Priority priority, @NonNull DataCallback<? super InputStream> callback) {
            try {
                URL url = new URL(model);

                // Redirects are followed here, as Glide's own fetcher does: HttpURLConnection
                // will not follow one that changes protocol (a proxy sending http to https)
                for (int redirects = 0; ; redirects++) {
                    connection = (HttpURLConnection) url.openConnection();
                    connection.setConnectTimeout(DEFAULT_TIMEOUT_MS);
                    connection.setReadTimeout(DEFAULT_TIMEOUT_MS);
                    connection.setUseCaches(true);
                    connection.setDoInput(true);
                    connection.setInstanceFollowRedirects(false);
                    connection.connect();

                    int status = connection.getResponseCode();
                    if (status / 100 == 2) break;

                    String location = connection.getHeaderField("Location");
                    if (status / 100 != 3 || location == null || location.isEmpty() || redirects >= MAX_REDIRECTS) {
                        callback.onLoadFailed(new IOException("Request failed with status code: " + status));
                        return;
                    }

                    connection.disconnect();
                    url = new URL(url, location);
                }

                stream = connection.getInputStream();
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
            if (connection != null) {
                connection.disconnect();
            }
        }

        @Override
        public void cancel() {
            // HttpURLConnection does not provide a direct cancel mechanism.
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