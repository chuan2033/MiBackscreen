package hook.HyperBackscreen.common;

import androidx.annotation.Nullable;

/**
 * 「背屏应用避开摄像头」的判定，纯逻辑。
 *
 * <p>背屏 976×596，系统给它声明了左侧 296 px 的 cutout（摄像头）。声明了 cutout 模式
 * {@code SHORT_EDGES} / {@code ALWAYS}、或被 MIUI 标成 {@code miuiAlwaysDisplayInCutout} 的窗口会画到摄像头下面；
 * 开关打开时，背屏上的应用窗口在布局时一律按 {@code NEVER} 处理，窗口离开背屏后改回原值。
 */
public final class RearCameraPolicy {
    /** WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER。 */
    public static final int CUTOUT_MODE_NEVER = 2;
    /** WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW / LAST_APPLICATION_WINDOW。 */
    private static final int FIRST_APPLICATION_WINDOW = 1;
    private static final int LAST_APPLICATION_WINDOW = 99;

    private RearCameraPolicy() {
    }

    /**
     * 是否是要避开摄像头的窗口：在背屏上、属于应用窗口类型，且不是背屏中心或模块自己的窗口
     * （背屏桌面与模块的控制条按摄像头位置自己排版）。
     */
    public static boolean appliesTo(int displayId, int windowType, @Nullable String packageName) {
        if (displayId != Constants.SYSTEM_SECONDARY_DISPLAY_ID) return false;
        if (windowType < FIRST_APPLICATION_WINDOW || windowType > LAST_APPLICATION_WINDOW) return false;
        return !Constants.TARGET_PACKAGE.equals(packageName) && !Constants.MODULE_PACKAGE.equals(packageName);
    }

    /** 窗口当前的设置会让它进入摄像头区域，需要改写。 */
    public static boolean needsOverride(int cutoutMode, boolean miuiAlwaysInCutout) {
        return cutoutMode != CUTOUT_MODE_NEVER || miuiAlwaysInCutout;
    }
}
