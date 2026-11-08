package com.cappielloantonio.tempo.ui.fragment.bottomsheetdialog;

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
import androidx.media3.common.util.UnstableApi;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.model.QueueSource;
import com.cappielloantonio.tempo.subsonic.models.Child;
import com.cappielloantonio.tempo.ui.MediaActions;
import com.cappielloantonio.tempo.ui.dialog.ActionSheet;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.UIUtil;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.util.List;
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
        if (args == null || (songs = args.getParcelableArrayList(Constants.DOWNLOAD_GROUP)) == null || songs.isEmpty() || UIUtil.hasLostArguments(args)) {
            dismissAllowingStateLoss();
            return view;
        }
        groupTitle = args.getString(Constants.DOWNLOAD_GROUP_TITLE);
        groupSubtitle = args.getString(Constants.DOWNLOAD_GROUP_SUBTITLE);

        initHeader(view);
        initRows(view);
        return view;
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
            MediaActions.shuffle(requireActivity(), songs, new QueueSource(QueueSource.Type.DOWNLOADS, groupTitle,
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
