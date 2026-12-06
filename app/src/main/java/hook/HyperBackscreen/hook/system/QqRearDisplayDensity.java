package hook.HyperBackscreen.hook.system;

import android.content.res.Configuration;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.hook.ModuleMain;

/** QQ 在应用配置密度变化时会主动结束进程。背屏 Activity 沿用主屏密度。 */
final class QqRearDisplayDensity {
    private QqRearDisplayDensity() {}

    static void install(ModuleMain module, ClassLoader loader) {
        try {
            Class<?> activity = loader.loadClass("com.android.server.wm.ActivityRecord");
            Field packageName = activity.getDeclaredField("packageName");
            Field root = activity.getDeclaredField("mRootWindowContainer");
            Method displayId = activity.getDeclaredMethod("getDisplayId");
            Method mainDisplay = root.getType().getDeclaredMethod("getDefaultDisplay");
            Class<?> container = loader.loadClass("com.android.server.wm.ConfigurationContainer");
            Method fullConfig = container.getDeclaredMethod("getConfiguration");
            Method override = container.getDeclaredMethod("getResolvedOverrideConfiguration");
            Method resolve = activity.getDeclaredMethod("resolveOverrideConfiguration", Configuration.class);
            packageName.setAccessible(true);
            root.setAccessible(true);
            displayId.setAccessible(true);
            mainDisplay.setAccessible(true);
            fullConfig.setAccessible(true);
            override.setAccessible(true);
            module.hookMethodIfPresent(resolve, "QQ rear display density", chain -> {
                Object result = chain.proceed();
                Object record = chain.getThisObject();
                try {
                    if (!"com.tencent.mobileqq".equals(packageName.get(record))
                            || !Integer.valueOf(Constants.SYSTEM_SECONDARY_DISPLAY_ID).equals(displayId.invoke(record))) {
                        return result;
                    }
                    Object display = mainDisplay.invoke(root.get(record));
                    if (display == null) return result;
                    Configuration primary = (Configuration) fullConfig.invoke(display);
                    Configuration parent = (Configuration) chain.getArgs().get(0);
                    Configuration local = (Configuration) override.invoke(record);
                    // Android 在方法返回后把当前 Activity 的覆盖值合入配置，再通知应用进程。
                    int source = local.densityDpi > 0 ? local.densityDpi : parent.densityDpi;
                    int target = primary.densityDpi;
                    if (target > 0 && source > 0 && source != target) {
                        local.screenWidthDp = scaleDp(local.screenWidthDp, parent.screenWidthDp, source, target);
                        local.screenHeightDp = scaleDp(local.screenHeightDp, parent.screenHeightDp, source, target);
                        local.smallestScreenWidthDp = scaleDp(local.smallestScreenWidthDp, parent.smallestScreenWidthDp, source, target);
                        local.densityDpi = target;
                    }
                } catch (Throwable error) {
                    module.log(Log.WARN, Constants.LOG_TAG, "Cannot resolve QQ rear display density", error);
                }
                return result;
            });
        } catch (ClassNotFoundException unavailable) {
            // system_server 初始 ClassLoader 可能尚未加载窗口管理服务。
        } catch (Throwable error) {
            module.log(Log.WARN, Constants.LOG_TAG, "QQ rear display density hook unavailable", error);
        }
    }

    static int scaleDp(int override, int inherited, int sourceDensity, int targetDensity) {
        int dp = override > 0 ? override : inherited;
        return dp > 0 ? Math.max(1, Math.round(dp * ((float) sourceDensity / targetDensity))) : 0;
    }
}
