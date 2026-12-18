package io.github.internetbugs.wetype_autofill;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Resolves AccountPicker styling from WeType's live window and WeType UI Enhanced
 * (com.xposed.wetypehook) settings, falling back to stock WeType visuals when inactive.
 */
final class PickerTheme {
    private static final String PREF_FILE = "wetype_settings.xml";
    private static final String KEY_PROFILES_VERSION = "appearance_profiles_version";
    private static final String LIGHT_PREFIX = "appearance_light_";
    private static final String DARK_PREFIX = "appearance_dark_";
    private static final String KEY_CORNER_RADIUS = "corner_radius";
    private static final String KEY_KEY_CORNER_RADIUS = "key_corner_radius";
    private static final String KEY_TOOLBAR_ICON_BG_OPACITY = "toolbar_icon_bg_opacity";
    private static final String KEY_HYPER_MATERIAL = "hyper_material_enabled";
    private static final String KEY_FOLLOWING_COLORS = "following_colors";
    private static final String KEY_KEY_OPACITY = "key_opacity";
    private static final String KEY_KEY_OPACITY_MIGRATED = "key_opacity_migrated";
    private static final String KEY_APPEARANCE_PREFIX = "appearance_color_";

    private static final String COLOR_LIGHT_KEY = "transparent_h6";
    private static final String COLOR_DARK_KEY = "transparent_l0";

    private static final int DEFAULT_CORNER_RADIUS_DP = 28;
    private static final int MAX_CORNER_RADIUS_DP = 56;
    private static final int DEFAULT_KEY_CORNER_RADIUS = 10;
    private static final int MAX_KEY_CORNER_RADIUS = 40;
    private static final int DEFAULT_TOOLBAR_OPACITY = 150;
    private static final int DEFAULT_LIGHT_KEY_COLOR = 0xabffffff;
    private static final int DEFAULT_DARK_KEY_COLOR = 0x2bededed;
    private static final int LEGACY_LIGHT_KEY_COLOR = 0xfffcfcfe;
    private static final int LEGACY_DARK_KEY_COLOR = 0xff707070;
    private static final int COLOR_OS_LIGHT_KEY_COLOR = 0x8affffff;
    private static final int COLOR_OS_DARK_KEY_COLOR = 0x26ffffff;
    private static final String COLOR_OS_STROKE_SETTING = "system_material_stroke_enable";

    private static volatile Boolean colorOsSupported;

    final boolean enhanced;
    final boolean dark;
    final int panelCornerRadiusDp;
    final int carrierTopOffsetPx;
    final int rowColor;
    final float rowCornerRadiusDp;
    final int pillColor;
    final int pillAlpha;
    final boolean colorOsStroke;

    PickerTheme(boolean enhanced, boolean dark, int panelCornerRadiusDp, int carrierTopOffsetPx,
            int rowColor, float rowCornerRadiusDp, int pillColor, int pillAlpha,
            boolean colorOsStroke) {
        this.enhanced = enhanced;
        this.dark = dark;
        this.panelCornerRadiusDp = panelCornerRadiusDp;
        this.carrierTopOffsetPx = carrierTopOffsetPx;
        this.rowColor = rowColor;
        this.rowCornerRadiusDp = rowCornerRadiusDp;
        this.pillColor = pillColor;
        this.pillAlpha = pillAlpha;
        this.colorOsStroke = colorOsStroke;
    }

    static PickerTheme stock(boolean dark) {
        return new PickerTheme(
                false,
                dark,
                0,
                0,
                dark ? 0xff303033 : Color.WHITE,
                12f,
                dark ? 0xff38383b : Color.WHITE,
                255,
                false);
    }

    /**
     * Detects WeType UI Enhanced's active background carrier behind the IME content in DecorView.
     * Uses structural and geometric checks so it remains resilient to R8/ProGuard obfuscation.
     */
    static View findBackgroundCarrier(FrameLayout area) {
        View root = area.getRootView();
        if (!(root instanceof ViewGroup decor) || area.getWidth() <= 0 || area.getHeight() <= 0) {
            return null;
        }
        int[] areaPos = new int[2];
        int[] childPos = new int[2];
        area.getLocationInWindow(areaPos);
        int areaLeft = areaPos[0];
        int areaTop = areaPos[1];
        int areaRight = areaLeft + area.getWidth();
        int areaBottom = areaTop + area.getHeight();

        for (int i = 0; i < decor.getChildCount(); i++) {
            View child = decor.getChildAt(i);
            if (child == area || isAncestor(child, area)) {
                break;
            }
            if (child.getVisibility() != View.VISIBLE
                    || child.isClickable() || child.isFocusable() || !child.getClipToOutline()
                    || child.getWidth() <= 0 || child.getHeight() <= 0) {
                continue;
            }
            ViewOutlineProvider provider = child.getOutlineProvider();
            if (provider == null || provider == ViewOutlineProvider.BACKGROUND
                    || provider == ViewOutlineProvider.BOUNDS
                    || provider == ViewOutlineProvider.PADDED_BOUNDS) {
                continue;
            }
            child.getLocationInWindow(childPos);
            int left = childPos[0];
            int top = childPos[1];
            if (left <= areaLeft + 2 && left + child.getWidth() >= areaRight - 2
                    && top <= areaTop + 2 && top + child.getHeight() >= areaBottom - 2) {
                return child;
            }
        }
        return null;
    }

    static int carrierTopOffset(View carrier, FrameLayout area) {
        if (carrier == null) {
            return 0;
        }
        int[] carrierPos = new int[2];
        int[] areaPos = new int[2];
        carrier.getLocationInWindow(carrierPos);
        area.getLocationInWindow(areaPos);
        return Math.min(0, carrierPos[1] - areaPos[1]);
    }

    static PickerTheme resolve(Context context, View carrier, FrameLayout area, boolean dark,
            GradientDrawable toolbarButton, SettingsCache cache, boolean forceReloadSettings) {
        if (carrier == null) {
            return stock(dark);
        }
        Map<String, Object> prefs = cache.read(context, forceReloadSettings);
        boolean colorOs = isColorOsStrokeEnabled(context, prefs, dark);
        int topOffset = carrierTopOffset(carrier, area);

        int toolbarColor = -1;
        int toolbarAlpha = -1;
        if (toolbarButton != null && toolbarButton.getColor() != null) {
            int base = toolbarButton.getColor().getDefaultColor();
            if (CandidateBar.isDarkButton(base) == dark) {
                toolbarColor = base;
                toolbarAlpha = toolbarButton.getAlpha();
            }
        }
        return fromPreferences(prefs, dark, topOffset, toolbarColor, toolbarAlpha, colorOs);
    }

    static PickerTheme fromPreferences(Map<String, Object> prefs, boolean dark, int carrierTopOffsetPx,
            int toolbarColor, int toolbarAlpha, boolean colorOsStroke) {
        boolean dualProfile = readInt(prefs, KEY_PROFILES_VERSION, 0) >= 1;
        String ownPrefix = dualProfile ? (dark ? DARK_PREFIX : LIGHT_PREFIX) : "";
        String oppositePrefix = dualProfile ? (dark ? LIGHT_PREFIX : DARK_PREFIX) : "";

        int cornerRadiusDp = clamp(readInt(prefs, ownPrefix + KEY_CORNER_RADIUS, DEFAULT_CORNER_RADIUS_DP),
                0, MAX_CORNER_RADIUS_DP);
        int keyCorner = clamp(readInt(prefs, ownPrefix + KEY_KEY_CORNER_RADIUS, DEFAULT_KEY_CORNER_RADIUS),
                0, MAX_KEY_CORNER_RADIUS);
        float rowCornerRadiusDp = mapKeyCornerRadiusDp(keyCorner);
        int toolbarOpacity = clamp(readInt(prefs, ownPrefix + KEY_TOOLBAR_ICON_BG_OPACITY,
                DEFAULT_TOOLBAR_OPACITY), 0, 255);

        int rowColor = resolveKeyColor(prefs, dualProfile, dark, ownPrefix, oppositePrefix, colorOsStroke);
        rowColor = guardContrast(rowColor, dark);

        int pillColor = toolbarAlpha >= 0 ? toolbarColor : (dark ? 0x21ffffff : Color.WHITE);
        int pillAlpha = toolbarAlpha >= 0 ? toolbarAlpha : toolbarOpacity;

        return new PickerTheme(
                true,
                dark,
                cornerRadiusDp,
                carrierTopOffsetPx,
                rowColor,
                rowCornerRadiusDp,
                pillColor,
                pillAlpha,
                colorOsStroke);
    }

    static float mapKeyCornerRadiusDp(int keyCornerRadius) {
        int clamped = clamp(keyCornerRadius, 0, MAX_KEY_CORNER_RADIUS);
        // Host design units are (keyCornerRadius + 10); scale gently to the 48dp row card.
        return Math.min(24f, (clamped + 10) * 0.6f);
    }

    static int headerExtraSideDp(int panelCornerRadiusDp) {
        int target = Math.round(panelCornerRadiusDp * 0.35f);
        return Math.max(0, target - 12);
    }

    static int headerTopPaddingDp(int panelCornerRadiusDp) {
        if (panelCornerRadiusDp <= DEFAULT_CORNER_RADIUS_DP) {
            return 4;
        }
        return 4 + Math.round((panelCornerRadiusDp - DEFAULT_CORNER_RADIUS_DP) * 0.25f);
    }

    private static int resolveKeyColor(Map<String, Object> prefs, boolean dualProfile, boolean dark,
            String ownPrefix, String oppositePrefix, boolean colorOsStroke) {
        String keyId = dark ? COLOR_DARK_KEY : COLOR_LIGHT_KEY;
        int defaultColor = dark ? DEFAULT_DARK_KEY_COLOR : DEFAULT_LIGHT_KEY_COLOR;
        int color;
        if (dualProfile) {
            color = resolveColor(prefs, dark, ownPrefix, oppositePrefix, keyId, defaultColor);
        } else {
            boolean migrateOpacity = prefs.containsKey(KEY_KEY_OPACITY)
                    && !readBoolean(prefs, KEY_KEY_OPACITY_MIGRATED, false);
            int fallback = migrateOpacity
                    ? (dark ? LEGACY_DARK_KEY_COLOR : LEGACY_LIGHT_KEY_COLOR)
                    : defaultColor;
            color = readInt(prefs, KEY_APPEARANCE_PREFIX + keyId, fallback);
            if (migrateOpacity && (color >>> 24) == 0xff) {
                int opacity = clamp(readInt(prefs, KEY_KEY_OPACITY, 255), 0, 255);
                color = (opacity << 24) | (color & 0x00ffffff);
            }
        }
        if (colorOsStroke) {
            if (dark && color == DEFAULT_DARK_KEY_COLOR) {
                return COLOR_OS_DARK_KEY_COLOR;
            }
            if (!dark && color == DEFAULT_LIGHT_KEY_COLOR) {
                return COLOR_OS_LIGHT_KEY_COLOR;
            }
        }
        return color;
    }

    private static int resolveColor(Map<String, Object> prefs, boolean dark,
            String ownPrefix, String oppositePrefix, String colorId, int defaultColor) {
        Set<String> ownFollowing = readFollowing(prefs, ownPrefix);
        Set<String> oppositeFollowing = readFollowing(prefs, oppositePrefix);
        String oppositeId = oppositeColorId(colorId);
        boolean follows = ownFollowing.contains(colorId)
                && (dark || !oppositeFollowing.contains(oppositeId));
        if (follows) {
            int oppositeDefault = COLOR_LIGHT_KEY.equals(oppositeId)
                    ? DEFAULT_LIGHT_KEY_COLOR : DEFAULT_DARK_KEY_COLOR;
            return readInt(prefs, oppositePrefix + KEY_APPEARANCE_PREFIX + oppositeId, oppositeDefault);
        }
        return readInt(prefs, ownPrefix + KEY_APPEARANCE_PREFIX + colorId, defaultColor);
    }

    private static String oppositeColorId(String colorId) {
        if (COLOR_LIGHT_KEY.equals(colorId)) {
            return COLOR_DARK_KEY;
        }
        if (COLOR_DARK_KEY.equals(colorId)) {
            return COLOR_LIGHT_KEY;
        }
        return colorId;
    }

    private static int guardContrast(int color, boolean dark) {
        int alpha = color >>> 24;
        if (alpha < 200) {
            return color;
        }
        // Avoid illegible remote InlineContentView text if a color is opaque and extreme-opposite.
        float luminance = srgbLuminance(color);
        if (dark && luminance > 0.65f) {
            return DEFAULT_DARK_KEY_COLOR;
        }
        if (!dark && luminance < 0.20f) {
            return DEFAULT_LIGHT_KEY_COLOR;
        }
        return color;
    }

    private static float srgbLuminance(int color) {
        double r = linearize(((color >> 16) & 0xff) / 255.0);
        double g = linearize(((color >> 8) & 0xff) / 255.0);
        double b = linearize((color & 0xff) / 255.0);
        return (float) (0.2126 * r + 0.7152 * g + 0.0722 * b);
    }

    private static double linearize(double channel) {
        return channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }

    private static boolean isColorOsStrokeEnabled(Context context, Map<String, Object> prefs, boolean dark) {
        if (!isColorOsSupported()) {
            return false;
        }
        boolean dualProfile = readInt(prefs, KEY_PROFILES_VERSION, 0) >= 1;
        String prefix = dualProfile ? (dark ? DARK_PREFIX : LIGHT_PREFIX) : "";
        if (!readBoolean(prefs, prefix + KEY_HYPER_MATERIAL, false)) {
            return false;
        }
        try {
            return Settings.System.getInt(context.getContentResolver(), COLOR_OS_STROKE_SETTING, 0) == 1;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean isColorOsSupported() {
        Boolean supported = colorOsSupported;
        if (supported != null) {
            return supported;
        }
        boolean available;
        try {
            Class.forName("com.oplus.view.ViewRootManager", false, View.class.getClassLoader());
            available = true;
        } catch (ClassNotFoundException | LinkageError unavailable) {
            available = false;
        }
        colorOsSupported = available;
        return available;
    }

    private static boolean isAncestor(View ancestor, View descendant) {
        for (Object current = descendant.getParent(); current instanceof View view;
                current = view.getParent()) {
            if (view == ancestor) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> readFollowing(Map<String, Object> prefs, String prefix) {
        Object raw = prefs.get(prefix + KEY_FOLLOWING_COLORS);
        if (!(raw instanceof String text) || text.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> result = new HashSet<>();
        for (String item : text.split(",")) {
            if (!item.isEmpty()) {
                result.add(item);
            }
        }
        return result;
    }

    private static int readInt(Map<String, Object> prefs, String key, int fallback) {
        Object value = prefs.get(key);
        return value instanceof Integer number ? number : fallback;
    }

    private static boolean readBoolean(Map<String, Object> prefs, String key, boolean fallback) {
        Object value = prefs.get(key);
        return value instanceof Boolean flag ? flag : fallback;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    static Map<String, Object> parsePreferencesXml(InputStream input) throws Exception {
        XmlPullParser parser = XmlPullParserFactory.newInstance().newPullParser();
        parser.setInput(input, "UTF-8");
        if (parser.nextTag() != XmlPullParser.START_TAG || !"map".equals(parser.getName())) {
            return null;
        }
        Map<String, Object> values = new HashMap<>();
        boolean closedMap = false;
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            int event = parser.getEventType();
            if (event == XmlPullParser.END_TAG && parser.getDepth() == 1 && "map".equals(parser.getName())) {
                closedMap = true;
            }
            if (event != XmlPullParser.START_TAG || parser.getDepth() != 2) {
                continue;
            }
            String name = parser.getAttributeValue(null, "name");
            if (name == null) {
                continue;
            }
            String tag = parser.getName();
            String value = parser.getAttributeValue(null, "value");
            if ("int".equals(tag) && value != null) {
                values.put(name, Integer.parseInt(value));
            } else if ("boolean".equals(tag) && value != null) {
                values.put(name, Boolean.parseBoolean(value));
            } else if ("float".equals(tag) && value != null) {
                values.put(name, Float.parseFloat(value));
            } else if ("string".equals(tag)) {
                values.put(name, parser.nextText());
            }
        }
        return closedMap ? values : null;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof PickerTheme that)) {
            return false;
        }
        return enhanced == that.enhanced
                && dark == that.dark
                && panelCornerRadiusDp == that.panelCornerRadiusDp
                && carrierTopOffsetPx == that.carrierTopOffsetPx
                && rowColor == that.rowColor
                && Float.compare(that.rowCornerRadiusDp, rowCornerRadiusDp) == 0
                && pillColor == that.pillColor
                && pillAlpha == that.pillAlpha
                && colorOsStroke == that.colorOsStroke;
    }

    @Override
    public int hashCode() {
        int result = enhanced ? 1 : 0;
        result = 31 * result + (dark ? 1 : 0);
        result = 31 * result + panelCornerRadiusDp;
        result = 31 * result + carrierTopOffsetPx;
        result = 31 * result + rowColor;
        result = 31 * result + Float.floatToIntBits(rowCornerRadiusDp);
        result = 31 * result + pillColor;
        result = 31 * result + pillAlpha;
        result = 31 * result + (colorOsStroke ? 1 : 0);
        return result;
    }

    /** Caches parsed wetype_settings.xml so steady-state frames avoid disk I/O. */
    static final class SettingsCache {
        private Map<String, Object> cached = Collections.emptyMap();
        private boolean loaded;
        private String lastPath;
        private long lastModified = -1L;
        private long lastLength = -1L;

        Map<String, Object> read(Context context, boolean refresh) {
            if (loaded && !refresh) {
                return cached;
            }
            loaded = true;
            ApplicationInfo info = context.getApplicationInfo();
            if (info == null || info.dataDir == null) {
                return cached;
            }
            File prefsDir = new File(info.dataDir, "shared_prefs");
            File file = new File(prefsDir, PREF_FILE);
            File backup = new File(prefsDir, PREF_FILE + ".bak");
            File source = backup.exists() ? backup : file;
            if (!source.isFile()) {
                lastPath = null;
                lastModified = -1L;
                lastLength = -1L;
                cached = Collections.emptyMap();
                return cached;
            }
            String path = source.getPath();
            long modified = source.lastModified();
            long length = source.length();
            if (path.equals(lastPath) && modified == lastModified && length == lastLength) {
                return cached;
            }
            try (InputStream stream = new BufferedInputStream(new FileInputStream(source))) {
                Map<String, Object> parsed = parsePreferencesXml(stream);
                if (parsed != null) {
                    cached = parsed;
                    lastPath = path;
                    lastModified = modified;
                    lastLength = length;
                }
            } catch (Exception ignored) {
                // Keep the previous valid snapshot if preferences are mid-write.
            }
            return cached;
        }
    }

    /** Draws ColorOS-style directional glass rim strokes inside rounded cards and pills. */
    static final class GlassRimDrawable extends Drawable {
        private static final float[] RIM_STOPS = {0f, 0.20f, 0.49f, 0.79f, 1f};
        private static final int[] RIM_COLORS = {
                0x9affffff, 0x5cffffff, 0x39ffffff, 0x6bffffff, 0xb8ffffff
        };
        private static final float[] RIM_WIDTHS = {10f, 5f, 2.4f};
        private static final int[] RIM_ALPHAS = {20, 46, 150};

        private final float radius;
        private final boolean dark;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Rect lastBounds = new Rect();
        private LinearGradient shader;

        GlassRimDrawable(float radius, boolean dark) {
            this.radius = radius;
            this.dark = dark;
            paint.setStyle(Paint.Style.STROKE);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) {
                return;
            }
            if (!lastBounds.equals(bounds) || shader == null) {
                lastBounds.set(bounds);
                float left = bounds.left;
                float top = bounds.top;
                float width = bounds.width();
                float height = bounds.height();
                float r = Math.min(radius, Math.min(width, height) / 2f);
                path.reset();
                path.addRoundRect(left, top, bounds.right, bounds.bottom, r, r, Path.Direction.CW);
                float center = left + width / 2f;
                float tilt = Math.min(width, height) * 0.035f;
                shader = new LinearGradient(
                        center - tilt, top, center + tilt, top + height,
                        RIM_COLORS, RIM_STOPS, Shader.TileMode.CLAMP);
                paint.setShader(shader);
            }
            int checkpoint = canvas.save();
            try {
                canvas.clipPath(path);
                float opacity = dark ? 0.40f : 1f;
                for (int i = 0; i < RIM_WIDTHS.length; i++) {
                    paint.setStrokeWidth(RIM_WIDTHS[i]);
                    paint.setAlpha((int) (RIM_ALPHAS[i] * opacity));
                    canvas.drawPath(path, paint);
                }
            } finally {
                canvas.restoreToCount(checkpoint);
            }
        }

        @Override
        public void getOutline(Outline outline) {
            // Let the base GradientDrawable layer provide the outline.
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(ColorFilter colorFilter) {}

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
