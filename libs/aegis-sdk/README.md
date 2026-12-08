# aegis-sdk

`src/` 是 Aegis 后端仓库官方 Kotlin SDK 的逐字节副本，不是 Farside 自己的代码。

| | |
|---|---|
| 上游仓库 | `MiChongs/aegis` |
| 上游路径 | `sdk/kotlin/src/main` |
| 复制自提交 | `0c9028c`（2026-12-07） |
| 该提交下最后改动 SDK 的提交 | `8cdbc6d`（2026-12-06） |

上游没有发布到 Maven，也没有 Gradle Wrapper；用 `includeBuild` 会把 Farside 绑在某台机器的绝对路径上，
所以复制成子项目，Farside 能独立构建。

只有 `build.gradle` 与上游不同：Java / Kotlin 目标改为 21，kotlinx-serialization 与 app 共用 1.11.0。

同步上游时整目录替换 `src/main/kotlin`，再更新上表的两个提交号。
