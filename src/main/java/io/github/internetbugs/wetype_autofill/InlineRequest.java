package io.github.internetbugs.wetype_autofill;

import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.inputmethodservice.InputMethodService;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.Size;
import android.util.TypedValue;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.inline.InlinePresentationSpec;

import androidx.autofill.inline.UiVersions;
import androidx.autofill.inline.common.ImageViewStyle;
import androidx.autofill.inline.common.TextViewStyle;
import androidx.autofill.inline.common.ViewStyle;
import androidx.autofill.inline.v1.InlineSuggestionUi;

import java.util.Collections;

final class InlineRequest {
    static final String DARK_STYLE = "io.github.internetbugs.wetype_autofill.dark";
    static final String COMPACT_WIDTH = "io.github.internetbugs.wetype_autofill.width";
    static final String ACCOUNT_STYLE = "io.github.internetbugs.wetype_autofill.accountStyle";

    private InlineRequest() {}

    static boolean isDark(Configuration configuration) {
        return (configuration.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    static InlineSuggestionsRequest create(InputMethodService service, Bundle uiExtras) {
        if (uiExtras == null || !UiVersions.getVersions(uiExtras).contains(UiVersions.INLINE_UI_VERSION_1)) {
            return null;
        }

        DisplayMetrics display = service.getResources().getDisplayMetrics();
        RelativeLayout candidates = CandidateBar.currentCandidates(service);
        boolean dark = CandidateBar.isDark(candidates, isDark(service.getResources().getConfiguration()));
        int chipPaddingH = Math.round(6 * display.density);
        int titleMarginH = Math.round(3 * display.density);
        int titleEndMargin = Math.round(5 * display.density);
        int iconSize = Math.round(16 * display.density);
        int iconGap = Math.round(4 * display.density);
        int singleIconSize = Math.round(20 * display.density);

        // Transparent remote surface so SuggestionSlot draws WeType's borderless capsule pill.
        ViewStyle chip = new ViewStyle.Builder()
                .setBackgroundColor(Color.TRANSPARENT)
                .setPadding(chipPaddingH, 0, chipPaddingH, 0)
                .build();
        ViewStyle unpaddedChip = new ViewStyle.Builder()
                .setBackgroundColor(Color.TRANSPARENT)
                .setPadding(0, 0, 0, 0)
                .build();
        ImageViewStyle startIcon = new ImageViewStyle.Builder()
                .setScaleType(ImageView.ScaleType.FIT_CENTER)
                .setMaxWidth(iconSize)
                .setMaxHeight(iconSize)
                .setLayoutMargin(0, 0, iconGap, 0)
                .build();
        ImageViewStyle endIcon = new ImageViewStyle.Builder()
                .setScaleType(ImageView.ScaleType.FIT_CENTER)
                .setMaxWidth(iconSize)
                .setMaxHeight(iconSize)
                .setLayoutMargin(iconGap, 0, 0, 0)
                .build();
        ImageViewStyle singleIcon = new ImageViewStyle.Builder()
                .setScaleType(ImageView.ScaleType.FIT_CENTER)
                .setMaxWidth(singleIconSize)
                .setMaxHeight(singleIconSize)
                .build();

        TextViewStyle account = new TextViewStyle.Builder()
                .setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                .setTextColor(dark ? 0xf2ffffff : 0xe6000000)
                .setTypeface("sans-serif-medium", Typeface.NORMAL)
                .setLayoutMargin(0, 0, titleMarginH, 0)
                .build();
        Bundle style = UiVersions.newStylesBuilder()
                .addStyle(InlineSuggestionUi.newStyleBuilder()
                        .setChipStyle(chip)
                        .setSingleIconChipStyle(unpaddedChip)
                        .setStartIconStyle(startIcon)
                        .setEndIconStyle(endIcon)
                        .setSingleIconChipIconStyle(singleIcon)
                        .setTitleStyle(new TextViewStyle.Builder()
                                .setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                                .setTextColor(dark ? 0xb3ffffff : 0xb3000000)
                                .setTypeface("sans-serif", Typeface.NORMAL)
                                .setLayoutMargin(titleMarginH, 0, titleEndMargin, 0)
                                .build())
                        .setSubtitleStyle(account)
                        .build())
                .build();
        // Android's remote renderer can retain the gaps around zero-width views.
        // Omit the outer padding for suggestions displaying only the account.
        Bundle accountStyle = UiVersions.newStylesBuilder()
                .addStyle(InlineSuggestionUi.newStyleBuilder()
                        .setChipStyle(unpaddedChip)
                        .setStartIconStyle(new ImageViewStyle.Builder()
                                .setMaxWidth(0).setMaxHeight(0)
                                .setLayoutMargin(0, 0, 0, 0)
                                .build())
                        .setTitleStyle(new TextViewStyle.Builder()
                                .setTextSize(TypedValue.COMPLEX_UNIT_PX, 0)
                                .setTextColor(Color.TRANSPARENT)
                                .setLayoutMargin(0, 0, 0, 0)
                                .build())
                        .setSubtitleStyle(account)
                        .setEndIconStyle(endIcon)
                        .build())
                .build();
        Size button = CandidateBar.suggestionSize(display, candidates);
        int height = button.getHeight();
        // Android can resend the original presentation after the keyboard changes theme.
        for (Bundle presentation : new Bundle[]{style, accountStyle}) {
            presentation.putBoolean(DARK_STYLE, dark);
            presentation.putInt(COMPACT_WIDTH, button.getWidth());
        }
        Bundle extras = new Bundle();
        extras.putBundle(ACCOUNT_STYLE, accountStyle);

        // Allow full-width rows in the picker and request smaller sizes for the toolbar.
        int width = candidates != null && candidates.getWidth() > 0
                ? candidates.getWidth() : display.widthPixels;
        Size maxSize = new Size(Math.max(button.getWidth(), AccountPicker.rowWidth(display, width)),
                Math.max(height, Math.round(48 * display.density)));
        InlinePresentationSpec spec = new InlinePresentationSpec.Builder(
                new Size(height, height), maxSize)
                .setStyle(style)
                .build();
        // Allow a vault shortcut in addition to the accounts, while bounding remote surfaces.
        return new InlineSuggestionsRequest.Builder(Collections.singletonList(spec))
                .setExtras(extras)
                .setMaxSuggestionCount(20)
                .build();
    }
}
