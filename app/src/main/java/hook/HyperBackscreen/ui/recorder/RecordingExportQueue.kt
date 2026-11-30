package hook.HyperBackscreen.ui.recorder

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/** 计入排队中和写入中的视频，供前台服务判定何时结束。 */
internal class RecordingExportQueue(private val worker: Executor) {
    private val count = MutableStateFlow(0)
    val pending: StateFlow<Int> = count

    fun submit(export: () -> Unit) {
        count.update { it + 1 }
        try {
            worker.execute {
                try {
                    export()
                } finally {
                    count.update { it - 1 }
                }
            }
        } catch (error: RejectedExecutionException) {
            count.update { it - 1 }
            throw error
        }
    }
}
