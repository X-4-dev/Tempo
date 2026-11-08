package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemArtistIndexAlbumBinding;
import com.cappielloantonio.tempo.databinding.ItemArtistIndexBinding;
import com.cappielloantonio.tempo.databinding.ItemArtistIndexHeaderBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.helper.recyclerview.FastScrollbar;
import com.cappielloantonio.tempo.helper.recyclerview.StickyLetterDecoration;
import com.cappielloantonio.tempo.library.db.AlbumRow;
import com.cappielloantonio.tempo.library.read.IndexArtist;
import com.cappielloantonio.tempo.util.Initials;
import com.cappielloantonio.tempo.util.Pastels;

import java.util.ArrayList;
import java.util.List;

/**
 * The artist browser's list (UI refresh §3b, §3c): the artists, then, when the filter found any,
 * an "Albums" header and the albums. Rows draw at once; photos and covers follow.
 */
public class ArtistIndexAdapter extends RowDiffAdapter<RecyclerView.ViewHolder>
        implements FastScrollbar.BubbleTextGetter, StickyLetterDecoration.Letters {
    public interface Listener {
        void onArtist(IndexArtist artist);

        void onArtistPlay(IndexArtist artist);

        void onAlbum(AlbumRow album);

        void onAlbumPlay(AlbumRow album);
    }

    private static final int ARTIST = 0;
    public static final int HEADER = 1;
    private static final int ALBUM = 2;

    private final Listener listener;
    private List<IndexArtist> artists = new ArrayList<>();
    private List<AlbumRow> albums = new ArrayList<>();

    public ArtistIndexAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<IndexArtist> artists, List<AlbumRow> albums) {
        List<Object> before = rows();
        this.artists = artists != null ? artists : new ArrayList<>();
        this.albums = albums != null ? albums : new ArrayList<>();
        showRows(before, rows(), ArtistIndexAdapter::rowId, Object::equals);
    }

    // What each row shows, as getItemViewType has them
    private List<Object> rows() {
        List<Object> rows = new ArrayList<>(artists);
        if (!albums.isEmpty()) {
            rows.add(ALBUMS_HEADER);
            rows.addAll(albums);
        }
        return rows;
    }

    private static final Object ALBUMS_HEADER = new Object();

    private static Object rowId(Object row) {
        if (row instanceof IndexArtist) return "artist:" + ((IndexArtist) row).getId();
        if (row instanceof AlbumRow) return "album:" + ((AlbumRow) row).getId();
        return row;
    }

    @Override
    public int getItemCount() {
        return artists.size() + (albums.isEmpty() ? 0 : 1 + albums.size());
    }

    @Override
    public int getItemViewType(int position) {
        if (position < artists.size()) return ARTIST;
        return position == artists.size() ? HEADER : ALBUM;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == ARTIST) return new ArtistHolder(ItemArtistIndexBinding.inflate(inflater, parent, false));
        if (viewType == HEADER) return new RecyclerView.ViewHolder(ItemArtistIndexHeaderBinding.inflate(inflater, parent, false).getRoot()) {
        };
        return new AlbumHolder(ItemArtistIndexAlbumBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (holder instanceof ArtistHolder) ((ArtistHolder) holder).bind(artists.get(position));
        else if (holder instanceof AlbumHolder) ((AlbumHolder) holder).bind(albums.get(position - artists.size() - 1));
    }

    @Nullable
    @Override
    public String letterAt(int position) {
        return position >= 0 && position < artists.size() ? artists.get(position).getLetter() : null;
    }

    /** The artist photo at a position, for CoverPreloader; none for the header and album rows. */
    @Nullable
    public String coverAt(int position) {
        return position >= 0 && position < artists.size() ? artists.get(position).getCoverArt() : null;
    }

    @Override
    public String getTextToShowInBubble(int pos) {
        return letterAt(pos);
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull RecyclerView.ViewHolder holder) {
        if (holder instanceof ArtistHolder) return new ImageView[]{((ArtistHolder) holder).item.artistIndexAvatar};
        if (holder instanceof AlbumHolder) return new ImageView[]{((AlbumHolder) holder).item.artistIndexAlbumCover};
        return new ImageView[0];
    }

    class ArtistHolder extends RecyclerView.ViewHolder {
        final ItemArtistIndexBinding item;

        ArtistHolder(ItemArtistIndexBinding item) {
            super(item.getRoot());
            this.item = item;

            itemView.setOnClickListener(v -> {
                int position = getBindingAdapterPosition();
                if (position != RecyclerView.NO_POSITION && position < artists.size()) listener.onArtist(artists.get(position));
            });
            item.artistIndexPlay.setOnClickListener(v -> {
                int position = getBindingAdapterPosition();
                if (position != RecyclerView.NO_POSITION && position < artists.size()) listener.onArtistPlay(artists.get(position));
            });
        }

        void bind(IndexArtist artist) {
            Context context = itemView.getContext();
            item.artistIndexName.setText(artist.getName());
            item.artistIndexAlbums.setText(context.getResources().getQuantityString(R.plurals.album_count, artist.getAlbumCount(), artist.getAlbumCount()));
            item.artistIndexPlay.setContentDescription(context.getString(R.string.artist_index_play, artist.getName()));

            if (artist.getCoverArt() != null) {
                item.artistIndexInitials.setVisibility(View.GONE);
                CustomGlideRequest.Builder
                        .from(context, artist.getCoverArt(), CustomGlideRequest.ResourceType.Artist)
                        .round()
                        .build()
                        .into(item.artistIndexAvatar);
            } else {
                Glide.with(item.artistIndexAvatar).clear(item.artistIndexAvatar);
                item.artistIndexAvatar.setImageDrawable(null);
                GradientDrawable oval = new GradientDrawable();
                oval.setShape(GradientDrawable.OVAL);
                oval.setColor(Pastels.background(context, artist.getName()));
                item.artistIndexInitials.setBackground(oval);
                item.artistIndexInitials.setTextColor(Pastels.ink(context));
                item.artistIndexInitials.setText(Initials.of(artist.getName()));
                item.artistIndexInitials.setVisibility(View.VISIBLE);
            }
        }
    }

    class AlbumHolder extends RecyclerView.ViewHolder {
        final ItemArtistIndexAlbumBinding item;

        AlbumHolder(ItemArtistIndexAlbumBinding item) {
            super(item.getRoot());
            this.item = item;

            itemView.setOnClickListener(v -> {
                AlbumRow album = albumAt(getBindingAdapterPosition());
                if (album != null) listener.onAlbum(album);
            });
            item.artistIndexAlbumPlay.setOnClickListener(v -> {
                AlbumRow album = albumAt(getBindingAdapterPosition());
                if (album != null) listener.onAlbumPlay(album);
            });
        }

        void bind(AlbumRow album) {
            Context context = itemView.getContext();
            item.artistIndexAlbumTitle.setText(album.getName());
            String artist = album.getAlbumArtist() != null ? album.getAlbumArtist() : "";
            item.artistIndexAlbumSubtitle.setText(album.getMaxYear() > 0 ? artist + " · " + album.getMaxYear() : artist);
            item.artistIndexAlbumPlay.setContentDescription(context.getString(R.string.artist_index_play, album.getName()));

            CustomGlideRequest.Builder
                    .from(context, album.getCoverArt(), CustomGlideRequest.ResourceType.Album)
                    .build()
                    .into(item.artistIndexAlbumCover);
        }
    }

    @Nullable
    private AlbumRow albumAt(int position) {
        int index = position - artists.size() - 1;
        return position != RecyclerView.NO_POSITION && index >= 0 && index < albums.size() ? albums.get(index) : null;
    }
}
