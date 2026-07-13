package com.shiguang.baby.domain.model

data class BabyInfo(
    val id: Long = 0,
    val uuid: String = "",
    val name: String = "我的宝宝",
    val birthDate: Long,
    val avatarUri: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
