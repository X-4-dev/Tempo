package com.cappielloantonio.tempo.ui.search;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.widget.PopupMenu;
import androidx.fragment.app.Fragment;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.ui.fragment.Navigates;
import com.cappielloantonio.tempo.search.RecentItem;
import com.cappielloantonio.tempo.search.SearchFilters;
import com.cappielloantonio.tempo.search.SearchSort;
import com.cappielloantonio.tempo.search.SearchSpec;
import com.cappielloantonio.tempo.search.SearchType;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;
import com.cappielloantonio.tempo.subsonic.models.ArtistID3;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.subsonic.models.Playlist;
import com.cappielloantonio.tempo.ui.adapter.SearchRowsAdapter.Row;
import com.cappielloantonio.tempo.ui.dialog.SearchLabels;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel;
import com.cappielloantonio.tempo.viewmodel.SearchViewModel.Results;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.shape.CornerFamily;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.shape.RelativeCornerSize;
import com.google.android.material.shape.ShapeAppearanceModel;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * The search page's own rows (code health UI-D, out of SearchFragment): headers, the status and
 * widen cards, the summary with its sort, the top result, a recent item and Browse. Each is a
 * {@link Row} for {@link com.cappielloantonio.tempo.ui.adapter.SearchRowsAdapter}; what a row's
 * taps do is the page's ({@link Actions}).
 */
public final class SearchRowBinders {
    /** What the rows' taps ask of the page; it opens what a row shows (Navigates). */
    public interface Actions extends Navigates {
        void openFilters();

        /** Plays (or shuffles) the songs found. */
        void playFound(boolean shuffle);

        /** Shuffles an artist's songs (the top result's Play). */
        void playArtist(ArtistID3 artist);

        void playAlbum(AlbumID3 album);

        void playSong(Child song);

        void openRecent(RecentItem item);

        /** By sound: the songs shown, to a playlist (plan 3). */
        void saveFound();

        /** By sound: a suggestion tapped, its words searched (plan 3). */
        void searchSound(String words);
    }

    private final Fragment page;
    private final SearchViewModel viewModel;
    private final Actions actions;

    public SearchRowBinders(@NonNull Fragment page, @NonNull SearchViewModel viewModel, @NonNull Actions actions) {
        this.page = page;
        this.viewModel = viewModel;
        this.actions = actions;
    }

    private String string(@StringRes int id, Object... args) {
        return args.length == 0 ? page.getString(id) : page.getString(id, args);
    }

    // ---- Rows ----

    public Row header(String title, @Nullable String action, @Nullable Runnable onAction) {
        return new Row(R.layout.item_search_header, view -> {
            ((TextView) view.findViewById(R.id.search_header_title)).setText(title);
            MaterialButton button = view.findViewById(R.id.search_header_action);
            button.setVisibility(action != null ? View.VISIBLE : View.GONE);
            button.setText(action);
            button.setOnClickListener(v -> {
                if (onAction != null) onAction.run();
            });
        });
    }

    /** A kind's header on "All", with See all when it shows fewer than were found. */
    public Row sectionHeader(@StringRes int title, int total, int shownCount, SearchType type) {
        return header(string(title), total > shownCount ? string(R.string.search_see_all) : null, () -> viewModel.setType(type));
    }

    public Row statusRow(String text, @Nullable String action, @Nullable Runnable onAction) {
        return new Row(R.layout.item_search_status, view -> {
            ((TextView) view.findViewById(R.id.search_status_text)).setText(text);
            MaterialButton button = view.findViewById(R.id.search_status_action);
            button.setVisibility(action != null ? View.VISIBLE : View.GONE);
            button.setText(action);
            button.setOnClickListener(v -> {
                if (onAction != null) onAction.run();
            });
        });
    }

    /** Inside a page: the same words in the whole library (board 6). */
    public Row widen(SearchSpec spec) {
        String words = spec.getText().trim();
        return new Row(R.layout.item_search_widen, view -> {
            ((TextView) view.findViewById(R.id.search_widen_text)).setText(words.isEmpty()
                    ? string(R.string.search_widen_no_words) : string(R.string.search_widen, words));
            view.setOnClickListener(v -> viewModel.clearScope());
        });
    }

    public Row summary(Results results) {
        return new Row(R.layout.item_search_summary, view -> bindSummary(view, results));
    }

    public Row top(Object top) {
        return new Row(R.layout.item_search_top_result, view -> bindTop(view, top));
    }

    public Row recent(RecentItem item) {
        return new Row(R.layout.item_search_recent, view -> bindRecent(view, item));
    }

    public Row browse() {
        return new Row(R.layout.item_search_browse, this::bindBrowse);
    }

    /** By sound's start page (board 2): what to do, then AudioMuse's suggestions, each a chip that searches. */
    public Row soundStart(List<String> suggestions) {
        return new Row(R.layout.item_search_sound_start, view -> {
            ChipGroup chips = view.findViewById(R.id.search_sound_suggestions);
            chips.removeAllViews();
            for (String words : suggestions) {
                Chip chip = (Chip) LayoutInflater.from(view.getContext()).inflate(R.layout.chip_search_suggestion, chips, false);
                chip.setText(words);
                chip.setOnClickListener(v -> actions.searchSound(words));
                chips.addView(chip);
            }
            chips.setVisibility(suggestions.isEmpty() ? View.GONE : View.VISIBLE);
        });
    }

    // ---- Binding ----

    private void bindSummary(View view, Results results) {
        SearchSpec spec = results.spec;
        MaterialButton sort = view.findViewById(R.id.search_summary_sort);
        sort.setText(string(R.string.search_summary, countLabel(spec.getType(), results.total), sortLabel(spec.effectiveSort())));
        boolean sortable = spec.getType() == SearchType.SONGS || spec.getType() == SearchType.ALBUMS || spec.getType() == SearchType.ARTISTS;
        sort.setEnabled(sortable);
        sort.setIconResource(sortable ? R.drawable.ic_arrow_down : 0);
        sort.setOnClickListener(v -> showSortMenu(v, spec));

        boolean songs = spec.getType() == SearchType.SONGS && results.total > 0;
        View shuffle = view.findViewById(R.id.search_summary_shuffle);
        View play = view.findViewById(R.id.search_summary_play);
        View save = view.findViewById(R.id.search_summary_save);
        shuffle.setVisibility(songs ? View.VISIBLE : View.GONE);
        play.setVisibility(songs ? View.VISIBLE : View.GONE);
        shuffle.setOnClickListener(v -> actions.playFound(true));
        play.setOnClickListener(v -> actions.playFound(false));
        // By sound (board 4): AudioMuse's order, no other; the songs can be kept as a playlist
        boolean sound = viewModel.isSound();
        save.setVisibility(sound && songs ? View.VISIBLE : View.GONE);
        save.setOnClickListener(v -> actions.saveFound());
        if (sound) {
            sort.setText(countLabel(spec.getType(), results.total));
            sort.setEnabled(false);
            sort.setIconResource(0);
        }
    }

    private void showSortMenu(View anchor, SearchSpec spec) {
        PopupMenu menu = new PopupMenu(page.requireContext(), anchor);
        List<SearchSort> sorts = spec.sorts();
        for (int i = 0; i < sorts.size(); i++) menu.getMenu().add(Menu.NONE, i, Menu.NONE, sortLabel(sorts.get(i)));
        menu.setOnMenuItemClickListener(item -> {
            viewModel.setSort(sorts.get(item.getItemId()));
            return true;
        });
        menu.show();
    }

    private void bindTop(View view, Object top) {
        ShapeableImageView cover = view.findViewById(R.id.search_top_cover);
        TextView title = view.findViewById(R.id.search_top_title);
        TextView subtitle = view.findViewById(R.id.search_top_subtitle);
        MaterialButton play = view.findViewById(R.id.search_top_play);
        play.setVisibility(View.VISIBLE);
        if (top instanceof ArtistID3) {
            ArtistID3 artist = (ArtistID3) top;
            shape(cover, true);
            load(cover, artist.getCoverArtId(), CustomGlideRequest.ResourceType.Artist);
            title.setText(artist.getName());
            subtitle.setText(artist.getAlbumCount() > 0 ? string(R.string.search_summary, string(R.string.search_recent_artist),
                    page.getResources().getQuantityString(R.plurals.search_count_albums, artist.getAlbumCount(), artist.getAlbumCount())) : string(R.string.search_recent_artist));
            view.setOnClickListener(v -> actions.onArtistClick(bundle(Constants.ARTIST_OBJECT, artist)));
            play.setContentDescription(string(R.string.search_top_play, artist.getName()));
            play.setOnClickListener(v -> actions.playArtist(artist));
        } else if (top instanceof AlbumID3) {
            AlbumID3 album = (AlbumID3) top;
            shape(cover, false);
            load(cover, album.getCoverArtId(), CustomGlideRequest.ResourceType.Album);
            title.setText(album.getName());
            subtitle.setText(string(R.string.search_recent_album, Objects.toString(album.getArtist(), "")));
            view.setOnClickListener(v -> actions.onAlbumClick(bundle(Constants.ALBUM_OBJECT, album)));
            play.setContentDescription(string(R.string.search_top_play, album.getName()));
            play.setOnClickListener(v -> actions.playAlbum(album));
        } else if (top instanceof Playlist) {
            Playlist playlist = (Playlist) top;
            shape(cover, false);
            load(cover, playlist.getCoverArtId(), CustomGlideRequest.ResourceType.Playlist);
            title.setText(playlist.getName());
            subtitle.setText(page.getResources().getQuantityString(R.plurals.search_count_songs, playlist.getSongCount(), playlist.getSongCount()));
            view.setOnClickListener(v -> actions.onPlaylistClick(bundle(Constants.PLAYLIST_OBJECT, playlist)));
            // A playlist plays from its own page, which knows its order and which songs it can play
            play.setVisibility(View.GONE);
        } else if (top instanceof Child) {
            Child song = (Child) top;
            shape(cover, false);
            load(cover, song.getCoverArtId(), CustomGlideRequest.ResourceType.Song);
            title.setText(song.getTitle());
            subtitle.setText(string(R.string.search_recent_song, Objects.toString(song.getArtist(), "")));
            view.setOnClickListener(v -> actions.playSong(song));
            play.setContentDescription(string(R.string.search_top_play, song.getTitle()));
            play.setOnClickListener(v -> actions.playSong(song));
        }
    }

    private void bindRecent(View view, RecentItem item) {
        ShapeableImageView cover = view.findViewById(R.id.search_recent_cover);
        TextView title = view.findViewById(R.id.search_recent_title);
        TextView subtitle = view.findViewById(R.id.search_recent_subtitle);
        ImageButton remove = view.findViewById(R.id.search_recent_remove);
        title.setText(item.getTitle());
        cover.setImageDrawable(null);
        cover.setPadding(0, 0, 0, 0);
        cover.setImageTintList(null); // A pooled row may have shown an icon (v1 review COMP-8)

        switch (item.getKind()) {
            case QUERY:
                shape(cover, true);
                icon(cover, R.drawable.ic_history);
                subtitle.setText(R.string.search_recent_search);
                break;
            case ARTIST:
                shape(cover, true);
                load(cover, item.getCoverArt(), CustomGlideRequest.ResourceType.Artist);
                subtitle.setText(R.string.search_recent_artist);
                break;
            case ALBUM:
                shape(cover, false);
                load(cover, item.getCoverArt(), CustomGlideRequest.ResourceType.Album);
                subtitle.setText(string(R.string.search_recent_album, Objects.toString(item.getSubtitle(), "")));
                break;
            case SONG:
                shape(cover, false);
                load(cover, item.getCoverArt(), CustomGlideRequest.ResourceType.Song);
                subtitle.setText(string(R.string.search_recent_song, Objects.toString(item.getSubtitle(), "")));
                break;
            case PLAYLIST:
                shape(cover, false);
                load(cover, item.getCoverArt(), CustomGlideRequest.ResourceType.Playlist);
                subtitle.setText(R.string.search_recent_playlist);
                break;
            case GENRE:
                shape(cover, false);
                icon(cover, R.drawable.ic_filter_list);
                subtitle.setText(R.string.search_recent_genre);
                break;
        }
        remove.setContentDescription(string(R.string.search_recent_remove, item.getTitle()));
        remove.setOnClickListener(v -> viewModel.forget(item));
        view.setOnClickListener(v -> actions.openRecent(item));
    }

    private void bindBrowse(View view) {
        view.findViewById(R.id.search_browse_starred).setOnClickListener(v ->
                viewModel.apply(new SearchSpec("", SearchType.SONGS, SearchFilters.starredOnly(), SearchSort.BEST_MATCH, null)));
        view.findViewById(R.id.search_browse_downloaded).setOnClickListener(v ->
                viewModel.apply(new SearchSpec("", SearchType.SONGS, SearchFilters.downloadedOnly(), SearchSort.BEST_MATCH, null)));
        view.findViewById(R.id.search_browse_added).setOnClickListener(v ->
                viewModel.apply(new SearchSpec("", SearchType.ALBUMS, new SearchFilters(), SearchSort.RECENTLY_ADDED, null)));
        view.findViewById(R.id.search_browse_years).setOnClickListener(v -> actions.openFilters());

        ChipGroup genres = view.findViewById(R.id.search_browse_genres);
        genres.removeAllViews();
        List<String> top = viewModel.getTopGenres().getValue();
        if (top != null) {
            for (String genre : top) {
                Chip chip = (Chip) page.getLayoutInflater().inflate(R.layout.chip_search_type, genres, false);
                chip.setCheckable(false);
                chip.setText(genre);
                chip.setOnClickListener(v -> viewModel.apply(new SearchSpec("", SearchType.SONGS,
                        SearchFilters.genre(genre), SearchSort.BEST_MATCH, null)));
                genres.addView(chip);
            }
        }
        Chip all = (Chip) page.getLayoutInflater().inflate(R.layout.chip_search_type, genres, false);
        all.setCheckable(false);
        all.setText(R.string.search_browse_all_genres);
        all.setOnClickListener(v -> viewModel.setType(SearchType.GENRES));
        genres.addView(all);
    }

    // The cover's shape (round for artists and searches), its empty background drawn in the same shape
    private void shape(ShapeableImageView view, boolean round) {
        float corner = page.getResources().getDimension(R.dimen.spacing_sm);
        ShapeAppearanceModel model = round
                ? ShapeAppearanceModel.builder().setAllCornerSizes(new RelativeCornerSize(0.5f)).build()
                : ShapeAppearanceModel.builder().setAllCorners(CornerFamily.ROUNDED, corner).build();
        view.setShapeAppearanceModel(model);
        MaterialShapeDrawable background = new MaterialShapeDrawable(model);
        background.setFillColor(ColorStateList.valueOf(MaterialColors.getColor(view, com.google.android.material.R.attr.colorSurfaceContainerHigh)));
        view.setBackground(background);
    }

    private void load(ShapeableImageView view, @Nullable String coverArt, CustomGlideRequest.ResourceType type) {
        CustomGlideRequest.Builder.from(page.requireContext(), coverArt, type).build().into(view);
    }

    private void icon(ShapeableImageView view, int drawable) {
        int pad = page.getResources().getDimensionPixelSize(R.dimen.spacing_md);
        view.setPadding(pad, pad, pad, pad);
        view.setImageResource(drawable);
        view.setImageTintList(ColorStateList.valueOf(MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurfaceVariant)));
    }

    private String countLabel(SearchType type, int total) {
        switch (type) {
            case ALBUMS:
                return page.getResources().getQuantityString(R.plurals.search_count_albums, total, total);
            case ARTISTS:
                return page.getResources().getQuantityString(R.plurals.search_count_artists, total, total);
            case PLAYLISTS:
                return page.getResources().getQuantityString(R.plurals.search_count_playlists, total, total);
            case GENRES:
                return page.getResources().getQuantityString(R.plurals.search_count_genres, total, total);
            default:
                return page.getResources().getQuantityString(R.plurals.search_count_songs, total, total);
        }
    }

    private String sortLabel(SearchSort sort) {
        return string(SearchLabels.sort(sort));
    }

    static Bundle bundle(String key, Parcelable value) {
        Bundle bundle = new Bundle();
        bundle.putParcelable(key, value);
        return bundle;
    }
}
