package hook.HyperBackscreen.hook.subscreen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.Map;
import org.junit.Test;

public class RearWidgetBindingPolicyTest {
    private static final String AITO = "app.huawei.auto/app.huawei.auto.vehicle.appwidget.VehAppWidget22";

    @Test public void restoresSavedInstanceAfterProcessRestart() {
        assertEquals(1002, RearWidgetBindingPolicy.existingId(AITO, "1002", Map.of(1002, AITO)));
    }

    @Test public void preservesRecordWhenOwnershipOrProviderIsUnavailable() {
        assertThrows(IllegalStateException.class,
                () -> RearWidgetBindingPolicy.existingId(AITO, "1002", Map.of()));
        assertThrows(IllegalStateException.class,
                () -> RearWidgetBindingPolicy.existingId(AITO, "1002", Map.of(1002, "other/.Widget")));
    }

    @Test public void recoversSystemBindingAfterInterruptedSave() {
        assertEquals(1002, RearWidgetBindingPolicy.existingId(AITO, null, Map.of(1002, AITO)));
        assertThrows(IllegalStateException.class,
                () -> RearWidgetBindingPolicy.existingId(AITO, null, Map.of(1002, AITO, 1003, AITO)));
    }

    @Test public void allocatesForNewComponent() {
        assertEquals(0, RearWidgetBindingPolicy.existingId(AITO, null, Map.of(123, "other/.Widget")));
    }
}
