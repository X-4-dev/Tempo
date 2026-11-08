package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemHorizontalShareBinding;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.subsonic.models.Share;
import com.cappielloantonio.tempo.util.Constants;
import com.cappielloantonio.tempo.util.UIUtil;

/** Library's shares: what each holds, when it expires; its button or a long press opens its menu. */
public class ShareHorizontalAdapter extends BindingListAdapter<Share, ItemHorizontalShareBinding> {
    private final ClickCallback click;

    public ShareHorizontalAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemHorizontalShareBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemHorizontalShareBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemHorizontalShareBinding> holder) {
        holder.item.shareTitleTextView.setSelected(true);
        holder.item.shareSubtitleTextView.setSelected(true);
        onTap(holder, holder.itemView, share -> click.onShareClick(bundle(share)));
        onLongPress(holder, holder.itemView, this::openMenu);
        onTap(holder, holder.item.shareButton, this::openMenu);
    }

    private boolean openMenu(Share share) {
        click.onShareLongClick(bundle(share));
        return true;
    }

    @Override
    protected void bind(@NonNull Holder<ItemHorizontalShareBinding> holder, @NonNull Share share) {
        holder.item.shareTitleTextView.setText(share.getDescription());
        holder.item.shareSubtitleTextView.setText(holder.itemView.getContext().getString(R.string.share_subtitle_item, UIUtil.getReadableDate(share.getExpires())));
        if (share.getEntries() != null && !share.getEntries().isEmpty()) {
            cover(holder, share.getEntries().get(0).getCoverArtId(), CustomGlideRequest.ResourceType.Album, holder.item.shareCoverImageView);
        } else {
            cover(holder, null, CustomGlideRequest.ResourceType.Album, holder.item.shareCoverImageView);
        }
    }

    @Override
    protected Object idOf(@NonNull Share share) {
        return share.getId();
    }

    @NonNull
    @Override
    protected ImageView[] covers(@NonNull Holder<ItemHorizontalShareBinding> holder) {
        return new ImageView[]{holder.item.shareCoverImageView};
    }

    private static Bundle bundle(Share share) {
        Bundle bundle = new Bundle();
        bundle.putParcelable(Constants.SHARE_OBJECT, share);
        return bundle;
    }
}
