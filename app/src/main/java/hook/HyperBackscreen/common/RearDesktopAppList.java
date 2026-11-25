package hook.HyperBackscreen.common;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/** 背屏桌面的置顶应用与最近启动应用，按组件名逐行保存。 */
public final class RearDesktopAppList {
    public static final int MAX_FAVORITES = 8;
    public static final int MAX_RECENTS = 6;

    private RearDesktopAppList() {
    }

    @NonNull
    public static List<String> parse(@Nullable String raw, int limit) {
        LinkedHashSet<String> entries = new LinkedHashSet<>();
        if (raw == null || raw.isBlank() || limit <= 0) return new ArrayList<>();
        for (String line : raw.split("\\R")) {
            String component = line.trim();
            if (isAllowed(component)) entries.add(component);
            if (entries.size() >= limit) break;
        }
        return new ArrayList<>(entries);
    }

    @NonNull
    public static String encode(@Nullable Collection<String> components, int limit) {
        if (components == null || limit <= 0) return "";
        LinkedHashSet<String> entries = new LinkedHashSet<>();
        for (String component : components) {
            if (isAllowed(component)) entries.add(component.trim());
            if (entries.size() >= limit) break;
        }
        return String.join("\n", entries);
    }

    public static boolean isAllowed(@Nullable String component) {
        if (!RearWidgetList.isValid(component)) return false;
        String packageName = component.substring(0, component.indexOf('/'));
        return !RearCastPolicy.isExcludedPackage(packageName);
    }

    @NonNull
    public static String toggleFavorite(@Nullable String raw, @NonNull String component) {
        List<String> favorites = parse(raw, MAX_FAVORITES);
        if (!isAllowed(component)) return encode(favorites, MAX_FAVORITES);
        if (favorites.remove(component)) return encode(favorites, MAX_FAVORITES);
        if (favorites.size() >= MAX_FAVORITES) return encode(favorites, MAX_FAVORITES);
        favorites.add(0, component);
        return encode(favorites, MAX_FAVORITES);
    }

    @NonNull
    public static String recordRecent(@Nullable String raw, @NonNull String component) {
        List<String> recent = parse(raw, MAX_RECENTS);
        if (!isAllowed(component)) return encode(recent, MAX_RECENTS);
        recent.remove(component);
        recent.add(0, component);
        return encode(recent, MAX_RECENTS);
    }
}
