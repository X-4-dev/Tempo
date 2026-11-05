package com.cappielloantonio.tempo.ui.fragment;

/**
 * Whether a paged catalogue should go to its top: a new order's list shares items with the last one,
 * and the paged list keeps its place on them, so it could stay in the middle of the new order (W3).
 * Told of each refresh's loading state: the list goes to the top once the new order's first page is
 * in, and an append finishing meanwhile, or a redraw with no order chosen, moves nothing.
 */
final class TopAfterSort {
    private boolean chosen;
    private boolean loadingIt;

    void orderChosen() {
        chosen = true;
        loadingIt = false;
    }

    /** @return whether to go to the top now */
    boolean refreshLoading(boolean loading) {
        if (!chosen) return false;
        if (loading) {
            loadingIt = true;
            return false;
        }
        if (!loadingIt) return false;
        chosen = false;
        loadingIt = false;
        return true;
    }
}
