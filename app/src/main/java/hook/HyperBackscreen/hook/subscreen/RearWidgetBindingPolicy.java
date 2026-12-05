package hook.HyperBackscreen.hook.subscreen;

import java.util.Map;

final class RearWidgetBindingPolicy {
    private RearWidgetBindingPolicy() {}

    /** 输入为专用宿主在系统中持有的实例。返回 0 表示可以分配新实例。 */
    static int existingId(String component, String saved, Map<Integer, String> owned) {
        if (saved != null) {
            int id = Integer.parseInt(saved);
            if (id <= 0 || !component.equals(owned.get(id))) {
                throw new IllegalStateException("Saved widget unavailable: " + id);
            }
            return id;
        }
        int match = 0;
        for (Map.Entry<Integer, String> entry : owned.entrySet()) {
            if (component.equals(entry.getValue())) {
                if (match != 0) throw new IllegalStateException("Multiple bindings for " + component);
                match = entry.getKey();
            }
        }
        return match;
    }
}
