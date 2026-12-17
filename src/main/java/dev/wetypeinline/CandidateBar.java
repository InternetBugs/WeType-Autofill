package dev.wetypeinline;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.HorizontalScrollView;
import android.widget.RelativeLayout;

final class CandidateBar extends HorizontalScrollView implements ViewTreeObserver.OnGlobalLayoutListener,
        ViewTreeObserver.OnPreDrawListener {
    private static final String CANDIDATE_VIEW =
            WeTypeModule.PACKAGE + ".plugin.hld.candidate.ImeCandidateView";

    private final ViewGroup area;
    private final int minVisibleWidth;
    private final Rect bounds = new Rect();
    private final Rect clip = new Rect();
    private final Rect previousClip = new Rect();
    private RelativeLayout candidates;
    private View menu;
    private ViewGroup actions;
    private boolean listening;

    CandidateBar(ViewGroup area) {
        super(area.getContext());
        this.area = area;
        minVisibleWidth = Math.round(24 * getResources().getDisplayMetrics().density);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setFillViewport(true);
        setVisibility(INVISIBLE);
    }

    void attach() {
        if (!listening) {
            listening = true;
            area.getViewTreeObserver().addOnGlobalLayoutListener(this);
            area.getViewTreeObserver().addOnPreDrawListener(this);
            onGlobalLayout();
        }
    }

    void detach() {
        listening = false;
        area.getViewTreeObserver().removeOnGlobalLayoutListener(this);
        area.getViewTreeObserver().removeOnPreDrawListener(this);
        if (getParent() instanceof ViewGroup parent) {
            parent.removeView(this);
        }
    }

    @Override
    public void onGlobalLayout() {
        if (!listening) {
            return;
        }
        if (candidates == null || !candidates.isAttachedToWindow()) {
            candidates = findCandidates(area);
            if (candidates == null) {
                return;
            }
            // WeType 4.0.2 keeps the menu and the right-hand actions in separate containers.
            actions = null;
            menu = null;
        }
        if (menu == null || !menu.isAttachedToWindow()) {
            menu = findPart("v8");
        }
        if (actions == null || actions.getParent() != candidates) {
            View tools = findPart("lg");
            actions = tools instanceof ViewGroup group ? group : null;
        }

        // WeType hides the menu while composing. Let it own the whole row in that state.
        if (menu == null || !menu.isShown() || menu.getWidth() == 0) {
            setVisibility(INVISIBLE);
            return;
        }
        bounds.set(0, 0, menu.getWidth(), menu.getHeight());
        candidates.offsetDescendantRectToMyCoords(menu, bounds);
        bounds.left = bounds.right;
        bounds.right = actionStart();
        if (bounds.width() < bounds.height() || bounds.height() <= 0) {
            setVisibility(INVISIBLE);
            return;
        }

        if (getParent() instanceof ViewGroup previous && previous != candidates) {
            previous.removeView(this);
        }
        RelativeLayout.LayoutParams params = (RelativeLayout.LayoutParams) getLayoutParams();
        if (getParent() == null || params.width != bounds.width() || params.height != bounds.height()
                || params.leftMargin != bounds.left || params.topMargin != bounds.top) {
            params = new RelativeLayout.LayoutParams(bounds.width(), bounds.height());
            params.leftMargin = bounds.left;
            params.topMargin = bounds.top;
            if (getParent() == null) {
                candidates.addView(this, params);
            } else {
                setLayoutParams(params);
            }
        }
        setVisibility(VISIBLE);
    }

    private int actionStart() {
        if (actions == null || !actions.isShown() || actions.getChildCount() == 0) {
            return candidates.getWidth() - menu.getWidth();
        }
        int right = candidates.getWidth();
        for (int i = 0; i < actions.getChildCount(); i++) {
            View action = actions.getChildAt(i);
            if (action.getVisibility() == VISIBLE) {
                right = Math.min(right, actions.getLeft() + action.getLeft());
            }
        }
        return right;
    }

    private View findPart(String name) {
        int id = candidates.getResources().getIdentifier(name, "id", WeTypeModule.PACKAGE);
        return id == 0 ? null : candidates.findViewById(id);
    }

    private static RelativeLayout findCandidates(ViewGroup root) {
        if (root instanceof RelativeLayout layout && CANDIDATE_VIEW.equals(root.getClass().getName())) {
            return layout;
        }
        for (int i = 0; i < root.getChildCount(); i++) {
            if (root.getChildAt(i) instanceof ViewGroup child) {
                RelativeLayout result = findCandidates(child);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    @Override
    public boolean onPreDraw() {
        if (listening && isShown()) {
            // Advance the fling before Android submits the surface crops for this frame.
            computeScroll();
            clipSuggestions();
        }
        return true;
    }

    // InlineContentView draws on a separate surface. Clip it at both native buttons.
    private void clipSuggestions() {
        ViewGroup row = (ViewGroup) getChildAt(0);
        if (row == null) {
            return;
        }
        int left = row.getWidth();
        int right = 0;
        for (int i = 0; i < row.getChildCount(); i++) {
            ViewGroup slot = (ViewGroup) row.getChildAt(i);
            View content = slot.getChildAt(0);
            if (content == null) {
                continue;
            }
            int x = row.getLeft() + slot.getLeft() + content.getLeft() - getScrollX();
            clip.set(0, 0, content.getWidth(), content.getHeight());
            // An empty crop can expose the whole surface on Android 15.
            if (!clip.intersect(-x, 0, getWidth() - x, getHeight())
                    || clip.width() < Math.min(minVisibleWidth, content.getWidth())) {
                slot.setVisibility(INVISIBLE);
                continue;
            }
            if (!content.getClipBounds(previousClip) || !previousClip.equals(clip)) {
                content.setClipBounds(clip);
            }
            slot.setVisibility(VISIBLE);
            left = Math.min(left, slot.getLeft());
            right = Math.max(right, slot.getRight());
        }
        // LinearLayout still draws dividers next to invisible slots.
        clip.set(left, 0, right, row.getHeight());
        if (!row.getClipBounds(previousClip) || !previousClip.equals(clip)) {
            row.setClipBounds(clip);
        }
    }
}
