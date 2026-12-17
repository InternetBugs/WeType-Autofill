package dev.wetypeinline;

import android.inputmethodservice.InputMethodService;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InlineSuggestion;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InlineSuggestionsResponse;
import android.widget.FrameLayout;

import java.lang.reflect.Method;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

final class KeyboardHooks {
    private static final String SESSION = "dev.wetypeinline.session";

    private KeyboardHooks() {}

    static void install(ClassLoader loader) throws ReflectiveOperationException {
        Class<? extends InputMethodService> ime = Class.forName(WeTypeModule.SERVICE, false, loader)
                .asSubclass(InputMethodService.class);
        Method request = ime.getMethod("onCreateInlineSuggestionsRequest", Bundle.class);
        Method response = ime.getMethod("onInlineSuggestionsResponse", InlineSuggestionsResponse.class);
        if (request.getDeclaringClass() != InputMethodService.class ||
                response.getDeclaringClass() != InputMethodService.class) {
            XposedBridge.log(WeTypeModule.TAG + "WeType supplies its own inline callbacks");
            return;
        }

        XC_MethodHook reset = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (ime.isInstance(param.thisObject)) {
                    Session previous = (Session) XposedHelpers.removeAdditionalInstanceField(
                            param.thisObject, SESSION);
                    if (previous != null && previous.strip != null) {
                        previous.strip.clear();
                    }
                }
            }
        };
        XposedBridge.hookMethod(ime.getMethod("onStartInput", EditorInfo.class, boolean.class), reset);
        XposedBridge.hookMethod(ime.getMethod("onFinishInputView", boolean.class), reset);
        XposedBridge.hookMethod(ime.getMethod("onFinishInput"), reset);
        XposedBridge.hookMethod(ime.getMethod("onDestroy"), reset);
        XposedBridge.hookMethod(ime.getMethod("onStartInputView", EditorInfo.class, boolean.class),
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!param.hasThrowable() && ime.isInstance(param.thisObject)) {
                            InputMethodService service = (InputMethodService) param.thisObject;
                            session(service).attach(service);
                        }
                    }
                });

        XposedBridge.hookMethod(response, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || !ime.isInstance(param.thisObject)
                        || Boolean.TRUE.equals(param.getResult())) {
                    return;
                }
                InputMethodService service = (InputMethodService) param.thisObject;
                InlineSuggestionsResponse result = (InlineSuggestionsResponse) param.args[0];
                if (service.getCurrentInputStarted()) {
                    session(service).update(result.getInlineSuggestions());
                    param.setResult(true);
                }
            }
        });

        // Register last so a partial installation cannot request an unusable response.
        XposedBridge.hookMethod(request, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || param.getResult() != null || !ime.isInstance(param.thisObject)) {
                    return;
                }
                InputMethodService service = (InputMethodService) param.thisObject;
                InlineSuggestionsRequest spec = InlineRequest.create(service, (Bundle) param.args[0]);
                if (spec != null) {
                    param.setResult(spec);
                }
            }
        });
        XposedBridge.log(WeTypeModule.TAG + "WeType keyboard hooks installed");
    }

    private static Session session(InputMethodService service) {
        Session current = (Session) XposedHelpers.getAdditionalInstanceField(service, SESSION);
        if (current == null) {
            current = new Session();
            XposedHelpers.setAdditionalInstanceField(service, SESSION, current);
        }
        return current;
    }

    // The framework can deliver suggestions before the keyboard has a window.
    private static final class Session {
        private InlineStrip strip;
        private List<InlineSuggestion> pending;

        void attach(InputMethodService service) {
            View area = service.getWindow().getWindow().findViewById(android.R.id.inputArea);
            if (!(area instanceof FrameLayout frame) || frame.getChildCount() == 0) {
                return;
            }
            if (strip == null || !strip.isAttachedTo(frame)) {
                if (strip != null) {
                    strip.clear();
                }
                strip = new InlineStrip(frame);
            }
            if (pending != null) {
                strip.show(pending);
                pending = null;
            }
        }

        void update(List<InlineSuggestion> suggestions) {
            if (strip == null) {
                pending = suggestions;
            } else {
                strip.show(suggestions);
            }
        }
    }
}
