package com.shiguang.baby.data.baidu

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.shiguang.baby.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class BaiduAuthRepository(
    private val context: Context,
    private val tokenStore: BaiduTokenStore,
    private val http: OkHttpClient = defaultClient()
) {
    private val refreshMutex = Mutex()
    private val _isLoggedIn = MutableStateFlow(tokenStore.isLoggedIn())
    val isLoggedIn: StateFlow<Boolean> = _isLoggedIn.asStateFlow()

    private val _displayName = MutableStateFlow(tokenStore.load()?.displayName)
    val displayName: StateFlow<String?> = _displayName.asStateFlow()

    private val _authEvents = MutableSharedFlow<AuthEvent>(extraBufferCapacity = 4)
    val authEvents: SharedFlow<AuthEvent> = _authEvents.asSharedFlow()

    fun hasCredentials(): Boolean =
        BuildConfig.BAIDU_APP_KEY.isNotBlank() && BuildConfig.BAIDU_SECRET_KEY.isNotBlank()

    fun buildAuthorizeUrl(): String {
        val redirect = Uri.encode(BuildConfig.BAIDU_REDIRECT_URI)
        return "https://openapi.baidu.com/oauth/2.0/authorize" +
            "?response_type=code" +
            "&client_id=${BuildConfig.BAIDU_APP_KEY}" +
            "&redirect_uri=$redirect" +
            "&scope=basic,netdisk" +
            "&display=mobile"
    }

    fun openLogin(activityContext: Context = context) {
        val url = buildAuthorizeUrl()
        try {
            val tabs = CustomTabsIntent.Builder().build()
            tabs.launchUrl(activityContext, Uri.parse(url))
        } catch (_: Exception) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(intent)
        }
    }

    fun handleOAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "shiguang" || data.host != "baidu") return
        val code = data.getQueryParameter("code")
        val error = data.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            _authEvents.tryEmit(AuthEvent.Error("授权失败: $error"))
            return
        }
        if (!code.isNullOrBlank()) {
            _authEvents.tryEmit(AuthEvent.CodeReceived(code))
        }
    }

    suspend fun exchangeCode(code: String): Result<BaiduTokens> = withContext(Dispatchers.IO) {
        try {
            val body = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("client_id", BuildConfig.BAIDU_APP_KEY)
                .add("client_secret", BuildConfig.BAIDU_SECRET_KEY)
                .add("redirect_uri", BuildConfig.BAIDU_REDIRECT_URI)
                .build()
            val req = Request.Builder()
                .url("https://openapi.baidu.com/oauth/2.0/token")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(Exception("换取 token 失败: HTTP ${resp.code}"))
                }
                val o = JSONObject(text)
                if (o.has("error")) {
                    return@withContext Result.failure(
                        Exception(o.optString("error_description", o.optString("error")))
                    )
                }
                val access = o.getString("access_token")
                val refresh = o.optString("refresh_token", "")
                val expiresIn = o.optLong("expires_in", 2592000L)
                val tokens = BaiduTokens(
                    accessToken = access,
                    refreshToken = refresh,
                    expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L - 60_000L,
                    displayName = null
                )
                tokenStore.save(tokens)
                _isLoggedIn.value = true
                runCatching { fetchAndCacheUserName(access) }
                Result.success(tokenStore.load() ?: tokens)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getValidAccessToken(): String = withContext(Dispatchers.IO) {
        val current = tokenStore.load() ?: throw NeedBaiduLogin()
        if (System.currentTimeMillis() < current.expiresAtMs - 30_000L) {
            return@withContext current.accessToken
        }
        if (current.refreshToken.isBlank()) throw NeedBaiduLogin()
        refreshMutex.withLock {
            // 双检：等锁期间可能已被其他协程刷新完毕
            val latest = tokenStore.load() ?: throw NeedBaiduLogin()
            if (System.currentTimeMillis() < latest.expiresAtMs - 30_000L) {
                return@withContext latest.accessToken
            }
            refresh(latest.refreshToken)
        }
    }

    private fun refresh(refreshToken: String): String {
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", BuildConfig.BAIDU_APP_KEY)
            .add("client_secret", BuildConfig.BAIDU_SECRET_KEY)
            .build()
        val req = Request.Builder()
            .url("https://openapi.baidu.com/oauth/2.0/token")
            .post(body)
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                tokenStore.clear()
                _isLoggedIn.value = false
                throw NeedBaiduLogin()
            }
            val o = JSONObject(text)
            if (o.has("error")) {
                tokenStore.clear()
                _isLoggedIn.value = false
                throw NeedBaiduLogin()
            }
            val access = o.getString("access_token")
            val refresh = o.optString("refresh_token", refreshToken)
            val expiresIn = o.optLong("expires_in", 2592000L)
            val name = tokenStore.load()?.displayName
            tokenStore.save(
                BaiduTokens(
                    accessToken = access,
                    refreshToken = refresh,
                    expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L - 60_000L,
                    displayName = name
                )
            )
            _isLoggedIn.value = true
            return access
        }
    }

    private fun fetchAndCacheUserName(accessToken: String) {
        val req = Request.Builder()
            .url("https://pan.baidu.com/rest/2.0/xpan/nas?method=uinfo&access_token=$accessToken")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return
            val o = JSONObject(text)
            val name = o.optString("baidu_name").ifBlank { o.optString("netdisk_name") }
            if (name.isNotBlank()) {
                val cur = tokenStore.load() ?: return
                tokenStore.save(cur.copy(displayName = name))
                _displayName.value = name
            }
        }
    }

    fun logout() {
        tokenStore.clear()
        _isLoggedIn.value = false
        _displayName.value = null
    }

    fun refreshLoginState() {
        val t = tokenStore.load()
        _isLoggedIn.value = t != null
        _displayName.value = t?.displayName
    }

    sealed class AuthEvent {
        data class CodeReceived(val code: String) : AuthEvent()
        data class Error(val message: String) : AuthEvent()
    }

    class NeedBaiduLogin : Exception("需要重新登录百度网盘")

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
