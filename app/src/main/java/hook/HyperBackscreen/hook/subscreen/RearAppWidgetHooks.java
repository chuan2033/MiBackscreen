package hook.HyperBackscreen.hook.subscreen;

import static hook.HyperBackscreen.hook.util.HookReflection.findDeclaredMethod;

import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import hook.HyperBackscreen.bridge.PrefsBridge;
import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.common.RearWidgetList;
import hook.HyperBackscreen.hook.ModuleMain;

/**
 * 背屏小部件：把用户在模块里选的桌面小部件放进背屏下拉出来的「智能助理」面板。
 *
 * <p>面板（SmartAssistantPanel）和壁纸列表（MainPanel）收同一套页面对象，宿主的页面工厂
 * {@code q2.v.g(SubScreenWidget)} 对 type 1 给出原生部件页。模块借用它的页面容器，
 * 通过背屏中心的 BIND_APPWIDGET 权限托管选定的部件：
 * <ul>
 *   <li>面板初始化后主动推一次列表；之后每次面板列表更新（{@code f(int, List)}，通知卡片变化都会走）
 *       都先删掉模块旧页、再按当前选择追加（extra 带 {@link RearWidgetList#MARKER_KEY}）；</li>
 *   <li>面板会向每页要一个「卡片状态」接口（通知卡才有），给模块页补一个全 false 的实现；</li>
 *   <li>首次解锁后按组件恢复实例，用背屏 Context 展开 RemoteViews；
 *       {@link RearWidgetHostView} 按部件自然尺寸排版，等比缩放进卡片安全区；</li>
 *   <li>面板拦截触摸事件时，识别部件上的轻点并转发；点开的应用放到主屏。</li>
 * </ul>
 * 选择变化由模块 App 发 {@link Constants#ACTION_SYNC_REAR_WIDGETS} 通知，拿上次的列表重新走一遍
 * {@code f}，不用重启背屏中心。
 */
public final class RearAppWidgetHooks {
    private static final String TAG = Constants.LOG_TAG;

    private final ModuleMain module;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Nullable private volatile Method updateMethod;
    @Nullable private RearWidgetBindings bindings;

    @NonNull private WeakReference<Object> panelRef = new WeakReference<>(null);
    /** 宿主最近一次传给面板更新入口的当前页下标；-1 表示宿主还没有给过页面。 */
    private int lastSource = -1;
    @Nullable private List<Object> lastBase;
    @NonNull private WeakReference<Context> receiverContext = new WeakReference<>(null);
    @Nullable private BroadcastReceiver receiver;

    public RearAppWidgetHooks(@NonNull ModuleMain module) {
        this.module = module;
    }

    public void install(@NonNull ClassLoader classLoader) {
        try {
            installPanelHook(classLoader);
            installTapForwarding(classLoader);
            installLaunchOnMainDisplay();
        } catch (Throwable error) {
            module.log(Log.WARN, TAG, "Rear widget hooks failed", error);
        }
    }

    // ---- 页面列表 ----

    private void installPanelHook(@NonNull ClassLoader classLoader) throws ClassNotFoundException {
        Class<?> panelClass = classLoader.loadClass(Constants.HOOK_CLASS_SMART_ASSISTANT_PANEL);
        panelFactory = panelPageFactory(panelClass);
        module.log(Log.INFO, TAG, "Rear widget panel factory: " + (panelFactory == null ? "none"
                : panelFactory.modelClass.getName() + " via " + panelFactory.wrap));
        if (panelFactory != null && panelFactory.wrap != null) installCardStateStub(panelFactory);
        Method method = findUpdateMethod(panelClass);
        if (method == null) {
            module.log(Log.WARN, TAG, "Rear widget: SmartAssistantPanel(int, List) not found");
            return;
        }
        method.setAccessible(true);
        updateMethod = method;
        Method capture = null;
        for (Method candidate : panelClass.getDeclaredMethods()) {
            if ("setNotificationPanel".equals(candidate.getName()) && candidate.getParameterCount() == 1) {
                capture = candidate;
                break;
            }
        }
        module.hookMethodIfPresent(capture,
                "SmartAssistantPanel#setNotificationPanel", chain -> {
                    Object result = chain.proceed();
                    Object panel = chain.getThisObject();
                    synchronized (this) {
                        if (panelRef.get() != panel) {
                            panelRef = new WeakReference<>(panel);
                            lastBase = new ArrayList<>();
                            lastSource = -1;
                        }
                    }
                    if (panel instanceof View) {
                        Context context = ((View) panel).getContext();
                        ensureReceiver(context);
                        if (widgetsAvailable(context)) mainHandler.postDelayed(this::reapply, 3_000L);
                    }
                    module.log(Log.INFO, TAG, "Rear widget: assistant panel captured");
                    return result;
                });
        module.hookMethodIfPresent(method, "SmartAssistantPanel#" + method.getName() + "(int,List)", chain -> {
            List<Object> args = new ArrayList<>(chain.getArgs());
            if (args.size() < 2 || !(args.get(0) instanceof Integer) || !(args.get(1) instanceof List)) {
                return chain.proceed();
            }
            Object panel = chain.getThisObject();
            List<?> incoming = (List<?>) args.get(1);
            PageFactory factory = incoming.isEmpty() ? panelFactory : pageFactory(incoming.get(0).getClass());
            List<Object> base = stripModulePages(incoming, factory);
            synchronized (this) {
                panelRef = new WeakReference<>(panel);
                lastSource = (Integer) args.get(0);
                lastBase = new ArrayList<>(base);
            }
            Context context = panel instanceof View ? ((View) panel).getContext() : null;
            ensureReceiver(context);
            int source = (Integer) args.get(0);
            List<String> components = widgetsAvailable(context)
                    ? RearWidgetList.parse(PrefsBridge.readRearAppWidgetsForHook(module)) : Collections.emptyList();
            List<Object> merged = null;
            if (!components.isEmpty() || base.size() != incoming.size()) {
                merged = new ArrayList<>(base);
                merged.addAll(buildPages(factory, panel.getClass(), components, context));
            }
            boolean replaced = merged != null;
            List<?> pages = replaced ? merged : incoming;
            // 空列表的下标改成 -1，见 RearWidgetList.panelIndex。
            int index = RearWidgetList.panelIndex(source, pages.size());
            if (!replaced && index == source) return chain.proceed();
            if (replaced) {
                args.set(1, merged);
                module.log(Log.INFO, TAG, "Rear widget pages: base=" + base.size()
                        + ", widgets=" + (merged.size() - base.size()));
            }
            if (index != source) {
                args.set(0, index);
                module.log(Log.INFO, TAG, "Rear widget panel index " + source + " -> " + index
                        + " (pages=" + pages.size() + ")");
            }
            return chain.proceed(args.toArray());
        });
    }

    @Nullable
    private static Method findUpdateMethod(@NonNull Class<?> panelClass) {
        Method fallback = null;
        for (Method method : panelClass.getDeclaredMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (method.getReturnType() != void.class || Modifier.isStatic(method.getModifiers())) continue;
            if (types.length != 2 || types[0] != int.class || types[1] != List.class) continue;
            if ("f".equals(method.getName())) return method;
            if (fallback == null) fallback = method;
        }
        return fallback;
    }

    /** 去掉模块以前加的页面（它们会被宿主存回 widget.json，下次载入又回来）。 */
    @NonNull
    private static List<Object> stripModulePages(@NonNull List<?> incoming, @Nullable PageFactory factory) {
        List<Object> result = new ArrayList<>(incoming.size());
        for (Object page : incoming) {
            if (!isModulePage(page, factory)) result.add(page);
        }
        return result;
    }

    /** 列表里是页面对象时，标记在它持有的页面模型的 extra 里；是页面模型时直接在自身。 */
    private static boolean isModulePage(@Nullable Object page, @Nullable PageFactory factory) {
        if (page == null) return false;
        if (hasMarker(page)) return true;
        if (factory == null || factory.wrap == null) return false;
        for (Class<?> type = page.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType() != factory.modelClass) continue;
                try {
                    field.setAccessible(true);
                    if (hasMarker(field.get(page))) return true;
                } catch (Throwable ignored) {
                }
            }
        }
        return false;
    }

    private static boolean hasMarker(@Nullable Object holder) {
        if (holder == null) return false;
        for (Class<?> type = holder.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (field.getType() != Bundle.class || Modifier.isStatic(field.getModifiers())) continue;
                try {
                    field.setAccessible(true);
                    Object value = field.get(holder);
                    if (value instanceof Bundle && ((Bundle) value).containsKey(RearWidgetList.MARKER_KEY)) return true;
                } catch (Throwable ignored) {
                }
            }
        }
        return false;
    }

    /**
     * 怎么造一页：页面模型（SubScreenWidget）的 13 参构造器，外加可选的「模型 → 页面对象」静态工厂。
     * 面板的 {@code f} 收到的是页面对象（MAML 页、小部件页等共同父类的子类），父类上有
     * {@code static Page g(SubScreenWidget)} 按 type 选具体页面类；直接收模型的老版本就不需要包装。
     */
    private static final class PageFactory {
        @NonNull final Class<?> modelClass;
        @NonNull final Constructor<?> modelConstructor;
        @Nullable final Method wrap;

        PageFactory(@NonNull Class<?> modelClass, @NonNull Constructor<?> modelConstructor, @Nullable Method wrap) {
            this.modelClass = modelClass;
            this.modelConstructor = modelConstructor;
            this.wrap = wrap;
        }

        @NonNull
        Object create(Object... modelArgs) throws Exception {
            Object model = modelConstructor.newInstance(modelArgs);
            return wrap == null ? model : wrap.invoke(null, model);
        }
    }

    @Nullable private volatile PageFactory panelFactory;

    /**
     * 智能助理面板会问每一页要一个「卡片状态」接口（三个 boolean 方法，通知卡才有），
     * 原生小部件页返回 null 会让面板空指针。给模块的页面补一个全 false 的实现。
     */
    private void installCardStateStub(@NonNull PageFactory factory) {
        Class<?> pageBase = factory.wrap.getDeclaringClass();
        for (Method method : pageBase.getDeclaredMethods()) {
            Class<?> type = method.getReturnType();
            if (method.getParameterCount() != 0 || !type.isInterface()) continue;
            Method[] members = type.getDeclaredMethods();
            boolean allBoolean = members.length > 0;
            for (Method member : members) {
                allBoolean &= member.getReturnType() == boolean.class && member.getParameterCount() == 0;
            }
            if (!allBoolean) continue;
            Object stub = java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                    (proxy, m, a) -> {
                        if (m.getReturnType() == boolean.class) return false;
                        if ("hashCode".equals(m.getName())) return System.identityHashCode(proxy);
                        if ("equals".equals(m.getName())) return a != null && a.length == 1 && a[0] == proxy;
                        if ("toString".equals(m.getName())) return "MiBackscreenCardState";
                        return null;
                    });
            module.hookMethodIfPresent(method, "Page#" + method.getName() + " card state", chain -> {
                Object result = chain.proceed();
                if (result == null && isModulePage(chain.getThisObject(), factory)) return stub;
                return result;
            });
            module.log(Log.INFO, TAG, "Rear widget: card state stub on " + method);
        }
    }

    /** 面板列表可能还是空的：从面板字段里找页面父类（带「模型 → 页面」静态工厂的那个）。 */
    @Nullable
    private static PageFactory panelPageFactory(@NonNull Class<?> panelClass) {
        for (Field field : panelClass.getDeclaredFields()) {
            Class<?> type = field.getType();
            if (type.isPrimitive() || type.isArray() || type.getName().startsWith("java.")
                    || type.getName().startsWith("android.")) continue;
            PageFactory factory = resolvePageFactory(type);
            if (factory != null && factory.wrap != null) return factory;
        }
        return null;
    }

    @Nullable private static volatile PageFactory cachedFactory;
    @Nullable private static volatile Class<?> cachedFactoryFor;

    @Nullable
    private static PageFactory pageFactory(@NonNull Class<?> elementClass) {
        if (elementClass == cachedFactoryFor) return cachedFactory;
        PageFactory factory = resolvePageFactory(elementClass);
        cachedFactory = factory;
        cachedFactoryFor = elementClass;
        return factory;
    }

    @Nullable
    private static PageFactory resolvePageFactory(@NonNull Class<?> elementClass) {
        Constructor<?> direct = findPageConstructor(elementClass);
        if (direct != null) return new PageFactory(elementClass, direct, null);
        for (Class<?> type = elementClass; type != null && type != Object.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (!Modifier.isStatic(method.getModifiers())) continue;
                Class<?>[] params = method.getParameterTypes();
                if (params.length != 1 || !method.getReturnType().isAssignableFrom(elementClass)) continue;
                if (method.getReturnType() == Object.class) continue;
                Constructor<?> constructor = findPageConstructor(params[0]);
                if (constructor == null) continue;
                method.setAccessible(true);
                return new PageFactory(params[0], constructor, method);
            }
        }
        return null;
    }

    /**
     * 按宿主页面模型的 13 参构造器造 type 1 页面：
     * (id, type, changed, extra, nfc, path, configPath, componentName, options, cmf, ?, ?, ?)。
     * 构造器形状对不上（宿主改版）就不加，原列表照常显示。
     */
    @NonNull
    private List<Object> buildPages(@Nullable PageFactory factory, @NonNull Class<?> elementClass,
                                    @NonNull List<String> components, @Nullable Context context) {
        if (components.isEmpty()) return Collections.emptyList();
        if (factory == null) {
            module.log(Log.WARN, TAG, "Rear widget: page factory not found for " + elementClass.getName());
            return Collections.emptyList();
        }
        Set<ComponentName> installed = installedProviders(context);
        List<Object> pages = new ArrayList<>();
        for (int i = 0; i < components.size(); i++) {
            ComponentName component = ComponentName.unflattenFromString(components.get(i));
            if (component == null) continue;
            if (installed != null && !installed.contains(component)) {
                module.log(Log.INFO, TAG, "Rear widget skipped, provider not installed: " + components.get(i));
                continue;
            }
            Bundle extra = new Bundle();
            extra.putBoolean(RearWidgetList.MARKER_KEY, true);
            String label = providerLabel(context, component);
            if (label != null) extra.putString("resName", label);
            try {
                Object page = factory.create(
                        RearWidgetList.idFor(i), 1, 1, extra, false, null, null, component,
                        null, null, false, false, -1);
                if (page != null && installWidgetPage(page.getClass(), factory)) {
                    pages.add(page);
                }
            } catch (Throwable error) {
                module.log(Log.WARN, TAG, "Rear widget page create failed: " + component, error);
            }
        }
        return pages;
    }

    @Nullable private Class<?> installedWidgetPage;

    private boolean installWidgetPage(@NonNull Class<?> pageClass, @NonNull PageFactory factory) {
        if (installedWidgetPage == pageClass) return true;
        Field providerField = null;
        for (Field field : pageClass.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType() != ComponentName.class) continue;
            if (providerField != null) return false;
            providerField = field;
        }
        if (providerField == null) return false;
        providerField.setAccessible(true);
        Field provider = providerField;
        Method createView = null;
        for (Method method : pageClass.getDeclaredMethods()) {
            Class<?>[] params = method.getParameterTypes();
            if (params.length == 1 && params[0] == Context.class && method.getReturnType() == View.class) {
                if (createView != null) return false;
                createView = method;
            }
        }
        boolean installed = module.hookMethodIfPresent(createView, "Rear widget page view", chain -> {
            // 面板会用模型另建显示页，两个页面共用模型中的模块标记。
            Object page = chain.getThisObject();
            if (!isModulePage(page, factory)) return chain.proceed();
            ComponentName component = (ComponentName) provider.get(page);
            Context context = (Context) chain.getArgs().get(0);
            return bindings(context).page(widgetContext(context), component);
        });
        if (installed) installedWidgetPage = pageClass;
        return installed;
    }

    private RearWidgetBindings bindings(Context context) {
        if (bindings == null) {
            bindings = new RearWidgetBindings(context.getApplicationContext(), module, view -> {
                synchronized (hostViews) {
                    hostViews.put(view, Boolean.TRUE);
                }
            });
        }
        return bindings;
    }

    @Nullable
    private static Constructor<?> findPageConstructor(@NonNull Class<?> pageClass) {
        Class<?>[] expected = {
                int.class, int.class, int.class, Bundle.class, boolean.class, String.class, String.class,
                ComponentName.class, Bundle.class, Bundle.class, boolean.class, boolean.class, int.class,
        };
        for (Constructor<?> constructor : pageClass.getDeclaredConstructors()) {
            if (java.util.Arrays.equals(constructor.getParameterTypes(), expected)) {
                constructor.setAccessible(true);
                return constructor;
            }
        }
        return null;
    }

    @Nullable
    private static Set<ComponentName> installedProviders(@Nullable Context context) {
        if (context == null) return null;
        try {
            Set<ComponentName> result = new HashSet<>();
            for (AppWidgetProviderInfo info : AppWidgetManager.getInstance(context).getInstalledProviders()) {
                result.add(info.provider);
            }
            return result;
        } catch (Throwable error) {
            return null;
        }
    }

    @Nullable
    private static String providerLabel(@Nullable Context context, @NonNull ComponentName component) {
        if (context == null) return null;
        try {
            for (AppWidgetProviderInfo info : AppWidgetManager.getInstance(context).getInstalledProviders()) {
                if (component.equals(info.provider)) return info.loadLabel(context.getPackageManager());
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    // ---- 即时同步 ----

    /** Android 在当前用户首次解锁后才允许宿主分配 AppWidget ID。 */
    private boolean widgetsAvailable(@Nullable Context context) {
        if (context == null) return false;
        try {
            UserManager users = context.getSystemService(UserManager.class);
            return users != null && users.isUserUnlocked();
        } catch (RuntimeException error) {
            module.log(Log.WARN, TAG, "Rear widget user state unavailable", error);
            return false;
        }
    }

    private void ensureReceiver(@Nullable Context context) {
        if (context == null) return;
        synchronized (this) {
            if (receiverContext.get() == context && receiver != null) return;
            Context old = receiverContext.get();
            if (old != null && receiver != null) {
                try {
                    old.unregisterReceiver(receiver);
                } catch (Throwable ignored) {
                }
            }
            BroadcastReceiver next = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    if (Intent.ACTION_USER_UNLOCKED.equals(intent.getAction())) {
                        module.log(Log.INFO, TAG, "Rear widget: restoring after user unlock");
                        reapply();
                        return;
                    }
                    if (!Constants.ACTION_SYNC_REAR_WIDGETS.equals(intent.getAction())) return;
                    reapply();
                }
            };
            try {
                // 首次解锁广播由系统发送；选择变更广播需要模块签名权限。
                IntentFilter filter = new IntentFilter(Constants.ACTION_SYNC_REAR_WIDGETS);
                filter.addAction(Intent.ACTION_USER_UNLOCKED);
                context.registerReceiver(next, filter,
                        Constants.PERMISSION_SYNC_HOST, null, Context.RECEIVER_EXPORTED);
                receiver = next;
                receiverContext = new WeakReference<>(context);
            } catch (Throwable error) {
                module.log(Log.WARN, TAG, "Rear widget receiver register failed", error);
            }
        }
    }

    /** 拿最近一次宿主给的原始页面列表重新走一遍面板的更新入口，Hook 会按新选择重新拼。 */
    private void reapply() {
        mainHandler.post(() -> {
            Object panel;
            List<Object> base;
            int source;
            synchronized (this) {
                panel = panelRef.get();
                base = lastBase;
                source = lastSource;
            }
            Method method = updateMethod;
            if (panel == null || base == null || method == null) return;
            if (panel instanceof View) {
                Context context = ((View) panel).getContext();
                if (!widgetsAvailable(context)) return;
                String raw = PrefsBridge.readRearAppWidgetsForHook(module);
                if (raw == null) return;
                try {
                    bindings(context).retainSelected(RearWidgetList.parse(raw));
                } catch (Exception error) {
                    module.log(Log.WARN, TAG, "Rear widget binding cleanup failed", error);
                }
            }
            try {
                method.invoke(panel, source, new ArrayList<>(base));
            } catch (Throwable error) {
                module.log(Log.WARN, TAG, "Rear widget reapply failed", error);
            }
        });
    }

    // ---- 小部件视图 ----

    /** 模块小部件的视图（弱引用），轻点转发和主屏打开都靠它认出自己的小部件。 */
    private final java.util.Map<AppWidgetHostView, Boolean> hostViews = new java.util.WeakHashMap<>();

    @Nullable private AppWidgetHostView tapTarget;
    private float tapDownX;
    private float tapDownY;
    private long tapDownTime;

    /**
     * 背屏中心在 {@code SubScreenLauncher.dispatchTouchEvent} 里先把事件交给自己的手势管理器，
     * 下拉面板打开时整串事件都被它吃掉，小部件收不到。这里只认「轻点」：按下和抬起都落在模块的小部件上、
     * 位移不超过 touchSlop、时间短于长按，就在抬起后给小部件补发一次按下 + 抬起；滑动照常交给面板。
     */
    private void installTapForwarding(@NonNull ClassLoader classLoader) throws ClassNotFoundException {
        Class<?> launcher = classLoader.loadClass(Constants.SUBSCREEN_LAUNCHER_ACTIVITY_CLASS);
        Method dispatch = findDeclaredMethod(launcher, "dispatchTouchEvent", android.view.MotionEvent.class);
        module.hookMethodIfPresent(dispatch, "SubScreenLauncher#dispatchTouchEvent", chain -> {
            Object arg = chain.getArgs().isEmpty() ? null : chain.getArgs().get(0);
            if (arg instanceof android.view.MotionEvent) trackTap((android.view.MotionEvent) arg);
            return chain.proceed();
        });
    }

    private void trackTap(@NonNull android.view.MotionEvent event) {
        switch (event.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                tapTarget = widgetAt(event.getRawX(), event.getRawY());
                tapDownX = event.getRawX();
                tapDownY = event.getRawY();
                tapDownTime = event.getEventTime();
                break;
            case android.view.MotionEvent.ACTION_MOVE:
                if (tapTarget != null) {
                    int slop = android.view.ViewConfiguration.get(tapTarget.getContext()).getScaledTouchSlop();
                    if (Math.abs(event.getRawX() - tapDownX) > slop || Math.abs(event.getRawY() - tapDownY) > slop) {
                        tapTarget = null;
                    }
                }
                break;
            case android.view.MotionEvent.ACTION_UP: {
                AppWidgetHostView target = tapTarget;
                tapTarget = null;
                if (target == null || event.getEventTime() - tapDownTime
                        > android.view.ViewConfiguration.getLongPressTimeout()) break;
                if (widgetAt(event.getRawX(), event.getRawY()) != target) break;
                float x = tapDownX;
                float y = tapDownY;
                mainHandler.post(() -> sendTap(target, x, y));
                break;
            }
            case android.view.MotionEvent.ACTION_CANCEL:
                tapTarget = null;
                break;
            default:
                break;
        }
    }

    @Nullable
    private AppWidgetHostView widgetAt(float rawX, float rawY) {
        synchronized (hostViews) {
            android.graphics.Rect rect = new android.graphics.Rect();
            for (AppWidgetHostView view : hostViews.keySet()) {
                if (view == null || !view.isShown() || !view.getGlobalVisibleRect(rect)) continue;
                if (rect.contains(Math.round(rawX), Math.round(rawY))) return view;
            }
        }
        return null;
    }

    private static void sendTap(@NonNull View target, float rawX, float rawY) {
        int[] location = new int[2];
        target.getLocationOnScreen(location);
        float x = rawX - location[0];
        float y = rawY - location[1];
        long now = android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent down = android.view.MotionEvent.obtain(now, now,
                android.view.MotionEvent.ACTION_DOWN, x, y, 0);
        android.view.MotionEvent up = android.view.MotionEvent.obtain(now, now + 50,
                android.view.MotionEvent.ACTION_UP, x, y, 0);
        try {
            target.dispatchTouchEvent(down);
            target.dispatchTouchEvent(up);
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    /** 小部件点开的应用放到主屏：背屏太小，而且大多数应用在背屏上显示不正常。 */
    private void installLaunchOnMainDisplay() throws ClassNotFoundException {
        Class<?> response = Class.forName("android.widget.RemoteViews$RemoteResponse");
        Method launchOptions = findDeclaredMethod(response, "getLaunchOptions", View.class);
        module.hookMethodIfPresent(launchOptions, "RemoteResponse#getLaunchOptions", chain -> {
            Object result = chain.proceed();
            Object view = chain.getArgs().isEmpty() ? null : chain.getArgs().get(0);
            if (!(result instanceof android.util.Pair) || !(view instanceof View) || !isInModuleWidget((View) view)) {
                return result;
            }
            android.util.Pair<?, ?> pair = (android.util.Pair<?, ?>) result;
            android.app.ActivityOptions options = pair.second instanceof android.app.ActivityOptions
                    ? (android.app.ActivityOptions) pair.second : android.app.ActivityOptions.makeBasic();
            options.setLaunchDisplayId(android.view.Display.DEFAULT_DISPLAY);
            return android.util.Pair.create(pair.first, options);
        });
    }

    private boolean isInModuleWidget(@NonNull View view) {
        synchronized (hostViews) {
            for (View p = view; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
                if (p instanceof AppWidgetHostView && hostViews.containsKey(p)) return true;
            }
        }
        return false;
    }

    /**
     * 小部件展开用的 Context：同一块屏幕、同一主题，但不带 AppCompat 布局工厂
     * （背屏中心的 Activity 装了它，RemoteViews 展开时 TextView 会变成 AppCompatTextView，
     * 随后 setBackgroundResource 等调用被拒绝，整个小部件显示「无法添加微件」）。
     */
    @NonNull
    private static Context widgetContext(@NonNull Context context) {
        try {
            Context app = context.getApplicationContext();
            if (app == null) return context;
            Context base = context.getDisplay() != null ? app.createDisplayContext(context.getDisplay()) : app;
            Context themed = new android.view.ContextThemeWrapper(base, android.R.style.Theme_DeviceDefault);
            themed.getTheme().setTo(context.getTheme());
            return themed;
        } catch (Throwable error) {
            return context;
        }
    }
}
