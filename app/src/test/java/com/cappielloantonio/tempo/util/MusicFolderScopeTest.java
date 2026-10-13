package com.cappielloantonio.tempo.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mockStatic;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedStatic;

public class MusicFolderScopeTest {
    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private MockedStatic<Preferences> preferences;

    @Before
    public void setUp() {
        preferences = mockStatic(Preferences.class);
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn("1");
    }

    @After
    public void tearDown() {
        preferences.close();
    }

    @Test
    public void changedReportsEachSwitchOnce() {
        MusicFolderScope scope = new MusicFolderScope();
        assertFalse(scope.changed());

        preferences.when(Preferences::getActiveMusicFolderId).thenReturn(null);
        assertTrue(scope.changed());
        assertFalse(scope.changed());
    }

    @Test
    public void anAnswerFromBeforeASwitchIsDropped() {
        MusicFolderScope scope = new MusicFolderScope();
        MutableLiveData<String> target = new MutableLiveData<>();

        Observer<String> sentBefore = scope.setIfCurrent(target);
        preferences.when(Preferences::getActiveMusicFolderId).thenReturn("2");
        scope.changed();
        sentBefore.onChanged("old library");
        assertNull(target.getValue());

        scope.setIfCurrent(target).onChanged("new library");
        assertEquals("new library", target.getValue());
    }
}
