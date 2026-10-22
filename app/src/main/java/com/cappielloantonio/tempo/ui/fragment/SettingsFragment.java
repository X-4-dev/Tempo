package com.cappielloantonio.tempo.ui.fragment;

import android.content.Intent;
import android.media.audiofx.AudioEffect;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.InputFilter;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.lifecycle.Observer;
import androidx.navigation.NavDestination;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.scheduler.Requirements;
import androidx.media3.exoplayer.offline.DownloadService;
import androidx.media3.exoplayer.offline.DownloadManager;
import androidx.preference.ListPreference;
import androidx.preference.EditTextPreference;
import androidx.preference.Preference;
import androidx.preference.SeekBarPreference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceScreen;
import androidx.preference.TwoStatePreference;

import com.cappielloantonio.tempo.BuildConfig;
import com.cappielloantonio.tempo.library.sync.DebugSync;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import kotlin.Unit;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.FragmentSettingsBinding;
import com.cappielloantonio.tempo.helper.ThemeHelper;
import com.cappielloantonio.tempo.interfaces.DialogClickCallback;
import com.cappielloantonio.tempo.interfaces.ScanCallback;
import com.cappielloantonio.tempo.ui.activity.MainActivity;
import com.cappielloantonio.tempo.service.MediaService;
import com.cappielloantonio.tempo.service.DownloaderService;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;
import com.cappielloantonio.tempo.ui.dialog.DeleteDownloadStorageDialog;
import com.cappielloantonio.tempo.ui.dialog.DownloadStorageDialog;
import com.cappielloantonio.tempo.ui.dialog.StarredSyncDialog;
import com.cappielloantonio.tempo.ui.dialog.StreamingCacheStorageDialog;
import com.cappielloantonio.tempo.util.BottomBars;
import com.cappielloantonio.tempo.util.NavigationUtil;
import com.cappielloantonio.tempo.util.DownloadUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.cappielloantonio.tempo.util.StarredSync;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.MainViewModel;
import com.cappielloantonio.tempo.viewmodel.SettingViewModel;

import java.util.Locale;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;

/**
 * Settings: a list of topics (Server &amp; account, Library, Appearance…), each opening its own
 * screen. Every screen is this fragment on res/xml/global_preferences.xml, with the topic's key as
 * the preference root ({@link #argsFor}); the list itself has no root key.
 */
@OptIn(markerClass = UnstableApi.class)
public class SettingsFragment extends PreferenceFragmentCompat {
    private static final String TAG = "SettingsFragment";

    // The topics' keys in global_preferences.xml
    public static final String SCREEN_SERVER = "settings_server";
    public static final String SCREEN_LIBRARY = "settings_library";
    public static final String SCREEN_ABOUT = "settings_about";

    private static final String COVER_CORNERS_OFF = "off";

    /** Opens Settings on one topic's screen, e.g. {@link #SCREEN_LIBRARY}. */
    public static Bundle argsFor(String screenKey) {
        Bundle args = new Bundle();
        args.putString(ARG_PREFERENCE_ROOT, screenKey);
        return args;
    }

    private MainActivity activity;
    private SettingViewModel settingViewModel;
    private MainViewModel mainViewModel;

    private ActivityResultLauncher<Intent> someActivityResultLauncher;

    // B15: the folder observer is attached once per view
    private boolean musicFoldersObserved = false;
    // Settings › Local library, bound once per view
    private LocalLibrarySettings localLibrarySettings;

    // Null until the server answers with its folder list
    private Integer musicFolderCount = null;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        someActivityResultLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                });

        listenForStarredSyncCancel();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        activity = (MainActivity) getActivity();

        FragmentSettingsBinding bind = FragmentSettingsBinding.inflate(inflater, container, false);
        View list = super.onCreateView(inflater, bind.settingsListContainer, savedInstanceState);
        bind.settingsListContainer.addView(list);
        settingViewModel = new ViewModelProvider(requireActivity()).get(SettingViewModel.class);
        mainViewModel = new ViewModelProvider(requireActivity()).get(MainViewModel.class);

        getListView().setPadding(0, 0, 0, (int) getResources().getDimension(R.dimen.global_padding_bottom));
        getListView().setClipToPadding(false);
        // Ends just above the mini-player instead (BottomBars)
        getListView().setTag(BottomBars.PADDING);

        bind.settingsToolbar.setTitle(getPreferenceScreen().getTitle());
        bind.settingsToolbar.setNavigationOnClickListener(v -> activity.navController.navigateUp());

        return bind.getRoot();
    }

    @Override
    public void onStart() {
        super.onStart();
        activity.setBottomNavigationBarVisibility(false);
        activity.setBottomSheetVisibility(false);
    }

    @Override
    public void onResume() {
        super.onResume();

        // The topic list holds every screen's rows too, so the list itself only fills in its summaries
        if (isTopicList()) {
            setTopicSummaries();
            return;
        }

        // Each of these does nothing on a screen without its rows
        setStreamingCacheSize();
        setAppLanguage();
        setMusicLibrary();
        setVersion();
        setCoverCorners();
        setValueSummaries();

        actionLogout();
        actionScan();
        actionDebugFullScan();
        if (localLibrarySettings == null && findPreference("local_library_status") != null) {
            localLibrarySettings = new LocalLibrarySettings(this);
            localLibrarySettings.bind();
        }
        if (localLibrarySettings != null) localLibrarySettings.onResume();
        actionDownloadWifiOnly();
        actionNetworkPingTimeout();
        actionSyncStarred("sync_starred_tracks_for_offline_use", StarredSync.Kind.TRACKS);
        actionSyncStarred("sync_starred_albums_for_offline_use", StarredSync.Kind.ALBUMS);
        actionSyncStarred("sync_starred_artists_for_offline_use", StarredSync.Kind.ARTISTS);
        actionChangeStreamingCacheStorage();
        actionChangeDownloadStorage();
        actionDeleteDownloadStorage();
        actionKeepScreenOn();

        checkVisibility();
    }

    @Override
    public void onStop() {
        super.onStop();
        // Going from one Settings screen to another, the next one keeps the mini player hidden
        NavDestination shown = activity.navController.getCurrentDestination();
        if (shown == null || shown.getId() != R.id.settingsFragment) {
            activity.setBottomSheetVisibility(true);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // The flag means "this view already has the observer"
        musicFoldersObserved = false;
        localLibrarySettings = null;
        scanStatusHandler.removeCallbacksAndMessages(null);
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.global_preferences, rootKey);

        ListPreference themePreference = findPreference(Preferences.THEME);
        if (themePreference != null) {
            themePreference.setOnPreferenceChangeListener(
                    (preference, newValue) -> {
                        String themeOption = (String) newValue;
                        ThemeHelper.applyTheme(themeOption);
                        return true;
                    });
        }
    }

    // A topic row opens that topic as its own Settings page, so Back returns to the list
    @Override
    public void onNavigateToScreen(@NonNull PreferenceScreen preferenceScreen) {
        NavigationUtil.navigate(this, R.id.settingsFragment, argsFor(preferenceScreen.getKey()));
    }

    private boolean isTopicList() {
        return getArguments() == null || getArguments().getString(ARG_PREFERENCE_ROOT) == null;
    }

    // The topics whose summary says what is set rather than what is inside
    private void setTopicSummaries() {
        Preference server = findPreference(SCREEN_SERVER);
        String user = Preferences.getUser();
        String address = Preferences.getServer();
        if (server != null && user != null && address != null) {
            String host = Uri.parse(address).getHost();
            server.setSummary(getString(R.string.prefs_screen_server_summary, user, host != null ? host : address));
        }

        Preference about = findPreference(SCREEN_ABOUT);
        if (about != null) about.setSummary(getString(R.string.prefs_screen_about_summary, BuildConfig.VERSION_NAME));
    }

    // Rows this device or server has no use for are hidden. Anything that changes what a check
    // decides calls this, not the check.
    private void checkVisibility() {
        checkEqualizer();
        checkCacheStorage();
        checkStorage();
        checkMusicLibrary();
    }

    // Rows whose summary is their current value, with what it means after it
    private void setValueSummaries() {
        ListPreference precache = findPreference("precache_tracks_count");
        if (precache != null) precache.setSummaryProvider(entryThen(R.string.prefs_precache_summary));

        ListPreference buffering = findPreference("buffering_strategy");
        if (buffering != null) buffering.setSummaryProvider(entryThen(R.string.prefs_buffering_summary));

        ListPreference replayGain = findPreference("replay_gain_mode");
        if (replayGain != null) replayGain.setSummaryProvider(entryThen(R.string.prefs_replay_gain_summary));

        EditTextPreference timeout = findPreference("network_ping_timeout_base");
        if (timeout != null) {
            timeout.setSummaryProvider(preference -> getString(R.string.prefs_timeout_summary, ((EditTextPreference) preference).getText()));
        }

        // A seek bar saves without refreshing its summary, so the listener writes it
        SeekBarPreference minRating = findPreference("min_star_rating");
        if (minRating != null) {
            minRating.setSummary(minRatingSummary(minRating.getValue()));
            minRating.setOnPreferenceChangeListener((preference, newValue) -> {
                preference.setSummary(minRatingSummary((Integer) newValue));
                return true;
            });
        }
    }

    private Preference.SummaryProvider<ListPreference> entryThen(@StringRes int format) {
        return preference -> {
            CharSequence entry = preference.getEntry();
            return entry != null ? getString(format, entry) : null;
        };
    }

    private String minRatingSummary(int stars) {
        return stars == 0 ? getString(R.string.prefs_min_rating_off) : getString(R.string.prefs_min_rating_on, stars);
    }

    // One choice for the two saved values: rounded_corner, and rounded_corner_size when it is on
    private void setCoverCorners() {
        ListPreference corners = findPreference("cover_corners");
        if (corners == null) return;

        corners.setValue(Preferences.isCornerRoundingEnabled()
                ? String.valueOf(Preferences.getRoundedCornerSize())
                : COVER_CORNERS_OFF);
        corners.setSummaryProvider(entryThen(R.string.prefs_corners_summary));
        corners.setOnPreferenceChangeListener((preference, newValue) -> {
            Preferences.setCoverCorners(COVER_CORNERS_OFF.equals(newValue) ? null : Integer.valueOf((String) newValue));
            return true;
        });
    }

    private void checkEqualizer() {
        Preference equalizer = findPreference("equalizer");

        if (equalizer == null) return;

        Intent intent = new Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL);

        if ((intent.resolveActivity(requireActivity().getPackageManager()) != null)) {
            equalizer.setOnPreferenceClickListener(preference -> {
                // The player's session, so the equalizer changes what is playing straight away
                int audioSessionId = MediaService.getAudioSessionId();
                if (audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                    intent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId);
                }
                intent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, requireContext().getPackageName());
                intent.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC);
                someActivityResultLauncher.launch(intent);
                return true;
            });
        } else {
            equalizer.setVisible(false);
        }
    }

    private void checkCacheStorage() {
        Preference storage = findPreference("streaming_cache_storage");

        if (storage == null) return;

        try {
            if (requireContext().getExternalFilesDirs(null)[1] == null) {
                storage.setVisible(false);
            } else {
                storage.setSummary(Preferences.getDownloadStoragePreference() == 0 ? R.string.download_storage_internal_dialog_negative_button : R.string.download_storage_external_dialog_positive_button);
            }
        } catch (Exception exception) {
            storage.setVisible(false);
        }
    }

    private void checkStorage() {
        Preference storage = findPreference("download_storage");

        if (storage == null) return;

        try {
            if (requireContext().getExternalFilesDirs(null)[1] == null) {
                storage.setVisible(false);
            } else {
                storage.setSummary(Preferences.getDownloadStoragePreference() == 0 ? R.string.download_storage_internal_dialog_negative_button : R.string.download_storage_external_dialog_positive_button);
            }
        } catch (Exception exception) {
            storage.setVisible(false);
        }
    }

    private void setStreamingCacheSize() {
        ListPreference streamingCachePreference = findPreference("streaming_cache_size");

        if (streamingCachePreference != null) {
            streamingCachePreference.setSummaryProvider(new Preference.SummaryProvider<ListPreference>() {
                @Nullable
                @Override
                public CharSequence provideSummary(@NonNull ListPreference preference) {
                    CharSequence entry = preference.getEntry();

                    if (entry == null) return null;

                    long currentSizeMb = DownloadUtil.getStreamingCacheSize(requireActivity()) / (1024 * 1024);

                    return getString(R.string.settings_summary_streaming_cache_size, entry, String.valueOf(currentSizeMb));
                }
            });
        }
    }

    private void setAppLanguage() {
        ListPreference localePref = (ListPreference) findPreference("language");
        if (localePref == null) return;

        Map<String, String> locales = UIUtil.getLangPreferenceDropdownEntries(requireContext());

        CharSequence[] entries = locales.keySet().toArray(new CharSequence[locales.size()]);
        CharSequence[] entryValues = locales.values().toArray(new CharSequence[locales.size()]);

        localePref.setEntries(entries);
        localePref.setEntryValues(entryValues);

        String value = localePref.getValue();
        if ("default".equals(value)) {
            localePref.setSummary(requireContext().getString(R.string.settings_system_language));
        } else {
            localePref.setSummary(Locale.forLanguageTag(value).getDisplayName());
        }

        localePref.setOnPreferenceChangeListener((preference, newValue) -> {
            if ("default".equals(newValue)) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList());
                preference.setSummary(requireContext().getString(R.string.settings_system_language));
            } else {
                LocaleListCompat appLocale = LocaleListCompat.forLanguageTags((String) newValue);
                AppCompatDelegate.setApplicationLocales(appLocale);
                preference.setSummary(Locale.forLanguageTag((String) newValue).getDisplayName());
            }
            return true;
        });
    }

    // B15 (Tempus 67a1a92a): General > "Music library" scopes browsing and search to one of the
    // server's music folders, or all of them (the default)
    private void setMusicLibrary() {
        ListPreference libraryPref = findPreference("active_music_folder_id");
        if (libraryPref == null) return;

        // Opening a ListPreference whose entries are still null throws, and the server folders are
        // asynchronous and may never arrive, so seed the one entry that needs no server.
        if (libraryPref.getEntries() == null) {
            libraryPref.setEntries(new CharSequence[]{getString(R.string.settings_music_library_all)});
            libraryPref.setEntryValues(new CharSequence[]{Preferences.MUSIC_FOLDER_ALL});
        }

        // The widget's own key is shared by every server; show this server's choice
        String activeMusicFolderId = Preferences.getActiveMusicFolderId();
        libraryPref.setValue(activeMusicFolderId != null ? activeMusicFolderId : Preferences.MUSIC_FOLDER_ALL);

        // Shown or hidden by checkVisibility, which onResume runs after this
        setMusicLibrarySummary(libraryPref);

        libraryPref.setOnPreferenceChangeListener((preference, newValue) -> {
            libraryPref.setValue((String) newValue);
            mainViewModel.setActiveMusicFolderId((String) newValue);
            setMusicLibrarySummary(libraryPref);
            return true;
        });

        // onResume runs this on every return; ask the server once per view
        if (musicFoldersObserved) return;
        musicFoldersObserved = true;

        settingViewModel.getMusicFolders(getViewLifecycleOwner()).observe(getViewLifecycleOwner(), musicFolderObserver);
    }

    private final Observer<List<MusicFolder>> musicFolderObserver = new Observer<List<MusicFolder>>() {
        @Override
        public void onChanged(List<MusicFolder> folders) {
            ListPreference libraryPref = findPreference("active_music_folder_id");
            if (libraryPref == null || folders == null) return;

            List<CharSequence> entries = new ArrayList<>();
            List<CharSequence> entryValues = new ArrayList<>();

            entries.add(getString(R.string.settings_music_library_all));
            entryValues.add(Preferences.MUSIC_FOLDER_ALL);

            List<String> ids = new ArrayList<>();
            for (MusicFolder folder : folders) {
                if (folder.getId() == null) continue;
                ids.add(folder.getId());
                entries.add(folder.getName() != null ? folder.getName() : folder.getId());
                entryValues.add(folder.getId());
            }

            libraryPref.setEntries(entries.toArray(new CharSequence[0]));
            libraryPref.setEntryValues(entryValues.toArray(new CharSequence[0]));

            // A library removed, or one this account can no longer see, leaves a stale id that
            // would filter everything away. Discarding the choice takes positive evidence: other
            // libraries came back and this one was not among them.
            String storedMusicFolderId = Preferences.getActiveMusicFolderId();
            if (storedMusicFolderId != null && !ids.isEmpty() && !ids.contains(storedMusicFolderId)) {
                libraryPref.setValue(Preferences.MUSIC_FOLDER_ALL);
                mainViewModel.setActiveMusicFolderId(null);
            }

            musicFolderCount = ids.size();
            checkVisibility();
            setMusicLibrarySummary(libraryPref);
        }
    };

    // Below two libraries there is nothing to choose between. Still shown while a filter is in
    // force (the only way to clear it) and before the server has answered.
    private void checkMusicLibrary() {
        Preference libraryPref = findPreference("active_music_folder_id");
        if (libraryPref == null) return;

        libraryPref.setVisible(musicFolderCount == null
                || musicFolderCount > 1
                || Preferences.getActiveMusicFolderId() != null);
    }

    private void setMusicLibrarySummary(ListPreference libraryPref) {
        CharSequence entry = libraryPref.getEntry();
        if (entry != null) {
            libraryPref.setSummary(entry);
            return;
        }

        // The value is not among the entries yet: name the id rather than claim "all libraries"
        String activeMusicFolderId = Preferences.getActiveMusicFolderId();
        libraryPref.setSummary(activeMusicFolderId != null
                ? activeMusicFolderId
                : getString(R.string.settings_music_library_all));
    }

    private void setVersion() {
        if (findPreference("version") == null) return;
        findPreference("version").setSummary(BuildConfig.VERSION_NAME);
    }

    private void actionLogout() {
        if (findPreference("logout") == null) return;
        findPreference("logout").setOnPreferenceClickListener(preference -> {
            activity.quit();
            return true;
        });
    }

    // The library sync prototype's measuring run, in debug builds only (DebugSync)
    private void actionDebugFullScan() {
        Preference preference = findPreference("library_debug_full_scan");
        if (preference == null || !BuildConfig.DEBUG) return;
        preference.setVisible(true);
        preference.setOnPreferenceClickListener(p -> {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Library Full Scan")
                    .setItems(new CharSequence[]{"First 100,000 songs", "All songs", "Resume the last run"}, (dialog, which) ->
                            DebugSync.INSTANCE.runFullScan(requireContext(), which == 0 ? 100_000 : null, which == 2, message -> {
                                activity.runOnUiThread(() -> {
                                    if (!isViewGone()) preference.setSummary(message);
                                });
                                return Unit.INSTANCE;
                            }))
                    .show();
            return true;
        });
    }

    private void actionScan() {
        if (findPreference("scan_library") == null) return;
        findPreference("scan_library").setOnPreferenceClickListener(preference -> {
            settingViewModel.launchScan(new ScanCallback() {
                @Override
                public void onError(Exception exception) {
                    if (isViewGone()) return;
                    findPreference("scan_library").setSummary(exception.getMessage());
                }

                @Override
                public void onSuccess(boolean isScanning, long count) {
                    // As in getScanStatus: polling must not start for a page that has gone.
                    if (isViewGone()) return;
                    findPreference("scan_library").setSummary(getString(R.string.settings_scan_result, count));
                    if (isScanning) scheduleScanStatus();
                }
            });

            return true;
        });
    }

    // B18 (Tempus 0a80e9ed): running and queued downloads follow the switch at once. The value is
    // saved by the switch itself; the download service gets it here, and DownloadUtil at start
    private void actionDownloadWifiOnly() {
        Preference preference = findPreference("download_wifi_only");
        if (preference == null) return;

        preference.setOnPreferenceChangeListener((pref, newValue) -> {
            Requirements requirements = Boolean.TRUE.equals(newValue)
                    ? new Requirements(Requirements.NETWORK_UNMETERED)
                    : DownloadManager.DEFAULT_REQUIREMENTS;
            DownloadService.sendSetRequirements(requireContext(), DownloaderService.class, requirements, false);
            return true;
        });
    }

    // B19 (Tempus 8d215a7f): whole seconds, at least 1
    private void actionNetworkPingTimeout() {
        EditTextPreference preference = findPreference("network_ping_timeout_base");
        if (preference == null) return;

        preference.setOnBindEditTextListener(editText -> {
            editText.setInputType(InputType.TYPE_CLASS_NUMBER);
            editText.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2)});
        });
        preference.setOnPreferenceChangeListener((pref, newValue) -> {
            try {
                return Integer.parseInt(String.valueOf(newValue).trim()) >= 1;
            } catch (NumberFormatException e) {
                return false;
            }
        });
    }

    // B20: the sync of starred tracks, albums and artists asks first; Cancel in its dialog turns
    // the switch back off (Tempus e24063e4)
    private void actionSyncStarred(String key, StarredSync.Kind kind) {
        if (findPreference(key) == null) return;
        findPreference(key).setOnPreferenceChangeListener((preference, newValue) -> {
            if (Boolean.TRUE.equals(newValue)) {
                StarredSyncDialog.newInstance(kind).show(getChildFragmentManager(), null);
            }
            return true;
        });
    }

    private void listenForStarredSyncCancel() {
        getChildFragmentManager().setFragmentResultListener(StarredSyncDialog.REQUEST_CANCELLED, this, (requestKey, result) -> {
            String key;
            switch (StarredSync.Kind.valueOf(result.getString(StarredSyncDialog.ARG_KIND))) {
                case ALBUMS:
                    key = "sync_starred_albums_for_offline_use";
                    break;
                case ARTISTS:
                    key = "sync_starred_artists_for_offline_use";
                    break;
                default:
                    key = "sync_starred_tracks_for_offline_use";
                    break;
            }
            TwoStatePreference preference = findPreference(key);
            if (preference != null) preference.setChecked(false);
        });
    }

    private void actionChangeStreamingCacheStorage() {
        if (findPreference("streaming_cache_storage") == null) return;
        findPreference("streaming_cache_storage").setOnPreferenceClickListener(preference -> {
            StreamingCacheStorageDialog dialog = new StreamingCacheStorageDialog(new DialogClickCallback() {
                @Override
                public void onPositiveClick() {
                    findPreference("streaming_cache_storage").setSummary(R.string.streaming_cache_storage_external_dialog_positive_button);
                }

                @Override
                public void onNegativeClick() {
                    findPreference("streaming_cache_storage").setSummary(R.string.streaming_cache_storage_internal_dialog_negative_button);
                }
            });
            dialog.show(activity.getSupportFragmentManager(), null);
            return true;
        });
    }

    private void actionChangeDownloadStorage() {
        if (findPreference("download_storage") == null) return;
        findPreference("download_storage").setOnPreferenceClickListener(preference -> {
            DownloadStorageDialog dialog = new DownloadStorageDialog(new DialogClickCallback() {
                @Override
                public void onPositiveClick() {
                    findPreference("download_storage").setSummary(R.string.download_storage_external_dialog_positive_button);
                }

                @Override
                public void onNegativeClick() {
                    findPreference("download_storage").setSummary(R.string.download_storage_internal_dialog_negative_button);
                }
            });
            dialog.show(activity.getSupportFragmentManager(), null);
            return true;
        });
    }

    private void actionDeleteDownloadStorage() {
        if (findPreference("delete_download_storage") == null) return;
        findPreference("delete_download_storage").setOnPreferenceClickListener(preference -> {
            DeleteDownloadStorageDialog dialog = new DeleteDownloadStorageDialog();
            dialog.show(activity.getSupportFragmentManager(), null);
            return true;
        });
    }

    // While a scan runs, its status is checked this often. The next check used to go out as soon
    // as the last answered, back to back for the whole scan.
    private static final long SCAN_STATUS_INTERVAL_MS = 2000;
    private final Handler scanStatusHandler = new Handler(Looper.getMainLooper());

    /**
     * True once the page is gone. isAdded alone stays true while Settings sits on the back stack
     * without a view, so an answer arriving then would schedule the next check after
     * onDestroyView had stopped the polling.
     */
    private boolean isViewGone() {
        return !isAdded() || getView() == null;
    }

    private void scheduleScanStatus() {
        scanStatusHandler.removeCallbacksAndMessages(null);
        scanStatusHandler.postDelayed(this::getScanStatus, SCAN_STATUS_INTERVAL_MS);
    }

    private void getScanStatus() {
        settingViewModel.getScanStatus(new ScanCallback() {
            @Override
            public void onError(Exception exception) {
                if (isViewGone()) return;
                findPreference("scan_library").setSummary(exception.getMessage());
            }

            @Override
            public void onSuccess(boolean isScanning, long count) {
                // Stops once the page is gone; reopening Settings shows the last count.
                if (isViewGone()) return;
                findPreference("scan_library").setSummary(getString(R.string.settings_scan_result, count));
                if (isScanning) scheduleScanStatus();
            }
        });
    }

    private void actionKeepScreenOn() {
        if (findPreference("always_on_display") == null) return;
        findPreference("always_on_display").setOnPreferenceChangeListener((preference, newValue) -> {
            if (newValue instanceof Boolean) {
                if ((Boolean) newValue) {
                    activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } else {
                    activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
            }
            return true;
        });
    }
}
