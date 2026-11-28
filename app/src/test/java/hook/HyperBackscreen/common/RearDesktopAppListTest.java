package hook.HyperBackscreen.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class RearDesktopAppListTest {
    @Test
    public void favoritesKeepPinnedOrderAndCapacity() {
        String value = "";
        for (int index = 1; index <= RearDesktopAppList.MAX_FAVORITES; index++) {
            value = RearDesktopAppList.toggleFavorite(value, "com.example.app" + index + "/.Main");
        }
        assertEquals("com.example.app8/.Main", RearDesktopAppList.parse(value, 8).get(0));
        assertEquals(value, RearDesktopAppList.toggleFavorite(value, "com.example.app9/.Main"));
        value = RearDesktopAppList.toggleFavorite(value, "com.example.app8/.Main");
        assertEquals(7, RearDesktopAppList.parse(value, 8).size());
    }

    @Test
    public void recentLaunchesMoveExistingComponentToFront() {
        String value = RearDesktopAppList.recordRecent("", "com.example.first/.Main");
        value = RearDesktopAppList.recordRecent(value, "com.example.second/.Main");
        value = RearDesktopAppList.recordRecent(value, "com.example.first/.Main");
        assertEquals(List.of("com.example.first/.Main", "com.example.second/.Main"),
                RearDesktopAppList.parse(value, RearDesktopAppList.MAX_RECENTS));
        for (int index = 0; index < 9; index++) {
            value = RearDesktopAppList.recordRecent(value, "com.example.recent" + index + "/.Main");
        }
        assertEquals(RearDesktopAppList.MAX_RECENTS,
                RearDesktopAppList.parse(value, RearDesktopAppList.MAX_RECENTS).size());
        assertEquals("com.example.recent8/.Main",
                RearDesktopAppList.parse(value, RearDesktopAppList.MAX_RECENTS).get(0));
    }

    @Test
    public void rejectsExcludedAndMalformedComponents() {
        assertFalse(RearDesktopAppList.isAllowed("com.miui.home/.Home"));
        assertFalse(RearDesktopAppList.isAllowed("invalid"));
        assertTrue(RearDesktopAppList.isAllowed("com.example.app/.Main"));
        assertEquals("com.example.app/.Main", RearDesktopAppList.encode(
                List.of("invalid", "com.miui.home/.Home", "com.example.app/.Main"), 8));
    }
}
