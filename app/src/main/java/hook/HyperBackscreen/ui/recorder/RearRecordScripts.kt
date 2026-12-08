package hook.HyperBackscreen.ui.recorder

import java.io.File

/**
 * 录屏用到的 root shell 脚本（纯字符串拼装，便于单元测试）。脚本经 stdin 交给 su，
 * 片段保存在模块的私有目录，文件名由模块生成。
 */
internal object RearRecordScripts {
    /** 所有片段共用的录制时长上限。 */
    const val MAX_DURATION_SECONDS = 180L
    const val WAKE_INTERVAL_SECONDS = 5

    const val UID_MARKER = "__FARSIDE_UID__"
    const val DISPLAY_MARKER = "__FARSIDE_DISPLAY__"
    const val SURFACE_FLINGER_MARKER = "__FARSIDE_SURFACEFLINGER__"
    val RESOLVE = """echo "$UID_MARKER=${'$'}(id -u)"
echo "$DISPLAY_MARKER"
dumpsys display 2>/dev/null | grep -F 'DisplayInfo{'
echo "$SURFACE_FLINGER_MARKER"
dumpsys SurfaceFlinger --display-id 2>/dev/null
"""

    /** 录屏脚本。id 都来自解析结果（纯数字），这里再校验一次，防止任何意外字符进入脚本。 */
    fun record(ids: RearDisplayIds, output: File, limitSeconds: Long): String {
        require(ids.physicalId.matches(Regex("\\d{1,20}"))) { "bad physical id" }
        require(limitSeconds in 1..MAX_DURATION_SECONDS)
        val path = shellPath(output)
        val wake = "input -d ${ids.logicalId} keyevent KEYCODE_WAKEUP >/dev/null 2>&1"
        return buildString {
            appendLine(wake)
            appendLine("sleep 1")
            appendLine("echo $$")
            // 后台保活：screenrecord（exec 后与本 shell 同 pid）还在就每隔几秒唤醒一次背屏。
            appendLine(
                "( while sleep $WAKE_INTERVAL_SECONDS && kill -0 $$ 2>/dev/null; do $wake; done ) " +
                        "</dev/null >/dev/null 2>&1 &"
            )
            appendLine(
                "exec screenrecord --display-id ${ids.physicalId} " +
                        "--time-limit $limitSeconds $path"
            )
        }
    }

    private fun shellPath(file: File) = "'" + file.absolutePath.replace("'", "'\\''") + "'"

    fun returnSegment(output: File, uid: Int): String {
        require(uid > 0)
        return "chown $uid ${shellPath(output)}\n"
    }

    fun signal(pid: Int, signal: String): String =
        "[ \"$(cat /proc/$pid/comm 2>/dev/null)\" = screenrecord ] && kill -$signal $pid\n"
}
