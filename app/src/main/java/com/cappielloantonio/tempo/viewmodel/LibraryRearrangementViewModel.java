package com.cappielloantonio.tempo.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.model.HomeSector;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.common.reflect.TypeToken;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.List;

/** The Library tab's sections, in the order and with the visibility the user chose, as Home's. */
public class LibraryRearrangementViewModel extends AndroidViewModel {
    private List<HomeSector> sectors;

    public LibraryRearrangementViewModel(@NonNull Application application) {
        super(application);
    }

    /** The list being rearranged while the dialog is open, else the saved arrangement. */
    @NonNull
    public List<HomeSector> getLibrarySectorList() {
        if (sectors == null || sectors.isEmpty()) sectors = arrangement(getApplication());
        return sectors;
    }

    public void orderSectorLiveListAfterSwap(List<HomeSector> sectors) {
        this.sectors = sectors;
    }

    public void saveLibrarySectorList(List<HomeSector> sectors) {
        Preferences.setLibrarySectorList(sectors);
    }

    public void resetLibrarySectorList() {
        Preferences.setLibrarySectorList(null);
    }

    public void closeDialog() {
        sectors = null;
    }

    /**
     * The saved arrangement, every section in it: one saved before a section existed gets it at the
     * end, shown, and one no longer known is dropped. Titles follow the current language.
     */
    @NonNull
    public static List<HomeSector> arrangement(Application application) {
        List<HomeSector> standard = standard(application);
        List<HomeSector> chosen = saved();
        if (chosen == null) return standard;

        List<HomeSector> sectors = new ArrayList<>();
        for (HomeSector sector : chosen) {
            HomeSector known = find(standard, sector.getId());
            if (known != null && find(sectors, known.getId()) == null) {
                sectors.add(new HomeSector(known.getId(), known.getSectorTitle(), sector.isVisible(), sectors.size() + 1));
            }
        }
        for (HomeSector known : standard) {
            if (find(sectors, known.getId()) == null) {
                sectors.add(new HomeSector(known.getId(), known.getSectorTitle(), true, sectors.size() + 1));
            }
        }
        return sectors;
    }

    /**
     * Whether the section is shown: a hidden one asks for nothing. One missing from the saved list
     * is shown, as {@link #arrangement} adds it.
     */
    public static boolean isShown(String id) {
        List<HomeSector> chosen = saved();
        HomeSector sector = chosen != null ? find(chosen, id) : null;
        return sector == null || sector.isVisible();
    }

    private static List<HomeSector> saved() {
        String saved = Preferences.getLibrarySectorList();
        if (saved == null || saved.equals("null")) return null;

        return new Gson().fromJson(saved, new TypeToken<List<HomeSector>>() {
        }.getType());
    }

    private static HomeSector find(List<HomeSector> sectors, String id) {
        for (HomeSector sector : sectors) {
            if (sector.getId().equals(id)) return sector;
        }
        return null;
    }

    // The layout's own order
    private static List<HomeSector> standard(Application application) {
        List<HomeSector> sectors = new ArrayList<>();

        sectors.add(new HomeSector(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY, application.getString(R.string.library_artists_az), true, 1));
        sectors.add(new HomeSector(Constants.LIBRARY_SECTOR_ALBUMS, application.getString(R.string.library_title_album), true, 2));
        sectors.add(new HomeSector(Constants.LIBRARY_SECTOR_ARTISTS, application.getString(R.string.library_title_artist), true, 3));
        sectors.add(new HomeSector(Constants.LIBRARY_SECTOR_GENRES, application.getString(R.string.library_title_genre), true, 4));
        // Above Playlists on a fresh install (smart playlists spec §1); a saved arrangement gets it at the end
        sectors.add(new HomeSector(Constants.LIBRARY_SECTOR_SMART_PLAYLISTS, application.getString(R.string.smart_section_title), true, 5));
        sectors.add(new HomeSector(Constants.LIBRARY_SECTOR_PLAYLISTS, application.getString(R.string.library_title_playlist), true, 6));
        // Moved from Home (owner, 2026-10-30); a saved arrangement gets it at the end, below Playlists unless moved
        sectors.add(new HomeSector(Constants.LIBRARY_SECTOR_SHARES, application.getString(R.string.home_title_shares), true, 7));

        return sectors;
    }
}
