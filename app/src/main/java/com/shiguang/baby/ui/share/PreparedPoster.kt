package com.shiguang.baby.ui.share

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/** 分享文件与屏幕预览一起交付，避免解码失败后仍替换了分享文件。 */
internal data class PreparedPoster<T>(val file: File, val preview: T)

internal suspend fun <T> preparePoster(
    create: suspend () -> File,
    decode: suspend (File) -> T
): PreparedPoster<T> {
    val caller = currentCoroutineContext()
    caller.ensureActive()
    // 本地渲染会跨 dispatcher 且不可中断；先接回文件，再处理取消，防止返回时丢失待清理文件。
    return withContext(NonCancellable) {
        val candidate = create()
        try {
            caller.ensureActive()
            val preview = decode(candidate)
            caller.ensureActive()
            PreparedPoster(candidate, preview)
        } catch (failure: Throwable) {
            candidate.delete()
            throw failure
        }
    }
}
