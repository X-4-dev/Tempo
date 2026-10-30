package com.cappielloantonio.tempo.ui.view;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

/**
 * A page header's one line (owner, 2026-10-30): its first child, the count, at the start, and the
 * other children, the page's buttons, at the end. When the buttons don't fit beside the count (a
 * long count, or the Greek labels), they drop to a line of their own under it, at the start.
 * Children are measured at their own size; gone children take no room.
 */
public class HeaderRow extends ViewGroup {
    private final int buttonGap;
    private final int countGap;
    private final int lineGap;
    // Whether the last measure put the buttons on a second line
    private boolean wrapped;

    public HeaderRow(Context context) {
        this(context, null);
    }

    public HeaderRow(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        float density = getResources().getDisplayMetrics().density;
        buttonGap = Math.round(8 * density);
        countGap = Math.round(12 * density);
        lineGap = Math.round(8 * density);
    }

    public boolean isWrapped() {
        return wrapped;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int available = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        int childWidthSpec = MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST);
        int childHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);

        View count = null;
        int buttonsWidth = 0;
        int buttonsHeight = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            child.measure(childWidthSpec, childHeightSpec);
            if (count == null && i == 0) {
                count = child;
                continue;
            }
            if (buttonsWidth > 0) buttonsWidth += buttonGap;
            buttonsWidth += child.getMeasuredWidth();
            buttonsHeight = Math.max(buttonsHeight, child.getMeasuredHeight());
        }

        int countWidth = count != null ? count.getMeasuredWidth() : 0;
        int countHeight = count != null ? count.getMeasuredHeight() : 0;
        wrapped = count != null && buttonsWidth > 0 && countWidth + countGap + buttonsWidth > available;

        int height;
        if (wrapped) {
            height = countHeight + lineGap + buttonsHeight;
        } else {
            height = Math.max(countHeight, buttonsHeight);
            // The count gets what the buttons leave, so a long one ends in "…" rather than under them
            if (count != null && buttonsWidth > 0) {
                count.measure(MeasureSpec.makeMeasureSpec(available - countGap - buttonsWidth, MeasureSpec.AT_MOST), childHeightSpec);
            }
        }
        setMeasuredDimension(resolveSize(width, widthMeasureSpec),
                resolveSize(height + getPaddingTop() + getPaddingBottom(), heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int start = rtl ? r - l - getPaddingRight() : getPaddingLeft();
        int end = rtl ? getPaddingLeft() : r - l - getPaddingRight();
        int top = getPaddingTop();

        View count = getChildCount() > 0 && getChildAt(0).getVisibility() != GONE ? getChildAt(0) : null;
        int countHeight = count != null ? count.getMeasuredHeight() : 0;
        int buttonsHeight = 0;
        int buttonsWidth = 0;
        for (int i = count != null ? 1 : 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            if (buttonsWidth > 0) buttonsWidth += buttonGap;
            buttonsWidth += child.getMeasuredWidth();
            buttonsHeight = Math.max(buttonsHeight, child.getMeasuredHeight());
        }

        int lineHeight = wrapped ? countHeight : Math.max(countHeight, buttonsHeight);
        if (count != null) {
            int y = top + (lineHeight - countHeight) / 2;
            place(count, rtl ? start - count.getMeasuredWidth() : start, y);
        }

        int buttonsTop = wrapped ? top + countHeight + lineGap : top;
        int buttonsLine = wrapped ? buttonsHeight : lineHeight;
        // Wrapped, the buttons start under the count; beside it, they end at the row's end
        int x = wrapped ? start : (rtl ? end + buttonsWidth : end - buttonsWidth);
        for (int i = count != null ? 1 : 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int y = buttonsTop + (buttonsLine - child.getMeasuredHeight()) / 2;
            if (rtl) {
                place(child, x - child.getMeasuredWidth(), y);
                x -= child.getMeasuredWidth() + buttonGap;
            } else {
                place(child, x, y);
                x += child.getMeasuredWidth() + buttonGap;
            }
        }
    }

    private static void place(View child, int left, int top) {
        child.layout(left, top, left + child.getMeasuredWidth(), top + child.getMeasuredHeight());
    }
}
