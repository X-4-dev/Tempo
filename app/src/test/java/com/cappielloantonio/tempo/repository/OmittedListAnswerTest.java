package com.cappielloantonio.tempo.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.LiveData;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.Subsonic;
import com.cappielloantonio.tempo.subsonic.api.sharing.SharingService;
import com.cappielloantonio.tempo.subsonic.base.ApiResponse;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.subsonic.models.Shares;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.function.Consumer;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Servers leave a list element out when it is empty ({@code "shares": {}}). That is an answer, an
 * empty list, not a failure: the refreshes take only answers, so a deleted last share stayed on
 * screen.
 */
public class OmittedListAnswerTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private MockedStatic<App> app;
    private Call<ApiResponse> call;

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() {
        call = mock(Call.class);
        Subsonic subsonic = mock(Subsonic.class);
        SharingService sharing = mock(SharingService.class);
        when(subsonic.getSharingClient()).thenReturn(sharing);
        when(sharing.getShares()).thenReturn(call);

        app = mockStatic(App.class);
        app.when(() -> App.getSubsonicClientInstance(false)).thenReturn(subsonic);
    }

    @After
    public void tearDown() {
        app.close();
    }

    private void answer(Consumer<SubsonicResponse> fill) {
        SubsonicResponse subsonicResponse = new SubsonicResponse();
        subsonicResponse.setStatus(ResponseStatus.OK);
        fill.accept(subsonicResponse);
        ApiResponse body = new ApiResponse();
        body.setSubsonicResponse(subsonicResponse);
        callback().onResponse(call, Response.success(body));
    }

    private Callback<ApiResponse> callback() {
        @SuppressWarnings("unchecked") ArgumentCaptor<Callback<ApiResponse>> callback = ArgumentCaptor.forClass(Callback.class);
        verify(call).enqueue(callback.capture());
        return callback.getValue();
    }

    private static <T> void assertEmptyAnswer(LiveData<List<T>> request, List<T> placeholder) {
        assertNotNull(request.getValue());
        assertTrue(request.getValue().isEmpty());
        assertNotSame(placeholder, request.getValue());
    }

    @Test
    public void noSharesAnswersAnEmptyList() {
        LiveData<List<Share>> request = new SharingRepository().getShares();
        List<Share> placeholder = request.getValue();

        answer(response -> response.setShares(new Shares()));

        assertEmptyAnswer(request, placeholder);
    }

    @Test
    public void anAnswerWithoutTheElementAnswersNull() {
        LiveData<List<Share>> request = new SharingRepository().getShares();

        // A failed reply ("sharing is off") carries no "shares" at all: couldn't load, not "none"
        answer(response -> response.setStatus(ResponseStatus.FAILED));

        assertNull(request.getValue());
    }

    @Test
    public void aBodyWithoutASubsonicResponseAnswersNull() {
        LiveData<List<Share>> request = new SharingRepository().getShares();

        // A 200 whose JSON has no "subsonic-response", as from a proxy or captive portal
        callback().onResponse(call, Response.success(new ApiResponse()));

        assertNull(request.getValue());
    }
}
