package com.shiguang.baby.data.share

import java.io.File
import java.io.OutputStream

internal fun writePosterFile(file: File, write: (OutputStream) -> Unit): File {
    try {
        file.outputStream().use(write)
        return file
    } catch (failure: Throwable) {
        file.delete()
        throw failure
    }
}
