package com.cappielloantonio.tempo.testing;

import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import com.cappielloantonio.tempo.database.AppDatabase;

import org.mockito.MockedStatic;

import java.util.HashMap;
import java.util.Map;

/**
 * {@code AppDatabase.getInstance()} answers a database whose DAOs are Mockito mocks, one per DAO
 * type, so repositories that take their DAO in a field initializer can be built. Close it in
 * {@code @After}.
 */
public final class FakeDatabase implements AutoCloseable {
    private final Map<Class<?>, Object> daos = new HashMap<>();
    private final MockedStatic<AppDatabase> database;

    public FakeDatabase() {
        AppDatabase instance = mock(AppDatabase.class, invocation -> {
            Class<?> type = invocation.getMethod().getReturnType();
            if (type.getSimpleName().endsWith("Dao")) return dao(type);
            return RETURNS_DEFAULTS.answer(invocation);
        });
        database = mockStatic(AppDatabase.class);
        database.when(AppDatabase::getInstance).thenReturn(instance);
    }

    /** The mock behind {@code AppDatabase.getInstance().xDao()}, to stub or verify. */
    @SuppressWarnings("unchecked")
    public <T> T dao(Class<T> type) {
        return (T) daos.computeIfAbsent(type, t -> mock(t));
    }

    @Override
    public void close() {
        database.close();
    }
}
