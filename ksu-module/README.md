# Farside 背屏附加资源模块（ksu-module）

Farside 附加模块的打包工程，产出 zip 模块包（支持 **KernelSU 系**与 **Magisk 系**管理器，APatch 未支持；判据见主仓交接文档 6.2）。

位于主仓的 `ksu-module/` 目录下，**源码与工具脚本受 git 管理**；二进制产物与逆向材料（`analysis/`、`rom_assets/`、`archive/`、`out/*.zip`、`out/*.apk`、`out/screenshots/`）被 `.gitignore` 排除，只留在本地，交付走 GitHub Release 附件。下文路径都相对主仓根目录。

模块 id `mibackscreen_18_personalization`（**不改**，改名会断升级链），显示名「Farside 背屏附加资源」。源码目录名 `farside_18_personalization` 不进模块包，与 id 无关。
版本以 `ksu-module/packaging/farside_18_personalization/module.prop` 的 `version` / `versionCode` 为准（当前是 `1.6` / `21`），输出名规则 `Farside_v<version>.zip`。

小米 17 Pro Max 从 OS4.0.10.0 内测起系统自带 18 Pro 系列背屏功能和这些资源，这类系统上不需要安装本模块；更早的系统继续用它补充资源。模块停留在 `1.6`。

## 目录

| 目录 | 内容 |
| --- | --- |
| `packaging/farside_18_personalization/` | **模块源码**：`module.prop`、`customize.sh`、`post-fs-data.sh` / `service.sh` / `uninstall.sh` / `action.sh`、`appinfo_txn.sh` / `appinfo_utils.sh`（appInfo.json 事务读改写）、`lib.sh`、`status.sh`（诊断面板）、`fix-*.sh` / `clear-reareye.sh` / `logpack.sh`、`webroot/`（面板前端）。改功能的唯一入口。`mibackscreen_resources/`、`appcard_entries/`、`appcard_appInfo_patch.json` 与 `META-INF/` 不在源码里，由构建脚本从 ROM 生成 |
| `rom_assets/`（仅本地） | **18 Pro Max 规范化增量资源**（当前 `OS4.0.31.0.XEOCNXM`，不进库）：`manifest.json`（清单与逐文件 SHA-256）以及 `product/` 下 14 套新增壁纸、6 套应用卡与 3 份模板。作为构建与校验脚本的默认 `-RomRoot` |
| `tools/` | 构建与校验脚本（见下）；设备诊断用模块自带的状态面板（`status.sh`） |
| `device_popsicle_template/` | 测试机 `popsicle` 的原生模板快照（`normal` / `default` 的 `rearScreen.json`）。构建与校验以其中的 `normal` 为基准：18 Pro Max 模板里不在它里面的条目由模块提供 |
| `out/` | 构建输出目录：`Farside_v<version>.zip`（不进库）。APK 产物只认主仓 `app/build/outputs/apk/release/app-release.apk`，不往这里复制 |
| `analysis/`（仅本地） | 逆向分析产物：智能助理 `personalassistant` 的 `base.apk` + 手挑的关键类，属于小米的代码，不进库 |
| `archive/`（仅本地） | 历史包回滚底本，不属于交付链，不进库 |

## 常用命令

以下命令都在主仓根目录执行。

构建（PowerShell 7 `pwsh`；Windows PowerShell 5.1 按 GBK 读无 BOM 脚本，会解析失败；`-RomRoot` 默认指向 `ksu-module\rom_assets`，换新 ROM 时可显式传入外部解包目录）：

```powershell
pwsh -NoProfile -ExecutionPolicy Bypass -File .\ksu-module\tools\build_personalization_module.ps1 `
  -StageRoot .\.tmp\stage
```

从新 ROM 解包目录刷新 `ksu-module/rom_assets/` 并校验逐文件哈希：

```powershell
python ksu-module/tools/sync_rom_assets.py --rom-root <ROM 解包目录> --rom-version <ROM 版本号>
python ksu-module/tools/sync_rom_assets.py --verify
```

校验（包名按 `module.prop` 的 version 拼；`-RomRoot` 默认指向 `ksu-module\rom_assets`）：

```powershell
pwsh -NoProfile -ExecutionPolicy Bypass -File .\ksu-module\tools\validate_personalization_module.ps1 `
  -ZipPath .\ksu-module\out\Farside_v<version>.zip
```

装到设备（**装完必须重启**，管理器不会自动补跑 late_start 服务）：

```bash
adb push ksu-module/out/Farside_v<version>.zip /data/local/tmp/
adb shell su -c 'ksud module install /data/local/tmp/Farside_v<version>.zip'
adb reboot
```

## tools/ 一览

**构建 / 校验**

| 文件 | 用途 |
| --- | --- |
| `build_personalization_module.ps1` | 从指定 ROM 构建最终 zip：复制模块脚本与 webroot 并统一成「UTF-8 无 BOM + LF」，生成补充模板（normal 为完整的 18 Pro Max 模板，模块提供的条目改写到 data-root 并复制资源）、`appcard_entries/`，以及 Magisk 安装器 `META-INF/com/google/android/update-binary`（官方 module_installer）/ `updater-script`（`#MAGISK`） |
| `validate_personalization_module.ps1` | 校验包结构（含 `appinfo_txn.sh`、`META-INF`）、脚本权限、原始字节里无 BOM / CR、JSON、补充模板（基准条目保留 ROM 路径，其余条目指向 data-root）、资源引用、ROM 文件哈希，以及 `module.prop` 的 id / version / versionCode（期望值读打包源文件，升版本只改 `module.prop`） |
| `repack_from_previous.py` | 不需要 ROM 和 PowerShell：沿用上一版交付包里的 ROM 产物，换上当前脚本重新打包并按上面的规则校验（ROM 哈希改为与上一版逐字节比对）。只适用于 ROM 没变、只改了脚本 / webroot / module.prop 的情况。用法：`python ksu-module/tools/repack_from_previous.py --base <上一版模块包路径>` |
| `sync_rom_assets.py` | 从 18 Pro Max ROM 解包目录提取规范化的增量背屏资源（14 套新增壁纸、6 套应用卡、3 份模板）到 `ksu-module/rom_assets/` 并生成 `manifest.json`；加 `--verify` 可逐文件校验 `rom_assets/` 哈希 |

## 运行时约定（改脚本前先看）

- **appInfo.json 与 LSPosed 模块共用一把锁**：`appInfo.json` 同目录的 `appInfo.json.mibackscreen.lockd`，`mkdir` 成功即持有、删目录即释放，mtime 超过 30 秒视为陈旧。shell 侧只在「读指纹 → 改 → mv 提交 → 回读校验」这一段持有（`appinfo_utils.sh` 的 `appinfo_locked_call`），最多等 30 秒。两边的协议必须一起改。
- **改写 appInfo.json 前后做不变量校验**：括号配平、`"resId"` 个数与顶层对象数符合预期（新增 +1、替换不变、删除减相应数量），不符就不提交。临时文件建在 config 目录里（`appInfo.json.mibackscreen.sh.<pid>.<op>.tmp`）。
- **post-fs-data 只做轻量清理**（陈旧锁、残留临时文件），资源同步只在 `service.sh` 里做；资源没变（签名 + 清单一致）就跳过复制。
- **卸载只走 remove_owned / restore_modified**；清理失败时保留状态目录与 data-root，写 `UNINSTALL_INCOMPLETE`，并在状态目录的 `uninstall_retry/` 留一份可手动重跑的卸载脚本。
