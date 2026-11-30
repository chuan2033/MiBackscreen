package hook.HyperBackscreen.ui.recorder

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.FileUtils
import java.io.File
import java.io.FileDescriptor
import java.nio.ByteBuffer

internal data class RecordedSegment(val file: File, val durationMs: Long)

/** 检查视频轨道后原样复制 screenrecord 已经封装好的 MP4。 */
internal fun copyRearRecording(output: FileDescriptor, file: File) {
    file.inputStream().use { input ->
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(input.fd)
            extractor.selectTrack((0 until extractor.trackCount).first { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            })
            check(extractor.sampleTime >= 0)
        } finally {
            extractor.release()
        }
        input.channel.position(0)
        check(FileUtils.copy(input.fd, output) == input.channel.size())
    }
}

/** 按实际录制时长排列视频采样，静止画面延续到片段结束。 */
internal fun writeRearRecording(output: FileDescriptor, segments: List<RecordedSegment>) {
    val muxer = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    val info = MediaCodec.BufferInfo()
    var buffer = ByteBuffer.allocateDirect(256 * 1024)
    var outputTrack = -1
    var firstFormat: MediaFormat? = null
    var offsetUs = 0L
    try {
        for (segment in segments) {
            val extractor = MediaExtractor()
            try {
                segment.file.inputStream().use { extractor.setDataSource(it.fd) }
                val video = (0 until extractor.trackCount).first { index ->
                    extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
                }
                extractor.selectTrack(video)
                val format = extractor.getTrackFormat(video)
                val first = firstFormat
                if (first == null) {
                    muxer.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION, 0))
                    outputTrack = muxer.addTrack(format)
                    firstFormat = format
                    muxer.start()
                } else {
                    check(first.getString(MediaFormat.KEY_MIME) == format.getString(MediaFormat.KEY_MIME)
                        && first.getInteger(MediaFormat.KEY_WIDTH) == format.getInteger(MediaFormat.KEY_WIDTH)
                        && first.getInteger(MediaFormat.KEY_HEIGHT) == format.getInteger(MediaFormat.KEY_HEIGHT)
                        && first.getInteger(MediaFormat.KEY_ROTATION, 0) == format.getInteger(MediaFormat.KEY_ROTATION, 0)
                        && first.getByteBuffer("csd-0") == format.getByteBuffer("csd-0")
                        && first.getByteBuffer("csd-1") == format.getByteBuffer("csd-1"))
                }
                val firstUs = extractor.sampleTime
                check(firstUs >= 0 && extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                val endUs = segment.durationMs * 1000
                while (extractor.sampleTime >= 0 && extractor.sampleTime - firstUs < endUs) {
                    val size = Math.toIntExact(extractor.sampleSize)
                    if (buffer.capacity() < size) buffer = ByteBuffer.allocateDirect(size)
                    buffer.clear()
                    check(extractor.readSampleData(buffer, 0) == size)
                    val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                        MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    info.set(0, size, offsetUs + extractor.sampleTime - firstUs, flags)
                    muxer.writeSampleData(outputTrack, buffer, info)
                    extractor.advance()
                }
                offsetUs += endUs
            } finally {
                extractor.release()
            }
        }
        check(outputTrack >= 0 && offsetUs > 0)
        info.set(0, 0, offsetUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        muxer.writeSampleData(outputTrack, buffer, info)
        muxer.stop()
    } finally {
        muxer.release()
    }
}
