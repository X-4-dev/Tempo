package com.cappielloantonio.tempo.ui.dialog;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.glide.CustomGlideRequest;
import com.cappielloantonio.tempo.sonic.BlendItem;
import com.cappielloantonio.tempo.sonic.BlendSide;
import com.cappielloantonio.tempo.sonic.BlendStore;
import com.cappielloantonio.tempo.sonic.SonicBlend;
import com.cappielloantonio.tempo.viewmodel.BlendViewModel;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The Blend page's picker (board 5): finds songs and artists on the phone as the user types (never
 * the server), artists first; a tap puts one on the side the sheet was opened for, ticks it, and
 * leaves the sheet open for the next. Shares the page's model, so it lives through a rotation with it.
 */
public class BlendPickerSheet extends BottomSheetDialogFragment {
    private static final String SIDE = "blend_side";
    private static final String TAG = "blend_picker";

    private BlendViewModel viewModel;
    private BlendSide side;
    private final Rows rows = new Rows();

    /** Opens the picker for {@code side}, on the Blend page's own fragment manager. */
    public static void open(@NonNull FragmentManager fm, @NonNull BlendSide side) {
        if (fm.findFragmentByTag(TAG) != null) return;
        BlendPickerSheet sheet = new BlendPickerSheet();
        Bundle args = new Bundle();
        args.putString(SIDE, side.name());
        sheet.setArguments(args);
        sheet.show(fm, TAG);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.sheet_blend_picker, container, false);
        side = BlendSide.valueOf(requireArguments().getString(SIDE, BlendSide.ADD.name()));
        viewModel = new ViewModelProvider(requireParentFragment()).get(BlendViewModel.class);

        TextView title = view.findViewById(R.id.blend_picker_title_bar);
        title.setText(side == BlendSide.ADD ? R.string.blend_more_like : R.string.blend_less_like);

        RecyclerView list = view.findViewById(R.id.blend_picker_list);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(rows);

        TextView input = view.findViewById(R.id.blend_picker_input);
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                viewModel.find(s.toString());
            }
        });
        if (savedInstanceState == null) {
            viewModel.find("");
            input.requestFocus();
        }

        viewModel.getFound().observe(getViewLifecycleOwner(), found -> rows.show(found, viewModel.getBlend().getValue()));
        viewModel.getBlend().observe(getViewLifecycleOwner(), blend -> rows.show(rows.items, blend));
        return view;
    }

    private void pick(BlendItem item) {
        // Already ticked: a second tap would only move it to the end of its side
        if (onThisSide(viewModel.getBlend().getValue(), item)) return;
        if (!BlendStore.put(item, side)) {
            Toast.makeText(requireContext(), R.string.blend_side_full, Toast.LENGTH_SHORT).show();
        }
    }

    private boolean onThisSide(@Nullable SonicBlend blend, BlendItem item) {
        if (blend == null) return false;
        for (BlendItem there : side == BlendSide.ADD ? blend.getAdd() : blend.getSubtract()) {
            if (there.sameAs(item)) return true;
        }
        return false;
    }

    private final class Rows extends RecyclerView.Adapter<Rows.Row> {
        private List<BlendItem> items = Collections.emptyList();
        private final List<Boolean> checked = new ArrayList<>();

        void show(List<BlendItem> found, @Nullable SonicBlend blend) {
            items = found != null ? found : Collections.emptyList();
            checked.clear();
            for (BlendItem item : items) checked.add(onThisSide(blend, item));
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Row onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Row(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_blend_picker, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Row row, int position) {
            BlendItem item = items.get(position);
            boolean artist = item.getKind() == BlendItem.Kind.ARTIST;
            row.title.setText(item.getTitle());
            row.subtitle.setText(item.getSubtitle());
            row.subtitle.setVisibility(item.getSubtitle() != null ? View.VISIBLE : View.GONE);
            row.check.setVisibility(checked.get(position) ? View.VISIBLE : View.INVISIBLE);
            // Board 5: artists round, songs square, as elsewhere in the app
            CustomGlideRequest.Builder builder = CustomGlideRequest.Builder
                    .from(row.itemView.getContext(), item.getCoverArt(), artist ? CustomGlideRequest.ResourceType.Artist : CustomGlideRequest.ResourceType.Song);
            (artist ? builder.round() : builder).build().into(row.cover);
            row.itemView.setOnClickListener(v -> pick(item));
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class Row extends RecyclerView.ViewHolder {
            final ImageView cover;
            final TextView title;
            final TextView subtitle;
            final ImageView check;

            Row(@NonNull View view) {
                super(view);
                cover = view.findViewById(R.id.blend_picker_cover);
                title = view.findViewById(R.id.blend_picker_title);
                subtitle = view.findViewById(R.id.blend_picker_subtitle);
                check = view.findViewById(R.id.blend_picker_check);
            }
        }
    }
}
