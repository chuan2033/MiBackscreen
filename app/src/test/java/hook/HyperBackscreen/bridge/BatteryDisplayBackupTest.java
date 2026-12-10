package hook.HyperBackscreen.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import hook.HyperBackscreen.common.Constants;

public class BatteryDisplayBackupTest {
    private static final String[] COLOR_KEYS = {
            Constants.KEY_BATTERY_COLOR_IDLE,
            Constants.KEY_BATTERY_COLOR_CHARGING,
            Constants.KEY_BATTERY_COLOR_LOW,
            Constants.KEY_BATTERY_PERCENT_COLOR_IDLE,
            Constants.KEY_BATTERY_PERCENT_COLOR_CHARGING,
            Constants.KEY_BATTERY_PERCENT_COLOR_LOW,
    };

    @Test
    public void ringAndPercentColorsAcceptHexAndEmpty() {
        for (String key : COLOR_KEYS) {
            assertEquals(key, "", PrefsBridge.normalizeBackupString(key, "  "));
            assertEquals(key, "#FFFFFFFF", PrefsBridge.normalizeBackupString(key, " #FFFFFFFF "));
            assertEquals(key, "#1dcd3a", PrefsBridge.normalizeBackupString(key, "#1dcd3a"));
        }
    }

    @Test
    public void ringAndPercentColorsRejectGarbage() {
        for (String key : COLOR_KEYS) {
            assertNull(key, PrefsBridge.normalizeBackupString(key, "white"));
            assertNull(key, PrefsBridge.normalizeBackupString(key, "#12345"));
        }
    }

    @Test
    public void percentShadowBackupAcceptsOnlyZeroOrOne() {
        assertEquals("1", PrefsBridge.normalizeBackupString(Constants.KEY_BATTERY_PERCENT_SHADOW, " 1 "));
        assertEquals("0", PrefsBridge.normalizeBackupString(Constants.KEY_BATTERY_PERCENT_SHADOW, "0"));
        assertNull(PrefsBridge.normalizeBackupString(Constants.KEY_BATTERY_PERCENT_SHADOW, "true"));
    }

    @Test
    public void musicColorBackupAcceptsOnlyZeroOrOne() {
        assertEquals("1", PrefsBridge.normalizeBackupString(Constants.KEY_BATTERY_MUSIC_COLOR, "1"));
        assertEquals("0", PrefsBridge.normalizeBackupString(Constants.KEY_BATTERY_MUSIC_COLOR, " 0 "));
        assertNull(PrefsBridge.normalizeBackupString(Constants.KEY_BATTERY_MUSIC_COLOR, "on"));
    }
}
