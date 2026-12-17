package dev.wetypeinline;

import android.content.Context;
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
    private InlineRequest() {}

    static InlineSuggestionsRequest create(Context context, Bundle uiExtras) {
        if (uiExtras == null || !UiVersions.getVersions(uiExtras).contains(UiVersions.INLINE_UI_VERSION_1)) {
            return null;
        }

        DisplayMetrics display = context.getResources().getDisplayMetrics();
        int padding = Math.round(5 * display.density);
        Bundle style = UiVersions.newStylesBuilder()
                .addStyle(InlineSuggestionUi.newStyleBuilder()
                        .setChipStyle(new ViewStyle.Builder().setPadding(padding, 0, padding, 0).build())
                        .setTitleStyle(new TextViewStyle.Builder().setTextSize(12.5f).build())
                        .build())
                .build();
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
