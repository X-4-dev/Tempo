package com.cappielloantonio.tempo.helper.recyclerview;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.ui.adapter.HomeSectorHorizontalAdapter;

import java.util.Collections;

/** The rearrangement dialogs' rows (Home, Library), dragged up and down into a new order. */
public final class SectorDrag {
    private SectorDrag() {
    }

    /** {@code onDrop} runs each time a dragged row is let go. */
    public static void attach(RecyclerView recyclerView, HomeSectorHorizontalAdapter adapter, Runnable onDrop) {
        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                int fromPosition = viewHolder.getBindingAdapterPosition();
                int toPosition = target.getBindingAdapterPosition();
                // A row being laid out again has no position: swap(-1) threw
                if (fromPosition == RecyclerView.NO_POSITION || toPosition == RecyclerView.NO_POSITION) return false;

                Collections.swap(adapter.getItems(), fromPosition, toPosition);
                adapter.notifyItemMoved(fromPosition, toPosition);

                return false;
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                onDrop.run();
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {

            }
        }).attachToRecyclerView(recyclerView);
    }
}
