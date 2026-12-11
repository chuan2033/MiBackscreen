package hook.HyperBackscreen.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RearCameraPolicyTest {
    private static final int REAR = Constants.SYSTEM_SECONDARY_DISPLAY_ID;
    private static final int MAIN = Constants.SYSTEM_MAIN_DISPLAY_ID;
    /** TYPE_BASE_APPLICATION / TYPE_APPLICATION_STARTING / TYPE_APPLICATION_PANEL / TYPE_STATUS_BAR。 */
    private static final int BASE_APPLICATION = 1;
    private static final int STARTING = 3;
    private static final int PANEL = 1000;
    private static final int STATUS_BAR = 2000;

    @Test
    public void appliesOnlyToAppWindowsOnRear() {
        assertTrue(RearCameraPolicy.appliesTo(REAR, BASE_APPLICATION, "com.example.video"));
        assertTrue(RearCameraPolicy.appliesTo(REAR, STARTING, "com.example.video"));
        assertFalse("主屏窗口不动", RearCameraPolicy.appliesTo(MAIN, BASE_APPLICATION, "com.example.video"));
        assertFalse("子窗口跟随父窗口", RearCameraPolicy.appliesTo(REAR, PANEL, "com.example.video"));
        assertFalse("系统窗口不动", RearCameraPolicy.appliesTo(REAR, STATUS_BAR, "com.android.systemui"));
    }

    @Test
    public void rearLauncherAndModuleKeepTheirLayout() {
        assertFalse(RearCameraPolicy.appliesTo(REAR, BASE_APPLICATION, Constants.TARGET_PACKAGE));
        assertFalse(RearCameraPolicy.appliesTo(REAR, BASE_APPLICATION, Constants.MODULE_PACKAGE));
    }

    @Test
    public void overrideNeededUnlessAlreadyNever() {
        // DEFAULT 0 / SHORT_EDGES 1 / NEVER 2 / ALWAYS 3
        assertTrue(RearCameraPolicy.needsOverride(0, false));
        assertTrue(RearCameraPolicy.needsOverride(1, false));
        assertTrue(RearCameraPolicy.needsOverride(3, false));
        assertFalse(RearCameraPolicy.needsOverride(RearCameraPolicy.CUTOUT_MODE_NEVER, false));
        assertTrue("MIUI 强制进入 cutout 时也要改", RearCameraPolicy.needsOverride(RearCameraPolicy.CUTOUT_MODE_NEVER, true));
    }

    @Test
    public void neverModeMatchesSystemConstant() {
        assertEquals(android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER,
                RearCameraPolicy.CUTOUT_MODE_NEVER);
    }
}
