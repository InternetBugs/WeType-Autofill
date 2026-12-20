package io.github.internetbugs.wetype_autofill;

import android.inputmethodservice.InputMethodService;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InlineSuggestion;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InlineSuggestionsResponse;
import android.widget.FrameLayout;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.Hooker;

final class KeyboardHooks {
    private static final Map<InputMethodService, Session> SESSIONS = new WeakHashMap<>();

    private KeyboardHooks() {}

    static void install(WeTypeModule module) throws NoSuchMethodException {
        // WeType can replace its class loader with Tinker after package load.
        // Bind to the service Android actually creates, once per keyboard process.
        final boolean[] registered = {false};
        module.hook(InputMethodService.class.getMethod("onCreate"))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    InputMethodService service = (InputMethodService) chain.getThisObject();
                    if (!registered[0] && WeTypeModule.SERVICE.equals(service.getClass().getName())) {
                        registered[0] = true;
                        try {
                            registerCallbacks(module, service.getClass());
                        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                            module.log(Log.INFO, WeTypeModule.TAG, "Keyboard hook installation failed ("
                                    + error.getClass().getSimpleName() + ")");
                        }
                    }
                    return chain.proceed();
                });
    }

    private static void registerCallbacks(WeTypeModule module, Class<? extends InputMethodService> ime)
            throws NoSuchMethodException {
        Method request = ime.getMethod("onCreateInlineSuggestionsRequest", Bundle.class);
        Method response = ime.getMethod("onInlineSuggestionsResponse", InlineSuggestionsResponse.class);
        if (request.getDeclaringClass() != InputMethodService.class ||
                response.getDeclaringClass() != InputMethodService.class) {
            module.log(Log.INFO, WeTypeModule.TAG, "WeType supplies its own inline callbacks");
            return;
        }

        Hooker reset = chain -> {
            Object target = chain.getThisObject();
            if (ime.isInstance(target)) {
                Session previous = SESSIONS.remove(target);
                if (previous != null && previous.strip != null) {
                    previous.strip.clear();
                }
            }
            return chain.proceed();
        };
        module.hook(ime.getMethod("onStartInput", EditorInfo.class, boolean.class))
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(reset);
        module.hook(ime.getMethod("onFinishInputView", boolean.class))
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(reset);
        module.hook(ime.getMethod("onFinishInput"))
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(reset);
        module.hook(ime.getMethod("onDestroy"))
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(reset);
        module.hook(ime.getMethod("onStartInputView", EditorInfo.class, boolean.class))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    Object target = chain.getThisObject();
                    if (ime.isInstance(target)) {
                        InputMethodService service = (InputMethodService) target;
                        session(service).attach(service);
                    }
                    return result;
                });

        module.hook(response)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    Object target = chain.getThisObject();
                    if (!ime.isInstance(target) || Boolean.TRUE.equals(result)) {
                        return result;
                    }
                    InputMethodService service = (InputMethodService) target;
                    InlineSuggestionsResponse suggestions = (InlineSuggestionsResponse) chain.getArg(0);
                    if (service.getCurrentInputStarted()) {
                        session(service).update(suggestions.getInlineSuggestions());
                        return true;
                    }
                    return result;
                });

        // Register last so a partial installation cannot request an unusable response.
        module.hook(request)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    Object target = chain.getThisObject();
                    if (result != null || !ime.isInstance(target)) {
                        return result;
                    }
                    InputMethodService service = (InputMethodService) target;
                    InlineSuggestionsRequest spec = InlineRequest.create(service, (Bundle) chain.getArg(0));
                    return spec != null ? spec : result;
                });
        module.log(Log.INFO, WeTypeModule.TAG, "WeType keyboard hooks installed");
    }

    private static Session session(InputMethodService service) {
        Session current = SESSIONS.get(service);
        if (current == null) {
            current = new Session();
            SESSIONS.put(service, current);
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
