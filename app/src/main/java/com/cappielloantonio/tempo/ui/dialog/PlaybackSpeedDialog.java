package com.cappielloantonio.tempo.ui.dialog;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.cappielloantonio.tempo.R;
import com.cappielloantonio.tempo.util.PlaybackSpeed;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;

/**
 * Playback speed with a slider and -/+ steps, an optional pitch change, and Reset (Tempus #413,
 * #857). Every change is saved and applied at once; the dialog only closes.
 *
 * Each change is announced as a fragment result ({@link #RESULT_KEY}) rather than through a
 * listener set by the caller: a listener is lost when the dialog is recreated (e.g. rotated) and
 * would hold a media controller released when the player screen stops, so changes were saved but
 * not applied.
 */
public class PlaybackSpeedDialog extends DialogFragment {
    /** Fragment result sent after every change; the speed and pitch are already saved in Preferences. */
    public static final String RESULT_KEY = "playback_speed_changed";

    private TextView speedValue;
    private Slider speedSlider;
    private Button speedDecrease;
    private Button speedIncrease;
    private MaterialSwitch pitchSwitch;
    private MaterialSwitch manualPitchSwitch;
    private View manualPitchContainer;
    private TextView pitchValue;
    private Slider pitchSlider;
    private Button pitchDecrease;
    private Button pitchIncrease;
    private Button resetButton;

    private float speed;
    private float pitch;
    // Set while the controls are moved in code, so their listeners don't save or apply anything
    private boolean updating;

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_playback_speed, null);
        speedValue = view.findViewById(R.id.playback_speed_value_text_view);
        speedSlider = view.findViewById(R.id.playback_speed_slider);
        speedDecrease = view.findViewById(R.id.playback_speed_decrease_button);
        speedIncrease = view.findViewById(R.id.playback_speed_increase_button);
        pitchSwitch = view.findViewById(R.id.playback_speed_pitch_switch);
        manualPitchSwitch = view.findViewById(R.id.playback_speed_manual_pitch_switch);
        manualPitchContainer = view.findViewById(R.id.playback_speed_manual_pitch_container);
        pitchValue = view.findViewById(R.id.playback_speed_manual_pitch_value_text_view);
        pitchSlider = view.findViewById(R.id.playback_speed_manual_pitch_slider);
        pitchDecrease = view.findViewById(R.id.playback_speed_manual_pitch_decrease_button);
        pitchIncrease = view.findViewById(R.id.playback_speed_manual_pitch_increase_button);

        speed = PlaybackSpeed.normalizeSpeed(Preferences.getPlaybackSpeed());
        pitch = PlaybackSpeed.normalizePitch(Preferences.getPlaybackSpeedManualPitch());

        setUpSlider(speedSlider, PlaybackSpeed.MIN_SPEED, PlaybackSpeed.MAX_SPEED, PlaybackSpeed.SPEED_STEP,
                value -> getString(R.string.player_playback_speed, value));
        setUpSlider(pitchSlider, PlaybackSpeed.MIN_PITCH, PlaybackSpeed.MAX_PITCH, PlaybackSpeed.PITCH_STEP,
                value -> getString(R.string.playback_speed_manual_pitch_value, value * 100.0f));

        updating = true;
        pitchSwitch.setChecked(Preferences.isPlaybackSpeedPitchEnabled());
        manualPitchSwitch.setChecked(Preferences.isPlaybackSpeedManualPitchEnabled());
        updating = false;
        refresh();

        speedSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) setSpeed(PlaybackSpeed.fromSlider(value, PlaybackSpeed.MIN_SPEED, PlaybackSpeed.MAX_SPEED));
        });
        speedDecrease.setOnClickListener(v -> setSpeed(speed - PlaybackSpeed.SPEED_STEP));
        speedIncrease.setOnClickListener(v -> setSpeed(speed + PlaybackSpeed.SPEED_STEP));

        pitchSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) setPitch(PlaybackSpeed.fromSlider(value, PlaybackSpeed.MIN_PITCH, PlaybackSpeed.MAX_PITCH));
        });
        pitchDecrease.setOnClickListener(v -> setPitch(pitch - PlaybackSpeed.PITCH_STEP));
        pitchIncrease.setOnClickListener(v -> setPitch(pitch + PlaybackSpeed.PITCH_STEP));

        pitchSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updating) return;
            Preferences.setPlaybackSpeedPitchEnabled(isChecked);
            refresh();
            apply();
        });
        manualPitchSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updating) return;
            Preferences.setPlaybackSpeedManualPitchEnabled(isChecked);
            refresh();
            apply();
        });

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireActivity())
                .setTitle(R.string.playback_speed_dialog_title)
                .setView(view)
                .setNeutralButton(R.string.playback_speed_dialog_reset_button, null)
                .setNegativeButton(R.string.playback_speed_dialog_negative_button, (dialogInterface, id) -> dialogInterface.cancel())
                .create();

        // Set up once shown, so pressing Reset doesn't close the dialog
        dialog.setOnShowListener(dialogInterface -> {
            resetButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            resetButton.setOnClickListener(v -> reset());
            refresh();
        });

        return dialog;
    }

    private void setUpSlider(Slider slider, float min, float max, float step, ValueLabel label) {
        slider.setValueFrom(PlaybackSpeed.SLIDER_FROM);
        slider.setValueTo(PlaybackSpeed.SLIDER_TO);
        slider.setStepSize(0.0f);
        slider.setLabelFormatter(value -> label.format(
                PlaybackSpeed.normalize(PlaybackSpeed.fromSlider(value, min, max), min, max, step)));
    }

    private interface ValueLabel {
        String format(float value);
    }

    private void setSpeed(float value) {
        speed = PlaybackSpeed.normalizeSpeed(value);
        Preferences.setPlaybackSpeed(speed);
        refresh();
        apply();
    }

    private void setPitch(float value) {
        pitch = PlaybackSpeed.normalizePitch(value);
        Preferences.setPlaybackSpeedManualPitch(pitch);
        refresh();
        apply();
    }

    private void reset() {
        speed = PlaybackSpeed.DEFAULT_SPEED;
        pitch = PlaybackSpeed.DEFAULT_PITCH;
        Preferences.setPlaybackSpeed(speed);
        Preferences.setPlaybackSpeedManualPitch(pitch);
        Preferences.setPlaybackSpeedPitchEnabled(false);
        Preferences.setPlaybackSpeedManualPitchEnabled(false);

        updating = true;
        pitchSwitch.setChecked(false);
        manualPitchSwitch.setChecked(false);
        updating = false;
        refresh();
        apply();
    }

    private void apply() {
        getParentFragmentManager().setFragmentResult(RESULT_KEY, Bundle.EMPTY);
    }

    /** Shows the current speed, pitch and switches on every control. */
    private void refresh() {
        speedValue.setText(getString(R.string.player_playback_speed, speed));
        speedSlider.setValue(PlaybackSpeed.toSlider(speed, PlaybackSpeed.MIN_SPEED, PlaybackSpeed.MAX_SPEED));
        speedDecrease.setEnabled(speed > PlaybackSpeed.MIN_SPEED + 0.001f);
        speedIncrease.setEnabled(speed < PlaybackSpeed.MAX_SPEED - 0.001f);

        pitchValue.setText(getString(R.string.playback_speed_manual_pitch_value, pitch * 100.0f));
        pitchSlider.setValue(PlaybackSpeed.toSlider(pitch, PlaybackSpeed.MIN_PITCH, PlaybackSpeed.MAX_PITCH));
        pitchDecrease.setEnabled(pitch > PlaybackSpeed.MIN_PITCH + 0.001f);
        pitchIncrease.setEnabled(pitch < PlaybackSpeed.MAX_PITCH - 0.001f);

        boolean pitchEnabled = pitchSwitch.isChecked();
        boolean manualPitchEnabled = manualPitchSwitch.isChecked();
        manualPitchSwitch.setVisibility(pitchEnabled ? View.VISIBLE : View.GONE);
        manualPitchContainer.setVisibility(pitchEnabled && manualPitchEnabled ? View.VISIBLE : View.GONE);

        if (resetButton != null) {
            resetButton.setEnabled(!PlaybackSpeed.isSame(speed, PlaybackSpeed.DEFAULT_SPEED)
                    || pitchEnabled
                    || manualPitchEnabled
                    || !PlaybackSpeed.isSame(pitch, PlaybackSpeed.DEFAULT_PITCH));
        }
    }
}
