package dev.wetypeinline;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Bundle;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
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
        row.setGravity(Gravity.CENTER);
        float density = area.getResources().getDisplayMetrics().density;
        int gap = Math.round(6 * density);
        GradientDrawable divider = new GradientDrawable();
        divider.setColor(0x50868a92);
        divider.setSize(Math.round(density), 0);
        row.setDividerDrawable(new InsetDrawable(divider, gap, 0, gap, 0));
        row.setDividerPadding(Math.round(21 * density));
        row.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        bar.addView(row, WRAP_CONTENT, MATCH_PARENT);

        Size size = new Size(WRAP_CONTENT, WRAP_CONTENT);
        for (InlineSuggestion suggestion : active) {
            // Binder replies can arrive in any order. Reserve each position before inflating.
            FrameLayout slot = new SuggestionSlot(context, suggestion);
            slot.setVisibility(View.GONE);
            row.addView(slot, WRAP_CONTENT, WRAP_CONTENT);
            try {
                suggestion.inflate(context, size, context.getMainExecutor(), content -> {
                    if (scroll != bar || content == null || !isAttachedTo(area)) {
                        return;
                    }
                    slot.addView(content);
                    slot.setVisibility(View.VISIBLE);
                    bar.attach();
                });
            } catch (IllegalStateException | IllegalArgumentException error) {
                Log.w("WeTypeInline", "A suggestion could not be displayed");
            }
        }
    }

    private static final class SuggestionSlot extends FrameLayout {
        private final boolean darkStyle;

        SuggestionSlot(Context context, InlineSuggestion suggestion) {
            super(context);
            Bundle style = suggestion.getInfo().getInlinePresentationSpec().getStyle();
            Configuration config = getResources().getConfiguration();
            darkStyle = style.getBoolean(InlineRequest.DARK_STYLE, InlineRequest.isDark(config));
            updateContrast(config);
        }

        @Override
        protected void onConfigurationChanged(Configuration config) {
            super.onConfigurationChanged(config);
            updateContrast(config);
        }

        private void updateContrast(Configuration config) {
            if (darkStyle == InlineRequest.isDark(config)) {
                setBackground(null);
                return;
            }
            // The text is on a system-owned surface. Back it with its original theme until refreshed.
            GradientDrawable background = new GradientDrawable();
            background.setCornerRadius(8 * getResources().getDisplayMetrics().density);
            background.setColor(darkStyle ? 0xff414245 : 0xffe4e5e9);
            setBackground(background);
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
