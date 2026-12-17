package dev.wetypeinline;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.content.res.Configuration;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InlineSuggestion;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import java.util.List;

final class InlineStrip {
    private final FrameLayout area;
    private final View keyboard;
    private final int height;
    private final int gap;
    private HorizontalScrollView scroll;
    // Android keeps weak references to inflation callbacks. Retain their owners until clear().
    private List<InlineSuggestion> active;
    private int originalMargin;

    InlineStrip(FrameLayout area) {
        this.area = area;
        keyboard = area.getChildAt(0);
        float density = area.getResources().getDisplayMetrics().density;
        height = Math.round(48 * density);
        gap = Math.round(8 * density);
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
        HorizontalScrollView bar = new HorizontalScrollView(context);
        scroll = bar;
        bar.setHorizontalScrollBarEnabled(false);
        int mode = area.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        bar.setBackgroundColor(mode == Configuration.UI_MODE_NIGHT_YES ? 0xff252629 : 0xfff1f2f4);
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(gap, 0, 0, 0);
        bar.addView(row, WRAP_CONTENT, MATCH_PARENT);

        Size size = new Size(WRAP_CONTENT, WRAP_CONTENT);
        for (InlineSuggestion suggestion : active) {
            // Binder replies can arrive in any order. Reserve each position before inflating.
            FrameLayout slot = new FrameLayout(context);
            slot.setVisibility(View.GONE);
            slot.setPaddingRelative(0, 0, gap, 0);
            row.addView(slot, WRAP_CONTENT, WRAP_CONTENT);
            try {
                suggestion.inflate(context, size, context.getMainExecutor(), content -> {
                    if (scroll != bar || content == null || !isAttachedTo(area)) {
                        return;
                    }
                    slot.addView(content);
                    slot.setVisibility(View.VISIBLE);
                    if (bar.getParent() == null) {
                        attach(bar);
                    }
                });
            } catch (IllegalStateException | IllegalArgumentException error) {
                Log.w("WeTypeInline", "A suggestion could not be displayed");
            }
        }
    }

    private void attach(HorizontalScrollView bar) {
        // Keep the original keyboard in Android's inputArea so IME insets include both views.
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) keyboard.getLayoutParams();
        originalMargin = params.topMargin;
        params.topMargin += height;
        keyboard.setLayoutParams(params);
        area.addView(bar, new FrameLayout.LayoutParams(MATCH_PARENT, height, Gravity.TOP));
    }

    void clear() {
        HorizontalScrollView old = scroll;
        scroll = null;
        active = null;
        if (old == null || old.getParent() != area) {
            return;
        }
        area.removeView(old);
        if (isAttachedTo(area)) {
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) keyboard.getLayoutParams();
            params.topMargin = originalMargin;
            keyboard.setLayoutParams(params);
        }
    }
}
