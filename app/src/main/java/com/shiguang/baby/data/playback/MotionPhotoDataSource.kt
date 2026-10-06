@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.shiguang.baby.data.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException

/**
 * 让 ExoPlayer 以为在读一个从字节 0 开始的 MP4，
 * 实际读取映射到主文件 [baseOffset, baseOffset+videoLength) 区间。
 * 用于动态照片：内嵌短视频是 JPEG/HEIC 文件中的一段字节。
 *
 * 包装一个 upstream DataSource（如 DefaultDataSource，可处理 content:// URI），
 * 在 open 时把 ExoPlayer 的媒体内 position 映射成文件字节 position。
 *
 * videoLength == C.LENGTH_UNSET 时读到文件尾（解析失败或未知长度的兜底）。
 */
class MotionPhotoDataSource private constructor(
    private val upstream: DataSource,
    private val baseOffset: Long,
    private val videoLength: Long
) : DataSource {

    override fun open(dataSpec: DataSpec): Long {
        val mediaPos = dataSpec.position
        val filePos = baseOffset + mediaPos
        val mappedLen: Long = if (videoLength != C.LENGTH_UNSET.toLong()) {
            val remaining = videoLength - mediaPos
            if (remaining <= 0) throw IOException("动态照片视频区间已耗尽")
            if (dataSpec.length == C.LENGTH_UNSET.toLong()) remaining else minOf(dataSpec.length, remaining)
        } else {
            dataSpec.length
        }
        val mapped = dataSpec.buildUpon()
            .setPosition(filePos)
            .setLength(mappedLen)
            .build()
        return upstream.open(mapped)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun close() {
        upstream.close()
    }

    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    class Factory(
        private val upstream: DataSource.Factory,
        private val baseOffset: Long,
        private val videoLength: Long
    ) : DataSource.Factory {
        override fun createDataSource(): MotionPhotoDataSource =
            MotionPhotoDataSource(upstream.createDataSource(), baseOffset, videoLength)
    }
}
