package hook.HyperBackscreen.hook.system;

import static hook.HyperBackscreen.hook.util.HookReflection.findClass;
import static hook.HyperBackscreen.hook.util.HookReflection.findDeclaredMethod;

import android.util.Log;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

import hook.HyperBackscreen.bridge.PrefsBridge;
import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.common.RearCameraPolicy;
import hook.HyperBackscreen.hook.ModuleMain;

/**
 * 「背屏应用避开摄像头」：在 {@code DisplayPolicy#layoutWindowLw} 之前改写背屏应用窗口的 cutout 设置。
 *
 * <p>布局用的是 {@code WindowState.mAttrs}（system_server 里的那份），MIUI 在
 * {@code WindowLayoutStubImpl#getLayoutInDisplayCutoutMode} 里先看 {@code miuiAlwaysDisplayInCutout}，
 * 为 true 时按 ALWAYS 处理，否则取 {@code layoutInDisplayCutoutMode}。开关打开时把背屏应用窗口的这两项改成
 * NEVER / false，窗口就排在摄像头右侧，摄像头下方由系统的 cutout 黑边补上。原值按窗口记下：
 * 窗口在别的屏布局、或开关关闭后的下一次布局时改回原值。应用自己更新窗口参数时 mAttrs 会被整体覆盖，
 * 下一次在背屏布局时重新改写并记下新的原值。
 *
 * <p>回调在 WindowManager 全局锁内、每个窗口每次布局都会进来：先比 display id，只有背屏窗口才读偏好；
 * 异常只记一次日志，照常交给原方法。
 */
final class RearCameraAvoidance {
    private static final String TAG = Constants.LOG_TAG;
    private static final String LOG_LABEL = "Rear camera avoidance";

    /** 改写前的设置，按 WindowState 记；窗口销毁后随弱引用回收。只在 WM 全局锁内访问，再加一层自己的锁。 */
    private static final Map<Object, Saved> SAVED = new WeakHashMap<>();

    private static volatile boolean failureLogged;
    @Nullable
    private static volatile String lastAppliedPackage;

    private RearCameraAvoidance() {
    }

    private static final class Saved {
        final int cutoutMode;
        final boolean miuiAlwaysInCutout;

        Saved(int cutoutMode, boolean miuiAlwaysInCutout) {
            this.cutoutMode = cutoutMode;
            this.miuiAlwaysInCutout = miuiAlwaysInCutout;
        }
    }

    static void install(@NonNull ModuleMain module, @NonNull ClassLoader loader) {
        try {
            Class<?> policyClass = findClass(Constants.SYSTEM_DISPLAY_POLICY_CLASS, loader);
            Class<?> windowClass = findClass(Constants.SYSTEM_WINDOW_STATE_CLASS, loader);
            Class<?> framesClass = findClass(Constants.SYSTEM_DISPLAY_FRAMES_CLASS, loader);
            if (policyClass == null || windowClass == null || framesClass == null) {
                module.log(Log.WARN, TAG, LOG_LABEL + ": window layout classes missing");
                return;
            }
            Method layout = findDeclaredMethod(policyClass, Constants.SYSTEM_LAYOUT_WINDOW_METHOD,
                    windowClass, windowClass, framesClass);
            Method displayId = findDeclaredMethod(policyClass, Constants.SYSTEM_DISPLAY_POLICY_DISPLAY_ID_METHOD);
            Field attrs = declaredField(windowClass, Constants.SYSTEM_WINDOW_STATE_ATTRS_FIELD,
                    WindowManager.LayoutParams.class);
            if (layout == null || displayId == null || displayId.getReturnType() != int.class || attrs == null) {
                module.log(Log.WARN, TAG, LOG_LABEL + ": layout=" + (layout != null)
                        + " displayId=" + (displayId != null) + " attrs=" + (attrs != null) + ", feature disabled");
                return;
            }
            // MIUI 扩展字段，AOSP 上没有：缺失时只改 layoutInDisplayCutoutMode。
            Field miuiAlways = declaredField(WindowManager.LayoutParams.class,
                    Constants.SYSTEM_MIUI_ALWAYS_DISPLAY_IN_CUTOUT_FIELD, boolean.class);
            // 预热远程偏好：首次读取可能走 Binder，不要发生在 WM 锁内。
            PrefsBridge.shouldAvoidRearCamera(module);
            module.hookMethodIfPresent(layout,
                    Constants.SYSTEM_DISPLAY_POLICY_CLASS + "#" + Constants.SYSTEM_LAYOUT_WINDOW_METHOD,
                    chain -> {
                        try {
                            adjust(module, displayId, attrs, miuiAlways, chain.getThisObject(),
                                    chain.getArgs().isEmpty() ? null : chain.getArgs().get(0));
                        } catch (Throwable error) {
                            if (!failureLogged) {
                                failureLogged = true;
                                module.log(Log.WARN, TAG, LOG_LABEL + ": adjust failed", error);
                            }
                        }
                        return chain.proceed();
                    });
            module.log(Log.INFO, TAG, LOG_LABEL + ": installed, miuiAlwaysDisplayInCutout="
                    + (miuiAlways != null));
        } catch (Throwable error) {
            module.log(Log.WARN, TAG, LOG_LABEL + ": install failed", error);
        }
    }

    private static void adjust(@NonNull ModuleMain module, @NonNull Method displayIdMethod, @NonNull Field attrsField,
                               @Nullable Field miuiAlwaysField, @Nullable Object policy, @Nullable Object window)
            throws ReflectiveOperationException {
        if (policy == null || window == null) return;
        Object value = attrsField.get(window);
        if (!(value instanceof WindowManager.LayoutParams)) return;
        WindowManager.LayoutParams attrs = (WindowManager.LayoutParams) value;
        int displayId = (Integer) displayIdMethod.invoke(policy);
        String packageName = attrs.packageName;
        synchronized (SAVED) {
            boolean avoid = RearCameraPolicy.appliesTo(displayId, attrs.type, packageName)
                    && PrefsBridge.shouldAvoidRearCamera(module);
            if (avoid) {
                boolean miuiAlways = miuiAlwaysField != null && miuiAlwaysField.getBoolean(attrs);
                if (!RearCameraPolicy.needsOverride(attrs.layoutInDisplayCutoutMode, miuiAlways)) return;
                SAVED.put(window, new Saved(attrs.layoutInDisplayCutoutMode, miuiAlways));
                attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
                if (miuiAlwaysField != null) miuiAlwaysField.setBoolean(attrs, false);
                if (packageName != null && !packageName.equals(lastAppliedPackage)) {
                    lastAppliedPackage = packageName;
                    module.log(Log.INFO, TAG, LOG_LABEL + ": " + packageName + " kept out of camera area");
                }
                return;
            }
            Saved saved = SAVED.remove(window);
            if (saved == null) return;
            // 只改回模块写过的值；期间应用自己更新过参数（已不是 NEVER / false）就保留应用的新值。
            if (attrs.layoutInDisplayCutoutMode == WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER) {
                attrs.layoutInDisplayCutoutMode = saved.cutoutMode;
            }
            if (miuiAlwaysField != null && !miuiAlwaysField.getBoolean(attrs)) {
                miuiAlwaysField.setBoolean(attrs, saved.miuiAlwaysInCutout);
            }
        }
    }

    @Nullable
    private static Field declaredField(@NonNull Class<?> owner, @NonNull String name, @NonNull Class<?> type) {
        try {
            Field field = owner.getDeclaredField(name);
            if (field.getType() != type) return null;
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException missing) {
            return null;
        }
    }
}
