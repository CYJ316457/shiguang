# 百度网盘 DNS 失败重试 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在百度网盘分片上传发生瞬时 DNS 解析失败时自动退避重试，并为最终失败提供中文提示和可抓取日志。

**Architecture:** 新增纯 Kotlin 的 `BaiduDnsRetry`，只识别异常链中的 `UnknownHostException`，按固定退避间隔重试。`BaiduPanClient` 在分片上传请求处调用该工具并写入 Logcat，其他百度接口、HTTP 错误和同步逻辑保持不变。

**Tech Stack:** Kotlin、Kotlin Coroutines、OkHttp、Android Log、JUnit 5 / kotlin-test

---

## 文件结构

- 新建 `app/src/main/java/com/shiguang/baby/data/baidu/BaiduDnsRetry.kt`：纯 Kotlin DNS 重试策略和最终异常。
- 新建 `app/src/test/java/com/shiguang/baby/data/baidu/BaiduDnsRetryTest.kt`：验证重试次数、退避间隔、最终异常和非 DNS 异常行为。
- 修改 `app/src/main/java/com/shiguang/baby/data/baidu/BaiduPanClient.kt`：分片上传接入重试并记录 Logcat。

### Task 1: DNS 重试策略

**Files:**
- Create: `app/src/test/java/com/shiguang/baby/data/baidu/BaiduDnsRetryTest.kt`
- Create: `app/src/main/java/com/shiguang/baby/data/baidu/BaiduDnsRetry.kt`

- [ ] **Step 1: 编写失败测试**

创建测试，覆盖 DNS 失败后成功、持续 DNS 失败和非 DNS 异常三种行为：

```kotlin
package com.shiguang.baby.data.baidu

import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class BaiduDnsRetryTest {

    @Test
    fun execute_retriesUnknownHostUntilOperationSucceeds() = runBlocking {
        var attempts = 0
        val waits = mutableListOf<Long>()

        val result = BaiduDnsRetry.execute(
            host = "d.pcs.baidu.com",
            sleeper = { waits += it }
        ) {
            attempts++
            if (attempts < 3) throw UnknownHostException("dns failed")
            "ok"
        }

        assertEquals("ok", result)
        assertEquals(3, attempts)
        assertEquals(listOf(500L, 1500L), waits)
    }

    @Test
    fun execute_throwsChineseExceptionAfterAllRetriesFail() = runBlocking {
        var attempts = 0
        val waits = mutableListOf<Long>()

        val error = assertFailsWith<BaiduDnsResolutionException> {
            BaiduDnsRetry.execute(
                host = "d.pcs.baidu.com",
                sleeper = { waits += it }
            ) {
                attempts++
                throw UnknownHostException("dns failed")
            }
        }

        assertEquals(4, attempts)
        assertEquals(listOf(500L, 1500L, 3000L), waits)
        assertEquals("无法解析百度网盘上传地址 d.pcs.baidu.com，请检查网络或 DNS 设置后重试", error.message)
        assertIs<UnknownHostException>(error.cause)
    }

    @Test
    fun execute_doesNotRetryOtherIoErrors() = runBlocking {
        var attempts = 0
        val waits = mutableListOf<Long>()

        assertFailsWith<IOException> {
            BaiduDnsRetry.execute(
                host = "d.pcs.baidu.com",
                sleeper = { waits += it }
            ) {
                attempts++
                throw IOException("socket closed")
            }
        }

        assertEquals(1, attempts)
        assertEquals(emptyList(), waits)
    }
}
```

- [ ] **Step 2: 运行测试确认 RED**

运行：

```powershell
$env:JAVA_HOME='C:\AI\Android\JDK'
$env:ANDROID_HOME='C:\AI\Android\SDK'
.\gradlew.bat testDebugUnitTest --tests com.shiguang.baby.data.baidu.BaiduDnsRetryTest
```

预期：测试编译失败，提示 `BaiduDnsRetry` 和 `BaiduDnsResolutionException` 未定义。

- [ ] **Step 3: 实现最小重试策略**

创建 `BaiduDnsRetry.kt`：

```kotlin
package com.shiguang.baby.data.baidu

import kotlinx.coroutines.delay
import java.io.IOException
import java.net.UnknownHostException

internal class BaiduDnsResolutionException(
    host: String,
    cause: UnknownHostException
) : IOException("无法解析百度网盘上传地址 $host，请检查网络或 DNS 设置后重试", cause)

internal object BaiduDnsRetry {
    private val retryDelaysMs = longArrayOf(500L, 1500L, 3000L)

    suspend fun <T> execute(
        host: String,
        sleeper: suspend (Long) -> Unit = { delay(it) },
        onRetry: (attempt: Int, maxAttempts: Int, error: UnknownHostException) -> Unit = { _, _, _ -> },
        operation: suspend () -> T
    ): T {
        val maxAttempts = retryDelaysMs.size + 1
        for (attempt in 1..maxAttempts) {
            try {
                return operation()
            } catch (error: Exception) {
                val dnsError = error.findUnknownHost() ?: throw error
                if (attempt == maxAttempts) {
                    throw BaiduDnsResolutionException(host, dnsError)
                }
                onRetry(attempt, maxAttempts, dnsError)
                sleeper(retryDelaysMs[attempt - 1])
            }
        }
        error("unreachable")
    }

    private fun Throwable.findUnknownHost(): UnknownHostException? {
        var current: Throwable? = this
        while (current != null) {
            if (current is UnknownHostException) return current
            current = current.cause
        }
        return null
    }
}
```

- [ ] **Step 4: 运行测试确认 GREEN**

执行 Task 1 Step 2 的同一命令。预期：`BaiduDnsRetryTest` 三个测试通过。

- [ ] **Step 5: 提交重试策略**

```powershell
git add app/src/main/java/com/shiguang/baby/data/baidu/BaiduDnsRetry.kt app/src/test/java/com/shiguang/baby/data/baidu/BaiduDnsRetryTest.kt
git commit -m "修复：增加百度上传 DNS 失败重试"
```

### Task 2: 分片上传接入与设备验证

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/baidu/BaiduPanClient.kt:16`
- Modify: `app/src/main/java/com/shiguang/baby/data/baidu/BaiduPanClient.kt:179`

- [ ] **Step 1: 在分片请求处接入重试和日志**

引入 `android.util.Log`，并将原有 `http.newCall(upReq).execute()` 替换为：

```kotlin
val response = try {
    BaiduDnsRetry.execute(
        host = upReq.url.host,
        onRetry = { attempt, maxAttempts, error ->
            Log.w(
                TAG,
                "百度分片上传域名解析失败，准备重试：part=$uploadedParts " +
                    "attempt=$attempt/$maxAttempts host=${upReq.url.host}",
                error
            )
        }
    ) {
        http.newCall(upReq).execute()
    }
} catch (error: BaiduDnsResolutionException) {
    Log.e(
        TAG,
        "百度分片上传域名解析持续失败：part=$uploadedParts host=${upReq.url.host}",
        error
    )
    throw error
}
response.use { resp ->
    if (!resp.isSuccessful) throw Exception("分片上传失败 HTTP ${resp.code}")
}
```

在类末尾添加日志标签：

```kotlin
private companion object {
    const val TAG = "BaiduPanClient"
}
```

- [ ] **Step 2: 运行百度模块单元测试**

```powershell
$env:JAVA_HOME='C:\AI\Android\JDK'
$env:ANDROID_HOME='C:\AI\Android\SDK'
.\gradlew.bat testDebugUnitTest --tests 'com.shiguang.baby.data.baidu.*'
```

预期：百度分片读取和 DNS 重试测试全部通过。若已知 Gradle 测试类路径问题复现，记录完整错误，并至少执行 `compileDebugUnitTestKotlin` 验证测试代码可编译。

- [ ] **Step 3: 构建 Debug APK**

```powershell
.\gradlew.bat assembleDebug
```

预期：`BUILD SUCCESSFUL`，生成 `app/build/outputs/apk/debug/app-debug.apk`。

- [ ] **Step 4: 安装并抓取验证日志**

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
adb shell am start -n com.shiguang.baby/.MainActivity
```

触发一次百度网盘同步后执行：

```powershell
adb logcat -d -v threadtime -s BaiduPanClient:V '*:S'
adb shell run-as com.shiguang.baby cat shared_prefs/shiguang_sync.xml
```

预期：正常网络下同步完成并更新 `last_sync_at`；若 DNS 再次失败，日志显示最多三次退避重试，最终界面显示中文提示。

- [ ] **Step 5: 提交客户端接入**

```powershell
git add app/src/main/java/com/shiguang/baby/data/baidu/BaiduPanClient.kt
git commit -m "修复：百度分片上传支持 DNS 重试"
```
