package io.github.internetbugs.wetype_autofill;

import android.graphics.Rect;
import android.inputmethodservice.InputMethodService;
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
    private final int edgeGap;
    private final Rect bounds = new Rect();
    private final Rect temp = new Rect();
    private final Rect clip = new Rect();
    private final Rect previousClip = new Rect();
    private RelativeLayout candidates;
    private View menu;
    private View logo;
    private ViewGroup actions;
    private boolean listening;

    CandidateBar(ViewGroup area) {
        super(area.getContext());
        this.area = area;
        edgeGap = Math.round(10 * getResources().getDisplayMetrics().density);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setVisibility(INVISIBLE);
    }

    static int pillHeight(InputMethodService service) {
        float density = service.getResources().getDisplayMetrics().density;
        int fallback = Math.round(34.3f * density);
        if (service.getWindow() == null || service.getWindow().getWindow() == null) {
            return fallback;
        }
        View area = service.getWindow().getWindow().findViewById(android.R.id.inputArea);
        if (!(area instanceof ViewGroup group)) {
            return fallback;
        }
        RelativeLayout candidates = findCandidates(group);
        if (candidates == null) {
            return fallback;
        }
        int id = candidates.getResources().getIdentifier("v9", "id", WeTypeModule.PACKAGE);
        View logo = id == 0 ? null : candidates.findViewById(id);
        if (logo == null || logo.getHeight() <= 0) {
            return fallback;
        }
        int min = Math.round(30 * density);
        int max = Math.round(42 * density);
        return Math.max(min, Math.min(max, logo.getHeight()));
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
            logo = null;
        }
        if (menu == null || !menu.isAttachedToWindow()) {
            menu = findPart("v8");
        }
        if (logo == null || !logo.isAttachedToWindow()) {
            logo = findPart("v9");
        }
        if (actions == null || actions.getParent() != candidates) {
            View tools = findPart("lg");
            actions = tools instanceof ViewGroup group ? group : null;
        }

        // WeType hides the menu while composing or showing its clipboard strip.
        if (menu == null || !menu.isShown() || menu.getWidth() == 0) {
            setVisibility(INVISIBLE);
            return;
        }

        // Lock vertical position and height to WeType's circular logo button (id/v9).
        if (logo != null && logo.isShown() && logo.getWidth() > 0 && logo.getHeight() > 0) {
            bounds.set(0, 0, logo.getWidth(), logo.getHeight());
            candidates.offsetDescendantRectToMyCoords(logo, bounds);
            int leftInset = bounds.left;
            int circleHeight = bounds.height();
            bounds.left = bounds.right + edgeGap;
            bounds.right = actionCircleLeft(circleHeight, leftInset) - edgeGap;
        } else {
            bounds.set(0, 0, menu.getWidth(), menu.getHeight());
            candidates.offsetDescendantRectToMyCoords(menu, bounds);
            int pill = Math.round(34.3f * getResources().getDisplayMetrics().density);
            int top = bounds.top + Math.max(0, (bounds.height() - pill) / 2);
            bounds.left = bounds.right;
            bounds.right = actionStart();
            bounds.top = top;
            bounds.bottom = top + pill;
        }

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

    private int actionCircleLeft(int circleHeight, int leftInset) {
        if (actions == null || !actions.isShown() || actions.getChildCount() == 0) {
            return candidates.getWidth() - leftInset - circleHeight;
        }
        View leftmost = null;
        int leftmostX = candidates.getWidth();
        for (int i = 0; i < actions.getChildCount(); i++) {
            View action = actions.getChildAt(i);
            if (action.getVisibility() == VISIBLE && action.getWidth() > 0) {
                int x = actions.getLeft() + action.getLeft();
                if (x < leftmostX) {
                    leftmostX = x;
                    leftmost = action;
                }
            }
        }
        if (leftmost == null) {
            return candidates.getWidth() - leftInset - circleHeight;
        }
        View circle = findSquareButton(leftmost, circleHeight);
        if (circle != null) {
            temp.set(0, 0, circle.getWidth(), circle.getHeight());
            candidates.offsetDescendantRectToMyCoords(circle, temp);
            return temp.left;
        }
        return leftmostX + Math.max(0, leftInset / 2);
    }

    private static View findSquareButton(View view, int size) {
        if (view.getVisibility() != VISIBLE) {
            return null;
        }
        if (Math.abs(view.getHeight() - size) <= 2 && Math.abs(view.getWidth() - size) <= 2) {
            return view;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = findSquareButton(group.getChildAt(i), size);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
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

    // InlineContentView draws on a separate surface. Clip it to match the pill strip viewport.
    private void clipSuggestions() {
        ViewGroup row = (ViewGroup) getChildAt(0);
        if (row == null) {
            return;
        }
        for (int i = 0; i < row.getChildCount(); i++) {
            ViewGroup slot = (ViewGroup) row.getChildAt(i);
            View content = slot.getChildAt(0);
            if (content == null) {
                continue;
            }
            int x = row.getLeft() + slot.getLeft() + content.getLeft() - getScrollX();
            int y = row.getTop() + slot.getTop() + content.getTop();
            clip.set(0, 0, content.getWidth(), content.getHeight());
            // An empty crop can expose the whole surface on Android 15.
            if (!clip.intersect(-x, -y, getWidth() - x, getHeight() - y) || clip.isEmpty()) {
                slot.setVisibility(INVISIBLE);
                continue;
            }
            if (!content.getClipBounds(previousClip) || !previousClip.equals(clip)) {
                content.setClipBounds(clip);
            }
            slot.setVisibility(VISIBLE);
        }
    }
}
