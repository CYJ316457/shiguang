package com.shiguang.baby.domain.p2p

/** 头像固定同步标识。 */
const val AVATAR_UUID = "baby-avatar"

/** 头像同步元信息。 */
data class AvatarMeta(
    val contentHash: String?,
    val extension: String,
    val updatedAt: Long,
    val fileName: String
)
