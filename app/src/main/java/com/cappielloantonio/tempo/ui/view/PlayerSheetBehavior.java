package com.cappielloantonio.tempo.ui.view;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.coordinatorlayout.widget.CoordinatorLayout;

import com.google.android.material.bottomsheet.BottomSheetBehavior;

/**
 * The player sheet. An open sheet takes every vertical drag that starts where its content can't
 * scroll up, and one that goes up has nowhere to take it, so swiping up in the player did
 * nothing: the pager under it (player, then queue) never saw the drag. Here an upward drag on the
 * open sheet is left to that pager, which turns to the queue; downward drags still close the sheet.
 */
public class PlayerSheetBehavior<V extends View> extends BottomSheetBehavior<V> {
    private final int touchSlop;

    private float downY;
    private boolean leftToContent;

    public PlayerSheetBehavior(@NonNull Context context, AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    @Override
    public boolean onInterceptTouchEvent(@NonNull CoordinatorLayout parent, @NonNull V child, @NonNull MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downY = event.getY();
                leftToContent = false;
                break;

            case MotionEvent.ACTION_MOVE:
                // Decided before the sheet would take the drag, which it does once it passes the slop
                if (!leftToContent && getState() == STATE_EXPANDED && downY - event.getY() > touchSlop) {
                    leftToContent = true;
                }
                if (leftToContent) return false;
                break;

            default:
                break;
        }

        return super.onInterceptTouchEvent(parent, child, event);
    }
}
