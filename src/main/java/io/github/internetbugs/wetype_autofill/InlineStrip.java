package io.github.internetbugs.wetype_autofill;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.autofill.AutofillManager;
import android.view.inputmethod.InlineSuggestion;
import android.view.inputmethod.InlineSuggestionInfo;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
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
        InlinePresentationSpec firstSpec = active.get(0).getInfo().getInlinePresentationSpec();
        Bundle firstStyle = firstSpec.getStyle();
        int count = active.size();
        InlineSuggestionInfo last = active.get(count - 1).getInfo();
        int accounts = accountCount(count, last, currentService(context));
        SuggestionSlot first = new SuggestionSlot(context, firstStyle);
        LinearLayout row = new LinearLayout(context);
        AccountPicker picker = accounts > 2 ? new AccountPicker(area, firstStyle, row, first) : null;
        CandidateBar bar = new CandidateBar(area, picker);
        scroll = bar;
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        float density = area.getResources().getDisplayMetrics().density;
        int gap = Math.round(6 * density);
        GradientDrawable spacer = new GradientDrawable();
        spacer.setColor(Color.TRANSPARENT);
        spacer.setSize(gap, 0);
        row.setDividerDrawable(spacer);
        row.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        bar.addView(row, WRAP_CONTENT, MATCH_PARENT);

        int height = firstSpec.getMinSize().getHeight();
        int available = firstStyle.getInt(InlineRequest.COMPACT_WIDTH, firstSpec.getMaxSize().getWidth());
        SuggestionSlot action = new SuggestionSlot(context, firstStyle);
        int actionWidth = height;
        if (picker != null) {
            action.setPickerAction(v -> picker.show());
            action.measure(View.MeasureSpec.UNSPECIFIED,
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            actionWidth = action.getMeasuredWidth();
        } else {
            action.setKeyAction(height);
        }

        // With a locked vault the only suggestion is the provider's unlock action.
        int directCount = picker == null ? Math.max(1, accounts) : 1;
        int width = (available - actionWidth - directCount * gap) / directCount;
        for (int i = 0; i < directCount; i++) {
            InlineSuggestion suggestion = active.get(i);
            InlinePresentationSpec spec = suggestion.getInfo().getInlinePresentationSpec();
            SuggestionSlot slot = i == 0 ? first : new SuggestionSlot(context, spec.getStyle());
            int slotWidth = Math.max(spec.getMinSize().getWidth(),
                    Math.min(width, spec.getMaxSize().getWidth()));
            row.addView(slot, slotWidth, MATCH_PARENT);
            inflate(suggestion, new Size(WRAP_CONTENT, spec.getMinSize().getHeight()), slot, bar, picker);
        }
        row.addView(action, actionWidth, MATCH_PARENT);
        if (picker != null) {
            for (int i = 1; i < active.size(); i++) {
                InlineSuggestion suggestion = active.get(i);
                Size size = suggestion.getInfo().getInlinePresentationSpec().getMaxSize();
                inflate(suggestion, size, picker.addRow(), bar, picker);
            }
        } else if (count > directCount) {
            // Keep the provider's form-specific vault action available via horizontal scroll.
            InlineSuggestion vaultAction = active.get(accounts);
            SuggestionSlot slot = new SuggestionSlot(context, firstStyle);
            row.addView(slot, WRAP_CONTENT, MATCH_PARENT);
            int vaultHeight = last.getInlinePresentationSpec().getMinSize().getHeight();
            inflate(vaultAction, new Size(WRAP_CONTENT, vaultHeight), slot, bar, null);
        }
    }

    private void inflate(InlineSuggestion suggestion, Size size, FrameLayout slot,
            CandidateBar bar, AccountPicker picker) {
        Context context = area.getContext();
        slot.setVisibility(View.GONE);
        try {
            suggestion.inflate(context, size, context.getMainExecutor(), content -> {
                if (scroll != bar || content == null || !isAttachedTo(area)) {
                    return;
                }
                FrameLayout target = picker == null ? slot : picker.targetFor(slot);
                addContent(slot, target, content);
                if (picker != null) {
                    // Android handles the fill. Its click notification only closes our sheet.
                    content.setOnClickListener(v -> picker.dismiss());
                }
                target.setVisibility(View.VISIBLE);
                bar.attach();
            });
        } catch (IllegalStateException | IllegalArgumentException error) {
            Log.w("WeTypeInline", "A suggestion could not be displayed");
        }
    }

    private static void addContent(FrameLayout slot, FrameLayout target, InlineContentView content) {
        ViewGroup.LayoutParams params = content.getLayoutParams();
        ViewGroup.LayoutParams layout = slot.getLayoutParams();
        if (slot instanceof SuggestionSlot shortcut && layout.width > 0 && params.width > layout.width) {
            AccountScroll scroller = new AccountScroll(content.getContext());
            // The remote surface reports no intrinsic width inside a horizontal scroller.
            content.setMinimumWidth(params.width);
            scroller.addView(content, params.width, params.height);
            shortcut.showOverflow(scroller);
            target.addView(scroller, new FrameLayout.LayoutParams(
                    WRAP_CONTENT, params.height, Gravity.CENTER));
        } else {
            if (layout.width > 0) {
                layout.width = Math.max(params.width, params.height);
            }
            target.addView(content, new FrameLayout.LayoutParams(
                    params.width, params.height, Gravity.CENTER));
        }
    }

    static int accountCount(int count, InlineSuggestionInfo last, ComponentName service) {
        // Bitwarden appends a vault action to its matching accounts. Authentication alone
        // isn't enough to tell them apart, since an account can require it too.
        boolean vault = service != null && "com.x8bit.bitwarden".equals(service.getPackageName())
                && InlineSuggestionInfo.SOURCE_AUTOFILL.equals(last.getSource())
                && InlineSuggestionInfo.TYPE_ACTION.equals(last.getType());
        return vault ? count - 1 : count;
    }

    private static ComponentName currentService(Context context) {
        try {
            AutofillManager autofill = context.getSystemService(AutofillManager.class);
            return autofill == null ? null : autofill.getAutofillServiceComponentName();
        } catch (SecurityException unavailable) {
            return null;
        }
    }

    static boolean openManager(Context context) {
        try {
            ComponentName service = currentService(context);
            if (service != null) {
                String provider = service.getPackageName();
                Intent launch = context.getPackageManager().getLaunchIntentForPackage(provider);
                if (launch == null) {
                    // Android can filter package queries while still allowing a direct launch.
                    launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                            .setPackage(provider);
                }
                context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            }
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            // Some system providers have no launcher activity.
        }
        Toast.makeText(context, "无法打开当前自动填充服务的应用", Toast.LENGTH_SHORT).show();
        return false;
    }

    // Each InlineContentView uses a separate surface which can draw past a scrolled edge.
    static void clipTo(ViewGroup viewport, ViewGroup slot, Rect clip, Rect previous) {
        View content = slot.getChildAt(0);
        if (content instanceof AccountScroll scroller) {
            scroller.computeScroll();
            content = scroller.getChildAt(0);
        }
        if (!(content instanceof InlineContentView)) {
            return;
        }
        viewport.getDrawingRect(clip);
        viewport.offsetRectIntoDescendantCoords(content, clip);
        int left = 0;
        int right = content.getWidth();
        if (content.getParent() instanceof AccountScroll scroller) {
            left = scroller.getScrollX();
            right = left + scroller.getWidth();
        }
        // An empty crop can expose the whole surface on Android 15.
        if (!clip.intersect(left, 0, right, content.getHeight())) {
            slot.setVisibility(View.INVISIBLE);
            return;
        }
        if (!content.getClipBounds(previous) || !previous.equals(clip)) {
            content.setClipBounds(clip);
        }
        slot.setVisibility(View.VISIBLE);
    }

    // Keep long suggestions at their natural width. Android renders the site before the
    // username and otherwise truncates both accounts to the same domain.
    private static final class AccountScroll extends HorizontalScrollView {
        AccountScroll(Context context) {
            super(context);
            setHorizontalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && getParent() instanceof SuggestionSlot) {
                // Let the username scroll independently of the outer toolbar.
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            return super.onInterceptTouchEvent(event);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            if (changed) {
                int overflow = getChildAt(0).getWidth() - getWidth();
                // Show the end of the username when most of the suggestion fits.
                // On narrow buttons keep more of its distinguishing prefix visible.
                scrollTo(overflow <= getWidth() / 2 ? overflow : Math.round(overflow * 0.75f), 0);
            }
        }
    }

    static final class SuggestionSlot extends FrameLayout {
        private final GradientDrawable pill = new GradientDrawable();
        private final boolean darkStyle;
        private Paint ellipsis;
        private int fill;

        SuggestionSlot(Context context, Bundle style) {
            super(context);
            Configuration config = getResources().getConfiguration();
            darkStyle = style.getBoolean(InlineRequest.DARK_STYLE, InlineRequest.isDark(config));
            matchToolbar(null);
            setBackground(pill);
        }

        private void showOverflow(AccountScroll scroller) {
            float density = getResources().getDisplayMetrics().density;
            int inset = Math.round(14 * density);
            setPadding(inset, 0, inset, 0);
            ellipsis = new Paint(Paint.ANTI_ALIAS_FLAG);
            ellipsis.setTextAlign(Paint.Align.CENTER);
            ellipsis.setTextSize(10 * density);
            ellipsis.setColor(foregroundColor());
            ellipsis.setAlpha(150);
            scroller.setOnScrollChangeListener((view, x, y, oldX, oldY) -> invalidate());
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (ellipsis == null || getChildCount() == 0) {
                return;
            }
            View content = getChildAt(0);
            float baseline = (getHeight() - ellipsis.ascent() - ellipsis.descent()) / 2f;
            if (content.canScrollHorizontally(-1)) {
                canvas.drawText("…", getPaddingLeft() * 0.6f, baseline, ellipsis);
            }
            if (content.canScrollHorizontally(1)) {
                canvas.drawText("…", getWidth() - getPaddingRight() * 0.6f, baseline, ellipsis);
            }
        }

        void setPickerAction(OnClickListener click) {
            TextView text = new TextView(getContext());
            text.setText("全部账号");
            text.setSingleLine();
            text.setGravity(Gravity.CENTER);
            text.setTextSize(14);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setTextColor(foregroundColor());
            int padding = Math.round(9 * getResources().getDisplayMetrics().density);
            text.setPadding(padding, 0, padding, 0);
            text.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(text, WRAP_CONTENT, MATCH_PARENT);
            setContentDescription("查看全部账号");
            setForeground(new RippleDrawable(ColorStateList.valueOf(0x30888888), null, null));
            setOnClickListener(click);
        }

        private int foregroundColor() {
            return darkStyle ? 0xfff2f2f7 : 0xff252529;
        }

        void setKeyAction(int height) {
            // Match WeType's round toolbar buttons.
            View key = new View(getContext()) {
                private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

                @Override
                protected void onDraw(Canvas canvas) {
                    float unit = getHeight() / 34f;
                    stroke.setStyle(Paint.Style.STROKE);
                    stroke.setColor(foregroundColor());
                    stroke.setStrokeWidth(2 * unit);
                    stroke.setStrokeCap(Paint.Cap.ROUND);
                    canvas.translate(getWidth() / 2f, getHeight() / 2f);
                    canvas.rotate(-35);
                    canvas.drawCircle(-5 * unit, 0, 4 * unit, stroke);
                    canvas.drawLine(-unit, 0, 10 * unit, 0, stroke);
                    canvas.drawLine(6 * unit, 0, 6 * unit, 3 * unit, stroke);
                    canvas.drawLine(10 * unit, 0, 10 * unit, 4 * unit, stroke);
                }
            };
            addView(key, height, MATCH_PARENT);
            setContentDescription("打开密码管理器");
            setTooltipText("打开密码管理器");
            setForeground(new RippleDrawable(ColorStateList.valueOf(0x30888888), null, null));
            setOnClickListener(v -> openManager(getContext()));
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
