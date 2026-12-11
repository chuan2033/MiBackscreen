package hook.HyperBackscreen.hook.subscreen;

import static hook.HyperBackscreen.hook.util.HookReflection.MAX_THEME_INDEX_BYTES;
import static hook.HyperBackscreen.hook.util.HookReflection.callMethodCompatible;
import static hook.HyperBackscreen.hook.util.HookReflection.callMethodQuietly;
import static hook.HyperBackscreen.hook.util.HookReflection.defaultReturnFor;
import static hook.HyperBackscreen.hook.util.HookReflection.findClass;
import static hook.HyperBackscreen.hook.util.HookReflection.findDeclaredMethod;
import static hook.HyperBackscreen.hook.util.HookReflection.getFieldValue;
import static hook.HyperBackscreen.hook.util.HookReflection.getStaticFieldValueByType;
import static hook.HyperBackscreen.hook.util.HookReflection.isEmpty;
import static hook.HyperBackscreen.hook.util.HookReflection.readUtf8;
import static hook.HyperBackscreen.hook.util.HookReflection.setFieldValue;
import static hook.HyperBackscreen.hook.util.HookReflection.voidOnly;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

import org.json.JSONArray;
import org.json.JSONObject;

import hook.HyperBackscreen.bridge.PrefsBridge;
import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.common.NativeRearFeatures;
import hook.HyperBackscreen.panel.RearDesktopPanel;
import hook.HyperBackscreen.panel.SwipePanelHost;
import hook.HyperBackscreen.batteryring.BatteryRingHost;
import hook.HyperBackscreen.hook.target.LauncherEntryFields;
import hook.HyperBackscreen.hook.target.MainPanelMembers;
import hook.HyperBackscreen.hook.target.MusicWhitelistShape;
import hook.HyperBackscreen.hook.target.SubScreenMembers;
import hook.HyperBackscreen.hook.target.SubScreenTargets;
import hook.HyperBackscreen.hook.target.TargetMembers;
import hook.HyperBackscreen.hook.target.TargetResolver;
import hook.HyperBackscreen.hook.ModuleMain;
import hook.HyperBackscreen.hook.appindex.PanelAppCard;
import hook.HyperBackscreen.hook.appindex.SubscreenAppIndex;
import hook.HyperBackscreen.lyric.RearLyricHost;

/**
 * 背屏中心（{@code com.xiaomi.subscreencenter}）进程里的 Hook：长按编辑拦截、应用卡功能开关与
 * Secure 设置、应用卡数量上限、应用卡列表缓存刷新与监听器通知、模块卡片点击与快捷面板手势分发、
 * 背屏壁纸选择同步到 Secure 设置、定时自动换壁纸。
 *
 * <p>appInfo.json 的读改写交给 {@link SubscreenAppIndex}。
 */
public final class SubScreenCenterHooks {
    private final ModuleMain module;
    private final SubscreenAppIndex appIndex;

    private static final long REAR_SELECTION_PENDING_TIMEOUT_MS = 15_000L;
    private final Map<View, PendingRearSelection> pendingRearSelections =
            Collections.synchronizedMap(new WeakHashMap<>());
    /** 随机切换用；只有宿主主线程 tick 会碰它，不需要额外同步。 */
    private final Random wallpaperRandom = new Random();
    private volatile long lastSubscreenAppInfoModified = Long.MIN_VALUE;
    /**
     * 官方应用卡同步的节流：应用列表取值方法 c() 调用极其频繁（容量检查、编辑、刷新都会调），
     * 每次都整套同步会在宿主主线程反复读写文件。索引文件没变时，[OFFICIAL_SYNC_MIN_INTERVAL_MS]
     * 内只同步一次。
     */
    private static final long OFFICIAL_SYNC_MIN_INTERVAL_MS = 3_000L;
    private volatile long lastOfficialSyncElapsed = Long.MIN_VALUE / 2;
    private volatile long lastOfficialSyncIndexStamp = Long.MIN_VALUE;
    private volatile long lastSubscreenAppInfoLength = Long.MIN_VALUE;
    private volatile int lastSubscreenAppInfoCount = Integer.MIN_VALUE;
    /** 用户追加的音乐应用名单（按原始串缓存解析结果）。 */
    private final MusicWidgetWhitelist musicWidgetWhitelist = new MusicWidgetWhitelist();
    /** insertAppWidget 交易期间置位，供应用卡列表 getter 判断是否需要封顶 size。 */
    private static final ThreadLocal<Boolean> APP_CARD_INSERT_ACTIVE = new ThreadLocal<>();

    /** 背屏桌面每个触摸事件的旁观者（背屏小部件的轻点识别）；只观察，不改变分发。 */
    @Nullable private volatile Consumer<MotionEvent> launcherTouchObserver;

    public SubScreenCenterHooks(@NonNull ModuleMain module, @NonNull SubscreenAppIndex appIndex) {
        this.module = module;
        this.appIndex = appIndex;
    }

    public void setLauncherTouchObserver(@Nullable Consumer<MotionEvent> observer) {
        launcherTouchObserver = observer;
    }

    /** 长按进入编辑模式：门控返回 false，触摸与触发直接吞掉。 */
    public void installLongPressHooks(@NonNull ClassLoader classLoader) {
        Class<?> gestureClass = TargetResolver.resolveClass(classLoader, SubScreenTargets.LONG_PRESS);
        SubScreenMembers.LongPress members = gestureClass == null ? null : SubScreenMembers.longPress(gestureClass);
        if (members == null) {
            module.log(Log.WARN, Constants.LOG_TAG, "Long press hook target missing");
            return;
        }
        hookLongPressMethod(members.getGate(), false);
        hookLongPressMethod(members.getTouch(), null);
        hookLongPressMethod(members.getRun(), null);
        module.log(Log.INFO, Constants.LOG_TAG, "Long press hook target resolved: " + gestureClass.getName());
    }

    public void installSubscreenAppWidgetGateHooks(@NonNull ClassLoader classLoader) {
        boolean native18Pro = NativeRearFeatures.isNative();
        // 手势预检同时负责快捷面板显示时拦住宿主手势，无论系统是否原生支持都要装。
        hookSubscreenLauncherPanelGesture(classLoader, !native18Pro);
        // 应用卡功能开关、引导与 Secure 设置都属于 18 Pro 系列背屏功能的解锁：系统已原生支持时不装。
        if (native18Pro) return;

        Class<?> deviceConfigClass = TargetResolver.resolveClass(classLoader, SubScreenTargets.DEVICE_CONFIG);
        Method appWidgetEnabled = deviceConfigClass == null ? null
                : TargetResolver.resolveMethod(classLoader, SubScreenTargets.deviceConfigAppWidget(deviceConfigClass.getName()));
        if (appWidgetEnabled != null) {
            module.hookMethodIfPresent(
                    appWidgetEnabled,
                    deviceConfigClass.getName() + "#" + appWidgetEnabled.getName(),
                    chain -> PrefsBridge.shouldEnable18ProFeatures(module) ? true : chain.proceed()
            );
        } else {
            module.log(Log.DEBUG, Constants.LOG_TAG, "App widget device config target missing");
        }

        Class<?> guideSettingsClass = TargetResolver.resolveClass(classLoader, SubScreenTargets.GUIDE_SETTINGS);
        Method guideHidden = guideSettingsClass == null ? null : SubScreenMembers.guideHidden(guideSettingsClass);
        if (guideHidden != null) {
            module.hookMethodIfPresent(
                    guideHidden,
                    guideSettingsClass.getName() + "#" + guideHidden.getName(),
                    chain -> {
                        Object key = chain.getArgs().isEmpty() ? null : chain.getArgs().get(0);
                        if (Constants.SUBSCREEN_APP_CARD_GUIDE_KEY.equals(key)
                                && PrefsBridge.shouldEnable18ProFeatures(module)) {
                            return false;
                        }
                        return chain.proceed();
                    }
            );
        } else {
            module.log(Log.DEBUG, Constants.LOG_TAG, "App widget guide hook target missing");
        }

        hookSubscreenAppWidgetSecureSetting();
    }

    /**
     * 背屏应用卡上限由 SubScreenService 的 Binder 在 insertAppWidget 交易里用 15 判定，超限回 -2。
     * 列表 getter 返回内部列表的副本，因此只在这次交易期间把副本的 size 封顶到 14：判定放行后
     * 新增项与保存都作用在同一副本上，落盘数据完整。
     */
    public void installAppCardLimitHook(@NonNull ClassLoader classLoader) {
        Class<?> binderClass = TargetResolver.resolveClass(classLoader, SubScreenTargets.SERVICE_BINDER);
        AppListTargets appList = resolveAppList(classLoader);
        if (binderClass == null || appList == null) {
            module.log(Log.WARN, Constants.LOG_TAG, "App card limit targets missing: binder="
                    + (binderClass != null) + ", appList=" + (appList != null));
            return;
        }

        module.hookMethodIfPresent(
                findDeclaredMethod(binderClass, Constants.SUBSCREEN_ON_TRANSACT_METHOD,
                        int.class, Parcel.class, Parcel.class, int.class),
                binderClass.getName() + "#" + Constants.SUBSCREEN_ON_TRANSACT_METHOD,
                chain -> {
                    Object transaction = chain.getArgs().isEmpty() ? null : chain.getArgs().get(0);
                    if (!(transaction instanceof Integer)
                            || (Integer) transaction != Constants.SUBSCREEN_INSERT_APP_WIDGET_TRANSACTION) {
                        return chain.proceed();
                    }
                    APP_CARD_INSERT_ACTIVE.set(Boolean.TRUE);
                    try {
                        return chain.proceed();
                    } finally {
                        APP_CARD_INSERT_ACTIVE.remove();
                    }
                }
        );

        Method getter = appList.members.getGetter();
        module.hookMethodIfPresent(
                getter,
                appList.listManagerClass.getName() + "#" + getter.getName(),
                chain -> {
                    refreshSubscreenAppInfoCacheIfChanged(classLoader, chain.getThisObject());
                    Object list = chain.proceed();
                    if (!(list instanceof ArrayList)) return list;
                    ArrayList<?> items = (ArrayList<?>) list;
                    if (Boolean.TRUE.equals(APP_CARD_INSERT_ACTIVE.get())
                            && PrefsBridge.shouldEnableAppCard(module)
                            && PrefsBridge.shouldRemoveAppCardLimit(module)
                            && items.size() >= Constants.SUBSCREEN_APP_CARD_LIMIT) {
                        return new SizeCappedList(items, Constants.SUBSCREEN_APP_CARD_LIMIT - 1);
                    }
                    // 取列表也用于 Binder 容量检查与编辑；只给界面看的条目放在分发方法里。
                    return list;
                }
        );

        // 背屏上滑面板通过这条分发链取数据；进入前先同步官方索引并刷新宿主缓存。
        Method dispatch = appList.members.getDispatch();
        module.hookMethodIfPresent(
                dispatch,
                appList.listManagerClass.getName() + "#" + dispatch.getName(),
                chain -> {
                    refreshSubscreenAppInfoCacheIfChanged(classLoader, chain.getThisObject());
                    return chain.proceed();
                }
        );

        // 保存路径按 size() 索引遍历，封顶副本要先还原成普通列表，否则尾部条目会被截掉。
        Method save = appList.members.getSave();
        module.hookMethodIfPresent(
                save,
                appList.listManagerClass.getName() + "#" + save.getName(),
                chain -> {
                    Object list = chain.getArgs().isEmpty() ? null : chain.getArgs().get(0);
                    if (!(list instanceof SizeCappedList)) {
                        return chain.proceed();
                    }
                    List<Object> args = new ArrayList<>(chain.getArgs());
                    args.set(0, ((SizeCappedList) list).fullCopy());
                    return chain.proceed(args.toArray());
                }
        );

        module.log(Log.INFO, Constants.LOG_TAG, "App card limit hook installed");
    }

    private void refreshSubscreenAppInfoCacheIfChanged(
            @NonNull ClassLoader classLoader,
            @Nullable Object listManager
    ) {
        if (listManager == null) return;
        File indexFile = new File(Constants.SUBSCREEN_APP_INFO_FILE);
        long indexStamp = indexFile.isFile() ? indexFile.lastModified() ^ (indexFile.length() << 20) : 0L;
        long nowElapsed = SystemClock.elapsedRealtime();
        if (indexStamp != lastOfficialSyncIndexStamp
                || nowElapsed - lastOfficialSyncElapsed >= OFFICIAL_SYNC_MIN_INTERVAL_MS) {
            appIndex.syncOfficialPanelAppCardWithSubscreenIndex();
            appIndex.cleanupDeletedSubscreenAppInfoEntries();
            lastOfficialSyncElapsed = nowElapsed;
            lastOfficialSyncIndexStamp = indexFile.isFile()
                    ? indexFile.lastModified() ^ (indexFile.length() << 20) : 0L;
        }
        File appInfoFile = new File(Constants.SUBSCREEN_APP_INFO_FILE);
        if (!appInfoFile.isFile()) return;

        long modified = appInfoFile.lastModified();
        long length = appInfoFile.length();
        if (modified == lastSubscreenAppInfoModified
                && length == lastSubscreenAppInfoLength) {
            return;
        }

        try {
            // 只在确认是宿主的列表管理器实例时才写回，防止定位漂移后把列表塞进无关对象。
            AppListTargets appList = resolveAppList(classLoader);
            if (appList == null || !appList.listManagerClass.isInstance(listManager)) return;
            Object current = appList.members.getItems().get(listManager);
            ArrayList<Object> items = readSubscreenAppInfoList(
                    appList, appInfoFile, current instanceof List<?> list ? list : null);
            if (items == null) return;
            appList.members.getItems().set(listManager, items);
            lastSubscreenAppInfoModified = modified;
            lastSubscreenAppInfoLength = length;
            lastSubscreenAppInfoCount = items.size();
            notifySubscreenAppInfoListeners(appList, listManager, items, "refresh");
            module.log(Log.INFO, Constants.LOG_TAG,
                    "Refreshed SubScreenCenter app list cache: size=" + items.size());
        } catch (Throwable e) {
            module.log(Log.WARN, Constants.LOG_TAG, "refreshSubscreenAppInfoCacheIfChanged failed", e);
        }
    }

    private void refreshActiveSubscreenAppInfoCache(@NonNull ClassLoader classLoader) {
        AppListTargets appList = resolveAppList(classLoader);
        if (appList == null) return;
        Object listManager;
        try {
            listManager = appList.members.getInstance().get(null);
        } catch (Throwable e) {
            return;
        }
        refreshSubscreenAppInfoCacheIfChanged(classLoader, listManager);
    }

    /** 应用卡列表管理器、条目类及其成员；全部按特征定位，进程内定位一次。 */
    private static final class AppListTargets {
        final Class<?> listManagerClass;
        final Class<?> entryClass;
        final SubScreenMembers.AppList members;
        /** 条目字段探测失败时为 null，只影响按 JSON 新建条目。 */
        @Nullable final LauncherEntryFields entryFields;
        @Nullable final Method entryNameSetter;

        AppListTargets(Class<?> listManagerClass, Class<?> entryClass, SubScreenMembers.AppList members,
                       @Nullable LauncherEntryFields entryFields, @Nullable Method entryNameSetter) {
            this.listManagerClass = listManagerClass;
            this.entryClass = entryClass;
            this.members = members;
            this.entryFields = entryFields;
            this.entryNameSetter = entryNameSetter;
        }
    }

    @Nullable private volatile AppListTargets appListTargets;
    private volatile boolean appListResolved;

    @Nullable
    private AppListTargets resolveAppList(@NonNull ClassLoader classLoader) {
        if (appListResolved) return appListTargets;
        synchronized (this) {
            if (appListResolved) return appListTargets;
            appListTargets = buildAppListTargets(classLoader);
            appListResolved = true;
            return appListTargets;
        }
    }

    @Nullable
    private AppListTargets buildAppListTargets(@NonNull ClassLoader classLoader) {
        Class<?> listManagerClass = TargetResolver.resolveClass(classLoader, SubScreenTargets.APP_LIST_MANAGER);
        Class<?> entryClass = TargetResolver.resolveClass(classLoader, SubScreenTargets.LAUNCHER_ENTRY);
        if (listManagerClass == null || entryClass == null) return null;
        SubScreenMembers.AppList members = SubScreenMembers.appList(listManagerClass, entryClass);
        if (members == null) {
            module.log(Log.WARN, Constants.LOG_TAG, "App list members missing: " + listManagerClass.getName());
            return null;
        }
        Method exporter = SubScreenMembers.entryExporter(listManagerClass, entryClass);
        LauncherEntryFields fields = exporter == null ? null : LauncherEntryFields.resolve(entryClass, exporter);
        if (fields == null) {
            module.log(Log.WARN, Constants.LOG_TAG, "Launcher entry fields unresolved: " + entryClass.getName());
        }
        return new AppListTargets(listManagerClass, entryClass, members, fields,
                SubScreenMembers.entryNameSetter(entryClass));
    }

    private void notifySubscreenAppInfoListeners(
            @NonNull AppListTargets appList,
            @NonNull Object listManager,
            @NonNull ArrayList<Object> items,
            @NonNull String source
    ) {
        Object listenersValue;
        try {
            listenersValue = appList.members.getListeners().get(listManager);
        } catch (Throwable e) {
            return;
        }
        if (!(listenersValue instanceof Collection<?> listeners) || listeners.isEmpty()) return;
        ArrayList<Object> payload = new ArrayList<>(items);
        if (Looper.myLooper() != Looper.getMainLooper()) {
            // 监听器会直接刷新宿主 UI；从 Binder 线程进来时切回主线程再通知。
            ArrayList<Object> snapshot = new ArrayList<>(listeners);
            new Handler(Looper.getMainLooper()).post(() ->
                    notifySubscreenAppInfoListenersNow(appList, snapshot, payload, source));
            return;
        }
        notifySubscreenAppInfoListenersNow(appList, new ArrayList<>(listeners), payload, source);
    }

    private void notifySubscreenAppInfoListenersNow(
            @NonNull AppListTargets appList,
            @NonNull List<?> listeners,
            @NonNull ArrayList<Object> payload,
            @NonNull String source
    ) {
        int notified = 0;
        for (Object listener : listeners) {
            if (listener == null) continue;
            Method callback = SubScreenMembers.appListCallback(listener.getClass(), appList.entryClass);
            if (callback == null) continue;
            try {
                callback.invoke(listener, new ArrayList<>(payload), source, null);
                notified++;
            } catch (Throwable e) {
                module.log(Log.WARN, Constants.LOG_TAG,
                        "SubScreenCenter app list listener notify failed", e);
            }
        }
        if (notified > 0) {
            module.log(Log.INFO, Constants.LOG_TAG,
                    "Notified SubScreenCenter app list listeners: count=" + notified
                            + ", size=" + payload.size());
        }
    }

    /**
     * 按 appInfo.json 重建宿主列表。宿主内存里已有的同一条目（resId + mtzPath 相同）原样复用，
     * 保留宿主自己填的多语言名称、Intent 等字段；只有文件里新出现的条目才按 JSON 构造。
     */
    @Nullable
    private ArrayList<Object> readSubscreenAppInfoList(
            @NonNull AppListTargets appList,
            @NonNull File appInfoFile,
            @Nullable List<?> currentItems
    ) {
        LauncherEntryFields fields = appList.entryFields;
        if (fields == null) return null;
        try {
            Class<?> entryClass = appList.entryClass;
            Constructor<?> constructor = entryClass.getDeclaredConstructor();
            constructor.setAccessible(true);
            HashMap<String, ArrayDeque<Object>> existing = new HashMap<>();
            if (currentItems != null) {
                for (Object old : currentItems) {
                    if (!entryClass.isInstance(old)) continue;
                    existing.computeIfAbsent(entryKey(fields.getResId().get(old), fields.getMtzPath().get(old)),
                            k -> new ArrayDeque<>()).add(old);
                }
            }
            JSONArray array = new JSONArray(readUtf8(appInfoFile, MAX_THEME_INDEX_BYTES));
            ArrayList<Object> items = new ArrayList<>(array.length());
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                ArrayDeque<Object> reusable = existing.get(entryKey(
                        item.optString("resId", null), item.optString("mtzPath", null)));
                Object reused = reusable == null ? null : reusable.poll();
                if (reused != null) {
                    items.add(reused);
                    continue;
                }
                Object entry = constructor.newInstance();
                if (appList.entryNameSetter != null) {
                    appList.entryNameSetter.invoke(entry, item.optString("appName", null));
                }
                fields.getMtzPath().set(entry, item.optString("mtzPath", null));
                fields.getBindApp().set(entry, item.optString("bindApp", null));
                fields.getIcon().set(entry, item.optString("appIconPath", null));
                fields.getPreviewLight().set(entry, item.optString("previewLightPath", null));
                fields.getPreviewDark().set(entry, item.optString("previewDarkPath", null));
                fields.getResId().set(entry, item.optString("resId", null));
                fields.getGame().setBoolean(entry, item.optBoolean("isGame", false));
                fields.getCardType().setInt(entry, item.optInt("appCardType", -1));
                fields.getPreset().setBoolean(entry, item.optBoolean("isPreset", false));
                items.add(entry);
            }
            return items;
        } catch (Throwable e) {
            module.log(Log.WARN, Constants.LOG_TAG, "readSubscreenAppInfoList failed", e);
            return null;
        }
    }

    @NonNull
    private static String entryKey(@Nullable Object resId, @Nullable Object mtzPath) {
        return (resId == null ? "" : resId.toString()) + "\u0000" + (mtzPath == null ? "" : mtzPath.toString());
    }

    /**
     * 模块卡片的点击。
     *
     * 宿主卡片点击处理对非引导类条目直接 {@code startActivity(条目里的 Intent)}，
     * 那会把模块设置页开到主屏上；这里改成在背屏当前窗口里展开快捷面板，和原来的上滑面板
     * 是同一套 UI，只是入口换成卡片。
     */
    public void installModuleEntryClickHook(@NonNull ClassLoader classLoader) {
        Class<?> holderClass = TargetResolver.resolveClass(classLoader, SubScreenTargets.LAUNCHER_HOLDER);
        Class<?> entryClass = TargetResolver.resolveClass(classLoader, SubScreenTargets.LAUNCHER_ENTRY);
        Field itemField = holderClass == null || entryClass == null ? null
                : SubScreenMembers.holderEntry(holderClass, entryClass);
        Method clickMethod = holderClass == null ? null
                : findDeclaredMethod(holderClass, Constants.SUBSCREEN_LAUNCHER_HOLDER_CLICK_METHOD, View.class);
        if (itemField == null || clickMethod == null) {
            module.log(Log.WARN, Constants.LOG_TAG, "Module entry click target missing: holder="
                    + (holderClass != null) + ", entry=" + (entryClass != null)
                    + ", item=" + (itemField != null) + ", click=" + (clickMethod != null));
            return;
        }
        module.hookMethodIfPresent(
                clickMethod,
                holderClass.getName() + "#" + clickMethod.getName(),
                chain -> {
                    Object item = itemField.get(chain.getThisObject());
                    if (!PanelAppCard.isModuleEntry(classLoader, item)) return chain.proceed();
                    if (!PrefsBridge.shouldEnableAppCard(module)) return null;
                    Object clicked = chain.getArgs().isEmpty() ? null : chain.getArgs().get(0);
                    Activity activity = resolveHostActivity(clicked);
                    if (activity == null) return chain.proceed();
                    if (SwipePanelHost.shouldSuppressModuleCardClick()) {
                        module.log(Log.DEBUG, Constants.LOG_TAG,
                                "Quick panel card click ignored after launcher swipe");
                        return null;
                    }
                    SwipePanelHost.show(activity, clicked instanceof View ? (View) clicked : null);
                    module.log(Log.INFO, Constants.LOG_TAG, "Quick panel opened from card entry");
                    return null;
                }
        );
        module.log(Log.INFO, Constants.LOG_TAG, "Module entry click hook installed");
    }

    public void installQuickPanelDispatchHook(@NonNull ClassLoader classLoader) {
        Class<?> launcherClass = findClass(Constants.SUBSCREEN_LAUNCHER_ACTIVITY_CLASS, classLoader);
        if (launcherClass == null) {
            module.log(Log.WARN, Constants.LOG_TAG,
                    "Quick panel dispatch target missing: "
                            + Constants.SUBSCREEN_LAUNCHER_ACTIVITY_CLASS);
            return;
        }
        for (String lifecycle : new String[]{"onPause", "onDestroy"}) {
            module.hookMethodIfPresent(findDeclaredMethod(launcherClass, lifecycle),
                    Constants.SUBSCREEN_LAUNCHER_ACTIVITY_CLASS + "#" + lifecycle, chain -> {
                        SwipePanelHost.release((Activity) chain.getThisObject());
                        BatteryRingHost.release((Activity) chain.getThisObject());
                        notifyRearLyricLauncher((Activity) chain.getThisObject(), lifecycle);
                        notifyRearDesktopLauncher((Activity) chain.getThisObject(), false);
                        return chain.proceed();
                    });
        }
        module.hookMethodIfPresent(findDeclaredMethod(launcherClass, "onResume"),
                Constants.SUBSCREEN_LAUNCHER_ACTIVITY_CLASS + "#onResume", chain -> {
                    Object result = chain.proceed();
                    refreshActiveSubscreenAppInfoCache(classLoader);
                    BatteryRingHost.show((Activity) chain.getThisObject(), module);
                    notifyRearLyricLauncher((Activity) chain.getThisObject(), "onResume");
                    notifyRearDesktopLauncher((Activity) chain.getThisObject(), true);
                    return result;
                });
        // 宿主进程启动后（bindApplication 完成、主线程开始处理消息时）注册背屏桌面状态通知并查询一次会话，
        // 宿主重建时背屏上已在显示的应用能重新得到控制条。
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            try {
                Object application = Class.forName("android.app.ActivityThread")
                        .getMethod("currentApplication").invoke(null);
                if (application instanceof Context) {
                    RearDesktopPanel.ensureStarted((Context) application);
                }
            } catch (Throwable error) {
                module.log(Log.WARN, Constants.LOG_TAG, "Rear desktop panel start failed: " + error);
            }
        });
        module.hookMethodIfPresent(
                findDeclaredMethod(launcherClass, "dispatchTouchEvent", MotionEvent.class),
                Constants.SUBSCREEN_LAUNCHER_ACTIVITY_CLASS + "#dispatchTouchEvent",
                chain -> {
                    Object event = chain.getArgs().isEmpty() ? null : chain.getArgs().get(0);
                    if (event instanceof MotionEvent) {
                        Consumer<MotionEvent> observer = launcherTouchObserver;
                        if (observer != null) {
                            try {
                                observer.accept((MotionEvent) event);
                            } catch (Throwable error) {
                                module.log(Log.DEBUG, Constants.LOG_TAG, "Launcher touch observer failed: " + error);
                            }
                        }
                        Object host = chain.getThisObject();
                        SwipePanelHost.trackLauncherTouch(
                                (MotionEvent) event,
                                host instanceof Context ? (Context) host : null);
                        if (host instanceof Activity) {
                            Boolean handled = SwipePanelHost.dispatchLauncherTouch(
                                    (Activity) host, (MotionEvent) event);
                            if (handled != null) return handled;
                            Boolean card = hook.HyperBackscreen.rearmusic.RearMusicCardHost.dispatchLauncherTouch(
                                    (Activity) host, (MotionEvent) event);
                            if (card != null) return card;
                        }
                    }
                    return chain.proceed();
                }
        );
    }

    /** 背屏实时歌词跟着背屏桌面前后台走（暂停时恢复歌手名，回到前台补写）。失败只记日志。 */
    private void notifyRearLyricLauncher(@NonNull Activity activity, @NonNull String lifecycle) {
        try {
            switch (lifecycle) {
                case "onResume":
                    RearLyricHost.onLauncherResumed(activity);
                    break;
                case "onPause":
                    RearLyricHost.onLauncherPaused();
                    break;
                case "onDestroy":
                    RearLyricHost.onLauncherDestroyed(activity);
                    break;
                default:
                    break;
            }
        } catch (Throwable error) {
            module.log(Log.DEBUG, Constants.LOG_TAG, "Rear lyric launcher " + lifecycle + " failed: " + error);
        }
    }

    /** 首页恢复时查询会话并处理「回背屏首页」后的面板重开；失败只记日志。 */
    private void notifyRearDesktopLauncher(@NonNull Activity activity, boolean resumed) {
        try {
            if (resumed) {
                RearDesktopPanel.onLauncherResumed(activity);
            } else {
                RearDesktopPanel.onLauncherPaused(activity);
            }
        } catch (Throwable error) {
            module.log(Log.DEBUG, Constants.LOG_TAG, "Rear desktop launcher callback failed: " + error);
        }
    }

    /** 背屏面板挂在宿主 Activity 的窗口上，所以要从点击到的 View 反查 Activity。 */
    @Nullable
    private static Activity resolveHostActivity(@Nullable Object view) {
        if (!(view instanceof View)) return null;
        Context context = ((View) view).getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    private void hookSubscreenAppWidgetSecureSetting() {
        module.hookMethodIfPresent(
                findDeclaredMethod(Settings.Secure.class, "getInt",
                        ContentResolver.class, String.class, int.class),
                "Settings.Secure#getInt(ContentResolver,String,int)",
                chain -> PrefsBridge.shouldEnable18ProFeatures(module)
                        && AppWidgetFeatureGate.isSubscreenAppWidgetSecureKey(
                        chain.getArgs().size() > 1 ? chain.getArgs().get(1) : null)
                        ? 1
                        : chain.proceed()
        );
        module.hookMethodIfPresent(
                findDeclaredMethod(Settings.Secure.class, "getInt",
                        ContentResolver.class, String.class),
                "Settings.Secure#getInt(ContentResolver,String)",
                chain -> PrefsBridge.shouldEnable18ProFeatures(module)
                        && AppWidgetFeatureGate.isSubscreenAppWidgetSecureKey(
                        chain.getArgs().size() > 1 ? chain.getArgs().get(1) : null)
                        ? 1
                        : chain.proceed()
        );
    }

    /**
     * 上滑面板手势预检。快捷面板显示时让预检不通过；[unlockWidget] 为 true（系统未原生支持）时
     * 还把「应用小部件已启用」开关置为 true。
     */
    private void hookSubscreenLauncherPanelGesture(@NonNull ClassLoader classLoader, boolean unlockWidget) {
        Class<?> gestureClass = TargetResolver.resolveClass(
                classLoader, SubScreenTargets.LAUNCHER_GESTURE);
        Method gestureMethod = gestureClass == null ? null
                : TargetResolver.resolveMethod(classLoader, SubScreenTargets.launcherGesturePrecheck(gestureClass.getName()));
        if (gestureMethod == null) {
            module.log(Log.DEBUG, Constants.LOG_TAG, "App widget gesture hook target missing");
            return;
        }
        // 预检第一步读「应用小部件已启用」开关：本类里只有它是这个方法读的 boolean 字段。
        Field widgetEnabled = unlockWidget
                ? TargetResolver.resolveReadField(classLoader, gestureMethod, boolean.class)
                : null;
        module.hookMethodIfPresent(
                gestureMethod,
                gestureClass.getName() + "#" + gestureMethod.getName(),
                chain -> {
                    if (SwipePanelHost.blocksHostGesture()) {
                        // 快捷面板显示中：宿主手势预检查不通过，下滑不会收起应用卡列表。
                        return false;
                    }
                    if (widgetEnabled != null && PrefsBridge.shouldEnable18ProFeatures(module)) {
                        widgetEnabled.setBoolean(chain.getThisObject(), true);
                    }
                    return chain.proceed();
                }
        );
    }

    /**
     * 背屏长按选择壁纸后，宿主只把所选下标保存到自己的 user_pref.json。
     * 系统设置页不读这个下标，而是直接预览 Secure Settings 中 theme_rear_widget
     * 的第一项，因此两边会长期显示不同壁纸。
     */
    public void installRearScreenSelectionSyncHook(@NonNull ClassLoader classLoader) {
        MainPanelMembers panelMembers = resolveMainPanel(classLoader);
        if (panelMembers == null) {
            module.log(Log.WARN, Constants.LOG_TAG, "Rear selection sync target missing");
            return;
        }

        module.hookMethodIfPresent(
                panelMembers.getRequestExitEdit(),
                Constants.HOOK_CLASS_MAIN_PANEL + "#" + panelMembers.getRequestExitEdit().getName(),
                chain -> {
                    View panel = chain.getThisObject() instanceof View
                            ? (View) chain.getThisObject()
                            : null;
                    Object cancelValue = chain.getArgs().isEmpty()
                            ? null
                            : chain.getArgs().get(0);
                    boolean cancel = Boolean.TRUE.equals(cancelValue);

                    if (panel == null || cancel || !PrefsBridge.shouldFixRearScreenApply(module)) {
                        if (panel != null) pendingRearSelections.remove(panel);
                        return chain.proceed();
                    }

                    PendingRearSelection pending = capturePendingRearSelection(panelMembers, panel);
                    if (pending == null) {
                        pendingRearSelections.remove(panel);
                    } else {
                        pendingRearSelections.put(panel, pending);
                        module.log(Log.DEBUG, Constants.LOG_TAG,
                                "Rear selection commit requested: id=" + pending.wallpaperId
                                        + ", index=" + pending.selectedIndex);
                    }
                    return chain.proceed();
                }
        );

        module.hookMethodIfPresent(
                panelMembers.getSaveSelection(),
                Constants.HOOK_CLASS_MAIN_PANEL + "#" + panelMembers.getSaveSelection().getName(),
                chain -> {
                    Object result = chain.proceed();
                    if (chain.getThisObject() instanceof View panel) {
                        PendingRearSelection pending = pendingRearSelections.get(panel);
                        if (PrefsBridge.shouldFixRearScreenApply(module)
                                || (pending != null && pending.autoRotation)) {
                            consumePendingRearSelection(panelMembers, panel);
                        } else {
                            pendingRearSelections.remove(panel);
                        }
                        AutoWallpaperRotationHost.onWallpaperCommitted(panel);
                    }
                    return result;
                }
        );
    }

    /**
     * 背屏音乐控件白名单：背屏中心只对云控名单里的音乐应用显示背屏音乐卡片
     * （SmartAssistantManager 日志 "Unsupported music app: %s, removing widget"）。
     * 判定类的 c(String) 对用户名单里的包返回 true，b() 的返回集合并入用户名单。
     * 名单为空时两个 Hook 都直接走原逻辑。改名单后要重启背屏中心才会重新拉卡片。
     */
    public void installMusicWidgetWhitelistHooks(@NonNull ClassLoader classLoader) {
        try {
            Class<?> whitelistClass = TargetResolver.resolveClass(classLoader, SubScreenTargets.MUSIC_WHITELIST);
            if (whitelistClass == null) {
                module.log(Log.WARN, Constants.LOG_TAG, "Music widget whitelist target missing");
                return;
            }
            String label = whitelistClass.getName();
            Method memberCheck = MusicWhitelistShape.memberCheckMethod(whitelistClass);
            Method whitelist = MusicWhitelistShape.whitelistMethod(whitelistClass);
            module.hookMethodIfPresent(
                    memberCheck,
                    label + "#" + (memberCheck == null ? "?" : memberCheck.getName()) + "(String)",
                    chain -> {
                        Object packageName = chain.getArgs().isEmpty() ? null : chain.getArgs().get(0);
                        Set<String> extra = musicWidgetWhitelist.packages(
                                PrefsBridge.readMusicWidgetWhitelistPackagesForHook(module));
                        if (MusicWidgetWhitelist.isExtraMusicApp(extra, packageName)) return true;
                        return chain.proceed();
                    }
            );
            module.hookMethodIfPresent(
                    whitelist,
                    label + "#" + (whitelist == null ? "?" : whitelist.getName()) + "()",
                    chain -> {
                        Object original = chain.proceed();
                        Set<String> extra = musicWidgetWhitelist.packages(
                                PrefsBridge.readMusicWidgetWhitelistPackagesForHook(module));
                        return MusicWidgetWhitelist.merge(original, extra);
                    }
            );
        } catch (Throwable throwable) {
            module.log(Log.WARN, Constants.LOG_TAG, "Music widget whitelist hook failed", throwable);
        }
    }

    public void installAutoWallpaperRotationHooks(@NonNull ClassLoader classLoader) {
        MainPanelMembers panelMembers = resolveMainPanel(classLoader);
        if (panelMembers == null) {
            module.log(Log.WARN, Constants.LOG_TAG, "Auto wallpaper target missing");
            return;
        }

        module.hookMethodIfPresent(
                panelMembers.getResume(),
                Constants.HOOK_CLASS_MAIN_PANEL + "#" + panelMembers.getResume().getName(),
                chain -> {
                    Object result = chain.proceed();
                    if (chain.getThisObject() instanceof View panel) {
                        AutoWallpaperRotationHost.onPanelResumed(
                                panel,
                                module,
                                (target, order) -> rotateToNextRearWallpaper(panelMembers, target, order));
                    }
                    return result;
                });
        module.hookMethodIfPresent(
                panelMembers.getPause(),
                Constants.HOOK_CLASS_MAIN_PANEL + "#" + panelMembers.getPause().getName(),
                chain -> {
                    if (chain.getThisObject() instanceof View panel) {
                        AutoWallpaperRotationHost.onPanelPaused(panel);
                    }
                    return chain.proceed();
                });
        module.hookMethodIfPresent(
                panelMembers.getDestroy(),
                Constants.HOOK_CLASS_MAIN_PANEL + "#" + panelMembers.getDestroy().getName(),
                chain -> {
                    if (chain.getThisObject() instanceof View panel) {
                        AutoWallpaperRotationHost.release(panel);
                    }
                    return chain.proceed();
                });
        module.hookMethodIfPresent(
                panelMembers.getAodChanged(),
                Constants.HOOK_CLASS_MAIN_PANEL + "#" + panelMembers.getAodChanged().getName(),
                chain -> {
                    Object result = chain.proceed();
                    if (chain.getThisObject() instanceof View panel) {
                        AutoWallpaperRotationHost.onPanelStateChanged(panel);
                    }
                    // 同一个方法只能挂一次，歌词的息屏联动也从这里转发（参数是 inAod）。
                    Object inAod = chain.getArgs().isEmpty() ? null : chain.getArgs().get(0);
                    if (inAod instanceof Boolean) {
                        try {
                            RearLyricHost.onAodChanged((Boolean) inAod);
                        } catch (Throwable error) {
                            module.log(Log.DEBUG, Constants.LOG_TAG, "Rear lyric AOD sync failed: " + error);
                        }
                    }
                    return result;
                });
    }

    private boolean rotateToNextRearWallpaper(
            @NonNull MainPanelMembers panelMembers,
            @NonNull View panel,
            @NonNull String order
    ) {
        if (SwipePanelHost.isShowing()) return false;
        Object editing = readField(panelMembers.getEditing(), panel);
        if (Boolean.TRUE.equals(editing)) return false;
        Object state = readField(panelMembers.getState(), panel);
        if (state instanceof Number && ((Number) state).intValue() != 0) return false;

        Object listValue = readField(panelMembers.getWidgets(), panel);
        if (!(listValue instanceof List<?> widgets) || widgets.size() < 2) return false;

        Integer currentIndex = resolveWallpaperIndex(panelMembers, panel, false);
        if (currentIndex == null) return false;
        int nextIndex = AutoWallpaperRotationPolicy.nextIndex(
                currentIndex,
                widgets.size(),
                order,
                wallpaperRandom);
        if (nextIndex < 0) return false;
        Integer nextId = resolveWallpaperIdAtIndex(widgets, nextIndex);
        if (nextId == null) return false;

        PendingRearSelection pending = new PendingRearSelection(
                nextId,
                nextIndex,
                SystemClock.elapsedRealtime(),
                true);
        pendingRearSelections.put(panel, pending);
        try {
            panelMembers.getSwitchWallpaper().invoke(panel, nextIndex, widgets);
            module.log(Log.INFO, Constants.LOG_TAG,
                    "Auto wallpaper switch requested: id=" + nextId
                            + ", index=" + currentIndex + "->" + nextIndex);
            return true;
        } catch (Throwable error) {
            pendingRearSelections.remove(panel);
            module.log(Log.WARN, Constants.LOG_TAG, "Auto wallpaper switch failed", error);
            return false;
        }
    }

    @Nullable
    private PendingRearSelection capturePendingRearSelection(
            @NonNull MainPanelMembers panelMembers,
            @NonNull View panel
    ) {
        Integer committedId = resolveWallpaperId(panelMembers, panel, false);
        Integer previewId = resolveWallpaperId(panelMembers, panel, true);
        Integer previewIndex = resolveWallpaperIndex(panelMembers, panel, true);
        if (committedId == null || previewId == null || previewIndex == null
                || committedId.intValue() == previewId.intValue()) {
            return null;
        }
        return new PendingRearSelection(
                previewId,
                previewIndex,
                SystemClock.elapsedRealtime(),
                false);
    }

    private void consumePendingRearSelection(@NonNull MainPanelMembers panelMembers, @NonNull View panel) {
        PendingRearSelection pending = pendingRearSelections.get(panel);
        if (pending == null) return;

        long age = SystemClock.elapsedRealtime() - pending.requestedAtElapsed;
        if (age < 0L || age > REAR_SELECTION_PENDING_TIMEOUT_MS) {
            pendingRearSelections.remove(panel);
            module.log(Log.WARN, Constants.LOG_TAG,
                    "Ignored expired rear selection commit: id=" + pending.wallpaperId
                            + ", ageMs=" + age);
            return;
        }

        Integer committedId = resolveWallpaperId(panelMembers, panel, false);
        if (committedId == null || committedId.intValue() != pending.wallpaperId) {
            pendingRearSelections.remove(panel);
            module.log(Log.WARN, Constants.LOG_TAG,
                    "Ignored mismatched rear selection commit: pendingId=" + pending.wallpaperId
                            + ", committedId=" + committedId);
            return;
        }

        pendingRearSelections.remove(panel);
        syncSelectedWallpaperToSettings(panel, pending.wallpaperId, pending.selectedIndex);
    }

    @Nullable
    private Integer resolveWallpaperId(@NonNull MainPanelMembers panelMembers, @NonNull View panel, boolean preview) {
        Object listValue = readField(panelMembers.getWidgets(), panel);
        if (!(listValue instanceof List<?> widgets)) return null;
        Integer index = resolveWallpaperIndex(panelMembers, panel, preview);
        if (index == null || index < 0 || index >= widgets.size()) return null;
        return resolveWallpaperIdAtIndex(widgets, index);
    }

    @Nullable
    private static Integer resolveWallpaperIdAtIndex(@NonNull List<?> widgets, int index) {
        if (index < 0 || index >= widgets.size()) return null;
        return MainPanelMembers.widgetId(widgets.get(index));
    }

    @Nullable
    private static Integer resolveWallpaperIndex(
            @NonNull MainPanelMembers panelMembers,
            @NonNull View panel,
            boolean preview
    ) {
        Object indexValue = readField(preview ? panelMembers.getPreviewIndex() : panelMembers.getSelectedIndex(), panel);
        return indexValue instanceof Number ? ((Number) indexValue).intValue() : null;
    }

    @Nullable
    private static Object readField(@NonNull Field field, @NonNull Object owner) {
        try {
            return field.get(owner);
        } catch (Throwable e) {
            return null;
        }
    }

    @Nullable
    private MainPanelMembers resolveMainPanel(@NonNull ClassLoader classLoader) {
        Class<?> mainPanelClass = findClass(Constants.HOOK_CLASS_MAIN_PANEL, classLoader);
        if (mainPanelClass == null) return null;
        MainPanelMembers members = MainPanelMembers.resolve(classLoader, mainPanelClass);
        if (members == null) {
            module.log(Log.WARN, Constants.LOG_TAG, "MainPanel members unresolved");
        }
        return members;
    }

    private void syncSelectedWallpaperToSettings(
            @NonNull View panel,
            int selectedId,
            int selectedIndex
    ) {
        try {
            String raw = Settings.Secure.getString(
                    panel.getContext().getContentResolver(),
                    Constants.SECURE_THEME_REAR_WIDGET);
            if (isEmpty(raw)) return;

            JSONObject root = new JSONObject(raw);
            JSONArray data = root.optJSONArray("data");
            if (data == null || data.length() == 0) return;

            JSONObject selected = null;
            JSONArray remaining = new JSONArray();
            boolean needsWrite = false;
            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.optJSONObject(i);
                if (item == null) continue;
                if (item.optInt("id") == selectedId) {
                    selected = item;
                    if (i != 0 || !item.optBoolean("changed", false)) {
                        needsWrite = true;
                    }
                } else {
                    if (item.optBoolean("changed", false)) needsWrite = true;
                    item.put("changed", false);
                    remaining.put(item);
                }
            }
            if (selected == null) return;
            if (!needsWrite) {
                module.log(Log.DEBUG, Constants.LOG_TAG,
                        "Rear selection already synchronized: id=" + selectedId
                                + ", index=" + selectedIndex);
                return;
            }

            selected.put("changed", true);
            JSONArray reordered = new JSONArray();
            reordered.put(selected);
            for (int i = 0; i < remaining.length(); i++) {
                reordered.put(remaining.get(i));
            }
            root.put("data", reordered);
            root.put("updateTime", System.currentTimeMillis());

            if (Settings.Secure.putString(
                    panel.getContext().getContentResolver(),
                    Constants.SECURE_THEME_REAR_WIDGET,
                    root.toString())) {
                module.log(Log.INFO, Constants.LOG_TAG,
                        "Synced rear selection to Settings: id=" + selectedId
                                + ", index=" + selectedIndex);
            } else {
                module.log(Log.WARN, Constants.LOG_TAG,
                        "Failed to write rear selection to Settings: id=" + selectedId);
            }
        } catch (Throwable e) {
            module.log(Log.WARN, Constants.LOG_TAG, "syncSelectedWallpaperToSettings failed", e);
        }
    }

    private static final class PendingRearSelection {
        final int wallpaperId;
        final int selectedIndex;
        final long requestedAtElapsed;
        final boolean autoRotation;

        PendingRearSelection(
                int wallpaperId,
                int selectedIndex,
                long requestedAtElapsed,
                boolean autoRotation
        ) {
            this.wallpaperId = wallpaperId;
            this.selectedIndex = selectedIndex;
            this.requestedAtElapsed = requestedAtElapsed;
            this.autoRotation = autoRotation;
        }
    }

    private void hookLongPressMethod(@NonNull Method method, @Nullable Object blockedReturn) {
        // 拦截时按真实返回类型给默认值：基本类型返回 null 会被框架拆箱成异常。
        Object fallback = defaultReturnFor(method.getReturnType(), blockedReturn);
        module.hookMethodIfPresent(
                method,
                method.getDeclaringClass().getName() + "#" + method.getName(),
                chain -> {
                    if (PrefsBridge.shouldBlockLongPressEdit(module)) {
                        return fallback;
                    }
                    return chain.proceed();
                }
        );
    }
}
