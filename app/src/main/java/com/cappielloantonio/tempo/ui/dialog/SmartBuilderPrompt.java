package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.smartplaylist.SmartFields;
import com.cappielloantonio.tempo.smartplaylist.SmartSuggestions;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

/**
 * The smart playlist builder's prompts: a value for a card's chips, a limit of its own, and "Discard
 * changes?". Plain dialogs were gone after a rotation, the text typed with them, and their callbacks
 * held the old page (v1 review FRAG-6). A DialogFragment comes back with its text, and answers the
 * builder with a fragment result on {@link #REQUEST}, which reaches the page made after a rotation.
 */
public class SmartBuilderPrompt extends DialogFragment {
    public static final String TAG = "SmartBuilderPrompt";
    /** The result's key, on the builder's child fragment manager. */
    public static final String REQUEST = "smart_builder_prompt";

    /** In the result: which prompt answered (one of the kinds below). */
    public static final String KIND = "kind";
    /** In the result: the text typed (a value), the number typed (a limit), or absent when cancelled. */
    public static final String VALUE = "value";
    public static final String LIMIT = "limit";
    /** In the result of a value: the card it is for. */
    public static final String POSITION = "position";
    /** In the result of a limit: true when nothing was set (the menu must show the limit again). */
    public static final String CANCELLED = "cancelled";

    public static final String KIND_VALUE = "value";
    public static final String KIND_LIMIT = "limit";
    public static final String KIND_DISCARD = "discard";

    private static final String FIELD = "field";

    private AutoCompleteTextView input;
    private boolean answered;

    /** A value for the card at {@code position}, offering the library's values of {@code field}. */
    public static void askValue(@NonNull Fragment builder, int position, @NonNull String field) {
        Bundle args = new Bundle();
        args.putString(KIND, KIND_VALUE);
        args.putInt(POSITION, position);
        args.putString(FIELD, field);
        show(builder, args);
    }

    public static void askLimit(@NonNull Fragment builder) {
        Bundle args = new Bundle();
        args.putString(KIND, KIND_LIMIT);
        show(builder, args);
    }

    public static void askDiscard(@NonNull Fragment builder) {
        Bundle args = new Bundle();
        args.putString(KIND, KIND_DISCARD);
        show(builder, args);
    }

    private static void show(Fragment builder, Bundle args) {
        if (builder.getChildFragmentManager().isStateSaved() || builder.getChildFragmentManager().findFragmentByTag(TAG) != null) return;
        SmartBuilderPrompt prompt = new SmartBuilderPrompt();
        prompt.setArguments(args);
        prompt.show(builder.getChildFragmentManager(), TAG);
    }

    private String kind() {
        return requireArguments().getString(KIND, KIND_DISCARD);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(requireContext());
        switch (kind()) {
            case KIND_VALUE:
                return dialog.setTitle(R.string.smart_add_value_title)
                        .setView(valueInput(requireArguments().getString(FIELD, "")))
                        .setPositiveButton(R.string.smart_add, (d, which) -> answer(VALUE, input.getText().toString()))
                        .setNegativeButton(android.R.string.cancel, null)
                        .create();
            case KIND_LIMIT:
                View content = getLayoutInflater().inflate(R.layout.dialog_smart_value, null);
                input = content.findViewById(R.id.chip_input);
                input.setInputType(InputType.TYPE_CLASS_NUMBER);
                return dialog.setTitle(R.string.smart_builder_limit)
                        .setView(content)
                        .setPositiveButton(android.R.string.ok, (d, which) -> answerLimit())
                        .setNegativeButton(android.R.string.cancel, null)
                        .create();
            default:
                return dialog.setTitle(R.string.smart_discard_title)
                        .setPositiveButton(R.string.smart_discard, (d, which) -> answer(null, null))
                        .setNegativeButton(R.string.smart_keep_editing, null)
                        .create();
        }
    }

    private View valueInput(String field) {
        View content = getLayoutInflater().inflate(R.layout.dialog_smart_value, null);
        input = content.findViewById(R.id.chip_input);
        switch (field) {
            case "genre":
                SmartSuggestions.genres(this::offer);
                break;
            case "releasetype":
                offer(SmartFields.RELEASE_TYPES);
                break;
            case "mood":
                // From the local copy: AudioMuse's vocabulary changes while it's tuned
                SmartSuggestions.moods(this::offer);
                break;
            case "vocals":
                offer(SmartFields.VOCALS);
                break;
            case "instrument":
                SmartSuggestions.instruments(this::offer);
                break;
            case "artist":
            case "albumartist":
            case "album":
                input.addTextChangedListener(new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                    }

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                    }

                    @Override
                    public void afterTextChanged(Editable s) {
                        if (field.equals("album")) SmartSuggestions.albums(s.toString(), SmartBuilderPrompt.this::offer);
                        else SmartSuggestions.artists(s.toString(), SmartBuilderPrompt.this::offer);
                    }
                });
                break;
            default:
                break;
        }
        return content;
    }

    private void offer(List<String> names) {
        if (input == null || getContext() == null) return;
        input.setAdapter(new ArrayAdapter<>(requireContext(), R.layout.item_smart_menu, names));
        if (input.hasFocus() && input.getText().length() > 0) input.showDropDown();
    }

    private void answerLimit() {
        try {
            int limit = Integer.parseInt(input.getText().toString().trim());
            if (limit > 0) {
                Bundle result = result();
                result.putInt(LIMIT, limit);
                send(result);
                return;
            }
        } catch (NumberFormatException ignored) {
            // Nothing typed, or not a number: the limit stays
        }
        cancelled();
    }

    private void answer(@Nullable String key, @Nullable String value) {
        Bundle result = result();
        if (key != null) result.putString(key, value);
        send(result);
    }

    private Bundle result() {
        Bundle result = new Bundle();
        result.putString(KIND, kind());
        if (requireArguments().containsKey(POSITION)) result.putInt(POSITION, requireArguments().getInt(POSITION));
        return result;
    }

    private void send(Bundle result) {
        answered = true;
        getParentFragmentManager().setFragmentResult(REQUEST, result);
    }

    // The limit menu shows "Other…" once picked: told to show the limit again when none was set
    private void cancelled() {
        if (answered || !KIND_LIMIT.equals(kind())) return;
        Bundle result = result();
        result.putBoolean(CANCELLED, true);
        send(result);
    }

    @Override
    public void onDismiss(@NonNull DialogInterface dialog) {
        super.onDismiss(dialog);
        // Cancel, Back or a tap outside; not a rotation, which dismisses the dialog it then re-creates
        if (!isStateSaved() && getActivity() != null && !requireActivity().isChangingConfigurations()) cancelled();
    }
}
