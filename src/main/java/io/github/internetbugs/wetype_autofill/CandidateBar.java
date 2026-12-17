package io.github.internetbugs.wetype_autofill;

import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.util.DisplayMetrics;
import android.util.Size;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.HorizontalScrollView;
import android.widget.RelativeLayout;

import java.util.ArrayList;
import java.util.List;

final class CandidateBar extends HorizontalScrollView implements ViewTreeObserver.OnGlobalLayoutListener,
        ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private static final String CANDIDATE_VIEW =
            WeTypeModule.PACKAGE + ".plugin.hld.candidate.ImeCandidateView";

    private final ViewGroup area;
    private final int edgeGap;
    private final Rect bounds = new Rect();
    private final Rect temp = new Rect();
    private final Rect clip = new Rect();
    private final Rect previousClip = new Rect();
    private final List<View> hiddenTools = new ArrayList<>();
    private final int buttonId;
    private final int fixedButtonId;
    private final AccountPicker picker;
    private RelativeLayout candidates;
    private View menu;
    private View logo;
    private View toolbarButton;
    private ViewGroup actions;
    private boolean listening;

    CandidateBar(ViewGroup area, AccountPicker picker) {
        super(area.getContext());
        this.area = area;
        this.picker = picker;
        edgeGap = Math.round(10 * getResources().getDisplayMetrics().density);
        // WeType 4.0.2's toolbar item background and optional fixed collapse button.
        buttonId = getResources().getIdentifier("l8", "id", WeTypeModule.PACKAGE);
        fixedButtonId = getResources().getIdentifier("l2", "id", WeTypeModule.PACKAGE);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setVisibility(INVISIBLE);
    }

    static RelativeLayout currentCandidates(InputMethodService service) {
        if (service.getWindow() == null || service.getWindow().getWindow() == null) {
            return null;
        }
        View area = service.getWindow().getWindow().findViewById(android.R.id.inputArea);
        return area instanceof ViewGroup group ? findCandidates(group) : null;
    }

    static Size suggestionSize(DisplayMetrics display, RelativeLayout candidates) {
        float density = display.density;
        int height = Math.round(34.3f * density);
        int width = display.widthPixels;
        int inset = Math.round(60 * density);
        if (candidates != null && candidates.getWidth() > 0) {
            width = candidates.getWidth();
            View logo = findPart(candidates, "v9");
            if (logo != null && logo.getWidth() > 0 && logo.getHeight() > 0) {
                Rect rect = new Rect(0, 0, logo.getWidth(), logo.getHeight());
                candidates.offsetDescendantRectToMyCoords(logo, rect);
                inset = rect.right + Math.round(10 * density);
                height = Math.max(Math.round(30 * density), Math.min(Math.round(42 * density), rect.height()));
            }
        }
        int maxWidth = Math.min(Math.round(360 * density), width - 2 * inset);
        return new Size(Math.max(height, maxWidth), height);
    }

    static boolean isDark(RelativeLayout candidates, boolean fallback) {
        if (candidates != null) {
            for (String part : new String[]{"l8", "l2", "v9"}) {
                GradientDrawable background = buttonBackground(findPart(candidates, part));
                if (background != null) {
                    return isDarkButton(background.getColor().getDefaultColor());
                }
            }
            for (View current = candidates; current != null;
                    current = current.getParent() instanceof View parent ? parent : null) {
                Drawable background = current.getBackground();
                Drawable active = background == null ? null : background.getCurrent();
                int color = 0;
                if (active instanceof ColorDrawable solid) {
                    color = solid.getColor();
                } else if (active instanceof GradientDrawable shape && shape.getColor() != null) {
                    color = shape.getColor().getDefaultColor();
                }
                if (Color.alpha(color) >= 128) {
                    return Color.luminance(color) < 0.35f;
                }
                if (current.getId() == android.R.id.inputArea) {
                    break;
                }
            }
        }
        return fallback;
    }

    // WeType uses opaque white in light mode and translucent white (#21ffffff) in dark mode.
    // A theme module can independently change Drawable.alpha in either mode.
    static boolean isDarkButton(int color) {
        return Color.alpha(color) < 128 || Color.luminance(color) < 0.35f;
    }

    private static GradientDrawable buttonBackground(View button) {
        Drawable background = button == null ? null : button.getBackground();
        if (background != null && background.getCurrent() instanceof GradientDrawable shape
                && shape.getColor() != null) {
            return shape;
        }
        return null;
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
        if (picker != null) {
            picker.dismiss();
        }
        restoreTools();
        area.getViewTreeObserver().removeOnGlobalLayoutListener(this);
        area.getViewTreeObserver().removeOnPreDrawListener(this);
        if (getParent() instanceof ViewGroup parent) {
            parent.removeView(this);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (picker != null) {
            picker.dismiss();
        }
        restoreTools();
        super.onDetachedFromWindow();
    }

    @Override
    public void onGlobalLayout() {
        if (!listening) {
            return;
        }
        if (candidates == null || !candidates.isAttachedToWindow()) {
            restoreTools();
            candidates = findCandidates(area);
            if (candidates == null) {
                return;
            }
            // WeType 4.0.2 keeps the menu and the right-hand actions in separate containers.
            actions = null;
            toolbarButton = null;
            menu = null;
            logo = null;
        }
        if (menu == null || !menu.isAttachedToWindow()) {
            menu = findPart(candidates, "v8");
        }
        if (logo == null || !logo.isAttachedToWindow()) {
            logo = findPart(candidates, "v9");
        }
        if (actions == null || !actions.isAttachedToWindow()) {
            restoreTools();
            View tools = findPart(candidates, "lg");
            actions = tools instanceof ViewGroup group ? group : null;
        }

        // WeType hides the menu while composing or showing its clipboard strip.
        if (menu == null || !menu.isShown() || menu.getWidth() == 0) {
            restoreTools();
            setVisibility(INVISIBLE);
            return;
        }
        if (getParent() instanceof ViewGroup previous && previous != candidates) {
            previous.removeView(this);
        }

        // Lock vertical position and height to WeType's circular logo button (id/v9).
        if (logo != null && logo.isShown() && logo.getWidth() > 0 && logo.getHeight() > 0) {
            bounds.set(0, 0, logo.getWidth(), logo.getHeight());
            candidates.offsetDescendantRectToMyCoords(logo, bounds);
            bounds.left = bounds.right + edgeGap;
        } else {
            bounds.set(0, 0, menu.getWidth(), menu.getHeight());
            candidates.offsetDescendantRectToMyCoords(menu, bounds);
            int pill = Math.round(34.3f * getResources().getDisplayMetrics().density);
            int top = bounds.top + Math.max(0, (bounds.height() - pill) / 2);
            bounds.left = bounds.right;
            bounds.top = top;
            bounds.bottom = top + pill;
        }

        bounds.right = toolbarBoundary();
        if (toolbarButton == null || !toolbarButton.isAttachedToWindow()) {
            toolbarButton = buttonId == 0 ? null : candidates.findViewById(buttonId);
        }
        if (bounds.width() < bounds.height() || bounds.height() <= 0) {
            restoreTools();
            setVisibility(INVISIBLE);
            return;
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

    private int toolbarBoundary() {
        // WeType either pins the collapse button separately (l2) or puts it last in lg.
        View fixed = fixedButtonId == 0 ? null : candidates.findViewById(fixedButtonId);
        boolean pinned = fixed != null && fixed.isShown() && fixed.getWidth() > 0;
        int end = pinned ? buttonLeft(fixed) - edgeGap : candidates.getWidth() - bounds.left;
        if (actions == null || !actions.isShown()) {
            restoreTools();
            return end;
        }

        View last = null;
        int firstX = end;
        int lastX = -1;
        for (int i = 0; i < actions.getChildCount(); i++) {
            View action = actions.getChildAt(i);
            if (action.getWidth() == 0 || action.getVisibility() == GONE
                    || (action.getVisibility() == INVISIBLE && !hiddenTools.contains(action))) {
                continue;
            }
            int x = buttonLeft(action) - edgeGap;
            firstX = Math.min(firstX, x);
            if (x > lastX) {
                lastX = x;
                last = action;
            }
        }
        if (!pinned && last != null) {
            end = lastX;
        }

        // Keep the whole row, including its actions, clear of WeType's tools.
        ViewGroup row = (ViewGroup) getChildAt(0);
        int required = Math.max(Math.round(220 * getResources().getDisplayMetrics().density),
                row.getMeasuredWidth());
        if (firstX - bounds.left >= required || firstX >= end || end - bounds.left < bounds.height()) {
            restoreTools();
            return firstX;
        }
        // INVISIBLE keeps the toolbar's measurements stable while suggestions occupy its space.
        for (int i = 0; i < actions.getChildCount(); i++) {
            View action = actions.getChildAt(i);
            if (!pinned && action == last) {
                restoreTool(action);
            } else if (action.getVisibility() == VISIBLE) {
                if (!hiddenTools.contains(action)) {
                    hiddenTools.add(action);
                    action.addOnAttachStateChangeListener(this);
                }
                action.setVisibility(INVISIBLE);
            }
        }
        return end;
    }

    private int buttonLeft(View action) {
        View button = buttonId == 0 ? null : action.findViewById(buttonId);
        if (button == null || button.getWidth() == 0) {
            button = action;
        }
        temp.set(0, 0, button.getWidth(), button.getHeight());
        candidates.offsetDescendantRectToMyCoords(button, temp);
        return temp.left;
    }

    private void restoreTools() {
        while (!hiddenTools.isEmpty()) {
            restoreTool(hiddenTools.get(hiddenTools.size() - 1));
        }
    }

    private void restoreTool(View action) {
        if (hiddenTools.remove(action)) {
            action.removeOnAttachStateChangeListener(this);
            if (action.getVisibility() == INVISIBLE) {
                action.setVisibility(VISIBLE);
            }
        }
    }

    @Override
    public void onViewAttachedToWindow(View view) {}

    @Override
    public void onViewDetachedFromWindow(View view) {
        // RecyclerView may reuse this item for a different tool.
        restoreTool(view);
    }

    private static View findPart(RelativeLayout candidates, String name) {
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
        // A visibility-only change can skip layout when WeType starts or ends composition.
        if (listening && menu != null && menu.isShown() != (getVisibility() == VISIBLE)) {
            onGlobalLayout();
        }
        if (listening && isShown()) {
            // Advance the fling before Android submits the surface crops for this frame.
            computeScroll();
            GradientDrawable background = buttonBackground(toolbarButton);
            ViewGroup row = (ViewGroup) getChildAt(0);
            for (int i = 0; i < row.getChildCount(); i++) {
                InlineStrip.SuggestionSlot slot = (InlineStrip.SuggestionSlot) row.getChildAt(i);
                slot.matchToolbar(background);
                InlineStrip.clipTo(this, slot, clip, previousClip);
            }
        }
        if (picker != null && picker.getParent() != null) {
            if (isShown()) {
                picker.clipRows(clip, previousClip);
            } else {
                picker.dismiss();
            }
        }
        return true;
    }
}
