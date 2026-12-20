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
import android.util.Log;
import android.util.SparseArray;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.Hooker;
import io.github.libxposed.api.XposedInterface.Invoker;

/** Keep the selected autofill service bound while WeType is the user's default IME. */
final class AutofillKeepAlive extends ContentObserver implements ServiceConnection {
    private static final ComponentName WETYPE = new ComponentName(WeTypeModule.PACKAGE, WeTypeModule.SERVICE);
    // Updates, IME changes and connection callbacks share Android's background handler.
    private static final SparseArray<AutofillKeepAlive> USERS = new SparseArray<>();

    private final WeTypeModule module;
    private final Context context;
    private final Handler worker;
    private final int userId;
    private final ComponentName provider;
    private boolean bound;

    static void install(WeTypeModule module, ClassLoader loader) {
        try {
            Class<?> manager = Class.forName("com.android.server.autofill.AutofillManagerService", false, loader);
            Class<?> service = Class.forName("com.android.server.autofill.AutofillManagerServiceImpl", false, loader);
            Method enabled = manager.getDeclaredMethod("onServiceEnabledLocked", service, int.class);
            Method removed = manager.getDeclaredMethod("onServiceRemoved", service, int.class);
            Class<?> background = Class.forName("com.android.internal.os.BackgroundThread", false, loader);
            Handler worker = (Handler) background.getMethod("getHandler").invoke(null);
            Invoker<?, Method> getContext = module.getInvoker(findMethod(manager, "getContext"));
            Invoker<?, Method> isEnabledLocked = module.getInvoker(findMethod(service, "isEnabledLocked"));
            Invoker<?, Method> getServiceInfo = module.getInvoker(findMethod(service, "getServiceInfo"));
            Invoker<?, Method> createContextAsUser = module.getInvoker(
                    findMethod(Context.class, "createContextAsUser", UserHandle.class, int.class));
            Hooker lifecycle = chain -> {
                Object result = chain.proceed();
                Object perUser = chain.getArg(0);
                int userId = (int) chain.getArg(1);
                Context system = (Context) getContext.invoke(chain.getThisObject());
                boolean active = enabled.equals(chain.getExecutable())
                        && (boolean) isEnabledLocked.invoke(perUser);
                ServiceInfo info = active
                        ? (ServiceInfo) getServiceInfo.invoke(perUser) : null;
                // The framework owns the autofill lock here. Bind outside it, in callback order.
                worker.post(() -> update(module, worker, system, userId, info, createContextAsUser));
                return result;
            };
            module.hook(removed).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(lifecycle);
            module.hook(enabled).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(lifecycle);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            logFailure(module, error);
        }
    }

    private static Method findMethod(Class<?> type, String name, Class<?>... parameters)
            throws NoSuchMethodException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredMethod(name, parameters);
            } catch (NoSuchMethodException ignored) {
            }
        }
        throw new NoSuchMethodException(type.getName() + "#" + name);
    }

    private static void update(WeTypeModule module, Handler worker, Context system, int userId,
            ServiceInfo info, Invoker<?, Method> createContextAsUser) {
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
                Context context = (Context) createContextAsUser.invoke(system, user, 0);
                AutofillKeepAlive current = new AutofillKeepAlive(module, context, worker, userId, component);
                context.getContentResolver().registerContentObserver(
                        Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), false, current);
                USERS.put(userId, current);
                current.refresh();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            logFailure(module, error);
        }
    }

    private AutofillKeepAlive(WeTypeModule module, Context context, Handler worker, int userId,
            ComponentName provider) {
        super(worker);
        this.module = module;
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
            logFailure(module, error);
        }
    }

    private void unbind() {
        if (bound) {
            bound = false;
            try {
                context.unbindService(this);
            } catch (RuntimeException error) {
                logFailure(module, error);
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

    private static void logFailure(WeTypeModule module, Throwable error) {
        module.log(Log.INFO, WeTypeModule.TAG, "Autofill keep-alive unavailable ("
                + error.getClass().getSimpleName() + ")");
    }
}
