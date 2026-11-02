package com.cappielloantonio.tempo.helper.recyclerview;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.cardview.widget.CardView;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cappielloantonio.tempo.util.NetworkUtil;
import com.cappielloantonio.tempo.util.Preferences;
import com.google.android.material.elevation.SurfaceColors;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws a section's outline before its content arrives: grey shapes where an item's images and
 * lines of text will be, repeated across the list, and the list kept at their height from the first
 * frame. Sections used to stay hidden until their answer came, then appear one after another, so
 * the page grew and shifted under the user (owner's report). The outlines go as soon as the answer
 * comes, and its items take their place at the same size; a section whose answer is empty is
 * hidden as before.
 */
public final class OutlineFrames extends RecyclerView.ItemDecoration {
    // Past the API clients' 30 s read timeout: a section still without an answer got none, and is
    // hidden as it was before outlines (an answer that comes later still shows it)
    private static final long GIVE_UP_MS = 35_000;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius;
    private final int rows;
    private final boolean vertical;

    // One item's shapes, relative to the item's top left corner, for a list measuredFor wide
    private final List<RectF> shapes = new ArrayList<>();
    private final Context context;
    private final @LayoutRes int itemLayout;
    private int measuredFor;
    private int itemWidth;
    private int itemHeight;

    /**
     * Shows {@code section} at once with outlines of {@code itemLayout} items in {@code list}, as
     * many rows as the section showed last time ({@code rowsIfUnknown} before it ever loaded), and
     * reserves their height. A section that was empty last time stays hidden until its answer, as
     * before, rather than being drawn and then taken away; so does every section while offline,
     * where most answers never come. {@code alongside} (a divider after the section) is shown and
     * hidden with it.
     */
    public static void frame(View section, RecyclerView list, @LayoutRes int itemLayout, String key, int rowsIfUnknown, View... alongside) {
        int rows = Preferences.getSectionRows(key, rowsIfUnknown);
        if (rows <= 0 || NetworkUtil.isOffline() || framesOf(list) != null) return;

        OutlineFrames frames = new OutlineFrames(list, itemLayout, rows);
        list.addItemDecoration(frames);
        list.setMinimumHeight(list.getPaddingTop() + frames.reservedHeight() + list.getPaddingBottom());
        setVisibility(View.VISIBLE, section, alongside);

        list.postDelayed(() -> {
            if (framesOf(list) != frames) return;

            unframe(list);
            setVisibility(View.GONE, section, alongside);
        }, GIVE_UP_MS);
    }

    /**
     * As UIUtil.showSection, for a section given outlines by {@link #frame}: shows it when
     * {@code items} has any and hides it otherwise, takes the outlines away, and remembers
     * {@code rows} (none when empty) for the next start. Null is an answer too: the section's read
     * couldn't load (code health DATA-1, VM-2), so it is hidden at once, as an empty one, rather
     * than waiting out the give-up time; the rows remembered stay, for the next start.
     *
     * @return whether there is a list to give the section's adapter, empty or not
     */
    public static boolean show(View section, RecyclerView list, String key, @Nullable List<?> items, int rows) {
        unframe(list);
        if (items == null) {
            section.setVisibility(View.GONE);
            return false;
        }

        boolean any = !items.isEmpty();
        section.setVisibility(any ? View.VISIBLE : View.GONE);
        Preferences.setSectionRows(key, any ? rows : 0);
        return true;
    }

    @Nullable
    private static OutlineFrames framesOf(RecyclerView list) {
        for (int i = 0; i < list.getItemDecorationCount(); i++) {
            if (list.getItemDecorationAt(i) instanceof OutlineFrames) return (OutlineFrames) list.getItemDecorationAt(i);
        }
        return null;
    }

    private static void unframe(RecyclerView list) {
        OutlineFrames frames = framesOf(list);
        if (frames == null) return;

        list.removeItemDecoration(frames);
        list.setMinimumHeight(0);
    }

    private static void setVisibility(int visibility, View section, View... alongside) {
        section.setVisibility(visibility);
        for (View view : alongside) view.setVisibility(visibility);
    }

    private OutlineFrames(RecyclerView list, @LayoutRes int itemLayout, int rows) {
        Context context = list.getContext();
        this.rows = Math.max(1, rows);
        // A paged grid gets its layout manager with its answer; until then it pages sideways
        RecyclerView.LayoutManager layoutManager = list.getLayoutManager();
        this.vertical = layoutManager instanceof LinearLayoutManager
                && !(layoutManager instanceof GridLayoutManager)
                && ((LinearLayoutManager) layoutManager).getOrientation() == RecyclerView.VERTICAL;
        radius = context.getResources().getDisplayMetrics().density * 8;
        paint.setColor(SurfaceColors.SURFACE_5.getColor(context));
        this.context = context;
        this.itemLayout = itemLayout;

        // Not laid out yet: the screen's width stands in for the list's until it is (onDraw)
        DisplayMetrics display = context.getResources().getDisplayMetrics();
        measure(list, display.widthPixels);
    }

    /** One item laid out without content, in a list {@code listWidth} wide: its images and text lines are the shapes to draw. */
    private void measure(RecyclerView list, int listWidth) {
        measuredFor = listWidth;
        shapes.clear();

        FrameLayout parent = new FrameLayout(context);
        View item = LayoutInflater.from(context).inflate(itemLayout, parent, false);
        int available = listWidth - list.getPaddingLeft() - list.getPaddingRight();
        ViewGroup.LayoutParams params = item.getLayoutParams();
        int widthSpec;
        if (list.getLayoutManager() instanceof FittedColumnsLayoutManager) {
            // A column of a fitted grid (genres, decades), as the grid will size it
            int column = ((FittedColumnsLayoutManager) list.getLayoutManager()).columnWidth(listWidth, list.getPaddingLeft(), list.getPaddingRight());
            widthSpec = View.MeasureSpec.makeMeasureSpec(column, View.MeasureSpec.EXACTLY);
        } else if (params != null && params.width == ViewGroup.LayoutParams.MATCH_PARENT) {
            widthSpec = View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.EXACTLY);
        } else {
            widthSpec = View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.AT_MOST);
        }
        item.measure(widthSpec, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        item.layout(0, 0, item.getMeasuredWidth(), item.getMeasuredHeight());
        itemWidth = Math.max(1, item.getMeasuredWidth());
        itemHeight = item.getMeasuredHeight();
        collectShapes(item, 0, 0);
    }

    private int reservedHeight() {
        return itemHeight * rows;
    }

    private void collectShapes(View view, int left, int top) {
        if (view.getVisibility() != View.VISIBLE) return;

        int x = left + view.getLeft();
        int y = top + view.getTop();
        if ((view instanceof ImageView || view instanceof CardView) && view.getWidth() > 0 && view.getHeight() > 0) {
            // A card (genre, year) is one block, its label inside it
            shapes.add(new RectF(x, y, x + view.getWidth(), y + view.getHeight()));
        } else if (view instanceof TextView && !(view instanceof Button)) {
            TextView text = (TextView) view;
            float line = text.getTextSize();
            float textTop = y + text.getPaddingTop() + (text.getLineHeight() - line) / 2;
            float textLeft = x + text.getPaddingLeft();
            float width = Math.max(line * 4, (view.getWidth() - text.getPaddingLeft() - text.getPaddingRight()) * 0.7f);
            shapes.add(new RectF(textLeft, textTop, textLeft + width, textTop + line));
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectShapes(group.getChildAt(i), x, y);
            }
        }
    }

    @Override
    public void onDraw(@NonNull Canvas canvas, @NonNull RecyclerView list, @NonNull RecyclerView.State state) {
        RecyclerView.Adapter<?> adapter = list.getAdapter();
        if (adapter != null && adapter.getItemCount() > 0) return;
        // On a section panel the list is narrower than the screen the shapes were measured for
        if (list.getWidth() > 0 && list.getWidth() != measuredFor) measure(list, list.getWidth());

        int columns = vertical ? 1 : Math.max(1, (list.getWidth() - list.getPaddingLeft() + itemWidth - 1) / itemWidth);
        for (int column = 0; column < columns; column++) {
            for (int row = 0; row < rows; row++) {
                float dx = list.getPaddingLeft() + column * itemWidth;
                float dy = list.getPaddingTop() + row * itemHeight;
                for (RectF shape : shapes) {
                    canvas.drawRoundRect(shape.left + dx, shape.top + dy, shape.right + dx, shape.bottom + dy, radius, radius, paint);
                }
            }
        }
    }
}
