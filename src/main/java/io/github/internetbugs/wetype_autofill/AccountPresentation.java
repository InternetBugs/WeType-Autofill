package io.github.internetbugs.wetype_autofill;

import android.app.slice.SliceItem;
import android.os.Bundle;
import android.service.autofill.InlinePresentation;
import android.text.TextUtils;
import android.util.Patterns;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.widget.inline.InlinePresentationSpec;

/** Select a style before remote rendering, without changing the provider's slice or action. */
final class AccountPresentation {
    private AccountPresentation() {}

    static InlinePresentation apply(InlineSuggestionsRequest request, InlinePresentation original) {
        Bundle style = request.getExtras().getBundle(InlineRequest.ACCOUNT_STYLE);
        if (style == null || original.isPinned() || !hasAccount(original)) {
            return original;
        }
        InlinePresentationSpec spec = original.getInlinePresentationSpec();
        InlinePresentationSpec account = new InlinePresentationSpec.Builder(
                spec.getMinSize(), spec.getMaxSize()).setStyle(style).build();
        return new InlinePresentation(original.getSlice(), account, original.isPinned());
    }

    private static boolean hasAccount(InlinePresentation presentation) {
        // AndroidX inline v1. Check the subtitle in place, without copying it to the IME.
        boolean hasSubtitle = false;
        boolean siteTitle = false;
        boolean hasDescription = false;
        SliceItem attribution = null;
        for (SliceItem item : presentation.getSlice().getItems()) {
            if (SliceItem.FORMAT_TEXT.equals(item.getFormat())) {
                if (item.getHints().contains("inline_subtitle")) {
                    CharSequence subtitle = item.getText();
                    hasSubtitle = subtitle != null && TextUtils.getTrimmedLength(subtitle) > 0;
                } else if (item.getHints().contains("inline_title")) {
                    CharSequence title = item.getText();
                    siteTitle = title != null && title.length() <= 253
                            && Patterns.DOMAIN_NAME.matcher(title).matches();
                } else if (item.getHints().contains("inline_content_description")) {
                    hasDescription = true;
                }
            } else if (SliceItem.FORMAT_ACTION.equals(item.getFormat())
                    && item.getHints().contains("inline_attribution")) {
                attribution = item;
            }
        }
        // Bitwarden also uses custom item names. Only saved items have a content
        // description, so its unlock and vault shortcuts keep their original labels.
        if (!hasSubtitle || siteTitle) {
            return hasSubtitle;
        }
        return hasDescription && attribution != null
                && WeTypeModule.BITWARDEN.equals(attribution.getAction().getCreatorPackage());
    }
}
