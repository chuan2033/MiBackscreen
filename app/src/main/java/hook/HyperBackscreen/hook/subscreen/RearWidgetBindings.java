package hook.HyperBackscreen.hook.subscreen;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;
import android.widget.FrameLayout;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;

import hook.HyperBackscreen.common.Constants;
import hook.HyperBackscreen.bridge.PrefsBridge;
import hook.HyperBackscreen.common.RearWidgetList;
import hook.HyperBackscreen.hook.ModuleMain;

/** 背屏中心当前用户的部件实例。面板与视图可以重建，绑定由系统和宿主共同保存。 */
final class RearWidgetBindings extends AppWidgetHost {
    private static final int HOST_ID = 0x4D425357;
    private final AppWidgetManager manager;
    private final AtomicFile records;
    private final ModuleMain module;
    private final Consumer<AppWidgetHostView> onViewCreated;
    private int attachedViews;

    RearWidgetBindings(Context context, ModuleMain module, Consumer<AppWidgetHostView> onViewCreated) {
        super(context, HOST_ID);
        manager = AppWidgetManager.getInstance(context);
        records = new AtomicFile(new File(context.getNoBackupFilesDir(), "mibackscreen-widget-ids.properties"));
        this.module = module;
        this.onViewCreated = onViewCreated;
    }

    private Properties load() throws IOException {
        Properties entries = new Properties();
        try (FileInputStream in = records.openRead()) {
            entries.load(in);
        } catch (FileNotFoundException missing) {
            if (records.getBaseFile().exists()) throw missing;
        }
        return entries;
    }

    private void save(Properties entries) throws IOException {
        FileOutputStream out = records.startWrite();
        try {
            entries.store(out, null);
            records.finishWrite(out);
        } catch (IOException | RuntimeException error) {
            records.failWrite(out);
            throw error;
        }
    }

    /** 只释放已从选择中移除、且属于当前模块宿主的实例。 */
    void retainSelected(List<String> selected) throws IOException {
        Properties entries = load();
        for (String key : entries.stringPropertyNames()) {
            if (selected.contains(key)) continue;
            int id = Integer.parseInt(entries.getProperty(key));
            if (owns(id)) {
                AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
                if (info != null && !key.equals(info.provider.flattenToString())) continue;
                deleteAppWidgetId(id);
            }
            entries.remove(key);
            save(entries);
        }
    }

    private boolean owns(int id) {
        return Arrays.stream(getAppWidgetIds()).anyMatch(owned -> owned == id);
    }

    private int resolve(ComponentName component) throws IOException {
        Properties entries = load();
        String key = component.flattenToString();
        String saved = entries.getProperty(key);
        Map<Integer, String> owned = new HashMap<>();
        for (int id : getAppWidgetIds()) {
            AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
            owned.put(id, info == null ? null : info.provider.flattenToString());
        }
        int existing = RearWidgetBindingPolicy.existingId(key, saved, owned);
        if (existing != 0) {
            // 进程可能在系统绑定成功后、记录写入前结束。
            if (saved == null) {
                entries.setProperty(key, Integer.toString(existing));
                save(entries);
            }
            module.log(Log.INFO, Constants.LOG_TAG, "Rear widget restored: " + key + " id=" + existing);
            return existing;
        }
        int id = allocateAppWidgetId();
        if (id <= 0) throw new IllegalStateException("Cannot allocate appWidgetId");
        try {
            if (!manager.bindAppWidgetIdIfAllowed(id, component)) {
                throw new IllegalStateException("Cannot bind " + key);
            }
            verifyProvider(id, component);
            entries.setProperty(key, Integer.toString(id));
            save(entries);
        } catch (IOException | RuntimeException error) {
            deleteAppWidgetId(id);
            throw error;
        }
        module.log(Log.INFO, Constants.LOG_TAG, "Rear widget bound: " + key + " id=" + id);
        return id;
    }

    private AppWidgetProviderInfo verifyProvider(int id, ComponentName component) {
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
        if (info == null || !component.equals(info.provider)) {
            throw new IllegalStateException("Widget provider unavailable for id=" + id);
        }
        return info;
    }

    @Override
    protected AppWidgetHostView onCreateView(Context context, int id, AppWidgetProviderInfo info) {
        RearWidgetHostView view = new RearWidgetHostView(context);
        onViewCreated.accept(view);
        return view;
    }

    FrameLayout page(Context context, ComponentName component) {
        return new FrameLayout(context) {
            private boolean listening;

            @Override protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                try {
                    // 面板切换动画可能在用户移除部件后再次挂接旧页面。
                    if (!RearWidgetList.parse(PrefsBridge.readRearAppWidgetsForHook(module))
                            .contains(component.flattenToString())) return;
                    int id = resolve(component);
                    if (attachedViews == 0) startListening();
                    attachedViews++;
                    listening = true;
                    addView(createView(context, id, verifyProvider(id, component)));
                } catch (RuntimeException | IOException error) {
                    module.log(Log.WARN, Constants.LOG_TAG, "Rear widget view unavailable: " + component, error);
                }
            }

            @Override protected void onDetachedFromWindow() {
                removeAllViews();
                if (listening) {
                    listening = false;
                    if (--attachedViews == 0) {
                        try {
                            stopListening();
                        } catch (RuntimeException error) {
                            Log.w(Constants.LOG_TAG, "Rear widget listener release failed", error);
                        } finally {
                            clearViews();
                        }
                    }
                }
                super.onDetachedFromWindow();
            }
        };
    }
}
