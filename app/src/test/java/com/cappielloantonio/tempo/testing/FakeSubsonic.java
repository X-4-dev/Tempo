package com.cappielloantonio.tempo.testing;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.Subsonic;

import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import retrofit2.Call;
import retrofit2.http.GET;

/**
 * Stands in for the server: {@code App.getSubsonicClientInstance} (and the public-address client)
 * hand out a Subsonic whose every API method returns a {@link FakeCall}, recorded here in the order
 * the code under test built them. Close it in {@code @After}.
 */
public final class FakeSubsonic implements AutoCloseable {
    public final Subsonic subsonic;
    public final MockedStatic<App> app;

    private final List<FakeCall> calls = new ArrayList<>();
    private final Map<Class<?>, Object> clients = new HashMap<>();

    private final boolean ownsApp;

    public FakeSubsonic() {
        this(mockStatic(App.class), true);
    }

    /** On an App static mock the test already holds (it closes that one itself). */
    public FakeSubsonic(MockedStatic<App> app) {
        this(app, false);
    }

    private FakeSubsonic(MockedStatic<App> app, boolean ownsApp) {
        subsonic = mock(Subsonic.class, invocation -> {
            Class<?> type = invocation.getMethod().getReturnType();
            if (type.getSimpleName().endsWith("Service")) return clients.computeIfAbsent(type, this::client);
            return RETURNS_DEFAULTS.answer(invocation);
        });

        this.app = app;
        this.ownsApp = ownsApp;
        app.when(() -> App.getSubsonicClientInstance(anyBoolean())).thenReturn(subsonic);
        app.when(App::getSubsonicPublicClientInstance).thenReturn(subsonic);
        // A new server: no other server's playlists, and no request left waiting on one
        com.cappielloantonio.tempo.repository.PlaylistRepository.resetPlaylists();
    }

    private Object client(Class<?> type) {
        return mock(type, invocation -> {
            if (invocation.getMethod().getReturnType() != Call.class) return RETURNS_DEFAULTS.answer(invocation);

            // Named by the endpoint asked for (the @GET or @POST path), not the Java method: getAlbumList2InFolder
            // is a request to getAlbumList2, as tests count it
            GET get = invocation.getMethod().getAnnotation(GET.class);
            retrofit2.http.POST post = invocation.getMethod().getAnnotation(retrofit2.http.POST.class);
            String endpoint = get != null ? get.value() : post != null ? post.value() : invocation.getMethod().getName();
            FakeCall call = new FakeCall(endpoint, invocation.getArguments());
            calls.add(call);
            return call;
        });
    }

    /** Every request built through {@code method}, oldest first. */
    public List<FakeCall> calls(String method) {
        return calls.stream().filter(call -> call.method.equals(method)).collect(Collectors.toList());
    }

    public int count(String method) {
        return calls(method).size();
    }

    /** The one request built through {@code method}; fails the test if there were none or several. */
    public FakeCall only(String method) {
        List<FakeCall> matching = calls(method);
        assertEquals("requests to " + method + " in " + calls, 1, matching.size());
        return matching.get(0);
    }

    /** The newest request built through {@code method}. */
    public FakeCall last(String method) {
        List<FakeCall> matching = calls(method);
        if (matching.isEmpty()) throw new AssertionError("no request to " + method + " in " + calls);
        return matching.get(matching.size() - 1);
    }

    /** Every request built so far, by method name. */
    public List<String> methods() {
        return calls.stream().map(call -> call.method).collect(Collectors.toList());
    }

    @Override
    public void close() {
        if (ownsApp) app.close();
    }
}
