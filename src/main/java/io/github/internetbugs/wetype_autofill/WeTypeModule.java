package io.github.internetbugs.wetype_autofill;

import android.service.autofill.InlinePresentation;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InputMethodInfo;

import java.lang.reflect.Field;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class WeTypeModule implements IXposedHookLoadPackage {
    static final String PACKAGE = "com.tencent.wetype";
    static final String BITWARDEN = "com.x8bit.bitwarden";
    static final String SERVICE = PACKAGE + ".plugin.hld.WxHldService";
    static final String TAG = "[WeTypeInline] ";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam app) {
        try {
            if ("android".equals(app.packageName) &&
                    ("android".equals(app.processName) || "system_server".equals(app.processName))) {
                AutofillKeepAlive.install(app.classLoader);
                enableInlineSuggestions();
                installAccountStyle(app.classLoader);
            } else if (PACKAGE.equals(app.packageName) && (PACKAGE + ":hld").equals(app.processName)) {
                KeyboardHooks.install();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            XposedBridge.log(TAG + "Hook installation failed in " + app.processName
                    + " (" + error.getClass().getSimpleName() + ")");
        }
    }

    private static void installAccountStyle(ClassLoader loader) throws ClassNotFoundException {
        Class<?> factory = Class.forName("com.android.server.autofill.ui.InlineSuggestionFactory",
                false, loader);
        // Android releases differ in the trailing parameters of this method.
        XposedBridge.hookAllMethods(factory, "mergedInlinePresentation", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || !(param.getResult() instanceof InlinePresentation original)
                        || param.args.length == 0 || !(param.args[0] instanceof InlineSuggestionsRequest request)
                        || !PACKAGE.equals(request.getHostPackageName())) {
                    return;
                }
                InlinePresentation styled = AccountPresentation.apply(request, original);
                if (styled != original) {
                    param.setResult(styled);
                }
            }
        });
    }

    private static void enableInlineSuggestions() throws NoSuchFieldException {
        // Set the flag as Android builds the IME list. The getter can be inlined by ART.
        // LSPosed runs this lookup in system_server. handleLoadPackage logs lookup failures.
        //noinspection BlockedPrivateApi
        Field enabled = InputMethodInfo.class.getDeclaredField("mInlineSuggestionsEnabled");
        enabled.setAccessible(true);
        XposedBridge.hookAllConstructors(InputMethodInfo.class, new XC_MethodHook() {
            private boolean logged;

            @Override
            protected void afterHookedMethod(MethodHookParam param) throws IllegalAccessException {
                if (param.hasThrowable()) {
                    return;
                }
                InputMethodInfo info = (InputMethodInfo) param.thisObject;
                if (PACKAGE.equals(info.getPackageName()) && SERVICE.equals(info.getServiceName())) {
                    enabled.setBoolean(info, true);
                    if (!logged) {
                        logged = true;
                        XposedBridge.log(TAG + "WeType inline suggestions enabled in system_server");
                    }
                }
            }
        });
    }
}
