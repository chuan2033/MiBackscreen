package hook.HyperBackscreen.hook.system;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class QqRearDisplayDensityTest {
    @Test public void convertsInheritedRearDimensionsToMainDisplayDensity() {
        assertEquals(325, QqRearDisplayDensity.scaleDp(0, 347, 450, 480));
        assertEquals(199, QqRearDisplayDensity.scaleDp(0, 212, 450, 480));
    }

    @Test public void usesActivityDimensionsWhenPresent() {
        assertEquals(180, QqRearDisplayDensity.scaleDp(192, 212, 450, 480));
        assertEquals(0, QqRearDisplayDensity.scaleDp(0, 0, 450, 480));
    }
}
