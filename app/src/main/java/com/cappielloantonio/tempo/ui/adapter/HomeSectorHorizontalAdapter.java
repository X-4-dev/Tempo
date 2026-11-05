package com.cappielloantonio.tempo.ui.adapter;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.databinding.ItemHorizontalHomeSectorBinding;
import com.cappielloantonio.tempo.model.HomeSector;

/** The sections in the Reorganize dialogs, dragged to reorder and ticked (code health UI-B1). */
public class HomeSectorHorizontalAdapter extends BindingListAdapter<HomeSector, ItemHorizontalHomeSectorBinding> {
    @NonNull
    @Override
    protected ItemHorizontalHomeSectorBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemHorizontalHomeSectorBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemHorizontalHomeSectorBinding> holder) {
        holder.item.homeSectorTitleCheckBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            // Tapped as the list changed (an item removed, a refresh): the row has no item then
            HomeSector sector = itemAt(holder);
            if (sector != null) sector.setVisible(isChecked);
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemHorizontalHomeSectorBinding> holder, @NonNull HomeSector sector) {
        holder.item.homeSectorTitleCheckBox.setText(sector.getSectorTitle());
        holder.item.homeSectorTitleCheckBox.setChecked(sector.isVisible());
    }

    @NonNull
    @Override
    protected Object idOf(@NonNull HomeSector sector) {
        return sector.getId();
    }

    @Override
    protected boolean sameContents(@NonNull HomeSector before, @NonNull HomeSector after) {
        return before.equals(after);
    }
}
