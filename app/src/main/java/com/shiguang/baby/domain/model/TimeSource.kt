package com.shiguang.baby.domain.model

enum class TimeSource {
    EXIF,   // 拍摄时间（MediaStore/EXIF）
    FILE,   // 文件修改时间
    NOW,    // 降级为当前时间
    MANUAL  // 用户手动编辑
}
