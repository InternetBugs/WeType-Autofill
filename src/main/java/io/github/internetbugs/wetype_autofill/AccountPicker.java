package io.github.internetbugs.wetype_autofill;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.inline.InlinePresentationSpec;

/** An integrated keyboard panel inside the IME window, so the login field keeps focus. */
final class AccountPicker extends FrameLayout {
    private static final int INSET_DP = 12;
    private static final int MAX_WIDTH_DP = 480;
    private static final int CONTROL_HEIGHT_DP = 34;
    private static final int ROW_HEIGHT_DP = 48;

    private final FrameLayout area;
    private final View keyboard;
    private final View topRule;
    private final LinearLayout panel;
    private final LinearLayout header;
    private final FrameLayout closeButton;
    private final ScrollView scroll;
    private final LinearLayout rows;
    private final LinearLayout toolbarRow;
    private final FrameLayout shortcut;
    private final HorizontalScrollView firstRow;
    private final boolean dark;
    private final PickerTheme.SettingsCache settingsCache = new PickerTheme.SettingsCache();
    private final ViewOutlineProvider topCornerOutline = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            int width = view.getWidth();
            int height = view.getHeight();
            if (width <= 0 || height <= 0) {
                return;
            }
            int radius = dp(theme.panelCornerRadiusDp);
            if (radius <= 0) {
                outline.setRect(0, 0, width, height);
                return;
            }
            int top = Math.min(0, theme.carrierTopOffsetPx);
            outline.setRoundRect(0, top, width, height + radius, radius);
        }
    };

    private PickerTheme theme;
    private View lastCarrier;
    private int lastToolbarColor;
    private int lastToolbarAlpha = -1;
    private int bottomInset;
    private boolean keyboardMasked;
    private float savedKeyboardAlpha = 1f;
    private int savedKeyboardAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO;

    private int rowWidth() {
        int width = area.getWidth() > 0 ? area.getWidth() : getResources().getDisplayMetrics().widthPixels;
        return Math.min(dp(MAX_WIDTH_DP), width - 2 * dp(INSET_DP));
    }

    Size rowSize(InlinePresentationSpec spec) {
        int width = Math.max(spec.getMinSize().getWidth(),
                Math.min(rowWidth(), spec.getMaxSize().getWidth()));
        return new Size(width, spec.getMaxSize().getHeight());
    }

    AccountPicker(FrameLayout area, View keyboard, Bundle style,
            LinearLayout toolbarRow, FrameLayout shortcut) {
        super(area.getContext());
        this.area = area;
        this.keyboard = keyboard;
        this.toolbarRow = toolbarRow;
        this.shortcut = shortcut;
        Context context = getContext();
        dark = style.getBoolean(InlineRequest.DARK_STYLE,
                InlineRequest.isDark(getResources().getConfiguration()));
        theme = PickerTheme.stock(dark);

        int inkPrimary = dark ? 0xfff2f2f5 : 0xff191b1f;
        int inkSecondary = dark ? 0xffd0d0d6 : 0xff4c505a;

        setBackground(panelBackground());
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setAccessibilityPaneTitle("选择账号");

        // Crisp 1px top hairline where the keyboard panel meets the app above.
        topRule = new View(context);
        topRule.setBackgroundColor(dark ? 0x1affffff : 0x14000000);
        addView(topRule, new LayoutParams(MATCH_PARENT, 1, Gravity.TOP));

        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        addView(panel, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        header = new LinearLayout(context);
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

        closeButton = createCloseButton(context, inkSecondary);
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

        // The first suggestion is shared with the toolbar and can be wider than the panel.
        firstRow = new HorizontalScrollView(context);
        firstRow.setHorizontalScrollBarEnabled(false);
        firstRow.setOverScrollMode(OVER_SCROLL_NEVER);
        addRow(firstRow);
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
        face.setColor(theme.pillColor);
        face.setAlpha(theme.pillAlpha);
        face.setCornerRadius(radius);
        if (!theme.enhanced) {
            face.setStroke(1, dark ? 0x0affffff : 0x10000000);
        }

        Drawable content = face;
        if (theme.enhanced && theme.colorOsStroke
                && Color.alpha(theme.pillColor) > 0 && theme.pillAlpha > 0) {
            content = new LayerDrawable(new Drawable[]{
                    face, new PickerTheme.GlassRimDrawable(radius, dark)
            });
        }

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x26ffffff : 0x18000000), content, mask);
    }

    private Drawable rowCardBackground() {
        float radius = dpf(theme.rowCornerRadiusDp);
        GradientDrawable face = new GradientDrawable();
        face.setColor(theme.rowColor);
        face.setCornerRadius(radius);

        Drawable content;
        if (theme.enhanced) {
            if (theme.colorOsStroke && Color.alpha(theme.rowColor) > 0) {
                content = new LayerDrawable(new Drawable[]{
                        face, new PickerTheme.GlassRimDrawable(radius, dark)
                });
            } else {
                content = face;
            }
        } else {
            GradientDrawable lip = new GradientDrawable();
            lip.setColor(dark ? 0xff141416 : 0xffcfd2dc);
            lip.setCornerRadius(radius);

            face.setStroke(1, dark ? 0x0affffff : 0x0a000000);

            LayerDrawable layers = new LayerDrawable(new Drawable[]{lip, face});
            layers.setLayerInset(1, 0, 0, 0, dp(1));
            content = layers;
        }

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x22ffffff : 0x16000000), content, mask);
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
        addRow(slot);
        return slot;
    }

    private void addRow(FrameLayout slot) {
        slot.setMinimumHeight(dp(ROW_HEIGHT_DP));
        slot.setBackground(rowCardBackground());
        slot.setClipToOutline(true);
        rows.addView(slot, MATCH_PARENT, WRAP_CONTENT);
    }

    FrameLayout prepareTarget(FrameLayout slot, View content) {
        if (slot != shortcut) {
            return slot;
        }
        // Preserve the toolbar's scroll position while the panel borrows its first suggestion.
        LayoutParams params = (LayoutParams) content.getLayoutParams();
        shortcut.getLayoutParams().width = params.width;
        content.setMinimumWidth(params.width);
        if (params.width > rowWidth()) {
            // Centering a wider child would put its prefix before the start of the scroll range.
            params.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        }
        return getParent() == area ? firstRow : shortcut;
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

    void show(GradientDrawable toolbarButton) {
        if (getParent() == null && area.isShown()) {
            // Some IMEs draw behind Android's keyboard switcher and gesture bar.
            WindowInsets insets = area.getRootWindowInsets();
            bottomInset = 0;
            if (insets != null) {
                int[] position = new int[2];
                area.getLocationInWindow(position);
                int navTop = area.getRootView().getHeight()
                        - insets.getInsets(WindowInsets.Type.systemBars()).bottom;
                bottomInset = Math.max(0, position[1] + area.getHeight() - navTop);
            }
            syncTheme(toolbarButton, true);
            updatePanelPadding();
            if (theme.enhanced) {
                maskKeyboard();
            } else {
                restoreKeyboard();
            }
            toolbarRow.setVisibility(INVISIBLE);
            scroll.scrollTo(0, 0);
            firstRow.scrollTo(0, 0);
            moveFirst(shortcut, firstRow);
            // inputArea wraps the keyboard. The panel must never increase its height.
            area.addView(this, MATCH_PARENT, area.getHeight());
        }
    }

    void syncTheme(GradientDrawable toolbarButton) {
        syncTheme(toolbarButton, false);
    }

    private void syncTheme(GradientDrawable toolbarButton, boolean forceReload) {
        View carrier = PickerTheme.findBackgroundCarrier(area);
        int toolbarColor = 0;
        int toolbarAlpha = -1;
        if (toolbarButton != null && toolbarButton.getColor() != null) {
            toolbarColor = toolbarButton.getColor().getDefaultColor();
            toolbarAlpha = toolbarButton.getAlpha();
        }
        boolean carrierChanged = carrier != lastCarrier;
        boolean toolbarChanged = toolbarAlpha != lastToolbarAlpha || toolbarColor != lastToolbarColor;
        lastCarrier = carrier;
        lastToolbarColor = toolbarColor;
        lastToolbarAlpha = toolbarAlpha;

        boolean reload = forceReload || carrierChanged || toolbarChanged;
        PickerTheme next = PickerTheme.resolve(
                getContext(), carrier, area, dark, toolbarButton, settingsCache, reload);
        if (next.equals(theme)) {
            if (getParent() == area) {
                if (theme.enhanced) {
                    maskKeyboard();
                } else {
                    restoreKeyboard();
                }
            }
            return;
        }
        theme = next;
        applyTheme();
    }

    private void applyTheme() {
        if (theme.enhanced) {
            setBackground(null);
            topRule.setVisibility(GONE);
            if (theme.panelCornerRadiusDp > 0) {
                setOutlineProvider(topCornerOutline);
                setClipToOutline(true);
                invalidateOutline();
            } else {
                setClipToOutline(false);
                setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            }
            if (getParent() == area) {
                maskKeyboard();
            }
        } else {
            setBackground(panelBackground());
            topRule.setVisibility(VISIBLE);
            setClipToOutline(false);
            setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            restoreKeyboard();
        }

        updatePanelPadding();

        float pillRadius = dpf(CONTROL_HEIGHT_DP / 2f);
        closeButton.setBackground(controlPillBackground(pillRadius));

        for (int i = 0; i < rows.getChildCount(); i++) {
            rows.getChildAt(i).setBackground(rowCardBackground());
        }
    }

    private void updatePanelPadding() {
        int inset = dp(INSET_DP);
        int width = area.getWidth();
        int side = width > 0 ? Math.max(inset, (width - dp(MAX_WIDTH_DP)) / 2) : inset;
        int topPad = theme.enhanced
                ? dp(PickerTheme.headerTopPaddingDp(theme.panelCornerRadiusDp))
                : dp(4);
        panel.setPadding(side, topPad, side, bottomInset);

        int headerExtraSide = theme.enhanced
                ? dp(PickerTheme.headerExtraSideDp(theme.panelCornerRadiusDp))
                : 0;
        header.setPadding(headerExtraSide, 0, headerExtraSide, 0);
    }

    private void maskKeyboard() {
        // Keep the keyboard VISIBLE so CandidateBar and WeType UI Enhanced's layout/inset
        // hooks keep stable measurements while the transparent panel floats on its carrier.
        if (!keyboardMasked && keyboard != null && keyboard != this) {
            savedKeyboardAlpha = keyboard.getAlpha();
            savedKeyboardAccessibility = keyboard.getImportantForAccessibility();
            keyboard.setAlpha(0f);
            keyboard.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            keyboardMasked = true;
        }
    }

    private void restoreKeyboard() {
        if (keyboardMasked && keyboard != null) {
            if (keyboard.getAlpha() == 0f) {
                keyboard.setAlpha(savedKeyboardAlpha);
            }
            if (keyboard.getImportantForAccessibility() == IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                keyboard.setImportantForAccessibility(savedKeyboardAccessibility);
            }
            keyboardMasked = false;
        }
    }

    void dismiss() {
        if (getParent() == area) {
            area.removeView(this);
            restoreKeyboard();
            moveFirst(firstRow, shortcut);
            toolbarRow.setVisibility(VISIBLE);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        restoreKeyboard();
        super.onDetachedFromWindow();
    }

    void clipRows(Rect clip, Rect previous) {
        scroll.computeScroll();
        firstRow.computeScroll();
        for (int i = 0; i < rows.getChildCount(); i++) {
            InlineStrip.clipTo(scroll, (FrameLayout) rows.getChildAt(i), clip, previous);
        }
    }
}
