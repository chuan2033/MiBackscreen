<p align="center">
  <img src="icon.png" alt="Farside" width="140">
</p>
<h1  align="center">Farside</h1>

<p  align="center">
  <a href="./README_EN.md">English</a> · <a href="https://github.com/chuan2033/Farside">项目主页</a>
</p>

<p  align="center">
 小米 17 Pro 系列的背屏增强模块，基于 Modern Xposed（LSPosed）。<br>
 背屏小部件、实时歌词、录屏与投屏，并同步 18 Pro Max 的背屏个性化和应用卡。
</p>

<p  align="center">
  <a href="https://github.com/chuan2033/Farside/releases"><img alt="GitHub Release" src="https://img.shields.io/github/v/release/chuan2033/Farside?display_name=release"></a>
 <a href="https://github.com/chuan2033/Farside/stargazers"><img alt="GitHub Repo stars" src="https://img.shields.io/github/stars/chuan2033/Farside?style=flat"></a>
 <a href="https://github.com/chuan2033/Farside/issues"><img alt="GitHub Issues" src="https://img.shields.io/github/issues/chuan2033/Farside"></a>
  <a href="https://developer.android.com/"><img src="https://img.shields.io/badge/Android-16%2B-3DDC84?logo=android&logoColor=white" alt="Android"></a>
 <a href="https://github.com/LSPosed/LSPosed"><img src="https://img.shields.io/badge/Framework-LSPosed%20%2F%20Xposed-5C6BC0" alt="Framework"></a>
</p>

## 功能

| 功能 | 默认 | 说明 |
| --- | --- | --- |
| 背屏电量环 | 关 | 沿摄像头轮廓显示电量，每 1% 更新；充电绿、低电红、其余白 |
| 18 Pro 功能 | 开 | AI 背屏入口、机型与下载适配、应用卡解锁、智能助理应用卡商店适配、AI 索引同步 |
| 禁用长按切换壁纸 | 开 | 长按不进编辑 |
| 定时切换背屏壁纸 | 关 | 每 1 / 5 / 15 分钟按列表循环；AOD 可见时计时 |
| 移除壁纸数量限制 | 开 | 解除主题商店 15 张限制 |
| 背屏应用卡 / 移除数量限制 | 开 / 开 | 上滑列表显示 Farside 卡片，点击开快捷面板 |
| 修复背屏壁纸应用 | 关 | 修复资源访问与应用状态同步 |
| 禁用背屏保护提示 | 关 | 拦截「先熄灭正屏」的提示 |
| 按应用禁用双击唤醒 | 关，名单为空 | 功能页选应用；关开关保留名单 |
| 背屏息屏时间 | 跟随系统 | 一直亮屏或 1 / 3 / 5 / 10 / 30 分钟后息屏，只作用于背屏 |
| 游戏时保持背屏常亮 | 关 | 横屏游戏时系统会关背屏，开启后保持常亮，增加耗电发热 |
| 定时关闭背屏 | 关 | 每天时间窗内黑屏或息屏，不被通知、双击点亮，到点恢复 |
| 配置备份 / 恢复 | — | 导出全部设置到存储根目录 `Farside-config.json`，可读回 |
| 人脸录入兼容 | 关 | AI 陪伴要求录入人脸时打开 |
| 主题商店模块入口 | 开 | 妙享背屏设置页显示入口 |

外观支持系统/浅色/深色、动态取色、普通/悬浮底栏、液态玻璃（后两者默认关）。功能页角标显示已开启数量（1–12），可在设置里隐藏。

电量环按 popsicle 的 976 × 596 校准，颜色优先读 SystemUI 电池资源；离开背屏桌面释放绘制层。18 Pro 总开关切换会请求重启背屏、主题商店和智能助理。

## 安装

- Android 16+（API 36），LSPosed 或兼容 Modern Xposed 的框架。
- Hook 依赖宿主类与方法签名，系统或宿主更新后需重新核验。实测机型：小米 17 Pro Max（popsicle / 2509FPN0BC），HyperOS 4。

启用模块并勾选 4 个作用域，重启手机：

| 作用域 | 用途 |
| --- | --- |
| `system` | 背屏保护提示、双击唤醒拦截、息屏时间、游戏保持亮、定时关闭 |
| `com.xiaomi.subscreencenter` | 长按、壁纸轮换、应用卡与快捷面板 |
| `com.android.thememanager` | 壁纸数量/应用、设置入口、AI 与人脸兼容 |
| `com.miui.personalassistant` | 智能助理的背屏应用卡商店适配 |

「重启作用域」含系统、背屏、主题商店和智能助理；勾选系统会整机重启。主页「已激活」只表示服务已连接，不证明 Hook 成功。

若提示 `vendor.display.builtin_presentation=0`，检查隐藏背屏/防屏幕共享类模块。

## 反馈

复现后立即在「主页 → 日志」生成反馈 ZIP（需 root），经检查后通过 [Issues](https://github.com/chuan2033/Farside/issues) 附上复现步骤与版本。包内含配置、日志与设备信息，分享前先看一遍。

## 构建

JDK 21、Android SDK 37、Build Tools 37.0.0、Gradle 9.6.0（Wrapper）。配置 `JAVA_HOME` 与 `local.properties` 的 `sdk.dir`：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --offline --console=plain
.\gradlew.bat :app:assembleRelease --offline --console=plain
```

Linux / macOS 用 `./gradlew` 代替 `.\gradlew.bat`，参数相同。

无依赖缓存时去掉 `--offline`。Release 签名从 `local.properties` 或环境变量读 `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_PASSWORD`（可选 `RELEASE_KEY_ALIAS`，默认 `hyperbackscreen`），未配置则输出未签名包。覆盖安装须同证书。

公告、检查更新与版本历史走 Aegis 后端，参数放在根目录的 `aegis.properties`（不进 git，按 `aegis.properties.example` 填 `baseUrl` 与 `appKey`）。没有这个文件时这三项功能关闭，Release 构建会直接终止。

## 项目结构

```
app/                         LSPosed 模块（App + Hook，同一个 APK）
  src/main/java/hook/HyperBackscreen/
    app/                     Application：绑定 Xposed 服务、启动时对齐偏好
    bridge/                  偏好桥接（App ↔ 各作用域）、Provider、诊断日志
    common/                  常量与纯逻辑，App 和 Hook 共用
    model/                   偏好取值类型（息屏时间、换壁纸间隔 / 顺序、定时关屏）
    hook/                    Hook 入口 ModuleMain（只做分发）
      system/                system_server：息屏时间、双击唤醒、定时关屏、游戏保持亮、应用投放到背屏
      subscreen/             背屏中心：长按、应用卡上限、快捷面板入口、自动换壁纸、视频壁纸续播 / 声音、歌词 Hook 点
      appindex/              appInfo.json 应用卡索引读写与跨进程锁、模块应用卡资源
      theme/                 主题商店：下载与设备适配、设置页入口、应用流程资源修复、背屏视频导入限制 / 音轨
      assistant/             智能助理：背屏应用卡商店
      target/                DexKit 结构定位（混淆名随宿主版本变化）
      util/                  反射与文件工具
    panel/                   注入背屏中心的快捷面板（原生 View）
    batteryring/             背屏电量环：几何 / 布局 / 配色与注入的 View
    lyric/                   背屏实时歌词：SuperLyric 订阅（3.x / 4.x）与音乐卡片歌手行写入
    tile/                    控制中心磁贴（投到背屏）
    ui/                      模块 App 的 Compose 界面（按页面分包）
  src/debug/                 仅 Debug 包含的宿主探针
  src/test/                  单元测试，包结构与 main 对应
ksu-module/                  背屏附加资源模块（KernelSU / Magisk）
  packaging/                 模块脚本与 WebUI
  tools/                     构建、校验与设备诊断脚本
```

## 附加资源模块

`ksu-module/` 是配套的 KernelSU / Magisk 模块，把 18 Pro Max 的背屏个性化与应用卡资源同步到本机。资源从 ROM 里提取、构建时才打包，仓库只保存脚本；`analysis/`、`archive/`、`out/*.zip` 等含小米文件的目录只留在本地，交付包作为 Release 附件发布。构建与校验方法见 [ksu-module/README.md](ksu-module/README.md)。

## 许可证

[GPL-3.0](LICENSE)。不同固件可能存在兼容问题，请按已验证范围使用。

| 项目 | 许可证 | 用途 |
| --- | --- | --- |
| [Miuix](https://github.com/compose-miuix-ui/miuix) | Apache-2.0 | Compose UI、导航及模糊 |
| [AndroidX](https://developer.android.com/jetpack/androidx) | Apache-2.0 | Activity、Compose、生命周期 |
| [Modern Xposed](https://central.sonatype.com/artifact/io.github.libxposed/api/102.0.0) | Apache-2.0 | Hook API |
| [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) | Apache-2.0 | 本地玻璃效果来源 |
| [KernelSU](https://github.com/tiann/KernelSU) | GPL-3.0 | 悬浮底栏实现参考 |
