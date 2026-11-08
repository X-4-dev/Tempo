package com.cappielloantonio.tempo.testing;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import com.cappielloantonio.tempo.App;

import org.mockito.MockedStatic;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * In-memory SharedPreferences, for the code that reads {@code App.getInstance().getPreferences()}
 * (all of Preferences). Writes apply at once, as apply() would for the next read.
 */
public final class FakePreferences implements SharedPreferences {
    private final Map<String, Object> values = new HashMap<>();

    /** Makes {@code App.getInstance()} on an already mocked App answer an App with these preferences. */
    public static FakePreferences installOn(MockedStatic<App> app) {
        FakePreferences preferences = new FakePreferences();
        App instance = mock(App.class);
        when(instance.getPreferences()).thenReturn(preferences);
        when(instance.getSecrets()).thenReturn(preferences);
        app.when(App::getInstance).thenReturn(instance);
        return preferences;
    }

    @Override
    public Map<String, ?> getAll() {
        return new HashMap<>(values);
    }

    @Nullable
    @Override
    public String getString(String key, @Nullable String defValue) {
        return values.containsKey(key) ? (String) values.get(key) : defValue;
    }

    @SuppressWarnings("unchecked")
    @Nullable
    @Override
    public Set<String> getStringSet(String key, @Nullable Set<String> defValues) {
        return values.containsKey(key) ? (Set<String>) values.get(key) : defValues;
    }

    @Override
    public int getInt(String key, int defValue) {
        return values.containsKey(key) ? (Integer) values.get(key) : defValue;
    }

    @Override
    public long getLong(String key, long defValue) {
        return values.containsKey(key) ? (Long) values.get(key) : defValue;
    }

    @Override
    public float getFloat(String key, float defValue) {
        return values.containsKey(key) ? (Float) values.get(key) : defValue;
    }

    @Override
    public boolean getBoolean(String key, boolean defValue) {
        return values.containsKey(key) ? (Boolean) values.get(key) : defValue;
    }

    @Override
    public boolean contains(String key) {
        return values.containsKey(key);
    }

    @Override
    public Editor edit() {
        return new FakeEditor();
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
    }

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
    }

    private final class FakeEditor implements Editor {
        private final Map<String, Object> changes = new HashMap<>();
        private final Set<String> removed = new HashSet<>();
        private boolean clear;

        private Editor put(String key, Object value) {
            // As Android: putting null removes the key
            if (value == null) removed.add(key);
            else changes.put(key, value);
            return this;
        }

        @Override
        public Editor putString(String key, @Nullable String value) {
            return put(key, value);
        }

        @Override
        public Editor putStringSet(String key, @Nullable Set<String> values) {
            return put(key, values);
        }

        @Override
        public Editor putInt(String key, int value) {
            return put(key, value);
        }

        @Override
        public Editor putLong(String key, long value) {
            return put(key, value);
        }

        @Override
        public Editor putFloat(String key, float value) {
            return put(key, value);
        }

        @Override
        public Editor putBoolean(String key, boolean value) {
            return put(key, value);
        }

        @Override
        public Editor remove(String key) {
            removed.add(key);
            return this;
        }

        @Override
        public Editor clear() {
            clear = true;
            return this;
        }

        @Override
        public boolean commit() {
            if (clear) values.clear();
            for (String key : removed) values.remove(key);
            values.putAll(changes);
            return true;
        }

        @Override
        public void apply() {
            commit();
        }
    }
}
