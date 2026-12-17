package dev.wetypeinline;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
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
    private final int gap;
    private CandidateBar scroll;
    // Android keeps weak references to inflation callbacks. Retain their owners until clear().
    private List<InlineSuggestion> active;

    InlineStrip(FrameLayout area) {
        this.area = area;
        keyboard = area.getChildAt(0);
        float density = area.getResources().getDisplayMetrics().density;
        gap = Math.round(5 * density);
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
                    bar.attach();
                });
            } catch (IllegalStateException | IllegalArgumentException error) {
                Log.w("WeTypeInline", "A suggestion could not be displayed");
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
