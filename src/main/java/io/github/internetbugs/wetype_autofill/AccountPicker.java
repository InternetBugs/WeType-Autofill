package io.github.internetbugs.wetype_autofill;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A sheet inside the IME window, so the login field keeps focus. */
final class AccountPicker extends FrameLayout {
    private static final int INSET_DP = 10;
    private static final int MAX_WIDTH_DP = 480;
    private final FrameLayout area;
    private final ScrollView scroll;
    private final LinearLayout rows;
    private final LinearLayout toolbarRow;
    private final FrameLayout shortcut;
    private final FrameLayout firstRow;

    static int rowWidth(DisplayMetrics display, int width) {
        return Math.min(Math.round(MAX_WIDTH_DP * display.density),
                width - 2 * Math.round(INSET_DP * display.density));
    }

    AccountPicker(FrameLayout area, Bundle style, LinearLayout toolbarRow, FrameLayout shortcut) {
        super(area.getContext());
        this.area = area;
        this.toolbarRow = toolbarRow;
        this.shortcut = shortcut;
        Context context = getContext();
        boolean dark = style.getBoolean(InlineRequest.DARK_STYLE,
                InlineRequest.isDark(getResources().getConfiguration()));
        int accent = dark ? 0xff64afff : 0xff0068da;
        int line = dark ? 0xff47474a : 0xffdbdbdf;
        setBackgroundColor(0x66000000);
        setOnClickListener(v -> dismiss());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setAccessibilityPaneTitle("选择账号");

        LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        GradientDrawable card = new GradientDrawable();
        card.setColor(dark ? 0xff252527 : Color.WHITE);
        card.setCornerRadius(dp(20));
        sheet.setBackground(card);
        sheet.setClipToOutline(true);
        sheet.setElevation(dp(6));
        addView(sheet, new LayoutParams(MATCH_PARENT, WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        FrameLayout header = new FrameLayout(context);
        TextView title = label("选择账号", dark ? Color.WHITE : 0xff18181a);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setAccessibilityHeading(true);
        header.addView(title, new LayoutParams(WRAP_CONTENT, MATCH_PARENT, Gravity.CENTER));
        TextView cancel = label("取消", accent);
        cancel.setOnClickListener(v -> dismiss());
        header.addView(cancel, new LayoutParams(dp(72), MATCH_PARENT, Gravity.END));
        sheet.addView(header, MATCH_PARENT, dp(48));

        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable divider = new GradientDrawable();
        divider.setColor(line);
        divider.setSize(0, 1);
        rows.setDividerDrawable(divider);
        rows.setShowDividers(LinearLayout.SHOW_DIVIDER_BEGINNING | LinearLayout.SHOW_DIVIDER_MIDDLE);
        rows.setDividerPadding(dp(14));
        firstRow = addRow();
        firstRow.setMinimumHeight(dp(48));
        firstRow.setVisibility(GONE);
        scroll = new ScrollView(context);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.addView(rows, MATCH_PARENT, WRAP_CONTENT);
        // Give the list only the space left after measuring the fixed controls.
        sheet.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));

        View separator = new View(context);
        separator.setBackgroundColor(line);
        sheet.addView(separator, MATCH_PARENT, 1);
        TextView open = label("打开密码管理器", accent);
        open.setOnClickListener(v -> {
            if (InlineStrip.openManager(context)) {
                dismiss();
            }
        });
        sheet.addView(open, MATCH_PARENT, dp(48));
    }

    private TextView label(String text, int color) {
        TextView label = new TextView(getContext());
        label.setText(text);
        label.setTextSize(17);
        label.setTextColor(color);
        label.setGravity(Gravity.CENTER);
        return label;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    FrameLayout addRow() {
        FrameLayout slot = new FrameLayout(getContext());
        rows.addView(slot, MATCH_PARENT, WRAP_CONTENT);
        return slot;
    }

    FrameLayout targetFor(FrameLayout slot) {
        return slot == shortcut && getParent() == area ? firstRow : slot;
    }

    // A suggestion can only be inflated once. Move the original system view so both
    // entry points use the same fill operation, including after cancelling the sheet.
    private void moveFirst(FrameLayout from, FrameLayout to) {
        View content = from.getChildAt(0);
        if (content != null) {
            from.removeView(content);
            to.addView(content);
            to.setVisibility(VISIBLE);
        }
        from.setVisibility(from == firstRow ? GONE : INVISIBLE);
    }

    void show() {
        if (getParent() == null && area.isShown()) {
            // Some IMEs draw behind Android's keyboard switcher and gesture bar.
            WindowInsets insets = area.getRootWindowInsets();
            int bottom = 0;
            if (insets != null) {
                int[] position = new int[2];
                area.getLocationInWindow(position);
                int navTop = area.getRootView().getHeight()
                        - insets.getInsets(WindowInsets.Type.systemBars()).bottom;
                bottom = Math.max(0, position[1] + area.getHeight() - navTop);
            }
            int inset = dp(INSET_DP);
            int side = Math.max(inset, (area.getWidth() - dp(MAX_WIDTH_DP)) / 2);
            setPadding(side, inset, side, inset + bottom);
            toolbarRow.setVisibility(INVISIBLE);
            scroll.scrollTo(0, 0);
            moveFirst(shortcut, firstRow);
            // inputArea wraps the keyboard. The sheet must never increase its height.
            area.addView(this, MATCH_PARENT, area.getHeight());
        }
    }

    void dismiss() {
        if (getParent() == area) {
            area.removeView(this);
            moveFirst(firstRow, shortcut);
            toolbarRow.setVisibility(VISIBLE);
        }
    }

    void clipRows(Rect clip, Rect previous) {
        scroll.computeScroll();
        for (int i = 0; i < rows.getChildCount(); i++) {
            InlineStrip.clipTo(scroll, (FrameLayout) rows.getChildAt(i), clip, previous);
        }
    }
}
