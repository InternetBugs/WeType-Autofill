package dev.wetypeinline;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.Size;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.widget.inline.InlinePresentationSpec;

import androidx.autofill.inline.UiVersions;
import androidx.autofill.inline.common.TextViewStyle;
import androidx.autofill.inline.common.ViewStyle;
import androidx.autofill.inline.v1.InlineSuggestionUi;

import java.util.Collections;

final class InlineRequest {
    static final String DARK_STYLE = "dev.wetypeinline.dark";

    private InlineRequest() {}

    static boolean isDark(Configuration configuration) {
        return (configuration.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    static InlineSuggestionsRequest create(Context context, Bundle uiExtras) {
        if (uiExtras == null || !UiVersions.getVersions(uiExtras).contains(UiVersions.INLINE_UI_VERSION_1)) {
            return null;
        }

        DisplayMetrics display = context.getResources().getDisplayMetrics();
        boolean dark = isDark(context.getResources().getConfiguration());
        int padding = Math.round(2 * display.density);
        ViewStyle chip = new ViewStyle.Builder()
                .setBackgroundColor(Color.TRANSPARENT)
                .setPadding(padding, 0, padding, 0)
                .build();
        Bundle style = UiVersions.newStylesBuilder()
                .addStyle(InlineSuggestionUi.newStyleBuilder()
                        .setChipStyle(chip)
                        .setSingleIconChipStyle(chip)
                        .setTitleStyle(new TextViewStyle.Builder()
                                .setTextSize(13.5f)
                                .setTextColor(dark ? 0xfff5f5f5 : 0xff1b1d21)
                                .build())
                        .setSubtitleStyle(new TextViewStyle.Builder()
                                .setTextSize(12)
                                .setTextColor(dark ? 0xffb8bbc0 : 0xff585c63)
                                .build())
                        .build())
                .build();
        // Android can resend the original presentation after the keyboard changes theme.
        style.putBoolean(DARK_STYLE, dark);
        int height = Math.round(40 * display.density);
        int maxWidth = Math.min(Math.round(280 * display.density),
                display.widthPixels - Math.round(136 * display.density));
        InlinePresentationSpec spec = new InlinePresentationSpec.Builder(
                new Size(height, height), new Size(Math.max(height, maxWidth), height))
                .setStyle(style)
                .build();
        return new InlineSuggestionsRequest.Builder(Collections.singletonList(spec))
                .setMaxSuggestionCount(5)
                .build();
    }
}
