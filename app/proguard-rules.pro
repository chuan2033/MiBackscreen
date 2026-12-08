# Miuix / navigation
# Compose UI 按依赖自带的 consumer rules 正常收缩。
# miuix-nav 的 HomeRoute 使用编译期生成的 Kotlin Serialization serializer；
# 路由恢复不依赖反射，序列化库自带 consumer rules，无需全量 keep UI 类。

# Xposed module entry - MUST keep, LSPosed loads by class name
-keep class hook.HyperBackscreen.hook.ModuleMain { *; }
# ModuleMain 拆分出来的各作用域 Hook 类：原来这些代码都在 ModuleMain 里、随它整体 keep，
# 拆分后保持同样待遇（不改名、不内联），release 日志里的异常栈仍是可读的类名 / 方法名。
-keep class hook.HyperBackscreen.hook.system.SystemServerHooks { *; }
-keep class hook.HyperBackscreen.hook.subscreen.SubScreenCenterHooks { *; }
-keep class hook.HyperBackscreen.hook.appindex.SubscreenAppIndex { *; }
-keep class hook.HyperBackscreen.hook.theme.ThemeManagerHooks { *; }
-keep class hook.HyperBackscreen.hook.theme.ThemeResourceRepair { *; }
-keep class hook.HyperBackscreen.hook.assistant.PersonalAssistantHooks { *; }
# 背屏视频壁纸 / 实时歌词的 Hook 与宿主内状态，同样保留可读的异常栈。
-keep class hook.HyperBackscreen.hook.subscreen.RearVideoHooks { *; }
-keep class hook.HyperBackscreen.hook.subscreen.RearLyricHooks { *; }
-keep class hook.HyperBackscreen.hook.theme.RearVideoImportHooks { *; }
-keep class hook.HyperBackscreen.hook.subscreen.RearAppWidgetHooks { *; }
-keep class hook.HyperBackscreen.hook.subscreen.RearWidgetHostView { *; }
-keep class hook.HyperBackscreen.hook.settings.SettingsEntryHooks { *; }
-keep class hook.HyperBackscreen.lyric.** { *; }
# SuperLyricApi 4.0 编译时用的是 android.os.ServiceManager 的 compileOnly 桩，运行时由系统提供。
-dontwarn android.os.ServiceManager
# SuperLyricApi 4.0 的 WireCodec 用反射调用 Frame / Lyric / Line / State 等类的私有无参构造来解 v4 帧，
# 库自带的 consumer rules 只保留了 @Wire 字段，没保留这些构造：R8 会把它们删掉，背屏中心里每一帧都
# 报「Dropping malformed frame: Cannot instantiate kg0」被丢弃，背屏收不到歌词（debug 不混淆所以正常）。
# 库很小，整包保留，避免枚举 / 构造 / 字段任何一处再被裁掉。
-keep class com.hchen.superlyricapi.** { *; }
-keep class hook.HyperBackscreen.hook.util.HookReflection { *; }
-keep class hook.HyperBackscreen.bridge.** { *; }
-keep class hook.HyperBackscreen.common.Constants { *; }
-keep class hook.HyperBackscreen.app.** { *; }

# Xposed API - don't warn about missing classes
-dontwarn io.github.libxposed.**
-keep class io.github.libxposed.** { *; }

# Compose
-dontwarn androidx.compose.**

# Aegis SDK（libs/aegis-sdk）：按上游 README 保留 BouncyCastle 与 kotlinx.serialization 生成的序列化器。
-keep class org.bouncycastle.** { *; }
-keepclassmembers class dev.aegis.sdk.** { *** Companion; }
-keepclasseswithmembers class dev.aegis.sdk.** { kotlinx.serialization.KSerializer serializer(...); }
