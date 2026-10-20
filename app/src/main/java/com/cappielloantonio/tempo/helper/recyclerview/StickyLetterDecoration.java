package com.cappielloantonio.tempo.helper.recyclerview;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.R;

/**
 * Letter headers for the artist browser (UI refresh §3b): a gap with the letter before each
 * group's first row, and the current group's letter pinned at the top, pushed up by the next one.
 */
public class StickyLetterDecoration extends RecyclerView.ItemDecoration {
    /** The letter of the row at a position, null for rows outside the groups. */
    public interface Letters {
        @Nullable
        String letterAt(int position);
    }

    private final Letters letters;
    private final int gap;
    private final int start;
    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint background = new Paint();

    public StickyLetterDecoration(Context context, Letters letters) {
        this.letters = letters;
        this.gap = context.getResources().getDimensionPixelSize(R.dimen.spacing_xxl);
        this.start = context.getResources().getDimensionPixelSize(R.dimen.spacing_lg);

        TypedArray attrs = context.obtainStyledAttributes(new int[]{androidx.appcompat.R.attr.colorPrimary, com.google.android.material.R.attr.colorSurface});
        paint.setColor(attrs.getColor(0, 0));
        background.setColor(attrs.getColor(1, 0));
        attrs.recycle();

        // The TextTitle style: 18sp, bold
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 18, context.getResources().getDisplayMetrics()));
        paint.setFakeBoldText(true);
    }

    private boolean startsGroup(int position) {
        String letter = letters.letterAt(position);
        return letter != null && (position == 0 || !letter.equals(letters.letterAt(position - 1)));
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        int position = parent.getChildAdapterPosition(view);
        if (position != RecyclerView.NO_POSITION && startsGroup(position)) outRect.top = gap;
    }

    @Override
    public void onDrawOver(@NonNull Canvas canvas, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        if (parent.getChildCount() == 0) return;

        // Each group's letter in the gap above its first row
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int position = parent.getChildAdapterPosition(child);
            if (position != RecyclerView.NO_POSITION && startsGroup(position)) {
                drawLetter(canvas, letters.letterAt(position), child.getTop() - gap);
            }
        }

        // The current group's letter pinned at the top, pushed up as the next group's arrives
        View first = parent.getChildAt(0);
        int position = parent.getChildAdapterPosition(first);
        String letter = position != RecyclerView.NO_POSITION ? letters.letterAt(position) : null;
        if (letter == null) return;

        int top = 0;
        for (int i = 1; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int next = parent.getChildAdapterPosition(child);
            if (next != RecyclerView.NO_POSITION && startsGroup(next)) {
                top = Math.min(0, child.getTop() - 2 * gap);
                break;
            }
        }
        canvas.drawRect(0, top, parent.getWidth(), top + gap, background);
        drawLetter(canvas, letter, top);
    }

    private void drawLetter(Canvas canvas, String letter, int top) {
        Paint.FontMetrics metrics = paint.getFontMetrics();
        float baseline = top + (gap - metrics.ascent - metrics.descent) / 2f;
        canvas.drawText(letter, start, baseline, paint);
    }
}
