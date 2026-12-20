package io.github.internetbugs.wetype_autofill;

import android.service.autofill.InlinePresentation;
import android.util.Log;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InputMethodInfo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam;

public final class WeTypeModule extends XposedModule {
    static final String PACKAGE = "com.tencent.wetype";
    static final String BITWARDEN = "com.x8bit.bitwarden";
    static final String SERVICE = PACKAGE + ".plugin.hld.WxHldService";
    static final String TAG = "WeTypeInline";

    private String processName = "";

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        try {
            AutofillKeepAlive.install(this, param.getClassLoader());
            enableInlineSuggestions();
            installAccountStyle(param.getClassLoader());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            logFailure(error);
        }
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        if (!PACKAGE.equals(param.getPackageName()) || !(PACKAGE + ":hld").equals(processName)) {
            return;
        }
        try {
            KeyboardHooks.install(this);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            logFailure(error);
        }
    }

    private void logFailure(Throwable error) {
        log(Log.INFO, TAG, "Hook installation failed in " + processName
                + " (" + error.getClass().getSimpleName() + ")");
    }

    private void installAccountStyle(ClassLoader loader) throws ClassNotFoundException {
        Class<?> factory = Class.forName("com.android.server.autofill.ui.InlineSuggestionFactory",
                false, loader);
        // Android releases differ in the trailing parameters of this method.
        for (Method method : factory.getDeclaredMethods()) {
            if (!"mergedInlinePresentation".equals(method.getName())) {
                continue;
            }
            hook(method).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object original = chain.proceed();
                List<Object> args = chain.getArgs();
                if (!(original instanceof InlinePresentation presentation)
                        || args.isEmpty() || !(args.get(0) instanceof InlineSuggestionsRequest request)
                        || !PACKAGE.equals(request.getHostPackageName())) {
                    return original;
                }
                InlinePresentation styled = AccountPresentation.apply(request, presentation);
                return styled != original ? styled : original;
            });
        }
    }

    private void enableInlineSuggestions() throws NoSuchFieldException {
        // Set the flag as Android builds the IME list. The getter can be inlined by ART.
        // LSPosed runs this lookup in system_server. onSystemServerStarting logs lookup failures.
        //noinspection BlockedPrivateApi
        Field enabled = InputMethodInfo.class.getDeclaredField("mInlineSuggestionsEnabled");
        enabled.setAccessible(true);
        AtomicBoolean logged = new AtomicBoolean();
        for (Constructor<?> constructor : InputMethodInfo.class.getDeclaredConstructors()) {
            hook(constructor).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                InputMethodInfo info = (InputMethodInfo) chain.getThisObject();
                if (PACKAGE.equals(info.getPackageName()) && SERVICE.equals(info.getServiceName())) {
                    enabled.setBoolean(info, true);
                    if (logged.compareAndSet(false, true)) {
                        log(Log.INFO, TAG, "WeType inline suggestions enabled in system_server");
                    }
                }
                return result;
            });
        }
    }
}
