package com.cappielloantonio.tempo.repository;

import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.VisibleForTesting;

import com.cappielloantonio.tempo.App;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ResponseStatus;
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse;
import com.cappielloantonio.tempo.subsonic.utils.SubsonicCallbacks;
import com.cappielloantonio.tempo.util.Preferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Random albums from a range of years, for the decade song list. getRandomSongs with a year range
 * is a slow query on a large library (on a 1.4 million song Navidrome, 50 random songs from the
 * 2000s ran past the proxy's 60 s), while a byYear album list answers in about a second at any
 * offset. Subsonic gives no album count, so the range's count is found first, with a few rounds of
 * one-album probes sent together, and remembered for a while.
 *
 * Answers on the main thread (Retrofit's callbacks), where all of this runs.
 */
public class YearRangeAlbums {
    private static final String TAG = "YearRangeAlbums";

    /** The most albums a byYear list answers at once. */
    static final int LIST_SIZE = 500;
    // Offsets probed after the first list, when it came back full
    static final int[] FIRST_PROBES = {2_000, 8_000, 32_000, 128_000, 512_000};
    static final int REFINE_PROBES = 8;
    private static final int MAX_REFINES = 3;
    // Neighbouring albums asked for at each random offset, so a page needs a few requests, not one per album
    static final int ALBUMS_PER_OFFSET = 4;
    private static final long COUNT_KEPT_MS = 10 * 60 * 1000;

    private static final Map<String, Count> counts = new HashMap<>();

    @VisibleForTesting
    static Random random = new Random();

    public interface Albums {
        void onAlbums(List<AlbumID3> albums);
    }

    private static final class Count {
        final int total;
        // Every album of the range, when they fitted in the first list
        final List<AlbumID3> all;
        final long measuredAt;

        Count(int total, List<AlbumID3> all) {
            this.total = total;
            this.all = all;
            this.measuredAt = SystemClock.elapsedRealtime();
        }
    }

    @VisibleForTesting
    static void forgetCounts() {
        counts.clear();
    }

    /**
     * At most {@code count} random albums from {@code fromYear} to {@code toYear} (both included),
     * none of {@code shown}; fewer near the end of a small range, and none once it has no more.
     * {@code onFailure} instead when the server didn't answer.
     */
    public void getRandomAlbums(int fromYear, int toYear, int count, Set<String> shown, Albums answer, Runnable onFailure) {
        String key = Preferences.getServerId() + "|" + Preferences.getActiveMusicFolderId() + "|" + fromYear + "|" + toYear;
        Count known = counts.get(key);

        if (known != null && SystemClock.elapsedRealtime() - known.measuredAt < COUNT_KEPT_MS) {
            pick(known, fromYear, toYear, count, shown, answer, onFailure);
            return;
        }

        measure(fromYear, toYear, measured -> {
            counts.put(key, measured);
            Log.d(TAG, "albums from " + fromYear + " to " + toYear + ": " + measured.total);
            pick(measured, fromYear, toYear, count, shown, answer, onFailure);
        }, onFailure);
    }

    private void pick(Count count, int fromYear, int toYear, int wanted, Set<String> shown, Albums answer, Runnable onFailure) {
        if (count.all != null) {
            List<AlbumID3> left = new ArrayList<>();
            for (AlbumID3 album : count.all) {
                if (!shown.contains(album.getId())) left.add(album);
            }
            Collections.shuffle(left, random);
            answer.onAlbums(new ArrayList<>(left.subList(0, Math.min(wanted, left.size()))));
            return;
        }

        int requests = (wanted + ALBUMS_PER_OFFSET - 1) / ALBUMS_PER_OFFSET;
        int lastOffset = Math.max(0, count.total - ALBUMS_PER_OFFSET);
        List<Integer> offsets = new ArrayList<>();
        for (int i = 0; i < requests; i++) offsets.add(random.nextInt(lastOffset + 1));

        listAll(fromYear, toYear, offsets, ALBUMS_PER_OFFSET, lists -> {
            if (lists == null) {
                onFailure.run();
                return;
            }

            // Two offsets can land on the same albums; keep each once
            Map<String, AlbumID3> picked = new LinkedHashMap<>();
            for (List<AlbumID3> list : lists) {
                for (AlbumID3 album : list) {
                    if (!shown.contains(album.getId())) picked.putIfAbsent(album.getId(), album);
                }
            }
            List<AlbumID3> albums = new ArrayList<>(picked.values());
            answer.onAlbums(new ArrayList<>(albums.subList(0, Math.min(wanted, albums.size()))));
        });
    }

    /**
     * The range's album count. The first list (offset 0) gives it at once for up to 500 albums;
     * past that, probes at growing offsets bound it, and rounds of probes spread between the last
     * offset with an album and the first without narrow it to about 2%.
     */
    private void measure(int fromYear, int toYear, Consumer<Count> onCount, Runnable onFailure) {
        List<Integer> offsets = new ArrayList<>();
        offsets.add(0);
        for (int probe : FIRST_PROBES) offsets.add(probe);
        List<Integer> sizes = new ArrayList<>();
        sizes.add(LIST_SIZE);
        for (int ignored : FIRST_PROBES) sizes.add(1);

        list(fromYear, toYear, offsets, sizes, lists -> {
            if (lists == null) {
                onFailure.run();
                return;
            }

            List<AlbumID3> first = lists.get(0);
            if (first.size() < LIST_SIZE) {
                onCount.accept(new Count(first.size(), first));
                return;
            }

            int[] bounds = {LIST_SIZE - 1, Integer.MAX_VALUE};
            narrow(bounds, offsets.subList(1, offsets.size()), lists.subList(1, lists.size()));
            refine(fromYear, toYear, bounds, 0, onCount, onFailure);
        });
    }

    // bounds[0]: the last offset known to have an album; bounds[1]: the first known to have none
    private static void narrow(int[] bounds, List<Integer> offsets, List<List<AlbumID3>> lists) {
        for (int i = 0; i < offsets.size(); i++) {
            if (!lists.get(i).isEmpty()) bounds[0] = Math.max(bounds[0], offsets.get(i));
            else bounds[1] = Math.min(bounds[1], offsets.get(i));
        }
    }

    private void refine(int fromYear, int toYear, int[] bounds, int round, Consumer<Count> onCount, Runnable onFailure) {
        int lo = bounds[0];
        int hi = bounds[1];
        if (hi == Integer.MAX_VALUE || hi - lo <= Math.max(16, lo / 50) || round == MAX_REFINES) {
            // Albums past lo may go unpicked; an offset past the end would only answer nothing
            onCount.accept(new Count(lo + 1, null));
            return;
        }

        List<Integer> offsets = new ArrayList<>();
        for (int i = 1; i <= REFINE_PROBES; i++) {
            int offset = lo + (int) ((long) (hi - lo) * i / (REFINE_PROBES + 1));
            if (offset > lo && offset < hi && !offsets.contains(offset)) offsets.add(offset);
        }

        listAll(fromYear, toYear, offsets, 1, lists -> {
            if (lists == null) {
                onFailure.run();
                return;
            }
            narrow(bounds, offsets, lists);
            refine(fromYear, toYear, bounds, round + 1, onCount, onFailure);
        });
    }

    private void listAll(int fromYear, int toYear, List<Integer> offsets, int size, Consumer<List<List<AlbumID3>>> onLists) {
        list(fromYear, toYear, offsets, Collections.nCopies(offsets.size(), size), onLists);
    }

    /**
     * Sends a byYear list for each offset together and answers once every one has: the albums at
     * each offset (none past the end), or null if any got no reply, an HTTP error or a refusal.
     */
    private void list(int fromYear, int toYear, List<Integer> offsets, List<Integer> sizes, Consumer<List<List<AlbumID3>>> onLists) {
        List<List<AlbumID3>> lists = new ArrayList<>(Collections.nCopies(offsets.size(), Collections.<AlbumID3>emptyList()));
        if (offsets.isEmpty()) {
            onLists.accept(lists);
            return;
        }
        int[] pending = {offsets.size()};
        boolean[] failed = {false};

        for (int i = 0; i < offsets.size(); i++) {
            int slot = i;
            App.getSubsonicClientInstance(false)
                    .getAlbumSongListClient()
                    .getAlbumList2("byYear", sizes.get(i), offsets.get(i), fromYear, toYear)
                    .enqueue(SubsonicCallbacks.onAnswer(response -> {
                        if (answered(response)) {
                            if (response.getAlbumList2() != null && response.getAlbumList2().getAlbums() != null) {
                                lists.set(slot, response.getAlbumList2().getAlbums());
                            }
                        } else {
                            failed[0] = true;
                        }

                        if (--pending[0] > 0) return;
                        if (failed[0]) Log.e(TAG, "getAlbumList2(byYear): a request got no answer");
                        onLists.accept(failed[0] ? null : lists);
                    }));
        }
    }

    // A reply that isn't a refusal; a list past the end is a reply without albums
    private static boolean answered(SubsonicResponse response) {
        return response != null && !ResponseStatus.FAILED.equals(response.getStatus());
    }
}
