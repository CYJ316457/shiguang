package com.shiguang.baby.data.baidu

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

data class BaiduTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val displayName: String? = null
)

class BaiduTokenStore(private val context: Context) {

    private val prefs: SharedPreferences = createPrefs()

    /**
     * 加密 prefs 初始化，四层兜底：
     * 1. 直接成功；2. 首次失败（如部分 OEM 开机后 KeyStore 短暂不可用，属瞬态）无损重试一次；
     * 3. 仍失败视为 keyset 损坏，删库重建自愈；4. 再失败才降级明文（记日志留痕）。
     * 加密恢复成功时回收残留的明文 token（迁移后删除明文文件）。
     */
    private fun createPrefs(): SharedPreferences {
        fun createEncrypted(): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                ENC_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
        return try {
            createEncrypted()
        } catch (first: Exception) {
            android.util.Log.w(TAG, "加密存储首次初始化失败，无损重试一次", first)
            try {
                createEncrypted()
            } catch (second: Exception) {
                android.util.Log.w(TAG, "重试仍失败，删除疑似损坏的加密存储并重建", second)
                try {
                    context.deleteSharedPreferences(ENC_PREFS_NAME)
                    createEncrypted()
                } catch (third: Exception) {
                    // 明文兜底直接返回，不进入下方明文残留回收（否则会删掉正在使用的明文库）
                    android.util.Log.w(TAG, "加密存储不可用，回退明文保存 token", third)
                    return context.getSharedPreferences(PLAIN_PREFS_NAME, Context.MODE_PRIVATE)
                }
            }
        }.also { prefs ->
            runCatching {
                val plain = context.getSharedPreferences(PLAIN_PREFS_NAME, Context.MODE_PRIVATE)
                val access = plain.getString(KEY_ACCESS, null)
                val refresh = plain.getString(KEY_REFRESH, null)
                if (access.isNullOrBlank() || refresh.isNullOrBlank()) return@runCatching
                val migrated = prefs.edit()
                    .putString(KEY_ACCESS, access)
                    .putString(KEY_REFRESH, refresh)
                    .putLong(KEY_EXPIRES, plain.getLong(KEY_EXPIRES, 0L))
                    .putString(KEY_NAME, plain.getString(KEY_NAME, null))
                    .commit()
                if (!migrated) return@runCatching
                context.deleteSharedPreferences(PLAIN_PREFS_NAME)
                android.util.Log.i(TAG, "已将降级期间残留的明文 token 迁回加密存储并删除明文文件")
            }.onFailure { android.util.Log.w(TAG, "明文 token 残留回收失败，不影响本次初始化", it) }
        }
    }

    fun save(tokens: BaiduTokens) {
        prefs.edit()
            .putString(KEY_ACCESS, tokens.accessToken)
            .putString(KEY_REFRESH, tokens.refreshToken)
            .putLong(KEY_EXPIRES, tokens.expiresAtMs)
            .putString(KEY_NAME, tokens.displayName)
            .apply()
    }

    fun load(): BaiduTokens? {
        val access = prefs.getString(KEY_ACCESS, null) ?: return null
        val refresh = prefs.getString(KEY_REFRESH, null) ?: return null
        val expires = prefs.getLong(KEY_EXPIRES, 0L)
        val name = prefs.getString(KEY_NAME, null)
        if (access.isBlank() || refresh.isBlank()) return null
        return BaiduTokens(access, refresh, expires, name)
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    fun isLoggedIn(): Boolean = load() != null

    companion object {
        private const val KEY_ACCESS = "access_token"
        private const val KEY_REFRESH = "refresh_token"
        private const val KEY_EXPIRES = "expires_at"
        private const val KEY_NAME = "display_name"
        private const val ENC_PREFS_NAME = "baidu_tokens_enc"
        private const val PLAIN_PREFS_NAME = "baidu_tokens"
        private const val TAG = "BaiduTokenStore"
    }
}
