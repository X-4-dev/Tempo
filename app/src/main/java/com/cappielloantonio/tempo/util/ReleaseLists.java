package com.cappielloantonio.tempo.util;

import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.RecyclerView;

/**
 * Lets a page's lists go with its view. A fragment on the back stack stays as an object with its
 * adapter fields, and an adapter holds its RecyclerView through its observer, so every page kept
 * its whole old view tree: ten trips through Library kept ten of them, 3,000 views after a GC.
 */
public final class ReleaseLists {
    private ReleaseLists() {
    }

    /** For every fragment the activity shows, nested ones too. */
    public static void install(FragmentActivity activity) {
        activity.getSupportFragmentManager().registerFragmentLifecycleCallbacks(new FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentViewDestroyed(@NonNull FragmentManager manager, @NonNull Fragment fragment) {
                View view = fragment.getView();
                if (view != null && canRecycleRows(fragment)) release(view);
            }
        }, true);
    }

    /**
     * Whether {@code page}'s lists may let their rows go. With the activity going (a rotation),
     * everything goes with it, and rows recycled now would ask Glide for a destroyed activity, which
     * throws.
     */
    public static boolean canRecycleRows(Fragment page) {
        FragmentActivity host = page.getActivity();
        return host != null && !host.isDestroyed();
    }

    private static void release(View view) {
        if (view instanceof RecyclerView) {
            ((RecyclerView) view).setAdapter(null);
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) release(group.getChildAt(i));
        }
    }
}
