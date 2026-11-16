package com.cappielloantonio.tempo.ui.fragment.bottomsheetdialog;

import com.cappielloantonio.tempo.repository.RatingRepository;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.dialog.ActionSheet;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.UIUtil;
import com.cappielloantonio.tempo.viewmodel.DownloadViewModel;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * A group of downloaded songs on the Downloads page (an album, an artist, a playlist): its header,
 * then the rows of {@code R.menu.sheet_downloaded} (code health UI-B3).
 */
@UnstableApi
public class DownloadedBottomSheetDialog extends BottomSheetDialogFragment {
    private List<Child> songs;
    private String groupTitle;
    private String groupSubtitle;

    @Nullable
    @Override
    public View onCreateView(LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_downloaded_dialog, container, false);

        Bundle args = getArguments();
        if (args == null || UIUtil.hasLostArguments(args)) {
            dismissAllowingStateLoss();
            return view;
        }
        groupTitle = args.getString(Constants.DOWNLOAD_GROUP_TITLE);
        groupSubtitle = args.getString(Constants.DOWNLOAD_GROUP_SUBTITLE);

        // The group comes as ids (whole songs are too big for the saved state): its songs are the
        // downloads with those ids, in the ids' order, once the downloads are read
        ArrayList<String> ids = args.getStringArrayList(Constants.DOWNLOAD_GROUP_IDS);
        if (ids != null) {
            new ViewModelProvider(requireActivity()).get(DownloadViewModel.class).getDownloadedTracks().observe(getViewLifecycleOwner(), downloads -> {
                if (songs != null || downloads == null) return;
                show(view, withIds(downloads, ids));
            });
            return view;
        }

        show(view, args.getParcelableArrayList(Constants.DOWNLOAD_GROUP));
        return view;
    }

    private void show(View view, @Nullable List<Child> group) {
        if (group == null || group.isEmpty()) {
            dismissAllowingStateLoss();
            return;
        }
        songs = group;
        initHeader(view);
        initRows(view);
    }

    /** The songs of {@code downloads} with these ids, in the ids' order; an id no longer downloaded is left out. */
    @VisibleForTesting
    static List<Child> withIds(List<Child> downloads, List<String> ids) {
        Map<String, Child> byId = new HashMap<>();
        for (Child song : downloads) byId.putIfAbsent(song.getId(), song);
        List<Child> group = new ArrayList<>(ids.size());
        for (String id : ids) {
            Child song = byId.get(id);
            if (song != null) group.add(song);
        }
        return group;
    }

    private void initHeader(View view) {
        ImageView cover = view.findViewById(R.id.group_cover_image_view);
        CustomGlideRequest.Builder.from(requireContext(), songs.get(new Random().nextInt(songs.size())).getCoverArtId(), CustomGlideRequest.ResourceType.Unknown).build().into(cover);

        TextView title = view.findViewById(R.id.group_title_text_view);
        title.setText(groupTitle);
        title.setSelected(true);

        TextView subtitle = view.findViewById(R.id.group_subtitle_text_view);
        subtitle.setText(groupSubtitle);
        subtitle.setSelected(true);
    }

    private void initRows(View view) {
        Context context = requireContext();
        Menu menu = ActionSheet.menu(context, R.menu.sheet_downloaded);
        menu.findItem(R.id.sheet_shuffle).setVisible(songs.size() > 1);
        menu.findItem(R.id.sheet_remove_download).setTitle(songs.size() > 1 ? R.string.downloaded_bottom_sheet_remove_all : R.string.downloaded_bottom_sheet_remove);
        ActionSheet.addRows(context, view.findViewById(R.id.option_linear_layout), menu, null, this::onAction);
    }

    private boolean onAction(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.sheet_shuffle) {
            MediaActions.shuffle(requireActivity(), RatingRepository.withMinimum(songs), new QueueSource(QueueSource.Type.DOWNLOADS, groupTitle,
                    groupTitle != null ? groupTitle : getString(R.string.queue_name_downloads)));
        } else if (id == R.id.sheet_play_next) {
            MediaActions.playNext(requireActivity(), songs);
        } else if (id == R.id.sheet_add_to_queue) {
            MediaActions.addToQueue(requireActivity(), songs);
        } else if (id == R.id.sheet_remove_download) {
            MediaActions.removeDownloads(requireContext(), songs);
        }
        dismiss();
        return true;
    }
}
