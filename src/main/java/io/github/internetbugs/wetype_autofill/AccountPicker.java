package io.github.internetbugs.wetype_autofill;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** An integrated keyboard panel inside the IME window, so the login field keeps focus. */
final class AccountPicker extends FrameLayout {
    private static final int INSET_DP = 12;
    private static final int MAX_WIDTH_DP = 480;
    private static final int CONTROL_HEIGHT_DP = 34;
    private static final int ROW_HEIGHT_DP = 48;

    private final FrameLayout area;
    private final LinearLayout panel;
    private final ScrollView scroll;
    private final LinearLayout rows;
    private final LinearLayout toolbarRow;
    private final FrameLayout shortcut;
    private final FrameLayout firstRow;
    private final boolean dark;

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
        dark = style.getBoolean(InlineRequest.DARK_STYLE,
                InlineRequest.isDark(getResources().getConfiguration()));

        int inkPrimary = dark ? 0xfff2f2f5 : 0xff191b1f;
        int inkSecondary = dark ? 0xffd0d0d6 : 0xff4c505a;
        int accent = dark ? 0xff23c891 : 0xff12a171;

        setBackground(panelBackground());
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setAccessibilityPaneTitle("选择账号");

        // Crisp 1px top hairline where the keyboard panel meets the app above.
        View topRule = new View(context);
        topRule.setBackgroundColor(dark ? 0x1affffff : 0x14000000);
        addView(topRule, new LayoutParams(MATCH_PARENT, 1, Gravity.TOP));

        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        addView(panel, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(context);
        title.setText("选择账号");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(inkPrimary);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(4), 0, dp(8), 0);
        title.setAccessibilityHeading(true);
        header.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));

        LinearLayout managerPill = createManagerPill(context, inkPrimary, accent);
        LinearLayout.LayoutParams pillParams = new LinearLayout.LayoutParams(
                WRAP_CONTENT, dp(CONTROL_HEIGHT_DP));
        pillParams.setMarginEnd(dp(8));
        header.addView(managerPill, pillParams);

        FrameLayout closeButton = createCloseButton(context, inkSecondary);
        header.addView(closeButton, new LinearLayout.LayoutParams(
                dp(CONTROL_HEIGHT_DP), dp(CONTROL_HEIGHT_DP)));

        panel.addView(header, MATCH_PARENT, dp(46));

        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, dp(4), 0, dp(12));
        GradientDrawable gap = new GradientDrawable();
        gap.setColor(Color.TRANSPARENT);
        gap.setSize(0, dp(8));
        rows.setDividerDrawable(gap);
        rows.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);

        firstRow = addRow();
        firstRow.setVisibility(GONE);

        scroll = new ScrollView(context);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(true);
        scroll.addView(rows, MATCH_PARENT, WRAP_CONTENT);
        panel.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
    }

    private Drawable panelBackground() {
        if (dark) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xff202020);
            return bg;
        }
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xffe5e6eb, 0xffd9dbe2});
    }

    private Drawable controlPillBackground(float radius) {
        GradientDrawable face = new GradientDrawable();
        face.setColor(dark ? 0xff38383b : Color.WHITE);
        face.setCornerRadius(radius);
        face.setStroke(1, dark ? 0x0affffff : 0x10000000);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x26ffffff : 0x18000000), face, mask);
    }

    private Drawable rowCardBackground() {
        float radius = dpf(12f);
        GradientDrawable lip = new GradientDrawable();
        lip.setColor(dark ? 0xff141416 : 0xffcfd2dc);
        lip.setCornerRadius(radius);

        GradientDrawable face = new GradientDrawable();
        face.setColor(dark ? 0xff303033 : Color.WHITE);
        face.setCornerRadius(radius);
        face.setStroke(1, dark ? 0x0affffff : 0x0a000000);

        LayerDrawable layers = new LayerDrawable(new Drawable[]{lip, face});
        layers.setLayerInset(1, 0, 0, 0, dp(1));

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x22ffffff : 0x16000000), layers, mask);
    }

    private LinearLayout createManagerPill(Context context, int textColor, int iconColor) {
        LinearLayout pill = new LinearLayout(context);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(10), 0, dp(12), 0);
        pill.setBackground(controlPillBackground(dpf(CONTROL_HEIGHT_DP / 2f)));
        pill.setClipToOutline(true);
        pill.setContentDescription("打开密码管理器");
        pill.setOnClickListener(v -> {
            if (InlineStrip.openManager(context)) {
                dismiss();
            }
        });

        View keyIcon = new View(context) {
            private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas canvas) {
                float unit = Math.min(getWidth(), getHeight()) / 22f;
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setColor(iconColor);
                stroke.setStrokeWidth(Math.max(dpf(1.5f), 2.1f * unit));
                stroke.setStrokeCap(Paint.Cap.ROUND);
                stroke.setStrokeJoin(Paint.Join.ROUND);
                canvas.save();
                canvas.translate(getWidth() / 2f - 0.3f * unit, getHeight() / 2f);
                canvas.rotate(-35f);
                canvas.drawCircle(-4.4f * unit, 0, 3.5f * unit, stroke);
                canvas.drawLine(-0.9f * unit, 0, 8.6f * unit, 0, stroke);
                canvas.drawLine(5.1f * unit, 0, 5.1f * unit, 2.7f * unit, stroke);
                canvas.drawLine(8.5f * unit, 0, 8.5f * unit, 3.5f * unit, stroke);
                canvas.restore();
            }
        };
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(16), dp(16));
        iconParams.setMarginEnd(dp(5));
        pill.addView(keyIcon, iconParams);

        TextView label = new TextView(context);
        label.setText("密码管理器");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setTextColor(textColor);
        label.setSingleLine();
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        pill.addView(label, WRAP_CONTENT, WRAP_CONTENT);
        return pill;
    }

    private FrameLayout createCloseButton(Context context, int iconColor) {
        FrameLayout button = new FrameLayout(context);
        button.setBackground(controlPillBackground(dpf(CONTROL_HEIGHT_DP / 2f)));
        button.setClipToOutline(true);
        button.setContentDescription("关闭");
        button.setOnClickListener(v -> dismiss());

        View cross = new View(context) {
            private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas canvas) {
                float cx = getWidth() / 2f;
                float cy = getHeight() / 2f;
                float r = dpf(4.5f);
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setColor(iconColor);
                stroke.setStrokeWidth(dpf(1.75f));
                stroke.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawLine(cx - r, cy - r, cx + r, cy + r, stroke);
                canvas.drawLine(cx + r, cy - r, cx - r, cy + r, stroke);
            }
        };
        button.addView(cross, MATCH_PARENT, MATCH_PARENT);
        return button;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private float dpf(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    FrameLayout addRow() {
        FrameLayout slot = new FrameLayout(getContext());
        slot.setMinimumHeight(dp(ROW_HEIGHT_DP));
        slot.setBackground(rowCardBackground());
        slot.setClipToOutline(true);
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
            panel.setPadding(side, dp(4), side, bottom);
            toolbarRow.setVisibility(INVISIBLE);
            scroll.scrollTo(0, 0);
            moveFirst(shortcut, firstRow);
            // inputArea wraps the keyboard. The panel must never increase its height.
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
