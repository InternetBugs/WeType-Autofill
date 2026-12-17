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
import android.view.View;
import android.view.ViewGroup;
import android.view.autofill.AutofillManager;
import android.view.inputmethod.InlineSuggestion;
import android.widget.FrameLayout;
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
        AccountPicker picker = active.size() > 1 ? new AccountPicker(area, firstStyle) : null;
        CandidateBar bar = new CandidateBar(area, picker);
        scroll = bar;
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        float density = area.getResources().getDisplayMetrics().density;
        int gap = Math.round(8 * density);
        GradientDrawable spacer = new GradientDrawable();
        spacer.setColor(Color.TRANSPARENT);
        spacer.setSize(gap, 0);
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
                int available = spec.getStyle().getInt(InlineRequest.COMPACT_WIDTH,
                        spec.getMaxSize().getWidth());
                int width = Math.max(spec.getMinSize().getWidth(), available - height - gap);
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

        SuggestionSlot manager = new SuggestionSlot(context, firstStyle);
        if (picker == null) {
            manager.setKeyAction(firstSpec.getMinSize().getHeight());
        } else {
            manager.setAction("密码管理器", "打开密码管理器", v -> openManager(context));
        }
        row.addView(manager, WRAP_CONTENT, MATCH_PARENT);
    }

    static boolean openManager(Context context) {
        try {
            AutofillManager autofill = context.getSystemService(AutofillManager.class);
            ComponentName service = autofill == null ? null : autofill.getAutofillServiceComponentName();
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
            text.setTextColor(foregroundColor());
            int padding = Math.round(12 * getResources().getDisplayMetrics().density);
            text.setPadding(padding, 0, padding, 0);
            text.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(text, WRAP_CONTENT, MATCH_PARENT);
            setContentDescription(description);
            setForeground(new RippleDrawable(ColorStateList.valueOf(0x30888888), null, null));
            setOnClickListener(click);
        }

        private int foregroundColor() {
            return darkStyle ? 0xfff2f2f7 : 0xff252529;
        }

        void setKeyAction(int height) {
            // Keep the shortcut as narrow as WeType's round buttons for a single account.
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
