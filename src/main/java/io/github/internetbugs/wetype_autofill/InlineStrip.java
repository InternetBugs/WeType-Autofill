package io.github.internetbugs.wetype_autofill;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InlineSuggestion;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.inline.InlineContentView;
import android.widget.inline.InlinePresentationSpec;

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
        Bundle firstStyle = active.get(0).getInfo().getInlinePresentationSpec().getStyle();
        AccountPicker picker = active.size() > 1 ? new AccountPicker(area, firstStyle) : null;
        CandidateBar bar = new CandidateBar(area, picker);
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

        if (picker != null) {
            SuggestionSlot select = new SuggestionSlot(context, firstStyle);
            select.setAction("选择账号 ﹀", "选择账号", v -> picker.show());
            row.addView(select, WRAP_CONTENT, MATCH_PARENT);
        }

        for (InlineSuggestion suggestion : active) {
            // Binder replies can arrive in any order. Reserve each position before inflating.
            InlinePresentationSpec spec = suggestion.getInfo().getInlinePresentationSpec();
            FrameLayout slot;
            Size size;
            if (picker == null) {
                slot = new SuggestionSlot(context, spec.getStyle());
                row.addView(slot, WRAP_CONTENT, MATCH_PARENT);
                int height = spec.getMinSize().getHeight();
                int width = spec.getStyle().getInt(InlineRequest.COMPACT_WIDTH, WRAP_CONTENT);
                size = new Size(width, height);
            } else {
                slot = picker.addRow();
                size = spec.getMaxSize();
            }
            slot.setVisibility(View.GONE);
            try {
                suggestion.inflate(context, size, context.getMainExecutor(), content -> {
                    if (scroll != bar || content == null || !isAttachedTo(area)) {
                        return;
                    }
                    ViewGroup.LayoutParams existing = content.getLayoutParams();
                    int width = existing != null ? existing.width : WRAP_CONTENT;
                    int height = existing != null ? existing.height : WRAP_CONTENT;
                    slot.addView(content, new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
                    if (picker != null) {
                        // Android handles the fill. Its click notification only closes our sheet.
                        content.setOnClickListener(v -> picker.dismiss());
                    }
                    slot.setVisibility(View.VISIBLE);
                    bar.attach();
                });
            } catch (IllegalStateException | IllegalArgumentException error) {
                Log.w("WeTypeInline", "A suggestion could not be displayed");
            }
        }
    }

    // Each InlineContentView uses a separate surface which can draw past a scrolled edge.
    static void clipTo(ViewGroup viewport, ViewGroup slot, Rect clip, Rect previous) {
        View content = slot.getChildAt(0);
        if (!(content instanceof InlineContentView)) {
            return;
        }
        viewport.getDrawingRect(clip);
        viewport.offsetRectIntoDescendantCoords(content, clip);
        // An empty crop can expose the whole surface on Android 15.
        if (!clip.intersect(0, 0, content.getWidth(), content.getHeight())) {
            slot.setVisibility(View.INVISIBLE);
            return;
        }
        if (!content.getClipBounds(previous) || !previous.equals(clip)) {
            content.setClipBounds(clip);
        }
        slot.setVisibility(View.VISIBLE);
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

        void setAction(String label, String description, OnClickListener click) {
            TextView text = new TextView(getContext());
            text.setText(label);
            text.setSingleLine();
            text.setGravity(Gravity.CENTER);
            text.setTextSize(14);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setTextColor(darkStyle ? 0xfff2f2f7 : 0xff252529);
            int padding = Math.round(12 * getResources().getDisplayMetrics().density);
            text.setPadding(padding, 0, padding, 0);
            text.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(text, WRAP_CONTENT, MATCH_PARENT);
            setContentDescription(description);
            setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x30888888),
                    null, null));
            setOnClickListener(click);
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
