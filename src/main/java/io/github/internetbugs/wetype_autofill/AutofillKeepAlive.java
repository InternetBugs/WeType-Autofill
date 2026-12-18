package io.github.internetbugs.wetype_autofill;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.IBinder;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.service.autofill.AutofillService;
import android.util.SparseArray;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Keep the selected autofill service bound while WeType is the user's default IME. */
final class AutofillKeepAlive extends ContentObserver implements ServiceConnection {
    private static final ComponentName WETYPE = new ComponentName(WeTypeModule.PACKAGE, WeTypeModule.SERVICE);
    // Updates, IME changes and connection callbacks share Android's background handler.
    private static final SparseArray<AutofillKeepAlive> USERS = new SparseArray<>();

    private final Context context;
    private final Handler worker;
    private final int userId;
    private final ComponentName provider;
    private boolean bound;

    static void install(ClassLoader loader) {
        try {
            Class<?> manager = Class.forName("com.android.server.autofill.AutofillManagerService", false, loader);
            Class<?> service = Class.forName("com.android.server.autofill.AutofillManagerServiceImpl", false, loader);
            Method enabled = manager.getDeclaredMethod("onServiceEnabledLocked", service, int.class);
            Method removed = manager.getDeclaredMethod("onServiceRemoved", service, int.class);
            Class<?> background = Class.forName("com.android.internal.os.BackgroundThread", false, loader);
            Handler worker = (Handler) background.getMethod("getHandler").invoke(null);
            XC_MethodHook lifecycle = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable()) {
                        return;
                    }
                    Object perUser = param.args[0];
                    int userId = (int) param.args[1];
                    Context system = (Context) XposedHelpers.callMethod(param.thisObject, "getContext");
                    boolean active = enabled.equals(param.method)
                            && (boolean) XposedHelpers.callMethod(perUser, "isEnabledLocked");
                    ServiceInfo info = active
                            ? (ServiceInfo) XposedHelpers.callMethod(perUser, "getServiceInfo") : null;
                    // The framework owns the autofill lock here. Bind outside it, in callback order.
                    worker.post(() -> update(system, worker, userId, info));
                }
            };
            XposedBridge.hookMethod(removed, lifecycle);
            XposedBridge.hookMethod(enabled, lifecycle);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            logFailure(error);
        }
    }

    private static void update(Context system, Handler worker, int userId, ServiceInfo info) {
        try {
            AutofillKeepAlive previous = USERS.get(userId);
            ComponentName component = info == null ? null : new ComponentName(info.packageName, info.name);
            if (previous != null) {
                if (previous.provider.equals(component)) {
                    previous.refresh();
                    return;
                }
                USERS.remove(userId);
                previous.unbind();
                previous.context.getContentResolver().unregisterContentObserver(previous);
            }
            if (info != null) {
                UserHandle user = UserHandle.getUserHandleForUid(info.applicationInfo.uid);
                Context context = (Context) XposedHelpers.callMethod(system, "createContextAsUser", user, 0);
                AutofillKeepAlive current = new AutofillKeepAlive(context, worker, userId, component);
                context.getContentResolver().registerContentObserver(
                        Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), false, current);
                USERS.put(userId, current);
                current.refresh();
            }
        } catch (RuntimeException | LinkageError | XposedHelpers.InvocationTargetError error) {
            logFailure(error);
        }
    }

    private AutofillKeepAlive(Context context, Handler worker, int userId, ComponentName provider) {
        super(worker);
        this.context = context;
        this.worker = worker;
        this.userId = userId;
        this.provider = provider;
    }

    @Override
    public void onChange(boolean selfChange) {
        refresh();
    }

    private void refresh() {
        if (USERS.get(userId) != this) {
            return;
        }
        try {
            String ime = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.DEFAULT_INPUT_METHOD);
            if (ime == null || !WETYPE.equals(ComponentName.unflattenFromString(ime))
                    || !context.getSystemService(UserManager.class).isUserUnlocked()) {
                unbind();
                return;
            }
            if (bound) {
                return;
            }
            ServiceInfo info = context.getPackageManager().getServiceInfo(provider, 0);
            if (!Manifest.permission.BIND_AUTOFILL_SERVICE.equals(info.permission)
                    || (info.applicationInfo.flags & ApplicationInfo.FLAG_STOPPED) != 0) {
                return;
            }
            Intent intent = new Intent(AutofillService.SERVICE_INTERFACE).setComponent(provider);
            int flags = Context.BIND_AUTO_CREATE | Context.BIND_NOT_FOREGROUND | Context.BIND_NOT_PERCEPTIBLE;
            try {
                bound = context.bindService(intent, flags, worker::post, this);
            } finally {
                // Context can register our dispatcher even when the bind fails.
                if (!bound) {
                    context.unbindService(this);
                }
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException | LinkageError error) {
            unbind();
            logFailure(error);
        }
    }

    private void unbind() {
        if (bound) {
            bound = false;
            try {
                context.unbindService(this);
            } catch (RuntimeException error) {
                logFailure(error);
            }
        }
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        // Only the framework's own connection should send fill requests.
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        // Android reconnects a live binding after ordinary process death.
    }

    @Override
    public void onBindingDied(ComponentName name) {
        unbind();
        refresh();
    }

    @Override
    public void onNullBinding(ComponentName name) {
        unbind();
    }

    private static void logFailure(Throwable error) {
        XposedBridge.log(WeTypeModule.TAG + "Autofill keep-alive unavailable ("
                + error.getClass().getSimpleName() + ")");
    }
}
