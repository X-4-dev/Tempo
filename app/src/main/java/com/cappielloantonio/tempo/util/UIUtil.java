package com.cappielloantonio.tempo.util;

import android.content.Context;
import android.content.res.TypedArray;
import android.os.Bundle;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;

import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.PluralsRes;
import androidx.annotation.StringRes;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.os.LocaleListCompat;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.DividerItemDecoration;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.Artist;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Directory;
import com.cappielloantonio.tempo.subsonic.models.Genre;
import com.cappielloantonio.tempo.subsonic.models.MusicFolder;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.subsonic.models.Share;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class UIUtil {
    /**
     * Shows {@code title} in a page's toolbar that {@link AppCompatActivity#setSupportActionBar} made
     * the activity's action bar. Set on the toolbar alone, the title gave way to the activity's own
     * ("Tempo") when the activity was re-created, and on some pages at once (code health UI-B5a):
     * the action bar takes the window title unless its own title was set, which this does.
     */
    public static void setPageTitle(AppCompatActivity activity, Toolbar toolbar, @Nullable CharSequence title) {
        toolbar.setTitle(title);
        ActionBar bar = activity.getSupportActionBar();
        if (bar != null) bar.setTitle(title);
    }

    /** As {@link #setPageTitle(AppCompatActivity, Toolbar, CharSequence)}, from a string resource. */
    public static void setPageTitle(AppCompatActivity activity, Toolbar toolbar, @StringRes int title) {
        setPageTitle(activity, toolbar, activity.getString(title));
    }

    /**
     * True if a navigation argument came back empty after the process was killed and the screen
     * restored. Most of Tempo's Subsonic models are @Parcelize classes whose properties live in the
     * class body, and Parcelize only writes primary-constructor properties, so such an object
     * survives normal navigation (the Bundle stays in memory) but is restored with every field null.
     * Checks each value in the bundle (and in lists) by the field its screen cannot work without.
     */
    @SuppressWarnings("deprecation")
    public static boolean hasLostArguments(Bundle args) {
        for (String key : args.keySet()) {
            Object value = args.get(key);
            if (value instanceof List) {
                for (Object item : (List<?>) value) {
                    if (isRestoredEmpty(item)) return true;
                }
            } else if (isRestoredEmpty(value)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isRestoredEmpty(Object value) {
        if (value instanceof AlbumID3) return ((AlbumID3) value).getId() == null;
        if (value instanceof ArtistID3) return ((ArtistID3) value).getId() == null;
        if (value instanceof Artist) return ((Artist) value).getId() == null;
        if (value instanceof Playlist) return ((Playlist) value).getName() == null; // id survives, name does not
        if (value instanceof Share) return ((Share) value).getId() == null;
        if (value instanceof Genre) return ((Genre) value).getGenre() == null;
        if (value instanceof MusicFolder) return ((MusicFolder) value).getId() == null;
        if (value instanceof Directory) return ((Directory) value).getId() == null;
        // A Queue, Download or Chronology row parcels its id alone; a plain Child parcels whole (DATA-3)
        if (value instanceof Child && value.getClass() != Child.class) return ((Child) value).getTitle() == null;
        return false;
    }

    /**
     * Leaves a destination that cannot be shown, e.g. because its arguments were lost when the
     * process was killed and the fragment restored. Posted to the view: during restoration the
     * fragment's view is created before MainActivity has set up its NavController, so navigating
     * synchronously from onCreateView does nothing and leaves a blank page.
     */
    public static void navigateUpWhenReady(Fragment fragment, View view) {
        // The page is being left; don't let its empty placeholders show while the navigation waits
        // for the main thread, which can be busy for a while during a cold restore
        view.setVisibility(View.INVISIBLE);
        view.post(() -> {
            if (fragment.isAdded()) NavHostFragment.findNavController(fragment).navigateUp();
        });
    }

    /**
     * Shows a page section while it has items and hides it while it has none or isn't loaded
     * (null). Called from view-lifecycle observers, which are removed before a fragment's binding.
     *
     * @return whether there is a list to give the section's adapter, empty or not
     */
    public static boolean showSection(View section, @Nullable List<?> items) {
        section.setVisibility(items != null && !items.isEmpty() ? View.VISIBLE : View.GONE);
        return items != null;
    }

    /**
     * A See all page's count under its title ("181,832 albums"), in the plural given; hidden while
     * the count is unknown (zero).
     */
    public static void showCount(TextView label, @PluralsRes int plural, int count) {
        label.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        if (count > 0) label.setText(label.getResources().getQuantityString(plural, count, count));
    }

    /**
     * Whether a list page's header has scrolled more than half out of sight, at which point the
     * toolbar takes over the page's title. The headers fit their content now (about 100dp); the
     * old rule (less than two toolbars' height left) held at rest and showed the title twice.
     */
    public static boolean isHeaderScrolledAway(View header, int verticalOffset) {
        return header.getHeight() + verticalOffset < header.getHeight() / 2;
    }

    /** Hides the soft keyboard showing for {@code view}'s window (a search field). */
    public static void hideKeyboard(View view) {
        InputMethodManager keyboard = (InputMethodManager) view.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    public static int getSpanCount(int itemCount, int maxSpan) {
        int itemSize = itemCount == 0 ? 1 : itemCount;

        if (itemSize / maxSpan > 0) {
            return maxSpan;
        } else {
            return itemSize % maxSpan;
        }
    }

    public static DividerItemDecoration getDividerItemDecoration(Context context) {
        int[] ATTRS = new int[]{android.R.attr.listDivider};

        TypedArray a = context.obtainStyledAttributes(ATTRS);
        Drawable divider = a.getDrawable(0);
        InsetDrawable insetDivider = new InsetDrawable(divider, 42, 0, 42, 42);
        a.recycle();

        DividerItemDecoration itemDecoration = new DividerItemDecoration(context, DividerItemDecoration.VERTICAL);
        itemDecoration.setDrawable(insetDivider);

        return itemDecoration;
    }

    private static LocaleListCompat getLocalesFromResources(Context context) {
        final List<String> tagsList = new ArrayList<>();

        XmlPullParser xpp = context.getResources().getXml(R.xml.locale_config);

        try {
            while (xpp.getEventType() != XmlPullParser.END_DOCUMENT) {
                String tagName = xpp.getName();

                if (xpp.getEventType() == XmlPullParser.START_TAG) {
                    if ("locale".equals(tagName) && xpp.getAttributeCount() > 0 && xpp.getAttributeName(0).equals("name")) {
                        tagsList.add(xpp.getAttributeValue(0));
                    }
                }

                xpp.next();
            }
        } catch (XmlPullParserException | IOException e) {
            e.printStackTrace();
        }

        return LocaleListCompat.forLanguageTags(String.join(",", tagsList));
    }

    public static Map<String, String> getLangPreferenceDropdownEntries(Context context) {
        LocaleListCompat localeList = getLocalesFromResources(context);

        List<Map.Entry<String, String>> localeArrayList = new ArrayList<>();

        String systemDefaultLabel = context.getString(R.string.settings_system_language);
        String systemDefaultValue = "default";

        for (int i = 0; i < localeList.size(); i++) {
            Locale locale = localeList.get(i);
            if (locale != null) {
                localeArrayList.add(
                        new AbstractMap.SimpleEntry<>(
                                Util.toPascalCase(locale.getDisplayName(locale)),
                                locale.toLanguageTag()
                        )
                );
            }
        }

        localeArrayList.sort(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER));

        LinkedHashMap<String, String> orderedMap = new LinkedHashMap<>();
        orderedMap.put(systemDefaultLabel, systemDefaultValue);
        for (Map.Entry<String, String> entry : localeArrayList) {
            orderedMap.put(entry.getKey(), entry.getValue());
        }

        return orderedMap;
    }

    public static String getReadableDate(Date date) {
        if (date == null) {
            return App.getContext().getString(R.string.share_no_expiration); 
        }
        SimpleDateFormat formatter = new SimpleDateFormat("d MMM yyyy", Locale.getDefault());
        return formatter.format(date);
    }

}
