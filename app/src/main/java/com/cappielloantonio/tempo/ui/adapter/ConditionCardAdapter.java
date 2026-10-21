package com.cappielloantonio.tempo.ui.adapter;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.databinding.ItemSmartConditionBinding;
import com.cappielloantonio.tempo.smartplaylist.Card;
import com.cappielloantonio.tempo.smartplaylist.CardValue;
import com.cappielloantonio.tempo.smartplaylist.DurationText;
import com.cappielloantonio.tempo.smartplaylist.FieldGroup;
import com.cappielloantonio.tempo.smartplaylist.Match;
import com.cappielloantonio.tempo.smartplaylist.SmartField;
import com.cappielloantonio.tempo.smartplaylist.SmartFields;
import com.cappielloantonio.tempo.smartplaylist.SmartLabels;
import com.cappielloantonio.tempo.smartplaylist.ValueKind;
import com.google.android.material.chip.Chip;

import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;

/**
 * The builder's condition cards (smart playlists spec §4): field, match, ✕, and the value input the
 * field and match take. Typing changes the card in place, without redrawing it (the keyboard stays);
 * a new field, match or chip redraws it through the page.
 */
public class ConditionCardAdapter extends RecyclerView.Adapter<ConditionCardAdapter.ViewHolder> {
    public interface Listener {
        void onCardChanged(int position, Card card);

        void onCardRemoved(int position);

        /** "+ add" on a card's chips: the page asks for the value. */
        void onAddValue(int position, Card card);

        void onPickDate(int position, Card card);
    }

    private final Listener listener;
    private List<Card> cards = new ArrayList<>();
    private boolean editable = true;

    public ConditionCardAdapter(Listener listener) {
        this.listener = listener;
    }

    /** Redraws only when the cards differ from those shown, which typing has already updated. */
    public void submit(List<Card> next, boolean nextEditable) {
        if (next.equals(cards) && nextEditable == editable) return;
        cards = new ArrayList<>(next);
        editable = nextEditable;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(ItemSmartConditionBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        holder.bind(cards.get(position));
    }

    @Override
    public int getItemCount() {
        return cards.size();
    }

    /** A typed change: kept here so the next submit doesn't redraw the card being typed in. */
    private void typed(int position, Card card) {
        if (position < 0 || position >= cards.size()) return;
        cards.set(position, card);
        listener.onCardChanged(position, card);
    }

    /** The field menu: each group's heading (not selectable), then its fields. */
    private static ArrayAdapter<Object> fieldMenu(Context context) {
        List<Object> items = new ArrayList<>();
        for (FieldGroup group : FieldGroup.values()) {
            items.add(group);
            for (SmartField field : SmartFields.ALL) if (field.getGroup() == group) items.add(field);
        }
        return new ArrayAdapter<Object>(context, R.layout.item_smart_menu, items) {
            @Override
            public boolean isEnabled(int position) {
                return getItem(position) instanceof SmartField;
            }

            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                Object item = getItem(position);
                boolean heading = item instanceof FieldGroup;
                view.setText(heading ? context.getString(SmartLabels.group((FieldGroup) item)) : SmartLabels.field(context, ((SmartField) item).getKey()));
                view.setTextAppearance(heading ? R.style.TextCaption : R.style.TextBody);
                return view;
            }

            @NonNull
            @Override
            public android.widget.Filter getFilter() {
                return everything(this, items);
            }
        };
    }

    /** A filter that always offers every item: these menus pick, they don't search. */
    private static android.widget.Filter everything(ArrayAdapter<?> adapter, List<?> items) {
        return new android.widget.Filter() {
            @Override
            protected FilterResults performFiltering(CharSequence constraint) {
                FilterResults results = new FilterResults();
                results.values = items;
                results.count = items.size();
                return results;
            }

            @Override
            protected void publishResults(CharSequence constraint, FilterResults results) {
                adapter.notifyDataSetChanged();
            }

            @Override
            public CharSequence convertResultToString(Object resultValue) {
                return "";
            }
        };
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        private final ItemSmartConditionBinding item;
        private Card card;
        private boolean binding;

        ViewHolder(ItemSmartConditionBinding item) {
            super(item.getRoot());
            this.item = item;
            Context context = item.getRoot().getContext();

            item.conditionField.setAdapter(fieldMenu(context));
            item.conditionField.setOnItemClickListener((parent, view, position, id) -> {
                Object picked = parent.getItemAtPosition(position);
                if (!(picked instanceof SmartField) || picked == card.getField()) {
                    item.conditionField.setText(SmartLabels.field(context, card.getField().getKey()), false);
                    return;
                }
                SmartField field = (SmartField) picked;
                listener.onCardChanged(getBindingAdapterPosition(), new Card(field, field.getMatches().get(0), null));
            });
            item.conditionMatch.setOnItemClickListener((parent, view, position, id) -> {
                Match match = card.getField().getMatches().get(position);
                if (match == card.getMatch()) return;
                boolean sameInput = card.getField().getKinds().get(match) == kind();
                listener.onCardChanged(getBindingAdapterPosition(), new Card(card.getField(), match, sameInput ? card.getValue() : null));
            });
            item.conditionRemove.setOnClickListener(v -> listener.onCardRemoved(getBindingAdapterPosition()));
            item.conditionDate.setOnClickListener(v -> listener.onPickDate(getBindingAdapterPosition(), card));

            TextWatcher typing = new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    if (!binding) typedHere(new Card(card.getField(), card.getMatch(), typedValue()));
                }
            };
            item.conditionText.addTextChangedListener(typing);
            item.conditionFrom.addTextChangedListener(typing);
            item.conditionTo.addTextChangedListener(typing);

            item.conditionStars.setOnItemClickListener((parent, view, position, id) ->
                    listener.onCardChanged(getBindingAdapterPosition(), new Card(card.getField(), card.getMatch(), new CardValue.Number(position))));
            item.conditionBool.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
                if (binding) return;
                CardValue value = group.getCheckedButtonId() == View.NO_ID ? null : new CardValue.Bool(group.getCheckedButtonId() == R.id.condition_yes);
                typedHere(new Card(card.getField(), card.getMatch(), value));
            });
        }

        /** A typed change: this card too, so a match picked next starts from it (final review, finding 2). */
        private void typedHere(Card typed) {
            card = typed;
            typed(getBindingAdapterPosition(), typed);
        }

        private ValueKind kind() {
            return card.getField().getKinds().get(card.getMatch());
        }

        void bind(Card card) {
            this.card = card;
            binding = true;
            Context context = itemView.getContext();
            ValueKind kind = kind();

            item.conditionField.setText(SmartLabels.field(context, card.getField().getKey()), false);
            List<String> matches = new ArrayList<>();
            for (Match match : card.getField().getMatches()) matches.add(context.getString(SmartLabels.match(card.getField(), match)));
            ArrayAdapter<String> matchMenu = new ArrayAdapter<String>(context, R.layout.item_smart_menu, matches) {
                @NonNull
                @Override
                public android.widget.Filter getFilter() {
                    return everything(this, matches);
                }
            };
            item.conditionMatch.setAdapter(matchMenu);
            item.conditionMatch.setText(context.getString(SmartLabels.match(card.getField(), card.getMatch())), false);

            item.conditionChips.setVisibility(kind == ValueKind.CHIPS ? View.VISIBLE : View.GONE);
            item.conditionTextLayout.setVisibility(kind == ValueKind.TEXT || kind == ValueKind.NUMBER || kind == ValueKind.DAYS || kind == ValueKind.DURATION ? View.VISIBLE : View.GONE);
            item.conditionRange.setVisibility(kind == ValueKind.RANGE || kind == ValueKind.DURATION_RANGE ? View.VISIBLE : View.GONE);
            item.conditionDate.setVisibility(kind == ValueKind.DATE ? View.VISIBLE : View.GONE);
            item.conditionStarsLayout.setVisibility(kind == ValueKind.STARS ? View.VISIBLE : View.GONE);
            item.conditionBool.setVisibility(kind == ValueKind.BOOLEAN ? View.VISIBLE : View.GONE);

            CardValue value = card.getValue();
            switch (kind) {
                case CHIPS:
                    bindChips(context, value instanceof CardValue.Texts ? ((CardValue.Texts) value).getValues() : new ArrayList<>());
                    break;
                case TEXT:
                    input(item.conditionText, InputType.TYPE_CLASS_TEXT, value instanceof CardValue.Text ? ((CardValue.Text) value).getValue() : "");
                    item.conditionTextLayout.setSuffixText(null);
                    item.conditionTextLayout.setHint(null);
                    break;
                case NUMBER:
                case DAYS:
                    input(item.conditionText, InputType.TYPE_CLASS_NUMBER, value instanceof CardValue.Number ? String.valueOf(((CardValue.Number) value).getValue()) : "");
                    item.conditionTextLayout.setSuffixText(kind == ValueKind.DAYS ? context.getString(R.string.smart_days) : null);
                    item.conditionTextLayout.setHint(null);
                    break;
                case DURATION:
                    input(item.conditionText, InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME,
                            value instanceof CardValue.Number ? DurationText.format(((CardValue.Number) value).getValue()) : "");
                    item.conditionTextLayout.setSuffixText(null);
                    item.conditionTextLayout.setHint(context.getString(R.string.smart_duration_hint));
                    break;
                case RANGE:
                case DURATION_RANGE: {
                    boolean duration = kind == ValueKind.DURATION_RANGE;
                    int type = duration ? InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME : InputType.TYPE_CLASS_NUMBER;
                    CardValue.Range range = value instanceof CardValue.Range ? (CardValue.Range) value : null;
                    input(item.conditionFrom, type, range == null ? "" : duration ? DurationText.format(range.getFrom()) : String.valueOf(range.getFrom()));
                    input(item.conditionTo, type, range == null ? "" : duration ? DurationText.format(range.getTo()) : String.valueOf(range.getTo()));
                    break;
                }
                case DATE:
                    item.conditionDate.setText(value instanceof CardValue.Date
                            ? ((CardValue.Date) value).getValue().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                            : context.getString(R.string.smart_pick_date));
                    break;
                case STARS: {
                    List<String> stars = new ArrayList<>();
                    for (int n = 0; n <= 5; n++) stars.add(context.getResources().getQuantityString(R.plurals.smart_stars, n, n));
                    item.conditionStars.setAdapter(new ArrayAdapter<String>(context, R.layout.item_smart_menu, stars) {
                        @NonNull
                        @Override
                        public android.widget.Filter getFilter() {
                            return everything(this, stars);
                        }
                    });
                    item.conditionStars.setText(value instanceof CardValue.Number ? stars.get((int) ((CardValue.Number) value).getValue()) : "", false);
                    break;
                }
                case BOOLEAN:
                    item.conditionBool.clearChecked();
                    if (value instanceof CardValue.Bool) item.conditionBool.check(((CardValue.Bool) value).getValue() ? R.id.condition_yes : R.id.condition_no);
                    break;
            }

            View[] inputs = {item.conditionField, item.conditionMatch, item.conditionText, item.conditionFrom, item.conditionTo,
                    item.conditionDate, item.conditionStars, item.conditionYes, item.conditionNo};
            for (View input : inputs) input.setEnabled(editable);
            item.conditionRemove.setVisibility(editable ? View.VISIBLE : View.GONE);
            binding = false;
        }

        private void input(EditText field, int type, String text) {
            field.setInputType(type);
            if (!field.getText().toString().equals(text)) field.setText(text);
        }

        private void bindChips(Context context, List<String> values) {
            item.conditionChips.removeAllViews();
            boolean excluding = card.getMatch() == Match.IS_NONE_OF;
            for (int i = 0; i < values.size(); i++) {
                int index = i;
                Chip chip = new Chip(context);
                chip.setText(values.get(i));
                chip.setCloseIconVisible(editable);
                chip.setEnabled(editable);
                if (excluding) {
                    chip.setChipBackgroundColor(android.content.res.ColorStateList.valueOf(color(context, com.google.android.material.R.attr.colorErrorContainer)));
                    chip.setTextColor(color(context, com.google.android.material.R.attr.colorOnErrorContainer));
                    chip.setCloseIconTint(android.content.res.ColorStateList.valueOf(color(context, com.google.android.material.R.attr.colorOnErrorContainer)));
                }
                chip.setOnCloseIconClickListener(v -> {
                    List<String> rest = new ArrayList<>(values);
                    rest.remove(index);
                    listener.onCardChanged(getBindingAdapterPosition(), new Card(card.getField(), card.getMatch(), rest.isEmpty() ? null : new CardValue.Texts(rest)));
                });
                item.conditionChips.addView(chip);
            }
            if (!editable) return;
            Chip add = new Chip(context);
            add.setId(R.id.condition_add_chip);
            add.setText(R.string.smart_add_value);
            add.setOnClickListener(v -> listener.onAddValue(getBindingAdapterPosition(), card));
            item.conditionChips.addView(add);
        }

        /** The typed value, null while it isn't one (empty, or not a number or a length). */
        @Nullable
        private CardValue typedValue() {
            String text = item.conditionText.getText().toString();
            switch (kind()) {
                case TEXT:
                    return text.trim().isEmpty() ? null : new CardValue.Text(text);
                case NUMBER:
                case DAYS: {
                    Long number = number(text);
                    return number == null ? null : new CardValue.Number(number);
                }
                case DURATION: {
                    Long seconds = DurationText.parse(text);
                    return seconds == null ? null : new CardValue.Number(seconds);
                }
                case RANGE:
                case DURATION_RANGE: {
                    boolean duration = kind() == ValueKind.DURATION_RANGE;
                    String from = item.conditionFrom.getText().toString();
                    String to = item.conditionTo.getText().toString();
                    Long a = duration ? DurationText.parse(from) : number(from);
                    Long b = duration ? DurationText.parse(to) : number(to);
                    return a == null || b == null ? null : new CardValue.Range(a, b);
                }
                default:
                    return card.getValue();
            }
        }

        @Nullable
        private Long number(String text) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }

        private int color(Context context, int attr) {
            android.util.TypedValue value = new android.util.TypedValue();
            context.getTheme().resolveAttribute(attr, value, true);
            return value.data;
        }
    }
}
