package hook.HyperBackscreen.hook;

import android.app.Application;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Parcel;
import android.util.Log;
import android.widget.RemoteViews;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.common.BackgroundTasks;
import hook.HyperBackscreen.bridge.PrefsBridge;
import hook.HyperBackscreen.hook.appindex.PanelAppCard;
import hook.HyperBackscreen.hook.target.SubScreenMembers;
import hook.HyperBackscreen.hook.target.SubScreenTargets;
import hook.HyperBackscreen.hook.target.TargetResolver;
import hook.HyperBackscreen.panel.SwipePanelHost;
import io.github.libxposed.api.XposedModule;

/** Debug builds only. Shell/root DUMP permission required; fixtures use reserved notification IDs. */
@android.annotation.SuppressLint({"DiscouragedApi", "NotificationPermission", "PrivateApi"})
public final class DebugHostProbe {
    private static boolean registered;
    private static WeakReference<Activity> activity = new WeakReference<>(null);
    private static final int TEST_ID = 960927;
    private static final String TEST_TAG = "Farside.DebugProbe";

    public static synchronized void register(Context context, XposedModule module, ClassLoader loader) {
        if (registered) return;
        Application app = (Application) context.getApplicationContext();
        if (!app.getPackageName().equals(Application.getProcessName())) return;
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            public void onActivityCreated(Activity a, Bundle state) { activity = new WeakReference<>(a); }
            public void onActivityResumed(Activity a) { activity = new WeakReference<>(a); }
            public void onActivityDestroyed(Activity a) { if (activity.get() == a) activity.clear(); }
            public void onActivityStarted(Activity a) {}
            public void onActivityPaused(Activity a) {}
            public void onActivityStopped(Activity a) {}
            public void onActivitySaveInstanceState(Activity a, Bundle state) {}
        });
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent intent) {
                String command = intent.getStringExtra("command");
                try {
                    if ("face-status".equals(command)
                            && Constants.THEME_STORE_PACKAGE.equals(ctx.getPackageName())) {
                        BackgroundTasks.execute(() -> {
                            try {
                                Class<?> helper = Class.forName(
                                        "com.rearScreen.helper.RearScreenBiometricHelper", false, loader);
                                Method countMethod = hook.HyperBackscreen.hook.target.TargetMembers
                                        .uniqueMethod(helper, int.class, Context.class);
                                if (countMethod == null) throw new NoSuchMethodException("static (Context)int");
                                countMethod.setAccessible(true);
                                Object count = countMethod.invoke(null, ctx);
                                Log.i(Constants.LOG_TAG, "PROBE theme face count=" + count
                                        + " manageBiometric=" + ctx.checkSelfPermission(
                                        "android.permission.MANAGE_BIOMETRIC"));
                            } catch (Exception error) {
                                Log.e(Constants.LOG_TAG, "PROBE face-status failed", error);
                            }
                        });
                    } else if ("cards".equals(command)) cards(loader);
                    else if ("prefs".equals(command)) BackgroundTasks.execute(() -> preferences(ctx));
                    else if ("battery-ring".equals(command)) {
                        boolean shown = hook.HyperBackscreen.batteryring.BatteryRingHost.previewForDebug(
                                intent.getIntExtra("percent", -1), intent.getBooleanExtra("charging", false));
                        Log.i(Constants.LOG_TAG, "PROBE battery ring available=" + shown);
                    }
                    else if ("panel".equals(command)) {
                        Activity host = activity.get();
                        if (host == null) throw new IllegalStateException("No host activity");
                        SwipePanelHost.show(host, null);
                        Log.i(Constants.LOG_TAG, "PROBE panel shown");
                    } else if ("rear-launch".equals(command)) {
                        Activity host = activity.get();
                        if (host == null) throw new IllegalStateException("No host activity");
                        android.content.ComponentName component = android.content.ComponentName
                                .unflattenFromString(String.valueOf(intent.getStringExtra("component")));
                        if (component == null) throw new IllegalArgumentException("component missing");
                        hook.HyperBackscreen.panel.RearDesktopPanel.INSTANCE.launch(host, component, message -> {
                            Log.i(Constants.LOG_TAG, "PROBE rear launch done message=" + message);
                            return kotlin.Unit.INSTANCE;
                        });
                    } else if ("rear-control".equals(command)) {
                        hook.HyperBackscreen.panel.RearDesktopPanel.INSTANCE.control(ctx,
                                intent.getStringExtra("op"), intent.getIntExtra("session", 0));
                        Log.i(Constants.LOG_TAG, "PROBE rear control sent");
                    } else throw new IllegalArgumentException("Unknown probe command");
                } catch (Throwable error) { Log.e(Constants.LOG_TAG, "PROBE FAIL " + command, error); }
            }
        }, new IntentFilter(Constants.MODULE_PACKAGE + ".DEBUG_PROBE"),
                "android.permission.DUMP", null, Context.RECEIVER_EXPORTED);
        registered = true;
        Log.i(Constants.LOG_TAG, "PROBE registered: " + app.getPackageName());
    }

    private static void preferences(Context context) {
        boolean original = PrefsBridge.readDisableLongPressForRemote();
        boolean passed = true;
        try {
            for (boolean value : new boolean[]{!original, original}) {
                if (!PrefsBridge.requestDisableLongPressWrite(context, value)) {
                    passed = false; break;
                }
                long deadline = android.os.SystemClock.uptimeMillis() + 2000;
                while (PrefsBridge.readDisableLongPressForRemote() != value
                        && android.os.SystemClock.uptimeMillis() < deadline) android.os.SystemClock.sleep(20);
                if (PrefsBridge.readDisableLongPressForRemote() != value) passed = false;
            }
        } finally {
            boolean restored = PrefsBridge.requestDisableLongPressWrite(context, original);
            Log.i(Constants.LOG_TAG, "PROBE prefs roundTrip=" + passed + " restoreAccepted=" + restored);
        }
    }

    private static void cards(ClassLoader loader) throws Exception {
        Class<?> manager = TargetResolver.resolveClass(loader, SubScreenTargets.APP_LIST_MANAGER);
        Class<?> entry = TargetResolver.resolveClass(loader, SubScreenTargets.LAUNCHER_ENTRY);
        if (manager == null || entry == null) throw new IllegalStateException("Missing launcher classes");
        SubScreenMembers.AppList members = SubScreenMembers.appList(manager, entry);
        if (members == null) throw new IllegalStateException("Missing launcher members");
        Object instance = members.getInstance().get(null);
        if (instance == null) throw new IllegalStateException("Missing launcher singleton");
        List<?> source = (List<?>) members.getGetter().invoke(instance);
        long before = source.stream().filter(x -> PanelAppCard.isModuleEntry(loader, x)).count();
        if (before > 1) throw new IllegalStateException("Duplicate module entry in getter");
        members.getDispatch().invoke(instance, (Consumer<Object>) value -> {
            List<?> list = (List<?>) value;
            long count = list.stream().filter(x -> PanelAppCard.isModuleEntry(loader, x)).count();
            if (count > 1) { Log.e(Constants.LOG_TAG, "PROBE FAIL dispatch module count=" + count); return; }
            Log.i(Constants.LOG_TAG, "PROBE cards source=" + source.size() + " dispatch="
                    + list.size() + " module=" + count);
        });
    }

    private static int size(Notification notification) {
        Parcel p = Parcel.obtain();
        try { notification.writeToParcel(p, 0); return p.dataSize(); }
        finally { p.recycle(); }
    }
}
