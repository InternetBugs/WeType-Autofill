package io.github.internetbugs.wetype_autofill;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InlineSuggestion;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.List;

final class InlineStrip {
    private final FrameLayout area;
    private final View keyboard;
    private CandidateBar scroll;
    // Android keeps weak references to inflation callbacks. Retain their owners until clear().
    private List<InlineSuggestion> active;

    InlineStrip(FrameLayout area) {
        this.area = area;
        keyboard = area.getChildAt(0);
    }

    boolean isAttachedTo(FrameLayout frame) {
        return area == frame && keyboard.getParent() == frame;
    }

    void show(List<InlineSuggestion> suggestions) {
        clear();
        if (suggestions.isEmpty() || !isAttachedTo(area)) {
            return;
        }
        active = suggestions;
        Context context = area.getContext();
        CandidateBar bar = new CandidateBar(area);
        scroll = bar;
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        float density = area.getResources().getDisplayMetrics().density;
        GradientDrawable spacer = new GradientDrawable();
        spacer.setColor(Color.TRANSPARENT);
        spacer.setSize(Math.round(8 * density), 0);
        row.setDividerDrawable(spacer);
        row.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        bar.addView(row, WRAP_CONTENT, MATCH_PARENT);

        Size size = new Size(WRAP_CONTENT, WRAP_CONTENT);
        for (InlineSuggestion suggestion : active) {
            // Binder replies can arrive in any order. Reserve each position before inflating.
            Bundle style = suggestion.getInfo().getInlinePresentationSpec().getStyle();
            FrameLayout slot = new SuggestionSlot(context, style);
            slot.setVisibility(View.GONE);
            row.addView(slot, WRAP_CONTENT, MATCH_PARENT);
            try {
                suggestion.inflate(context, size, context.getMainExecutor(), content -> {
                    if (scroll != bar || content == null || !isAttachedTo(area)) {
                        return;
                    }
                    ViewGroup.LayoutParams existing = content.getLayoutParams();
                    int width = existing != null ? existing.width : WRAP_CONTENT;
                    int height = existing != null ? existing.height : WRAP_CONTENT;
                    slot.addView(content, new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
                    slot.setVisibility(View.VISIBLE);
                    bar.attach();
                });
            } catch (IllegalStateException | IllegalArgumentException error) {
                Log.w("WeTypeInline", "A suggestion could not be displayed");
            }
        }
    }

    static final class SuggestionSlot extends FrameLayout {
        private final GradientDrawable pill = new GradientDrawable();
        private final boolean darkStyle;
        private int fill;

        SuggestionSlot(Context context, Bundle style) {
            super(context);
            Configuration config = getResources().getConfiguration();
            darkStyle = style.getBoolean(InlineRequest.DARK_STYLE, InlineRequest.isDark(config));
            matchToolbar(null);
            setBackground(pill);
        }

        void matchToolbar(GradientDrawable button) {
            // The system owns the text. Keep it legible if it replays an old theme's suggestion.
            int color = darkStyle ? 0xff3d3d3d : Color.WHITE;
            int alpha = 255;
            if (button != null) {
                int base = button.getColor().getDefaultColor();
                if (CandidateBar.isDarkButton(base) == darkStyle) {
                    color = base;
                    alpha = button.getAlpha();
                }
            }
            if (fill != color) {
                fill = color;
                pill.setColor(color);
            }
            if (pill.getAlpha() != alpha) {
                pill.setAlpha(alpha);
            }
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            if (height > 0 && height != oldHeight) {
                pill.setCornerRadius(height / 2f);
                if (getMinimumWidth() != height) {
                    setMinimumWidth(height);
                }
            }
        }
    }

    void clear() {
        active = null;
        if (scroll != null) {
            scroll.detach();
            scroll = null;
        }
    }
}
