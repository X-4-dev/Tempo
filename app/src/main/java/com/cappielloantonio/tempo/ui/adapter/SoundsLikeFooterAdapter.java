package com.cappielloantonio.tempo.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.helper.recyclerview.CustomLinearSnapHelper;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.AlbumID3;

import java.util.List;

/**
 * The album page's "Sounds like" row (spec 2026-11-09 T7, owner 2026-11-12): one footer after the
 * songs, in the page's ConcatAdapter, holding AudioMuse's similar-sounding albums as a sideways row
 * of Home's album cards. No row while the list is empty, so the song list's count is the songs'.
 */
public class SoundsLikeFooterAdapter extends RecyclerView.Adapter<SoundsLikeFooterAdapter.Holder> {
    // One row adapter for the footer's whole life: a new list goes straight to it, no rebind
    private final AlbumAdapter albums;
    private boolean showing;

    public SoundsLikeFooterAdapter(@NonNull ClickCallback click) {
        albums = new AlbumAdapter(click);
    }

    /** Shows {@code list} (null or empty: no footer). */
    public void setAlbums(@Nullable List<AlbumID3> list) {
        boolean had = showing;
        showing = list != null && !list.isEmpty();
        albums.setItems(list);
        // The album page's list grows for it (AlbumPageFragmentTest.aRowThatArrivesAfterTheSongsAreDrawnGrowsTheList)
        if (showing && !had) notifyItemInserted(0);
        else if (had && !showing) notifyItemRemoved(0);
    }

    @Override
    public int getItemCount() {
        return showing ? 1 : 0;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_album_sounds_like, parent, false);
        RecyclerView row = view.findViewById(R.id.sounds_like_albums_recycler_view);
        row.setLayoutManager(new LinearLayoutManager(parent.getContext(), LinearLayoutManager.HORIZONTAL, false));
        // The row adapter in one row at a time: an older footer row (one still animating out) lets go
        // of it, or the adapter would keep that row and its views
        releaseRow();
        row.setAdapter(albums);
        rowShowing = row;
        new CustomLinearSnapHelper().attachToRecyclerView(row);
        return new Holder(view, row);
    }

    @Nullable
    private RecyclerView rowShowing;

    private void releaseRow() {
        if (rowShowing != null) rowShowing.setAdapter(null);
        rowShowing = null;
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        // The row adapter already holds the list
    }

    public static class Holder extends RecyclerView.ViewHolder {
        public final RecyclerView row;

        Holder(@NonNull View itemView, @NonNull RecyclerView row) {
            super(itemView);
            this.row = row;
        }
    }
}
