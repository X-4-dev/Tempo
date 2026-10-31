package com.cappielloantonio.tempo.ui.view;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The player's position and length (owner, 2026-10-31): Media3 writes them as "00:08" and "01:51";
 * this shows "0:08" and "1:51", as every other length in the app. Hours ("1:02:03") are left alone.
 */
public class TimeLabel extends AppCompatTextView {
    private static final Pattern LEADING_ZERO = Pattern.compile("^(-?)0(\\d:\\d\\d)$");

    public TimeLabel(Context context) {
        super(context);
    }

    public TimeLabel(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public TimeLabel(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public void setText(CharSequence text, BufferType type) {
        super.setText(shorten(text), type);
    }

    /** "00:08" to "0:08", "09:59" to "9:59"; anything else as it is. */
    @Nullable
    public static CharSequence shorten(@Nullable CharSequence text) {
        if (text == null) return null;
        Matcher matcher = LEADING_ZERO.matcher(text);
        return matcher.matches() ? matcher.group(1) + matcher.group(2) : text;
    }
}
