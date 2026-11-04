package com.cappielloantonio.tempo.testing;

import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import com.cappielloantonio.tempo.database.AppDatabase;
import com.cappielloantonio.tempo.database.DatabaseWorker;
import com.google.common.util.concurrent.MoreExecutors;

import org.mockito.MockedStatic;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/**
 * {@code AppDatabase.getInstance()} answers a database whose DAOs are Mockito mocks, one per DAO
 * type, so repositories that take their DAO in a field initializer can be built, and
 * {@link DatabaseWorker} runs the work inside each call. Close it in {@code @After}.
 */
public final class FakeDatabase implements AutoCloseable {
    private final java.util.concurrent.Executor mainThread;
    private final boolean failOnMainThread;
    private final Map<Class<?>, Object> daos = new HashMap<>();
    private final MockedStatic<AppDatabase> database;
    private final ExecutorService databaseThread;

    public FakeDatabase() {
        AppDatabase instance = mock(AppDatabase.class, invocation -> {
            Class<?> type = invocation.getMethod().getReturnType();
            if (type.getSimpleName().endsWith("Dao")) return dao(type);
            // A transaction runs its body, as the real database does
            if (invocation.getMethod().getName().equals("runInTransaction")) {
                Object body = invocation.getArgument(0);
                if (body instanceof Runnable) {
                    ((Runnable) body).run();
                    return null;
                }
                if (body instanceof java.util.concurrent.Callable) return ((java.util.concurrent.Callable<?>) body).call();
            }
            return RETURNS_DEFAULTS.answer(invocation);
        });
        database = mockStatic(AppDatabase.class);
        database.when(AppDatabase::getInstance).thenReturn(instance);
        // Repositories keep the database's DAOs: the app's are built again on this one (VM-1)
        com.cappielloantonio.tempo.AppContainer.install(null);
        databaseThread = DatabaseWorker.replaceExecutorForTesting(MoreExecutors.newDirectExecutorService());
        // Reads answer in place too, and from the test's thread, which may be the main one
        mainThread = DatabaseWorker.replaceMainThreadForTesting(MoreExecutors.directExecutor());
        failOnMainThread = DatabaseWorker.failOnMainThreadForTesting(false);
        com.cappielloantonio.tempo.repository.DownloadIndex.resetForTesting();
    }

    /** The mock behind {@code AppDatabase.getInstance().xDao()}, to stub or verify. */
    @SuppressWarnings("unchecked")
    public <T> T dao(Class<T> type) {
        return (T) daos.computeIfAbsent(type, t -> mock(t));
    }

    @Override
    public void close() {
        DatabaseWorker.replaceExecutorForTesting(databaseThread);
        DatabaseWorker.replaceMainThreadForTesting(mainThread);
        DatabaseWorker.failOnMainThreadForTesting(failOnMainThread);
        com.cappielloantonio.tempo.repository.DownloadIndex.resetForTesting();
        database.close();
        com.cappielloantonio.tempo.AppContainer.install(null);
    }
}
