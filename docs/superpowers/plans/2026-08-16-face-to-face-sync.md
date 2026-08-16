# 面对面局域网同步 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 两台手机在局域网内（NSD 发现或手动输入 IP）直接互相同步媒体、备注、宝宝信息、头像与删除记录，不经过云端；同时补齐百度网盘通道的删除同步缺口。

**Architecture:** 新增 `data/p2p/`（帧协议、连接、NSD、同步引擎）与 `domain/p2p/`（纯合并算法）两层；删除日志（`DeleteLogStore`）为两条通道共用；百度通道在 `SyncCoordinator` 中消费删除日志并新增远端删除 API；UI 新增 `ui/p2p/` 页面与设置页入口。

**Tech Stack:** Kotlin、平台 `NsdManager`/`java.net.Socket`（零新依赖）、org.json、Room（无 schema 变更）、Jetpack Compose。

**设计文档:** `docs/superpowers/specs/2026-08-16-face-to-face-sync-design.md`

---

## 执行约定（每个任务通用）

- Shell 是 **CMD**（不是 Git Bash）。构建/测试前先设环境变量：
  ```bat
  set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat <目标>
  ```
- 单元测试命令：`gradlew.bat testDebugUnitTest --tests "com.shiguang.baby.<包>.<类名>"`。
  已知问题：Kotlin 2.0.21 + AGP 8.7.3 偶发测试类路径不识别。若测试无法运行，回退为 `gradlew.bat compileDebugUnitTestKotlin assembleDebug` 编译验证，并在任务完成备注中注明，最终以 Task 15 模拟器实测兜底。
- 提交信息用中文类型前缀（`功能：`/`修复：`/`测试：`/`重构：`），一次任务一提交；提交前征求用户确认。
- 代码块省略 import 语句（以包声明与符号引用为准，缺什么补什么）；其余代码完整可抄。
- 不要提交构建产物（`app/build/`）。

## 文件结构总览

```
app/src/main/java/com/shiguang/baby/
├── data/
│   ├── baidu/BaiduPanClient.kt              [改] +deleteFiles()
│   ├── repository/MediaRepository.kt        [改] 删除挂日志 +deleteByUuids()
│   └── sync/
│   │   ├── DeleteLogStore.kt                [新] 删除日志持久化
│   │   ├── LocalSnapshotBuilder.kt          [新] 从 SyncCoordinator 提取
│   │   └── SyncCoordinator.kt               [改] 集成远端删除
│   └── p2p/
│       ├── FrameCodec.kt                    [新] 帧编解码
│       ├── P2pProtocol.kt                   [新] 消息模型与 JSON 编解码
│       ├── P2pConnection.kt                 [新] 连接/服务端/客户端
│       ├── P2pLocalStore.kt                 [新] 本地数据访问接口 + Android 实现
│       ├── P2pSyncEngine.kt                 [新] 会话编排引擎
│       └── NsdDiscoverer.kt                 [新] NSD 封装 + 地址/设备名工具
├── domain/
│   ├── sync/DeleteLogPlanner.kt             [新] 百度删除决策纯函数
│   └── p2p/P2pMergePlanner.kt               [新] 局域网合并决策纯函数
├── ui/
│   ├── p2p/FaceToFaceSyncScreen.kt          [新] 页面
│   ├── p2p/FaceToFaceSyncViewModel.kt       [新] ViewModel
│   ├── navigation/AppNavigation.kt          [改] +路由
│   ├── settings/SettingsScreen.kt           [改] +入口按钮
│   └── home/HomeViewModel.kt                [改] 订阅双通道结果
├── ShiGuangApp.kt                           [改] 装配
└── app/src/test/java/com/shiguang/baby/...  [新] 各纯逻辑测试

app/src/test/java/com/shiguang/baby/
├── data/sync/DeleteLogStoreTest.kt
├── domain/sync/DeleteLogPlannerTest.kt
├── data/p2p/FrameCodecTest.kt
├── data/p2p/P2pProtocolTest.kt
├── data/p2p/P2pConnectionLoopbackTest.kt
├── domain/p2p/P2pMergePlannerTest.kt
├── data/p2p/P2pSyncEngineTest.kt
└── data/p2p/LocalAddressesTest.kt
```

依赖方向：`ui → data → domain`；`data/p2p` 与 `data/sync` 互不依赖（共享 `domain/sync` 模型）。

---

### Task 1: DeleteLogStore（删除日志持久化）

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/data/sync/DeleteLogStore.kt`
- Test: `app/src/test/java/com/shiguang/baby/data/sync/DeleteLogStoreTest.kt`

- [ ] **Step 1: 写失败测试**

```kotlin
package com.shiguang.baby.data.sync

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeleteLogStoreTest {

    private fun newStore(): Pair<DeleteLogStore, File> {
        val dir = Files.createTempDirectory("dlg").toFile()
        val file = File(dir, "delete_log.json")
        return DeleteLogStore(file) to file
    }

    @Test
    fun `record 后 all 返回时间戳`() {
        val (store, _) = newStore()
        store.record(listOf("a", "b"), 1000L)
        assertEquals(mapOf("a" to 1000L, "b" to 1000L), store.all())
    }

    @Test
    fun `持久化到文件且重新加载`() {
        val (store, file) = newStore()
        store.record(listOf("a"), 1000L)
        assertTrue(file.exists(), "写入后文件应存在")
        val reloaded = DeleteLogStore(file)
        assertEquals(mapOf("a" to 1000L), reloaded.all())
    }

    @Test
    fun `clear 移除指定条目并持久化`() {
        val (store, file) = newStore()
        store.record(listOf("a", "b"), 1000L)
        store.clear(listOf("a"))
        assertEquals(mapOf("b" to 1000L), store.all())
        assertEquals(mapOf("b" to 1000L), DeleteLogStore(file).all())
    }

    @Test
    fun `重复 record 覆盖时间戳`() {
        val (store, _) = newStore()
        store.record(listOf("a"), 1000L)
        store.record(listOf("a"), 2000L)
        assertEquals(mapOf("a" to 2000L), store.all())
    }

    @Test
    fun `purgeOlderThan 只清除过期条目并返回数量`() {
        val (store, _) = newStore()
        store.record(listOf("old"), 1000L)
        store.record(listOf("new"), 9000L)
        val purged = store.purgeOlderThan(5000L)
        assertEquals(1, purged)
        assertEquals(mapOf("new" to 9000L), store.all())
    }

    @Test
    fun `损坏文件时 all 返回空且不抛异常`() {
        val dir = Files.createTempDirectory("dlg2").toFile()
        val file = File(dir, "delete_log.json")
        file.writeText("not-json{")
        assertEquals(emptyMap(), DeleteLogStore(file).all())
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat testDebugUnitTest --tests "com.shiguang.baby.data.sync.DeleteLogStoreTest"`
Expected: 编译失败（DeleteLogStore 未定义）。若测试框架类路径问题复发，回退 `compileDebugUnitTestKotlin` 确认编译失败即可。

- [ ] **Step 3: 实现**

```kotlin
package com.shiguang.baby.data.sync

import org.json.JSONObject
import java.io.File

/** 删除日志：uuid -> deletedAtMillis。两条同步通道（局域网、百度网盘）共用。 */
class DeleteLogStore(private val storeFile: File) {

    fun all(): Map<String, Long> = synchronized(this) {
        if (!storeFile.exists()) return emptyMap()
        return runCatching { DeleteLogCodec.decode(storeFile.readText()) }
            .getOrDefault(emptyMap())
    }

    fun record(uuids: Collection<String>, deletedAt: Long = System.currentTimeMillis()) {
        if (uuids.isEmpty()) return
        mutate { it.putAll(uuids.associateWith { deletedAt }) }
    }

    fun clear(uuids: Collection<String>) {
        if (uuids.isEmpty()) return
        mutate { m -> m.keys.removeAll(uuids.toSet()) }
    }

    /** 清除 deletedAt 早于 cutoff 的条目，返回清除数量。TTL 兜底。 */
    fun purgeOlderThan(cutoff: Long): Int {
        var purged = 0
        mutate { m ->
            val expired = m.filterValues { it < cutoff }.keys
            purged = expired.size
            m.keys.removeAll(expired)
        }
        return purged
    }

    private fun mutate(block: (MutableMap<String, Long>) -> Unit) {
        synchronized(this) {
            val map = all().toMutableMap()
            block(map)
            storeFile.parentFile?.mkdirs()
            storeFile.writeText(DeleteLogCodec.encode(map))
        }
    }
}

/** JSON 编解码独立成 object，供 P2p 协议直接复用同一格式。 */
object DeleteLogCodec {
    fun encode(map: Map<String, Long>): String {
        val o = JSONObject()
        for ((k, v) in map) o.put(k, v)
        return o.toString()
    }

    fun decode(json: String): Map<String, Long> {
        val o = JSONObject(json)
        val out = mutableMapOf<String, Long>()
        for (key in o.keys()) out[key] = o.optLong(key)
        return out
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: 同 Step 2。Expected: PASS（6 个用例）。

- [ ] **Step 5: 提交**

```bat
cd /d C:\AI\giuhub\拾光
git add app/src/main/java/com/shiguang/baby/data/sync/DeleteLogStore.kt app/src/test/java/com/shiguang/baby/data/sync/DeleteLogStoreTest.kt
git commit -m "功能：新增删除日志持久化"
```

---

### Task 2: MediaRepository 删除挂钩 + deleteByUuids

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ShiGuangApp.kt`（装配 DeleteLogStore）

说明：`MediaRepository` 依赖 Room 与 Context，无法 JVM 单测；本任务以编译验证 + Task 15 模拟器实测兜底。**任何路径的本地删除都记日志**（包括同步应用的删除——这使删除能继续传播到百度通道）。

- [ ] **Step 1: 修改 MediaRepository**

构造参数追加 `deleteLog`；`deleteById`/`deleteByIds` 记录被删 uuid；新增 `deleteByUuids`（复用 `deleteByIds`，不重复记日志）：

```kotlin
class MediaRepository(
    private val mediaItemDao: MediaItemDao,
    private val appContext: Context,
    private val onDataChanged: () -> Unit = {},
    private val deleteLog: DeleteLogStore? = null
) {
    // ...其余不变...

    suspend fun deleteById(id: Long) {
        val old = mediaItemDao.getById(id)?.toDomain()
        mediaItemDao.deleteById(id)
        if (old != null) {
            deleteLog?.record(listOf(old.uuid))
            MediaFileHelper.deleteInternalUri(appContext, old.uri)
            MediaFileHelper.deleteInternalUri(appContext, old.thumbnailUri)
        }
        onDataChanged()
    }

    suspend fun deleteByIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        val files = ids.mapNotNull { id -> mediaItemDao.getById(id)?.toDomain() }
        mediaItemDao.deleteByIds(ids)
        files.forEach { old ->
            MediaFileHelper.deleteInternalUri(appContext, old.uri)
            MediaFileHelper.deleteInternalUri(appContext, old.thumbnailUri)
        }
        if (files.isNotEmpty()) {
            deleteLog?.record(files.map { it.uuid })
        }
        onDataChanged()
    }

    /** 按 uuid 删除（同步通道使用）；内部复用 deleteByIds，日志只记一次。 */
    suspend fun deleteByUuids(uuids: Collection<String>) {
        if (uuids.isEmpty()) return
        val ids = uuids.mapNotNull { uuid -> mediaItemDao.getByUuid(uuid)?.id }
        deleteByIds(ids)
    }
}
```

需要加 import：`com.shiguang.baby.data.sync.DeleteLogStore`。

- [ ] **Step 2: ShiGuangApp 装配**

`ShiGuangApp.onCreate()` 中，在创建 `mediaRepository` 之前加：

```kotlin
val deleteLogStore = DeleteLogStore(java.io.File(filesDir, "sync/delete_log.json"))
```

`MediaRepository(...)` 调用追加第 4 个参数：

```kotlin
mediaRepository = MediaRepository(database.mediaItemDao(), this, requestWidgetRefresh, deleteLogStore)
```

（后续 Task 5/13 会继续复用这个 `deleteLogStore`。）

- [ ] **Step 3: 编译验证**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat assembleDebug`
Expected: BUILD SUCCESSFUL。

- [ ] **Step 4: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt app/src/main/java/com/shiguang/baby/ShiGuangApp.kt
git commit -m "功能：媒体删除写入删除日志并支持按uuid删除"
```

---

### Task 3: DeleteLogPlanner（百度通道删除决策纯函数）

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/domain/sync/DeleteLogPlanner.kt`
- Test: `app/src/test/java/com/shiguang/baby/domain/sync/DeleteLogPlannerTest.kt`

- [ ] **Step 1: 写失败测试**

```kotlin
package com.shiguang.baby.domain.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeleteLogPlannerTest {

    private fun entry(uuid: String, file: String = "$uuid.jpg") = SyncMediaEntry(
        uuid = uuid, mediaType = "PHOTO", takenAt = 1L, createdAt = 1L, updatedAt = 1L,
        mimeType = "image/jpeg", fileSize = 1L, file = file, contentHash = "h-$uuid"
    )

    @Test
    fun `远端仍存在的条目要删远端`() {
        val remote = mapOf("a" to entry("a"), "b" to entry("b"))
        val plan = DeleteLogPlanner.plan(mapOf("a" to 1L), remote, emptyMap())
        assertEquals(listOf("a"), plan.toDeleteRemote.map { it.uuid })
        assertTrue(plan.toClearLog.isEmpty())
    }

    @Test
    fun `远端没有且本地也没有的条目清除日志`() {
        val plan = DeleteLogPlanner.plan(mapOf("gone" to 1L), emptyMap(), emptyMap())
        assertTrue(plan.toDeleteRemote.isEmpty())
        assertEquals(listOf("gone"), plan.toClearLog)
    }

    @Test
    fun `本地已恢复的条目清除日志（删除意图被覆盖）`() {
        val local = mapOf("restored" to entry("restored"))
        val plan = DeleteLogPlanner.plan(mapOf("restored" to 1L), emptyMap(), local)
        assertEquals(listOf("restored"), plan.toClearLog)
    }

    @Test
    fun `远端与本地都有的条目仍删远端（远端版本旧也删）`() {
        val remote = mapOf("x" to entry("x"))
        val local = mapOf("x" to entry("x"))
        val plan = DeleteLogPlanner.plan(mapOf("x" to 1L), remote, local)
        assertEquals(listOf("x"), plan.toDeleteRemote.map { it.uuid })
        assertTrue(plan.toClearLog.isEmpty())
    }

    @Test
    fun `空日志返回空计划`() {
        val plan = DeleteLogPlanner.plan(emptyMap(), mapOf("a" to entry("a")), emptyMap())
        assertTrue(plan.toDeleteRemote.isEmpty() && plan.toClearLog.isEmpty())
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat testDebugUnitTest --tests "com.shiguang.baby.domain.sync.DeleteLogPlannerTest"`
Expected: 编译失败（DeleteLogPlanner 未定义）。

- [ ] **Step 3: 实现**

```kotlin
package com.shiguang.baby.domain.sync

data class RemoteDeletePlan(
    val toDeleteRemote: List<SyncMediaEntry> = emptyList(),
    val toClearLog: List<String> = emptyList()
)

/** 决策删除日志条目在百度远端的处理：仍在远端 → 删远端；否则（含本地已恢复）→ 清日志。 */
object DeleteLogPlanner {
    fun plan(
        deleteLog: Map<String, Long>,
        remoteMedia: Map<String, SyncMediaEntry>,
        localMedia: Map<String, SyncMediaEntry>
    ): RemoteDeletePlan {
        val toDelete = mutableListOf<SyncMediaEntry>()
        val toClear = mutableListOf<String>()
        for (uuid in deleteLog.keys) {
            val remote = remoteMedia[uuid]
            if (remote != null) {
                toDelete += remote
            } else {
                toClear += uuid
            }
        }
        return RemoteDeletePlan(toDelete, toClear)
    }
}
```

（`localMedia` 参数保留给未来需要本地状态的规则，当前实现未用到——Kotlin 未用参数警告可忽略或加 `@Suppress("UNUSED_PARAMETER")`。）

- [ ] **Step 4: 运行测试确认通过**

Run: 同 Step 2。Expected: PASS（5 个用例）。

- [ ] **Step 5: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/domain/sync/DeleteLogPlanner.kt app/src/test/java/com/shiguang/baby/domain/sync/DeleteLogPlannerTest.kt
git commit -m "功能：新增百度远端删除决策纯函数"
```

---

### Task 4: BaiduPanClient.deleteFiles

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/baidu/BaiduPanClient.kt`

网络客户端直连百度 API，无法 JVM 单测；模式与既有 `ensureDir`/`listDir` 一致，编译验证 + Task 15 实测。

- [ ] **Step 1: 在 BaiduPanClient 中新增方法**（放在 `listDir` 之后）

```kotlin
/** 删除远端文件（网盘绝对路径）。远端已不存在的条目视为成功（幂等）。 */
suspend fun deleteFiles(remotePaths: List<String>): Boolean = withContext(Dispatchers.IO) {
    if (remotePaths.isEmpty()) return@withContext true
    val token = auth.getValidAccessToken()
    val url = "https://pan.baidu.com/rest/2.0/xpan/file?method=filemanager&opera=delete&access_token=$token"
    val body = ("filelist=" + enc(org.json.JSONArray(remotePaths).toString()) + "&async=0")
        .toRequestBody("application/x-www-form-urlencoded".toMediaType())
    val req = Request.Builder().url(url).post(body).build()
    http.newCall(req).execute().use { resp ->
        val text = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) return@withContext false
        runCatching {
            val errno = org.json.JSONObject(text).optInt("errno", -1)
            if (errno != 0 && errno != 12 && errno != -9) {
                android.util.Log.w("BaiduPanClient", "delete errno=$errno paths=$remotePaths")
            }
            errno == 0 || errno == 12 || errno == -9
        }.getOrDefault(false)
    }
}
```

（端点勘误：删除走 `method=filemanager&opera=delete`，非 `method=delete`；errno 12/-9 为"文件不存在"，幂等视为成功——T4 质量审查查证 OpenList 等生产实现后修正。）

- [ ] **Step 2: 编译验证**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat assembleDebug`
Expected: BUILD SUCCESSFUL。

- [ ] **Step 3: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/data/baidu/BaiduPanClient.kt
git commit -m "功能：百度网盘客户端支持删除远端文件"
```

---

### Task 5: SyncCoordinator 集成远端删除

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ShiGuangApp.kt`（传 deleteLogStore）

- [ ] **Step 1: SyncCoordinator 改动**

构造参数追加可空依赖（默认 null，保持现有调用兼容）：

```kotlin
class SyncCoordinator(
    private val context: Context,
    private val auth: BaiduAuthRepository,
    private val pan: BaiduPanClient,
    private val babyRepository: BabyRepository,
    private val mediaRepository: MediaRepository,
    private val deleteLogStore: DeleteLogStore? = null
) {
```

在 `sync()` 内 `val plan = SyncMerger.merge(local, remote)` 之后、`_conflicts.value = plan.conflicts` 之后插入：

```kotlin
            // 远端删除：删除日志中远端仍存在的条目 → 删远端文件；已两边都没有 → 清日志
            var remoteDeleted = 0
            deleteLogStore?.let { logStore ->
                val deletePlan = DeleteLogPlanner.plan(logStore.all(), remote.media, local.media)
                for (entry in deletePlan.toDeleteRemote) {
                    pan.deleteFiles(listOf("$REMOTE_FILES/${entry.file}"))
                    remoteDeleted++
                }
                logStore.clear(deletePlan.toClearLog)
                deleteLogStore.purgeOlderThan(System.currentTimeMillis() - 30L * 24 * 3600 * 1000)
            }
```

完成消息扩展（替换原 `val msg = buildString {...}` 块）：

```kotlin
            val msg = buildString {
                append("同步完成：上传 ${uploaded}，下载 ${downloaded}")
                if (remoteDeleted > 0) append("，删除远端 ${remoteDeleted}")
                if (plan.conflicts.isNotEmpty()) append("，冲突 ${plan.conflicts.size} 条待处理")
            }
```

注意：`publishRemotePackage` 重建本地快照生成 index，已删条目天然不在其中，无需额外处理。

需要加 import：`com.shiguang.baby.domain.sync.DeleteLogPlanner`（`DeleteLogStore` 同包无需 import）。

- [ ] **Step 2: ShiGuangApp 装配**

`SyncCoordinator(...)` 调用追加第 6 个参数：

```kotlin
syncCoordinator = SyncCoordinator(
    context = this,
    auth = baiduAuthRepository,
    pan = baiduPanClient,
    babyRepository = babyRepository,
    mediaRepository = mediaRepository,
    deleteLogStore = deleteLogStore
)
```

- [ ] **Step 3: 编译 + 现有测试回归**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat assembleDebug testDebugUnitTest --tests "com.shiguang.baby.domain.sync.*"`
Expected: BUILD SUCCESSFUL，SyncMergerTest 等仍 PASS。

- [ ] **Step 4: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt app/src/main/java/com/shiguang/baby/ShiGuangApp.kt
git commit -m "功能：百度同步通道应用删除日志"
```

---

### Task 6: FrameCodec（帧编解码）

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/data/p2p/FrameCodec.kt`
- Test: `app/src/test/java/com/shiguang/baby/data/p2p/FrameCodecTest.kt`

- [ ] **Step 1: 写失败测试**

```kotlin
package com.shiguang.baby.data.p2p

import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FrameCodecTest {

    @Test
    fun `文本帧往返`() {
        val bytes = FrameCodec.encode(FrameCodec.TYPE_TEXT, "你好拾光".toByteArray(Charsets.UTF_8))
        val frame = FrameCodec.decode(ByteArrayInputStream(bytes))
        assertTrue(frame != null && frame.type == FrameCodec.TYPE_TEXT)
        assertTrue(String(frame!!.payload, Charsets.UTF_8) == "你好拾光")
    }

    @Test
    fun `二进制帧往返`() {
        val payload = ByteArray(1000) { (it % 251).toByte() }
        val frame = FrameCodec.decode(ByteArrayInputStream(FrameCodec.encode(FrameCodec.TYPE_BINARY, payload)))
        assertTrue(frame != null && frame.payload.contentEquals(payload))
    }

    @Test
    fun `空payload往返`() {
        val frame = FrameCodec.decode(ByteArrayInputStream(FrameCodec.encode(FrameCodec.TYPE_TEXT, ByteArray(0))))
        assertTrue(frame != null && frame.payload.isEmpty())
    }

    @Test
    fun `超长帧抛协议异常`() {
        val header = FrameCodec.encode(FrameCodec.TYPE_TEXT, ByteArray(0)).copyOfRange(0, 5)
        val fakeLen = intToBytes(FrameCodec.MAX_PAYLOAD_BYTES + 1)
        val stream = ByteArrayInputStream(fakeLen + byteArrayOf(FrameCodec.TYPE_TEXT.toByte()))
        assertFailsWith<P2pProtocolException> { FrameCodec.decode(stream) }
        assertTrue(header.size == 5) // 防未使用告警
    }

    @Test
    fun `流关闭返回null`() {
        assertNull(FrameCodec.decode(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun `帧中途断流抛异常`() {
        val bytes = FrameCodec.encode(FrameCodec.TYPE_BINARY, ByteArray(500) { 7 })
        val truncated = ByteArrayInputStream(bytes.copyOfRange(0, bytes.size - 100))
        assertFailsWith<IOException> { FrameCodec.decode(truncated) }
    }

    private fun intToBytes(v: Int) = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat testDebugUnitTest --tests "com.shiguang.baby.data.p2p.FrameCodecTest"`
Expected: 编译失败。

- [ ] **Step 3: 实现**

```kotlin
package com.shiguang.baby.data.p2p

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

data class Frame(val type: Int, val payload: ByteArray)

class P2pProtocolException(message: String) : Exception(message)

/** 帧格式：4 字节 payload 长度（大端）+ 1 字节类型 + payload。 */
object FrameCodec {
    const val TYPE_TEXT = 1
    const val TYPE_BINARY = 2
    const val MAX_PAYLOAD_BYTES = 1 shl 20 // 1MB；二进制块 ≤512KB 由发送方保证

    fun encode(type: Int, payload: ByteArray): ByteArray {
        require(payload.size <= MAX_PAYLOAD_BYTES) { "payload 超长: ${payload.size}" }
        val out = ByteArray(5 + payload.size)
        out[0] = ((payload.size ushr 24) and 0xFF).toByte()
        out[1] = ((payload.size ushr 16) and 0xFF).toByte()
        out[2] = ((payload.size ushr 8) and 0xFF).toByte()
        out[3] = (payload.size and 0xFF).toByte()
        out[4] = (type and 0xFF).toByte()
        System.arraycopy(payload, 0, out, 5, payload.size)
        return out
    }

    /** 正常关闭（读到 0 字节）返回 null；中途断流抛 IOException；超长抛 P2pProtocolException。 */
    fun decode(input: InputStream): Frame? {
        val header = ByteArray(5)
        if (!readFully(input, header)) return null
        val size = ((header[0].toInt() and 0xFF) shl 24) or
            ((header[1].toInt() and 0xFF) shl 16) or
            ((header[2].toInt() and 0xFF) shl 8) or
            (header[3].toInt() and 0xFF)
        if (size < 0 || size > MAX_PAYLOAD_BYTES) {
            throw P2pProtocolException("帧长度非法: $size")
        }
        val payload = ByteArray(size)
        if (size > 0 && !readFully(input, payload)) {
            throw IOException("帧中断：声明 $size 字节但流提前结束")
        }
        return Frame(header[4].toInt() and 0xFF, payload)
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n <= 0) return false
            off += n
        }
        return true
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: 同 Step 2。Expected: PASS（6 个用例）。

- [ ] **Step 5: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/data/p2p/FrameCodec.kt app/src/test/java/com/shiguang/baby/data/p2p/FrameCodecTest.kt
git commit -m "功能：新增P2P帧编解码"
```

---

### Task 7: P2pProtocol（消息模型与 JSON 编解码）

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/data/p2p/P2pProtocol.kt`
- Test: `app/src/test/java/com/shiguang/baby/data/p2p/P2pProtocolTest.kt`

- [ ] **Step 1: 写失败测试**

```kotlin
package com.shiguang.baby.data.p2p

import com.shiguang.baby.domain.p2p.AvatarMeta
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class P2pProtocolTest {

    @Test
    fun `Hello 往返`() {
        val msg = P2pMessage.Hello(
            protocolVersion = P2P_PROTOCOL_VERSION,
            deviceName = "拾光·Pixel 9",
            deviceId = "abc",
            pairCode = "123456"
        )
        assertEquals(msg, P2pProtocol.decode(P2pProtocol.encode(msg)))
    }

    @Test
    fun `HelloAck 往返含删除日志与脏列表`() {
        val msg = P2pMessage.HelloAck(
            protocolVersion = P2P_PROTOCOL_VERSION,
            deviceName = "n", deviceId = "d",
            babyJson = """{"uuid":"b1"}""",
            mediaIndexJson = """{"formatVersion":1,"items":[]}""",
            deleteLogJson = """{"u1":100,"u2":200}""",
            dirtyUuids = listOf("u2"),
            avatarMetaJson = """{"contentHash":"h","extension":".jpg","updatedAt":9,"fileName":"SYNC_baby-avatar.jpg"}""",
            freeBytes = 123L
        )
        assertEquals(msg, P2pProtocol.decode(P2pProtocol.encode(msg)))
    }

    @Test
    fun `FileRequest与FileMeta往返`() {
        val req = P2pMessage.FileRequest(uuids = listOf("a", "baby-avatar"))
        assertEquals(req, P2pProtocol.decode(P2pProtocol.encode(req)))
        val meta = P2pMessage.FileMeta("a", "a.jpg", "image/jpeg", 10L, "hash1")
        assertEquals(meta, P2pProtocol.decode(P2pProtocol.encode(meta)))
    }

    @Test
    fun `ConflictChoice与Done往返`() {
        val c = P2pMessage.ConflictChoice("uuid1", "MEDIA_CONTENT", P2pProtocol.KEEP_PEER)
        assertEquals(c, P2pProtocol.decode(P2pProtocol.encode(c)))
        val d = P2pMessage.Done(uploaded = 1, downloaded = 2, deleted = 3, conflictCount = 4)
        assertEquals(d, P2pProtocol.decode(P2pProtocol.encode(d)))
    }

    @Test
    fun `未知消息类型抛协议异常`() {
        assertFailsWithSilence()
    }

    private fun assertFailsWithSilence() {
        try {
            P2pProtocol.decode("""{"t":"Nope"}""")
            throw AssertionError("应抛 P2pProtocolException")
        } catch (_: P2pProtocolException) {
            // 预期
        }
    }
}
```

（`assertTrue` 未用到可删除该 import。）

- [ ] **Step 2: 运行测试确认失败**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat testDebugUnitTest --tests "com.shiguang.baby.data.p2p.P2pProtocolTest"`
Expected: 编译失败。

- [ ] **Step 3: 实现**

先在 `domain/p2p` 下建 `AvatarMeta`（与 Task 8 的 `P2pMergePlanner.kt` 同包，此处先独立成文件以便本任务编译）：

```kotlin
// app/src/main/java/com/shiguang/baby/domain/p2p/AvatarMeta.kt
package com.shiguang.baby.domain.p2p

/** 头像同步元信息；头像固定 uuid 为 AVATAR_UUID。 */
data class AvatarMeta(
    val contentHash: String?,
    val extension: String,
    val updatedAt: Long,
    val fileName: String
)
```

再实现协议（`AVATAR_UUID` 常量也放 AvatarMeta.kt：`const val AVATAR_UUID = "baby-avatar"`）：

```kotlin
package com.shiguang.baby.data.p2p

import com.shiguang.baby.domain.p2p.AVATAR_UUID
import com.shiguang.baby.domain.p2p.AvatarMeta
import org.json.JSONArray
import org.json.JSONObject

const val P2P_PROTOCOL_VERSION = 1

sealed class P2pMessage {
    abstract val t: String

    data class Hello(
        override val t: String = "Hello",
        val protocolVersion: Int,
        val deviceName: String,
        val deviceId: String,
        val pairCode: String
    ) : P2pMessage()

    data class HelloAck(
        override val t: String = "HelloAck",
        val protocolVersion: Int,
        val deviceName: String,
        val deviceId: String,
        val babyJson: String?,
        val mediaIndexJson: String,
        val deleteLogJson: String,
        val dirtyUuids: List<String>,
        val avatarMetaJson: String?,
        val freeBytes: Long
    ) : P2pMessage()

    data class FileRequest(
        override val t: String = "FileRequest",
        val uuids: List<String>
    ) : P2pMessage()

    data class FileMeta(
        override val t: String = "FileMeta",
        val uuid: String,
        val fileName: String,
        val mimeType: String,
        val fileSize: Long,
        val contentHash: String?
    ) : P2pMessage()

    data class FileEnd(
        override val t: String = "FileEnd",
        val uuid: String,
        val contentHash: String?
    ) : P2pMessage()

    /** kind: MEDIA_CONTENT / BABY_BIRTH_DATE；keep: KEEP_LOCAL（发起方本机版胜）/ KEEP_PEER（对方版胜）。 */
    data class ConflictChoice(
        override val t: String = "ConflictChoice",
        val uuid: String,
        val kind: String,
        val keep: String
    ) : P2pMessage()

    data class Done(
        override val t: String = "Done",
        val uploaded: Int,
        val downloaded: Int,
        val deleted: Int,
        val conflictCount: Int
    ) : P2pMessage()

    data class Cancel(override val t: String = "Cancel", val reason: String) : P2pMessage()

    data class Err(override val t: String = "Err", val code: Int, val message: String) : P2pMessage()
}

object P2pProtocol {
    const val KEEP_LOCAL = "LOCAL"
    const val KEEP_PEER = "PEER"
    const val ERR_VERSION = 1
    const val ERR_PAIR_CODE = 2

    fun encode(msg: P2pMessage): String {
        val o = JSONObject()
        o.put("t", msg.t)
        when (msg) {
            is P2pMessage.Hello -> {
                o.put("protocolVersion", msg.protocolVersion)
                o.put("deviceName", msg.deviceName)
                o.put("deviceId", msg.deviceId)
                o.put("pairCode", msg.pairCode)
            }
            is P2pMessage.HelloAck -> {
                o.put("protocolVersion", msg.protocolVersion)
                o.put("deviceName", msg.deviceName)
                o.put("deviceId", msg.deviceId)
                o.put("babyJson", msg.babyJson ?: JSONObject.NULL)
                o.put("mediaIndexJson", msg.mediaIndexJson)
                o.put("deleteLogJson", msg.deleteLogJson)
                o.put("dirtyUuids", JSONArray(msg.dirtyUuids))
                o.put("avatarMetaJson", msg.avatarMetaJson ?: JSONObject.NULL)
                o.put("freeBytes", msg.freeBytes)
            }
            is P2pMessage.FileRequest -> o.put("uuids", JSONArray(msg.uuids))
            is P2pMessage.FileMeta -> {
                o.put("uuid", msg.uuid)
                o.put("fileName", msg.fileName)
                o.put("mimeType", msg.mimeType)
                o.put("fileSize", msg.fileSize)
                o.put("contentHash", msg.contentHash ?: JSONObject.NULL)
            }
            is P2pMessage.FileEnd -> {
                o.put("uuid", msg.uuid)
                o.put("contentHash", msg.contentHash ?: JSONObject.NULL)
            }
            is P2pMessage.ConflictChoice -> {
                o.put("uuid", msg.uuid)
                o.put("kind", msg.kind)
                o.put("keep", msg.keep)
            }
            is P2pMessage.Done -> {
                o.put("uploaded", msg.uploaded)
                o.put("downloaded", msg.downloaded)
                o.put("deleted", msg.deleted)
                o.put("conflictCount", msg.conflictCount)
            }
            is P2pMessage.Cancel -> o.put("reason", msg.reason)
            is P2pMessage.Err -> {
                o.put("code", msg.code)
                o.put("message", msg.message)
            }
        }
        return o.toString()
    }

    fun decode(json: String): P2pMessage {
        val o = JSONObject(json)
        return when (val t = o.optString("t")) {
            "Hello" -> P2pMessage.Hello(
                protocolVersion = o.optInt("protocolVersion", 0),
                deviceName = o.optString("deviceName"),
                deviceId = o.optString("deviceId"),
                pairCode = o.optString("pairCode")
            )
            "HelloAck" -> P2pMessage.HelloAck(
                protocolVersion = o.optInt("protocolVersion", 0),
                deviceName = o.optString("deviceName"),
                deviceId = o.optString("deviceId"),
                babyJson = o.optString("babyJson", null)
                    .takeIf { !it.isNullOrBlank() && it != "null" },
                mediaIndexJson = o.optString("mediaIndexJson", "{}"),
                deleteLogJson = o.optString("deleteLogJson", "{}"),
                dirtyUuids = o.optJSONArray("dirtyUuids")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                } ?: emptyList(),
                avatarMetaJson = o.optString("avatarMetaJson", null)
                    .takeIf { !it.isNullOrBlank() && it != "null" },
                freeBytes = o.optLong("freeBytes", 0L)
            )
            "FileRequest" -> P2pMessage.FileRequest(
                uuids = o.optJSONArray("uuids")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                } ?: emptyList()
            )
            "FileMeta" -> P2pMessage.FileMeta(
                uuid = o.optString("uuid"),
                fileName = o.optString("fileName"),
                mimeType = o.optString("mimeType"),
                fileSize = o.optLong("fileSize"),
                contentHash = o.optString("contentHash", null)
                    .takeIf { !it.isNullOrBlank() && it != "null" }
            )
            "FileEnd" -> P2pMessage.FileEnd(
                uuid = o.optString("uuid"),
                contentHash = o.optString("contentHash", null)
                    .takeIf { !it.isNullOrBlank() && it != "null" }
            )
            "ConflictChoice" -> P2pMessage.ConflictChoice(
                uuid = o.optString("uuid"),
                kind = o.optString("kind"),
                keep = o.optString("keep")
            )
            "Done" -> P2pMessage.Done(
                uploaded = o.optInt("uploaded"),
                downloaded = o.optInt("downloaded"),
                deleted = o.optInt("deleted"),
                conflictCount = o.optInt("conflictCount")
            )
            "Cancel" -> P2pMessage.Cancel(reason = o.optString("reason"))
            "Err" -> P2pMessage.Err(code = o.optInt("code"), message = o.optString("message"))
            else -> throw P2pProtocolException("未知消息类型: $t")
        }
    }

    fun encodeAvatarMeta(m: AvatarMeta?): String? = m?.let {
        JSONObject().apply {
            put("contentHash", it.contentHash ?: JSONObject.NULL)
            put("extension", it.extension)
            put("updatedAt", it.updatedAt)
            put("fileName", it.fileName)
        }.toString()
    }

    fun decodeAvatarMeta(json: String?): AvatarMeta? = if (json.isNullOrBlank()) null else try {
        val o = JSONObject(json)
        AvatarMeta(
            contentHash = o.optString("contentHash", null)
                .takeIf { !it.isNullOrBlank() && it != "null" },
            extension = o.optString("extension", ".jpg"),
            updatedAt = o.optLong("updatedAt"),
            fileName = o.optString("fileName", "SYNC_$AVATAR_UUID.jpg")
        )
    } catch (_: Exception) {
        null
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: 同 Step 2。Expected: PASS（5 个用例）。

- [ ] **Step 5: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/domain/p2p/AvatarMeta.kt app/src/main/java/com/shiguang/baby/data/p2p/P2pProtocol.kt app/src/test/java/com/shiguang/baby/data/p2p/P2pProtocolTest.kt
git commit -m "功能：新增P2P消息协议编解码"
```

---

### Task 8: P2pMergePlanner（局域网合并决策纯函数）

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/domain/p2p/P2pMergePlanner.kt`
- Test: `app/src/test/java/com/shiguang/baby/domain/p2p/P2pMergePlannerTest.kt`

- [ ] **Step 1: 写失败测试**

```kotlin
package com.shiguang.baby.domain.p2p

import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.RemoteSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncMediaEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class P2pMergePlannerTest {

    private fun entry(uuid: String, updatedAt: Long = 1L, hash: String = "h-$uuid") = SyncMediaEntry(
        uuid = uuid, mediaType = "PHOTO", takenAt = 1L, createdAt = 1L, updatedAt = updatedAt,
        mimeType = "image/jpeg", fileSize = 1L, file = "$uuid.jpg", contentHash = hash
    )

    private fun snapshot(
        media: Map<String, SyncMediaEntry> = emptyMap(),
        baby: SyncBaby? = null
    ) = LocalSyncSnapshot(baby, media, media.mapValues { "content://uri/${it.key}" })

    @Test
    fun `仅对方有的条目要拉取仅本机有的要推送`() {
        val me = snapshot(mapOf("mine" to entry("mine")))
        val peer = snapshot(mapOf("theirs" to entry("theirs")))
        val plan = P2pMergePlanner.plan(me, peer, emptySet(), emptySet(), emptyMap(), emptyMap(), null, null)
        assertEquals(listOf("theirs"), plan.toPull.map { it.uuid })
        assertEquals(listOf("mine"), plan.toPush.map { it.uuid })
    }

    @Test
    fun `对方删除且本机干净则删除本地`() {
        val me = snapshot(mapOf("x" to entry("x")))
        val peer = snapshot() // peer 已无 x
        val plan = P2pMergePlanner.plan(me, peer, myDirtyUuids = emptySet(), peerDirtyUuids = emptySet(),
            myDeleteLog = emptyMap(), peerDeleteLog = mapOf("x" to 100L), myAvatar = null, peerAvatar = null)
        assertEquals(listOf("x"), plan.toDeleteLocal)
        assertTrue(plan.toPull.isEmpty() && plan.toPush.isEmpty())
    }

    @Test
    fun `对方删除但本机dirty则保留并推送`() {
        val me = snapshot(mapOf("x" to entry("x", updatedAt = 200L)))
        val peer = snapshot()
        val plan = P2pMergePlanner.plan(me, peer, myDirtyUuids = setOf("x"), peerDirtyUuids = emptySet(),
            myDeleteLog = emptyMap(), peerDeleteLog = mapOf("x" to 100L), myAvatar = null, peerAvatar = null)
        assertTrue(plan.toDeleteLocal.isEmpty())
        assertEquals(listOf("x"), plan.toPush.map { it.uuid })
    }

    @Test
    fun `本机删除且对方dirty则恢复拉取`() {
        val me = snapshot() // 我已删
        val peer = snapshot(mapOf("x" to entry("x", updatedAt = 200L)))
        val plan = P2pMergePlanner.plan(me, peer, myDirtyUuids = emptySet(), peerDirtyUuids = setOf("x"),
            myDeleteLog = mapOf("x" to 100L), peerDeleteLog = emptyMap(), myAvatar = null, peerAvatar = null)
        assertEquals(listOf("x"), plan.toPull.map { it.uuid })
    }

    @Test
    fun `本机删除且对方也干净则不拉取（对方将自行删除）`() {
        val me = snapshot()
        val peer = snapshot(mapOf("x" to entry("x")))
        val plan = P2pMergePlanner.plan(me, peer, emptySet(), emptySet(),
            myDeleteLog = mapOf("x" to 100L), peerDeleteLog = emptyMap(), myAvatar = null, peerAvatar = null)
        assertTrue(plan.toPull.isEmpty())
    }

    @Test
    fun `内容哈希不同进冲突相同则元数据LWW`() {
        val me = snapshot(mapOf(
            "conflict" to entry("conflict", updatedAt = 1L, hash = "hA"),
            "meta" to entry("meta", updatedAt = 1L, hash = "same")
        ))
        val peer = snapshot(mapOf(
            "conflict" to entry("conflict", updatedAt = 2L, hash = "hB"),
            "meta" to entry("meta", updatedAt = 2L, hash = "same")
        ))
        val plan = P2pMergePlanner.plan(me, peer, emptySet(), emptySet(), emptyMap(), emptyMap(), null, null)
        assertEquals(1, plan.conflicts.size)
        assertEquals("conflict", plan.conflicts[0].uuid)
        assertEquals(listOf("meta"), plan.metaApplyPeerWins.map { it.uuid })
    }

    @Test
    fun `出生日期不同进冲突`() {
        val me = snapshot(baby = SyncBaby("b", "小宝", 100L, null, 1L, 1L))
        val peer = snapshot(baby = SyncBaby("b", "小宝", 200L, null, 1L, 1L))
        val plan = P2pMergePlanner.plan(me, peer, emptySet(), emptySet(), emptyMap(), emptyMap(), null, null)
        assertTrue(plan.conflicts.any { it.kind == com.shiguang.baby.domain.sync.ConflictKind.BABY_BIRTH_DATE })
    }

    @Test
    fun `头像哈希不同时新updatedAt胜`() {
        val mine = AvatarMeta("hA", ".jpg", 100L, "a.jpg")
        val theirs = AvatarMeta("hB", ".jpg", 200L, "b.jpg")
        val plan = P2pMergePlanner.plan(snapshot(), snapshot(), emptySet(), emptySet(), emptyMap(), emptyMap(), mine, theirs)
        assertTrue(plan.avatarPull && !plan.avatarPush)
        val reversed = P2pMergePlanner.plan(snapshot(), snapshot(), emptySet(), emptySet(), emptyMap(), emptyMap(), theirs, mine)
        assertTrue(reversed.avatarPush && !reversed.avatarPull)
    }

    @Test
    fun `头像哈希相同不动作`() {
        val plan = P2pMergePlanner.plan(snapshot(), snapshot(), emptySet(), emptySet(), emptyMap(), emptyMap(),
            AvatarMeta("h", ".jpg", 100L, "a.jpg"), AvatarMeta("h", ".jpg", 900L, "b.jpg"))
        assertTrue(!plan.avatarPull && !plan.avatarPush)
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat testDebugUnitTest --tests "com.shiguang.baby.domain.p2p.P2pMergePlannerTest"`
Expected: 编译失败。

- [ ] **Step 3: 实现**

```kotlin
package com.shiguang.baby.domain.p2p

import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.RemoteSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncConflict
import com.shiguang.baby.domain.sync.SyncMediaEntry
import com.shiguang.baby.domain.sync.SyncMerger

data class P2pMergePlan(
    val toPull: List<SyncMediaEntry> = emptyList(),
    val toPush: List<SyncMediaEntry> = emptyList(),
    val toDeleteLocal: List<String> = emptyList(),
    val metaApplyPeerWins: List<SyncMediaEntry> = emptyList(),
    val babyApplyPeer: SyncBaby? = null,
    val conflicts: List<SyncConflict> = emptyList(),
    val avatarPull: Boolean = false,
    val avatarPush: Boolean = false
)

/**
 * 局域网双端合并决策。基于同一份交换快照（我方/对方 LocalSyncSnapshot + 双方删除日志 + 双方 dirty 集合），
 * 两端各自调用本函数得到互补计划。
 */
object P2pMergePlanner {

    fun plan(
        me: LocalSyncSnapshot,
        peer: LocalSyncSnapshot,
        myDirtyUuids: Set<String>,
        peerDirtyUuids: Set<String>,
        myDeleteLog: Map<String, Long>,
        peerDeleteLog: Map<String, Long>,
        myAvatar: AvatarMeta?,
        peerAvatar: AvatarMeta?
    ): P2pMergePlan {
        val base = SyncMerger.merge(me, RemoteSyncSnapshot(manifest = null, baby = peer.baby, media = peer.media))
        val toPull = base.toDownload.toMutableList()
        val toPush = base.toUpload.toMutableList()
        val toDeleteLocal = mutableListOf<String>()

        // 对方删除 × 本地状态
        for (uuid in peerDeleteLog.keys) {
            val mine = me.media[uuid] ?: continue
            if (uuid in myDirtyUuids) {
                toPush += mine            // 本地有未同步修改：保留胜出，推送恢复对方
            } else {
                toDeleteLocal += uuid     // 本地干净：应用删除
            }
        }

        // 本机删除 × 对方状态（恢复拉取）
        for (uuid in myDeleteLog.keys) {
            val theirs = peer.media[uuid] ?: continue
            if (uuid in peerDirtyUuids) {
                toPull += theirs          // 对方有未同步修改：对方胜，恢复本地
            }
            // 对方非 dirty：对方端会自行删除，我不拉取
        }

        var avatarPull = false
        var avatarPush = false
        val sameAvatarHash = myAvatar?.contentHash != null && myAvatar.contentHash == peerAvatar?.contentHash
        if (!sameAvatarHash) {
            when {
                myAvatar == null && peerAvatar != null -> avatarPull = true
                myAvatar != null && peerAvatar == null -> avatarPush = true
                myAvatar != null && peerAvatar != null ->
                    if (peerAvatar.updatedAt > myAvatar.updatedAt) avatarPull = true else avatarPush = true
            }
        }

        return P2pMergePlan(
            toPull = toPull.distinctBy { it.uuid },
            toPush = toPush.distinctBy { it.uuid },
            toDeleteLocal = toDeleteLocal,
            metaApplyPeerWins = base.metaRemoteWins,
            babyApplyPeer = base.babyToApplyRemote,
            conflicts = base.conflicts,
            avatarPull = avatarPull,
            avatarPush = avatarPush
        )
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: 同 Step 2。Expected: PASS（9 个用例）。

- [ ] **Step 5: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/domain/p2p/P2pMergePlanner.kt app/src/test/java/com/shiguang/baby/domain/p2p/P2pMergePlannerTest.kt
git commit -m "功能：新增局域网合并决策算法"
```

---

### Task 9: P2pConnection / P2pServer / P2pClient（连接层 + 回环测试）

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/data/p2p/P2pConnection.kt`
- Test: `app/src/test/java/com/shiguang/baby/data/p2p/P2pConnectionLoopbackTest.kt`

- [ ] **Step 1: 写失败测试**（JVM 本地回环，真 ServerSocket）

```kotlin
package com.shiguang.baby.data.p2p

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class P2pConnectionLoopbackTest {

    private fun pipePair(): Pair<P2pConnection, P2pConnection> {
        val aIn = PipedInputStream(1 shl 16)
        val aOut = PipedOutputStream()
        val bIn = PipedInputStream(1 shl 16)
        val bOut = PipedOutputStream()
        aIn.connect(bOut)
        bIn.connect(aOut)
        return P2pConnection(aIn, aOut) to P2pConnection(bIn, bOut)
    }

    @Test
    fun `内存管道双端互发文本`() = runBlocking {
        val (a, b) = pipePair()
        val job = async(Dispatchers.IO) { b.sendText("""{"t":"Hello"}""") }
        assertEquals("""{"t":"Hello"}""", a.receiveText())
        job.await()
    }

    @Test
    fun `sendBinary与receiveFrame配合`() = runBlocking {
        val (a, b) = pipePair()
        val payload = ByteArray(2048) { (it % 7).toByte() }
        val job = async(Dispatchers.IO) { b.sendBinary(payload) }
        val frame = a.receiveFrame()
        assertTrue(frame != null && frame.type == FrameCodec.TYPE_BINARY && frame.payload.contentEquals(payload))
        job.await()
    }

    @Test
    fun `receiveText拒绝二进制帧`() = runBlocking {
        val (a, b) = pipePair()
        val job = async(Dispatchers.IO) { b.sendBinary(ByteArray(10)) }
        assertFailsWith<P2pProtocolException> { a.receiveText() }
        job.await()
    }

    @Test
    fun `对端关闭后receive返回null`() = runBlocking {
        val (a, b) = pipePair()
        b.close()
        // 给管道传播一点时间
        Thread.sleep(100)
        assertNull(a.receiveFrame())
    }

    @Test
    fun `真实Socket服务端客户端回环`() = runBlocking {
        val server = P2pServer()
        val port = server.start()
        try {
            val serverJob = async(Dispatchers.IO) { server.accept() }
            val clientConn = P2pClient.connect("127.0.0.1", port, 5000)
            val serverConn = serverJob.await()
            val sendJob = async(Dispatchers.IO) { clientConn.sendText("ping") }
            assertEquals("ping", serverConn.receiveText())
            sendJob.await()
            clientConn.close()
            serverConn.close()
        } finally {
            server.stop()
        }
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat testDebugUnitTest --tests "com.shiguang.baby.data.p2p.P2pConnectionLoopbackTest"`
Expected: 编译失败。

- [ ] **Step 3: 实现**

```kotlin
package com.shiguang.baby.data.p2p

import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets

/** 单条 TCP 连接上的帧收发。发送线程安全（写锁），接收由会话脚本单线程驱动。 */
class P2pConnection(
    private val input: InputStream,
    private val output: OutputStream,
    private val onClosed: () -> Unit = {}
) {
    private val writeLock = Any()
    @Volatile private var closed = false

    fun sendText(json: String) = send(FrameCodec.TYPE_TEXT, json.toByteArray(StandardCharsets.UTF_8))

    fun sendBinary(bytes: ByteArray) = send(FrameCodec.TYPE_BINARY, bytes)

    private fun send(type: Int, payload: ByteArray) {
        val encoded = FrameCodec.encode(type, payload)
        synchronized(writeLock) {
            output.write(encoded)
            output.flush()
        }
    }

    /** 读一帧；流正常关闭返回 null。 */
    fun receiveFrame(): Frame? = FrameCodec.decode(input)

    /** 读一帧并要求是文本帧，返回其 JSON 字符串；二进制帧抛协议异常。 */
    fun receiveText(): String? {
        val frame = receiveFrame() ?: return null
        if (frame.type != FrameCodec.TYPE_TEXT) {
            throw P2pProtocolException("期望文本帧，收到类型 ${frame.type}")
        }
        return String(frame.payload, StandardCharsets.UTF_8)
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { input.close() }
        runCatching { output.close() }
        runCatching { onClosed() }
    }
}

/** TCP 服务端。默认端口 17520 起，被占用则 +1 递增尝试（方便 adb forward 固定转发）。 */
class P2pServer {
    private var serverSocket: ServerSocket? = null

    /** 返回实际监听端口；全部候选端口被占用时抛 IOException。 */
    fun start(preferredPort: Int = DEFAULT_PORT): Int {
        var port = preferredPort
        var lastError: java.io.IOException? = null
        for (i in 0 until 20) {
            try {
                serverSocket = ServerSocket(port)
                return port
            } catch (e: java.io.IOException) {
                lastError = e
                port++
            }
        }
        throw lastError ?: java.io.IOException("无法监听端口")
    }

    suspend fun accept(): P2pConnection = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val socket = serverSocket?.accept() ?: throw java.io.IOException("服务端未启动")
        socket.tcpNoDelay = true
        P2pConnection(socket.getInputStream(), socket.getOutputStream()) { runCatching { socket.close() } }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    companion object {
        const val DEFAULT_PORT = 17520
    }
}

object P2pClient {
    suspend fun connect(host: String, port: Int, timeoutMs: Int = 10_000): P2pConnection =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val socket = Socket()
            socket.tcpNoDelay = true
            try {
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            } catch (e: Exception) {
                runCatching { socket.close() }
                throw e
            }
            P2pConnection(socket.getInputStream(), socket.getOutputStream()) { runCatching { socket.close() } }
        }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: 同 Step 2。Expected: PASS（5 个用例）。

- [ ] **Step 5: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/data/p2p/P2pConnection.kt app/src/test/java/com/shiguang/baby/data/p2p/P2pConnectionLoopbackTest.kt
git commit -m "功能：新增P2P连接与服务端客户端"
```

---

### Task 10: LocalSnapshotBuilder 提取 + P2pLocalStore 接口与 Android 实现

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/data/sync/LocalSnapshotBuilder.kt`
- Create: `app/src/main/java/com/shiguang/baby/data/p2p/P2pLocalStore.kt`
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt`（改用 builder）

- [ ] **Step 1: 提取 LocalSnapshotBuilder**

把 `SyncCoordinator.buildLocalSnapshot()`（SyncCoordinator.kt:207-245）原样搬到新类：

```kotlin
package com.shiguang.baby.data.sync

import android.content.Context
import android.net.Uri
import com.shiguang.baby.data.repository.BabyRepository
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.data.repository.MediaRepository
import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncMediaEntry

/** 构建本地同步快照；两条同步通道共用。逻辑原提取自 SyncCoordinator。 */
class LocalSnapshotBuilder(
    private val context: Context,
    private val mediaRepository: MediaRepository,
    private val babyRepository: BabyRepository
) {
    suspend fun build(): LocalSyncSnapshot {
        val baby = babyRepository.getBabyInfoOnce()
        val mediaItems = mediaRepository.getAllMediaItemsOnce()
        val mediaMap = linkedMapOf<String, SyncMediaEntry>()
        val uriMap = linkedMapOf<String, String>()
        for (item in mediaItems) {
            if (item.uuid.isBlank()) continue
            val readableUri = MediaFileHelper.readableUri(context, item.uri)
            val displayName = MediaFileHelper.getDisplayName(context, readableUri)
            val ext = MediaFileHelper.getExtension(item.mimeType, displayName)
            val fileName = item.uuid + ext
            mediaMap[item.uuid] = SyncMediaEntry(
                uuid = item.uuid,
                mediaType = item.mediaType.name,
                takenAt = item.takenAt,
                createdAt = item.createdAt,
                updatedAt = item.updatedAt,
                mimeType = item.mimeType,
                fileSize = item.fileSize,
                durationMs = item.durationMs,
                note = item.note,
                timeSource = item.timeSource.name,
                file = fileName,
                contentHash = item.contentHash
            )
            uriMap[item.uuid] = item.uri
        }
        val syncBaby = baby?.let {
            SyncBaby(
                uuid = it.uuid.ifBlank { java.util.UUID.randomUUID().toString() },
                name = it.name,
                birthDate = it.birthDate,
                avatarFile = null,
                createdAt = it.createdAt,
                updatedAt = it.updatedAt
            )
        }
        return LocalSyncSnapshot(syncBaby, mediaMap, uriMap)
    }
}
```

`SyncCoordinator` 中：删除 `buildLocalSnapshot()` 方法，类内加字段 `private val snapshotBuilder = LocalSnapshotBuilder(context, mediaRepository, babyRepository)`，原 `buildLocalSnapshot()` 调用处（`sync()`、`publishRemotePackage()`）改为 `snapshotBuilder.build()`。

- [ ] **Step 2: 定义 P2pLocalStore 接口 + Android 实现**

```kotlin
package com.shiguang.baby.data.p2p

import android.content.Context
import android.net.Uri
import com.shiguang.baby.data.repository.BabyRepository
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.data.repository.MediaRepository
import com.shiguang.baby.data.sync.DeleteLogStore
import com.shiguang.baby.data.sync.LocalSnapshotBuilder
import com.shiguang.baby.domain.model.BabyInfo
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.p2p.AVATAR_UUID
import com.shiguang.baby.domain.p2p.AvatarMeta
import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncMediaEntry
import java.io.File
import java.security.MessageDigest

/** P2P 引擎对本机数据的全部依赖（引擎依赖此接口而非 Room/Context，便于 JVM 测试）。 */
interface P2pLocalStore {
    suspend fun buildSnapshot(): LocalSyncSnapshot
    suspend fun dirtyUuids(): Set<String>
    suspend fun deleteLog(): Map<String, Long>
    suspend fun mediaFile(uuid: String): File?
    /** 将校验通过的临时文件落为正式媒体并入库；若该 uuid 在删除日志中则同时清除（恢复语义）。 */
    suspend fun applyMedia(entry: SyncMediaEntry, downloadedFile: File)
    suspend fun deleteLocal(uuids: Collection<String>)
    suspend fun avatarMeta(): AvatarMeta?
    suspend fun avatarFile(): File?
    suspend fun applyAvatar(fromFile: File, meta: AvatarMeta)
    suspend fun applyBaby(baby: SyncBaby)
    fun freeBytes(): Long
}

class AndroidP2pLocalStore(
    private val context: Context,
    private val mediaRepository: MediaRepository,
    private val babyRepository: BabyRepository,
    private val deleteLogStore: DeleteLogStore
) : P2pLocalStore {

    private val snapshotBuilder = LocalSnapshotBuilder(context, mediaRepository, babyRepository)

    override suspend fun buildSnapshot(): LocalSyncSnapshot = snapshotBuilder.build()

    override suspend fun dirtyUuids(): Set<String> =
        mediaRepository.getAllMediaItemsOnce().filter { it.syncDirty }.map { it.uuid }.toSet()

    override suspend fun deleteLog(): Map<String, Long> = deleteLogStore.all()

    override suspend fun mediaFile(uuid: String): File? {
        if (uuid == AVATAR_UUID) return avatarFile()
        val item = mediaRepository.getByUuid(uuid) ?: return null
        return try {
            MediaFileHelper.resolveFile(context, Uri.parse(item.uri))
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun applyMedia(entry: SyncMediaEntry, downloadedFile: File) {
        val extension = if (entry.file.startsWith(".")) entry.file else "." + entry.file.substringAfterLast('.', "jpg")
        val mediaType = entry.mediaTypeEnum()
        val subDir = when (mediaType) {
            MediaType.VIDEO -> "Movies"
            MediaType.AUDIO -> "Music"
            MediaType.PHOTO -> "Pictures"
        }
        val dir = File(context.filesDir, subDir)
        if (!dir.exists()) dir.mkdirs()
        val dest = File(dir, "SYNC_${entry.uuid}$extension")
        if (dest.exists()) dest.delete()
        if (!downloadedFile.renameTo(dest) && !downloadedFile.copyTo(dest, overwrite = true).exists()) {
            throw java.io.IOException("落地失败: ${entry.uuid}")
        }
        val uri = MediaFileHelper.toFileProviderUri(context, dest).toString()
        val existing = mediaRepository.getByUuid(entry.uuid)
        val item = MediaItem(
            id = existing?.id ?: 0,
            uuid = entry.uuid,
            uri = uri,
            mediaType = mediaType,
            takenAt = entry.takenAt,
            createdAt = entry.createdAt,
            updatedAt = entry.updatedAt,
            mimeType = entry.mimeType,
            fileSize = if (entry.fileSize > 0) entry.fileSize else dest.length(),
            durationMs = entry.durationMs,
            thumbnailUri = existing?.thumbnailUri,
            babyId = existing?.babyId ?: 0,
            note = entry.note,
            timeSource = entry.timeSourceEnum(),
            contentHash = entry.contentHash,
            remoteFsId = existing?.remoteFsId,
            syncDirty = false
        )
        if (existing != null && existing.uri != uri) {
            MediaFileHelper.deleteInternalUri(context, existing.uri)
        }
        mediaRepository.upsertFromSync(item)
        deleteLogStore.clear(listOf(entry.uuid))
    }

    override suspend fun deleteLocal(uuids: Collection<String>) {
        mediaRepository.deleteByUuids(uuids)
    }

    override suspend fun avatarMeta(): AvatarMeta? {
        val baby = babyRepository.getBabyInfoOnce() ?: return null
        val uriString = baby.avatarUri ?: return null
        val file = try {
            MediaFileHelper.resolveFile(context, Uri.parse(uriString))
        } catch (_: Exception) {
            null
        } ?: return null
        if (!file.exists()) return null
        val ext = "." + file.extension.ifBlank { "jpg" }
        return AvatarMeta(
            contentHash = md5Hex(file),
            extension = ext,
            updatedAt = baby.updatedAt,
            fileName = "SYNC_$AVATAR_UUID$ext"
        )
    }

    override suspend fun avatarFile(): File? = try {
        val baby = babyRepository.getBabyInfoOnce() ?: return null
        val uriString = baby.avatarUri ?: return null
        MediaFileHelper.resolveFile(context, Uri.parse(uriString))?.takeIf { it.exists() }
    } catch (_: Exception) {
        null
    }

    override suspend fun applyAvatar(fromFile: File, meta: AvatarMeta) {
        val dir = File(context.filesDir, "Pictures")
        if (!dir.exists()) dir.mkdirs()
        val dest = File(dir, meta.fileName)
        if (dest.exists()) dest.delete()
        if (!fromFile.renameTo(dest) && !fromFile.copyTo(dest, overwrite = true).exists()) {
            throw java.io.IOException("头像落地失败")
        }
        val uri = MediaFileHelper.toFileProviderUri(context, dest).toString()
        val existing = babyRepository.getBabyInfoOnce()
        babyRepository.upsertFromSync(
            BabyInfo(
                id = existing?.id ?: 0,
                uuid = existing?.uuid ?: java.util.UUID.randomUUID().toString(),
                name = existing?.name ?: "我的宝宝",
                birthDate = existing?.birthDate ?: 0L,
                avatarUri = uri,
                createdAt = existing?.createdAt ?: meta.updatedAt,
                updatedAt = meta.updatedAt
            )
        )
    }

    override suspend fun applyBaby(baby: SyncBaby) {
        val existing = babyRepository.getBabyInfoOnce()
        babyRepository.upsertFromSync(
            BabyInfo(
                id = existing?.id ?: 0,
                uuid = baby.uuid,
                name = baby.name,
                birthDate = baby.birthDate,
                avatarUri = existing?.avatarUri,
                createdAt = baby.createdAt,
                updatedAt = baby.updatedAt
            )
        )
    }

    override fun freeBytes(): Long = context.filesDir.usableSpace

    private fun md5Hex(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        java.io.FileInputStream(file).use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
```

- [ ] **Step 3: 编译 + 回归**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat assembleDebug testDebugUnitTest --tests "com.shiguang.baby.domain.sync.*"`
Expected: BUILD SUCCESSFUL。

- [ ] **Step 4: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/data/sync/LocalSnapshotBuilder.kt app/src/main/java/com/shiguang/baby/data/p2p/P2pLocalStore.kt app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt
git commit -m "重构：提取本地快照构建器并新增P2P本地存储"
```

---

### Task 11: P2pSyncEngine（会话编排引擎）

> **实现勘误（执行期发现）**：下方原会话脚本（双端交替发起 FileRequest）存在死锁缺陷——发起方冲突弹窗期间双方可能同时阻塞读、互等消息。实现改为**单驱动模型**：发起方是唯一驱动者，基于同一份交换快照**代算对方计划**（`P2pMergePlanner.plan(peer, me, ...)`——两端计划互补性已由 T8 双视角测试保证），依次完成：冲突裁决（弹窗后发 ConflictChoice）→ 拉取（FileRequest，对方 serve）→ 推送（新消息 `FilePush(entryJson)` 携带完整元数据 + CHUNK + FileEnd，对方被动接收 apply）→ baby 传输（新消息 `BabyUpdate(babyJson)`）→ Done 交换。响应方为纯 serve 循环（处理 FileRequest/FilePush/ConflictChoice/BabyUpdate/Done/Cancel/Err），不主动发起任何请求。下方代码中的 `runInitiator`/`runResponder`/会话脚本图**以此勘误为准**，辅助函数（pullFiles/receiveOneFile/serveRequest/buildHelloAck/decodePeerSnapshot/avatarEntry/ensureSpace/md5Hex/finish*）仍有效；`applyPeerMeta` 已改用 `store.applyMeta`（T10 审查修正）。协议扩展（FilePush/BabyUpdate）随本任务一并加入 P2pProtocol.kt 并补往返测试。

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt`
- Test: `app/src/test/java/com/shiguang/baby/data/p2p/P2pSyncEngineTest.kt`

会话脚本（双方按此顺序执行，单条连接半双工）：

```
发起方 I                         接收方 R
────────                         ────────
I→R Hello(配对码)                 校验配对码/版本，失败→Err+断开
R→I HelloAck                     I→R HelloAck
（双方各自 plan）
I→R FileRequest(I.toPull+头像)    serve（META/CHUNK*/END 流）
R→I FileRequest(R.toPull+头像)    （I serve）
若 I 有冲突：逐项裁决
I→R ConflictChoice×n             R 记录 wanted（keep=LOCAL 的 uuid）
I→R FileRequest(keep=PEER的uuid)  R serve
                                 R→I FileRequest(wanted)（I serve）
双方应用本地删除/meta/baby
I→R Done                          R 收到后发 Done，双方结束
```

裁决规则（实现选择，比设计略收紧）：配对码单次校验失败即断开；**冲突由发起方统一裁决**，接收方界面显示"等待对方选择"。

- [ ] **Step 1: 写失败测试**（内存管道 + FakeStore 跑完整会话）

```kotlin
package com.shiguang.baby.data.p2p

import com.shiguang.baby.domain.p2p.AvatarMeta
import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncMediaEntry
import com.shiguang.baby.domain.sync.SyncResultEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class P2pSyncEngineTest {

    private fun entry(uuid: String, updatedAt: Long = 1L, hash: String? = null, note: String = "") = SyncMediaEntry(
        uuid = uuid, mediaType = "PHOTO", takenAt = 1L, createdAt = 1L, updatedAt = updatedAt,
        mimeType = "image/jpeg", fileSize = 0L, note = note, file = "$uuid.jpg",
        contentHash = hash ?: "hash-$uuid"
    )

    private class FakeStore(
        var media: Map<String, SyncMediaEntry> = emptyMap(),
        var files: Map<String, ByteArray> = emptyMap(),
        var deleteLog: Map<String, Long> = emptyMap(),
        var dirty: Set<String> = emptySet(),
        var baby: SyncBaby? = null,
        var avatar: AvatarMeta? = null,
        var avatarBytes: ByteArray? = null
    ) : P2pLocalStore {
        val applied = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        var appliedBaby: SyncBaby? = null
        var appliedAvatar: AvatarMeta? = null
        val tmpDir = Files.createTempDirectory("p2p").toFile()

        override suspend fun buildSnapshot() = LocalSyncSnapshot(baby, media, media.mapValues { "content://${it.key}" })
        override suspend fun dirtyUuids() = dirty
        override suspend fun deleteLog() = deleteLog
        override suspend fun mediaFile(uuid: String): File? {
            avatar?.let { if (uuid == "baby-avatar") return File(tmpDir, "avatar").apply { writeBytes(avatarBytes!!) } }
            return files[uuid]?.let { File(tmpDir, uuid).apply { writeBytes(it) } }
        }
        override suspend fun applyMedia(entry: SyncMediaEntry, downloadedFile: File) {
            applied += entry.uuid
            media = media + (entry.uuid to entry)
            files = files + (entry.uuid to downloadedFile.readBytes())
        }
        override suspend fun deleteLocal(uuids: Collection<String>) {
            deleted += uuids
            media = media - uuids.toSet()
        }
        override suspend fun avatarMeta() = avatar
        override suspend fun avatarFile(): File? =
            avatarBytes?.let { File(tmpDir, "avatarSrc").apply { writeBytes(it) } }
        override suspend fun applyAvatar(fromFile: File, meta: AvatarMeta) {
            appliedAvatar = meta
            avatarBytes = fromFile.readBytes()
            avatar = meta
        }
        override suspend fun applyBaby(b: SyncBaby) { appliedBaby = b; baby = b }
        override fun freeBytes() = 1L shl 40
    }

    private fun pipePair(): Pair<P2pConnection, P2pConnection> {
        val aIn = PipedInputStream(1 shl 16); val aOut = PipedOutputStream()
        val bIn = PipedInputStream(1 shl 16); val bOut = PipedOutputStream()
        aIn.connect(bOut); bIn.connect(aOut)
        return P2pConnection(aIn, aOut) to P2pConnection(bIn, bOut)
    }

    private fun runSession(
        initiatorStore: P2pLocalStore,
        responderStore: P2pLocalStore,
        expectedCode: String = "123456",
        actualCode: String = "123456",
        resolver: suspend (List<com.shiguang.baby.domain.sync.SyncConflict>) -> Map<String, String> = { emptyMap() }
    ): Pair<P2pProgress, P2pProgress> = runBlocking {
        val (iConn, rConn) = pipePair()
        val iEngine = P2pSyncEngine(initiatorStore)
        val rEngine = P2pSyncEngine(responderStore)
        val rJob = async(Dispatchers.IO) {
            rEngine.runResponder(rConn, expectedCode, "R-Device", "r-id")
        }
        val iResult = iEngine.runInitiator(iConn, actualCode, "I-Device", "i-id", resolver)
        val rResult = rJob.await()
        iResult to rResult
    }

    @Test
    fun `双向互传新增媒体`() {
        val iStore = FakeStore(media = mapOf("onlyI" to entry("onlyI")), files = mapOf("onlyI" to byteArrayOf(1, 2, 3)))
        val rStore = FakeStore(media = mapOf("onlyR" to entry("onlyR")), files = mapOf("onlyR" to byteArrayOf(4, 5)))
        val (iRes, rRes) = runSession(iStore, rStore)
        assertTrue(iRes is P2pProgress.Done && rRes is P2pProgress.Done)
        assertEquals(listOf("onlyR"), iStore.applied)
        assertEquals(listOf("onlyI"), rStore.applied)
        assertEquals((iRes as P2pProgress.Done).summary.downloaded, 1)
        assertEquals((rRes as P2pProgress.Done).summary.downloaded, 1)
    }

    @Test
    fun `对方删除且本机干净则本机应用删除`() {
        val iStore = FakeStore(media = mapOf("x" to entry("x")))
        val rStore = FakeStore(deleteLog = mapOf("x" to 100L)) // r 已删 x
        val (iRes, _) = runSession(iStore, rStore)
        assertTrue(iRes is P2pProgress.Done)
        assertEquals(listOf("x"), iStore.deleted)
    }

    @Test
    fun `配对码错误双方失败`() {
        val (iRes, rRes) = runSession(FakeStore(), FakeStore(), expectedCode = "111111", actualCode = "999999")
        assertTrue(iRes is P2pProgress.Failed && rRes is P2pProgress.Failed)
    }

    @Test
    fun `内容冲突由发起方裁决保留对方`() {
        val iStore = FakeStore(
            media = mapOf("c" to entry("c", hash = "hash-i", note = "i")),
            files = mapOf("c" to byteArrayOf(1))
        )
        val rStore = FakeStore(
            media = mapOf("c" to entry("c", hash = "hash-r", note = "r")),
            files = mapOf("c" to byteArrayOf(9, 9))
        )
        val (iRes, rRes) = runSession(iStore, rStore) { conflicts ->
            assertEquals(1, conflicts.size)
            mapOf(conflicts[0].uuid to P2pProtocol.KEEP_PEER)
        }
        assertTrue(iRes is P2pProgress.Done && rRes is P2pProgress.Done)
        assertTrue(iStore.applied.contains("c")) // 发起方拉取对方版本
        assertEquals("hash-r", iStore.media["c"]?.contentHash)
    }

    @Test
    fun `内容冲突由发起方裁决保留本机`() {
        val iStore = FakeStore(
            media = mapOf("c" to entry("c", hash = "hash-i")),
            files = mapOf("c" to byteArrayOf(1))
        )
        val rStore = FakeStore(
            media = mapOf("c" to entry("c", hash = "hash-r")),
            files = mapOf("c" to byteArrayOf(9))
        )
        val (iRes, rRes) = runSession(iStore, rStore) { conflicts ->
            mapOf(conflicts[0].uuid to P2pProtocol.KEEP_LOCAL)
        }
        assertTrue(iRes is P2pProgress.Done && rRes is P2pProgress.Done)
        assertTrue(rStore.applied.contains("c")) // 接收方拉取发起方版本
        assertEquals("hash-i", rStore.media["c"]?.contentHash)
    }

    @Test
    fun `元数据LWW自动应用对方备注`() {
        val iStore = FakeStore(media = mapOf("m" to entry("m", updatedAt = 100L, hash = "same", note = "旧")))
        val rStore = FakeStore(media = mapOf("m" to entry("m", updatedAt = 200L, hash = "same", note = "新")))
        val (iRes, _) = runSession(iStore, rStore)
        assertTrue(iRes is P2pProgress.Done)
        assertEquals("新", iStore.media["m"]?.note)
    }

    @Test
    fun `哈希校验失败拉取失败不中断整体`() {
        val iStore = FakeStore()
        // 对方声称 hash-X 但文件内容对不上
        val rStore = FakeStore(
            media = mapOf("bad" to entry("bad", hash = "declared-hash")),
            files = mapOf("bad" to byteArrayOf(1, 2, 3))
        )
        val (iRes, _) = runSession(iStore, rStore)
        // 单项失败：整体仍 Done，但该条未入库
        assertTrue(iRes is P2pProgress.Done)
        assertTrue(iStore.applied.isEmpty())
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat testDebugUnitTest --tests "com.shiguang.baby.data.p2p.P2pSyncEngineTest"`
Expected: 编译失败。

- [ ] **Step 3: 实现**

```kotlin
package com.shiguang.baby.data.p2p

import com.shiguang.baby.domain.p2p.AVATAR_UUID
import com.shiguang.baby.domain.p2p.AvatarMeta
import com.shiguang.baby.domain.p2p.P2pMergePlanner
import com.shiguang.baby.domain.sync.ConflictKind
import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncMediaEntry
import com.shiguang.baby.domain.sync.SyncMediaIndex
import com.shiguang.baby.domain.sync.SyncPackageCodec
import com.shiguang.baby.domain.sync.SyncResultEvent
import com.shiguang.baby.data.sync.DeleteLogCodec
import com.shiguang.baby.data.sync.SyncResultNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class P2pSyncSummary(
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val deleted: Int = 0,
    val conflictCount: Int = 0
)

sealed class P2pProgress {
    data object Idle : P2pProgress()
    data object Exchanging : P2pProgress()
    data object Merging : P2pProgress()
    data class Transferring(val label: String, val current: Int, val total: Int) : P2pProgress()
    data class Conflicting(val pending: Int) : P2pProgress()
    data class Done(val summary: P2pSyncSummary) : P2pProgress()
    data class Failed(val message: String) : P2pProgress()
}

class P2pCancelled(message: String) : Exception(message)

/**
 * 面对面同步会话引擎。runInitiator 由发起方（点击对方设备/手动连接的一方）调用，
 * runResponder 由被连接方调用。双方在单条连接上按固定脚本半双工交换。
 */
class P2pSyncEngine(private val store: P2pLocalStore) {

    private val _progress = MutableStateFlow<P2pProgress>(P2pProgress.Idle)
    val progress: StateFlow<P2pProgress> = _progress.asStateFlow()

    private val resultNotifier = SyncResultNotifier()
    val resultEvents: Flow<SyncResultEvent> = resultNotifier.events

    private val chunkBuf = ByteArray(512 * 1024)

    /** 发起方：pairCode 为输入的配对码；resolveConflicts 在存在冲突时回调（UI 弹窗），返回 uuid -> keep。 */
    suspend fun runInitiator(
        conn: P2pConnection,
        pairCode: String,
        deviceName: String,
        deviceId: String,
        resolveConflicts: suspend (List<com.shiguang.baby.domain.sync.SyncConflict>) -> Map<String, String>
    ): P2pProgress {
        var downloaded = 0
        var uploaded = 0
        var deletedCount = 0
        return try {
            conn.sendText(P2pProtocol.encode(P2pMessage.Hello(P2P_PROTOCOL_VERSION, deviceName, deviceId, pairCode)))
            val ackText = conn.receiveText() ?: throw P2pProtocolException("连接中断")
            val ack = P2pProtocol.decode(ackText) as? P2pMessage.HelloAck
                ?: throw P2pProtocolException("期望 HelloAck")
            if (ack.protocolVersion != P2P_PROTOCOL_VERSION) {
                conn.sendText(P2pProtocol.encode(P2pMessage.Err(P2pProtocol.ERR_VERSION, "协议版本不一致，请双方升级 App")))
                throw P2pProtocolException("协议版本不一致")
            }
            _progress.value = P2pProgress.Exchanging
            val mySnapshot = store.buildSnapshot()
            val myAck = buildHelloAck(mySnapshot, deviceName, deviceId)
            conn.sendText(P2pProtocol.encode(myAck))

            _progress.value = P2pProgress.Merging
            val peerSnapshot = decodePeerSnapshot(ack)
            val plan = P2pMergePlanner.plan(
                me = mySnapshot, peer = peerSnapshot,
                myDirtyUuids = store.dirtyUuids(), peerDirtyUuids = ack.dirtyUuids.toSet(),
                myDeleteLog = store.deleteLog(), peerDeleteLog = DeleteLogCodec.decode(ack.deleteLogJson),
                myAvatar = store.avatarMeta(), peerAvatar = P2pProtocol.decodeAvatarMeta(ack.avatarMetaJson)
            )

            // 阶段A：发起方拉取
            val pullList = plan.toPull.toMutableList()
            if (plan.avatarPull) pullList += avatarEntry(peerSnapshot, P2pProtocol.decodeAvatarMeta(ack.avatarMetaJson))
            ensureSpace(pullList)
            pullFiles(conn, pullList) { downloaded += it }

            // 冲突阶段：发起方裁决（在 serve 循环之前完成本地准备）
            val conflictWantedPeer = mutableListOf<SyncMediaEntry>()
            if (plan.conflicts.isNotEmpty()) {
                val choices = resolveConflicts(plan.conflicts)
                for (conflict in plan.conflicts) {
                    val keep = choices[conflict.uuid] ?: continue
                    conn.sendText(P2pProtocol.encode(P2pMessage.ConflictChoice(conflict.uuid, conflict.kind.name, keep)))
                    when {
                        conflict.kind == ConflictKind.BABY_BIRTH_DATE && keep == P2pProtocol.KEEP_PEER ->
                            conflict.remoteBaby?.let { store.applyBaby(it) }
                        conflict.kind == ConflictKind.MEDIA_CONTENT && keep == P2pProtocol.KEEP_PEER ->
                            conflict.remoteMedia?.let { conflictWantedPeer += it }
                        // keep == KEEP_LOCAL：无需本地动作，对方会来拉取（serve 循环处理）
                    }
                }
            }
            // 阶段D：发起方拉取冲突中对方胜出的文件
            pullFiles(conn, conflictWantedPeer) { downloaded += it }

            // 阶段B/E：发起方进入 serve 循环，处理对方的 FileRequest，直到收到 Done
            uploaded += serveLoop(conn) { }

            // 应用本地删除 / meta / baby
            deletedCount = plan.toDeleteLocal.size
            if (plan.toDeleteLocal.isNotEmpty()) store.deleteLocal(plan.toDeleteLocal)
            for (meta in plan.metaApplyPeerWins) store.applyMeta(meta)
            plan.babyApplyPeer?.let { store.applyBaby(it) }

            val summary = P2pSyncSummary(uploaded, downloaded, deletedCount, plan.conflicts.size)
            conn.sendText(P2pProtocol.encode(P2pMessage.Done(summary.uploaded, summary.downloaded, summary.deleted, summary.conflictCount)))
            finishDone(summary)
        } catch (e: P2pCancelled) {
            finishFailed("同步已取消")
        } catch (e: CancellationException) {
            runCatching { conn.close() }
            throw e
        } catch (e: Exception) {
            runCatching { conn.sendText(P2pProtocol.encode(P2pMessage.Cancel(e.message ?: "错误"))) }
            finishFailed(e.message ?: "同步失败")
        } finally {
            runCatching { conn.close() }
        }
    }

    suspend fun runResponder(
        conn: P2pConnection,
        expectedPairCode: String,
        deviceName: String,
        deviceId: String
    ): P2pProgress {
        var downloaded = 0
        var uploaded = 0
        var deletedCount = 0
        return try {
            val helloText = conn.receiveText() ?: throw P2pProtocolException("连接中断")
            val hello = P2pProtocol.decode(helloText) as? P2pMessage.Hello
                ?: throw P2pProtocolException("期望 Hello")
            if (hello.protocolVersion != P2P_PROTOCOL_VERSION) {
                conn.sendText(P2pProtocol.encode(P2pMessage.Err(P2pProtocol.ERR_VERSION, "协议版本不一致，请双方升级 App")))
                throw P2pProtocolException("协议版本不一致")
            }
            if (hello.pairCode != expectedPairCode) {
                conn.sendText(P2pProtocol.encode(P2pMessage.Err(P2pProtocol.ERR_PAIR_CODE, "配对码错误")))
                throw P2pProtocolException("配对码错误")
            }
            _progress.value = P2pProgress.Exchanging
            val mySnapshot = store.buildSnapshot()
            conn.sendText(P2pProtocol.encode(buildHelloAck(mySnapshot, deviceName, deviceId)))
            val ackText = conn.receiveText() ?: throw P2pProtocolException("连接中断")
            val ack = P2pProtocol.decode(ackText) as? P2pMessage.HelloAck
                ?: throw P2pProtocolException("期望 HelloAck")

            _progress.value = P2pProgress.Merging
            val peerSnapshot = decodePeerSnapshot(ack)
            val plan = P2pMergePlanner.plan(
                me = mySnapshot, peer = peerSnapshot,
                myDirtyUuids = store.dirtyUuids(), peerDirtyUuids = ack.dirtyUuids.toSet(),
                myDeleteLog = store.deleteLog(), peerDeleteLog = DeleteLogCodec.decode(ack.deleteLogJson),
                myAvatar = store.avatarMeta(), peerAvatar = P2pProtocol.decodeAvatarMeta(ack.avatarMetaJson)
            )

            // 阶段B：接收方先 serve 发起方的拉取（阶段A 的请求已到达）
            uploaded += serveOnce(conn)

            // 冲突：等待发起方 ConflictChoice 帧（与 FileRequest 混在读循环里）
            val conflictWanted = mutableListOf<SyncMediaEntry>()
            var babyConflictKeepPeer = false
            // 阶段E 之前的读循环：处理 ConflictChoice 与后续 FileRequest
            loop@ while (true) {
                val text = conn.receiveText() ?: throw P2pProtocolException("连接中断")
                when (val msg = P2pProtocol.decode(text)) {
                    is P2pMessage.ConflictChoice -> {
                        val conflict = plan.conflicts.firstOrNull { it.uuid == msg.uuid } ?: continue@loop
                        when {
                            msg.kind == ConflictKind.BABY_BIRTH_DATE.name && msg.keep == P2pProtocol.KEEP_PEER ->
                                babyConflictKeepPeer = true
                            msg.kind == ConflictKind.MEDIA_CONTENT.name && msg.keep == P2pProtocol.KEEP_LOCAL ->
                                conflict.localMedia?.let { conflictWanted += it }
                        }
                    }
                    is P2pMessage.FileRequest -> {
                        uploaded += serveRequest(conn, msg.uuids)
                    }
                    is P2pMessage.Done -> break@loop
                    is P2pMessage.Cancel -> throw P2pCancelled(msg.reason)
                    is P2pMessage.Err -> throw P2pProtocolException(msg.message)
                    else -> throw P2pProtocolException("意外的消息 ${msg.t}")
                }
            }

            // 接收方拉取：基础 toPull + 头像 + 冲突中对方胜出
            val pullList = plan.toPull.toMutableList()
            if (plan.avatarPull) pullList += avatarEntry(peerSnapshot, P2pProtocol.decodeAvatarMeta(ack.avatarMetaJson))
            pullList += conflictWanted
            ensureSpace(pullList)
            pullFiles(conn, pullList) { downloaded += it }

            // 应用本地
            deletedCount = plan.toDeleteLocal.size
            if (plan.toDeleteLocal.isNotEmpty()) store.deleteLocal(plan.toDeleteLocal)
            for (meta in plan.metaApplyPeerWins) store.applyMeta(meta)
            plan.babyApplyPeer?.let { store.applyBaby(it) }
            if (babyConflictKeepPeer) {
                peerSnapshot.baby?.let { store.applyBaby(it) }
            }

            val summary = P2pSyncSummary(uploaded, downloaded, deletedCount, plan.conflicts.size)
            conn.sendText(P2pProtocol.encode(P2pMessage.Done(summary.uploaded, summary.downloaded, summary.deleted, summary.conflictCount)))
            finishDone(summary)
        } catch (e: P2pCancelled) {
            finishFailed("同步已取消")
        } catch (e: CancellationException) {
            runCatching { conn.close() }
            throw e
        } catch (e: Exception) {
            runCatching { conn.sendText(P2pProtocol.encode(P2pMessage.Cancel(e.message ?: "错误"))) }
            finishFailed(e.message ?: "同步失败")
        } finally {
            runCatching { conn.close() }
        }
    }

    // ---------- 内部 ----------

    /** 磁盘空间检查：待拉取总量（entry.fileSize 之和）超过本机剩余空间时中止会话。 */
    private suspend fun ensureSpace(entries: List<SyncMediaEntry>) {
        val totalBytes = entries.sumOf { it.fileSize }.let { if (it <= 0) 0L else it }
        if (totalBytes > 0 && store.freeBytes() in 1 until totalBytes) {
            throw P2pCancelled("本机存储空间不足（需约 ${totalBytes / 1024 / 1024}MB）")
        }
    }

    /** 拉取一批文件：发送 FileRequest → 逐个接收 META/CHUNK*/END → 校验 → apply。返回成功数。 */
    private suspend fun pullFiles(conn: P2pConnection, entries: List<SyncMediaEntry>, onApplied: (Int) -> Unit) {
        if (entries.isEmpty()) return
        conn.sendText(P2pProtocol.encode(P2pMessage.FileRequest(entries.map { it.uuid })))
        var done = 0
        for (entry in entries) {
            _progress.value = P2pProgress.Transferring("拉取", done + 1, entries.size)
            receiveOneFile(conn, entry)
            done++
            onApplied(1)
        }
    }

    private suspend fun receiveOneFile(conn: P2pConnection, entry: SyncMediaEntry) {
        val metaText = conn.receiveText() ?: throw P2pProtocolException("连接中断")
        val meta = P2pProtocol.decode(metaText) as? P2pMessage.FileMeta
            ?: throw P2pProtocolException("期望 FileMeta")
        val tmp = File.createTempFile("p2p_", ".tmp")
        try {
            FileOutputStream(tmp).use { out ->
                while (true) {
                    val frame = conn.receiveFrame() ?: throw P2pProtocolException("连接中断")
                    if (frame.type == FrameCodec.TYPE_TEXT) {
                        val end = P2pProtocol.decode(String(frame.payload, Charsets.UTF_8)) as? P2pMessage.FileEnd
                            ?: throw P2pProtocolException("期望 FileEnd")
                        if (end.uuid != entry.uuid) throw P2pProtocolException("文件流 uuid 不匹配")
                        break
                    }
                    out.write(frame.payload)
                }
            }
            val actual = md5Hex(tmp)
            if (!meta.contentHash.isNullOrBlank() && actual != meta.contentHash) {
                tmp.delete()
                throw java.io.IOException("哈希校验失败: ${entry.uuid}")
            }
            if (entry.uuid == AVATAR_UUID) {
                store.applyAvatar(tmp, AvatarMeta(meta.contentHash, ".${meta.fileName.substringAfterLast('.', "jpg")}", entry.updatedAt, meta.fileName))
            } else {
                store.applyMedia(entry, tmp)
            }
        } catch (e: java.io.IOException) {
            // 单文件失败：跳过（tmp 已清理），整体继续
            tmp.delete()
        }
    }

    /** serve 一轮：读一条 FileRequest 并服务完（用于阶段A 的首次响应）。 */
    private suspend fun serveOnce(conn: P2pConnection): Int {
        val text = conn.receiveText() ?: throw P2pProtocolException("连接中断")
        return when (val msg = P2pProtocol.decode(text)) {
            is P2pMessage.FileRequest -> serveRequest(conn, msg.uuids)
            is P2pMessage.Done -> 0          // 对方没有要拉的
            is P2pMessage.Cancel -> throw P2pCancelled(msg.reason)
            else -> throw P2pProtocolException("意外的消息 ${msg.t}")
        }
    }

    /** serve 循环：持续处理 FileRequest 直到 Done。返回服务成功的文件数。 */
    private suspend fun serveLoop(conn: P2pConnection, onServed: () -> Unit): Int {
        var served = 0
        loop@ while (true) {
            val text = conn.receiveText() ?: throw P2pProtocolException("连接中断")
            when (val msg = P2pProtocol.decode(text)) {
                is P2pMessage.FileRequest -> served += serveRequest(conn, msg.uuids)
                is P2pMessage.Done -> break@loop
                is P2pMessage.Cancel -> throw P2pCancelled(msg.reason)
                is P2pMessage.Err -> throw P2pProtocolException(msg.message)
                else -> throw P2pProtocolException("意外的消息 ${msg.t}")
            }
        }
        return served
    }

    private suspend fun serveRequest(conn: P2pConnection, uuids: List<String>): Int {
        var served = 0
        for ((index, uuid) in uuids.withIndex()) {
            _progress.value = P2pProgress.Transferring("对方拉取", index + 1, uuids.size)
            val file = store.mediaFile(uuid) ?: continue
            val entry = if (uuid == AVATAR_UUID) {
                avatarEntry(store.buildSnapshot(), store.avatarMeta())
            } else {
                store.buildSnapshot().media[uuid]
            } ?: continue
            conn.sendText(P2pProtocol.encode(
                P2pMessage.FileMeta(uuid, entry.file, entry.mimeType, file.length(), entry.contentHash)
            ))
            java.io.FileInputStream(file).use { input ->
                while (true) {
                    val n = input.read(chunkBuf)
                    if (n <= 0) break
                    conn.sendBinary(if (n == chunkBuf.size) chunkBuf else chunkBuf.copyOf(n))
                }
            }
            conn.sendText(P2pProtocol.encode(P2pMessage.FileEnd(uuid, entry.contentHash)))
            served++
        }
        return served
    }

    private suspend fun buildHelloAck(snapshot: LocalSyncSnapshot, deviceName: String, deviceId: String): P2pMessage.HelloAck {
        return P2pMessage.HelloAck(
            protocolVersion = P2P_PROTOCOL_VERSION,
            deviceName = deviceName,
            deviceId = deviceId,
            babyJson = snapshot.baby?.let { SyncPackageCodec.encodeBaby(it) },
            mediaIndexJson = SyncPackageCodec.encodeMediaIndex(SyncMediaIndex(items = snapshot.media.values.toList())),
            deleteLogJson = DeleteLogCodec.encode(store.deleteLog()),
            dirtyUuids = store.dirtyUuids().toList(),
            avatarMetaJson = P2pProtocol.encodeAvatarMeta(store.avatarMeta()),
            freeBytes = store.freeBytes()
        )
    }

    private fun decodePeerSnapshot(ack: P2pMessage.HelloAck): LocalSyncSnapshot {
        val baby = ack.babyJson?.let { runCatching { SyncPackageCodec.decodeBaby(it) }.getOrNull() }
        val index = runCatching { SyncPackageCodec.decodeMediaIndex(ack.mediaIndexJson) }.getOrNull()
        val media = index?.items?.associateBy { it.uuid } ?: emptyMap()
        return LocalSyncSnapshot(baby, media, emptyMap())
    }

    private fun avatarEntry(peerSnapshot: LocalSyncSnapshot, meta: AvatarMeta?): SyncMediaEntry =
        SyncMediaEntry(
            uuid = AVATAR_UUID, mediaType = "PHOTO", takenAt = 0L,
            createdAt = 0L, updatedAt = meta?.updatedAt ?: 0L,
            mimeType = "image/jpeg", fileSize = 0L,
            file = meta?.fileName ?: "SYNC_$AVATAR_UUID.jpg",
            contentHash = meta?.contentHash
        )

    private fun finishDone(summary: P2pSyncSummary): P2pProgress {
        val p = P2pProgress.Done(summary)
        _progress.value = p
        resultNotifier.publish(SyncResultEvent.Completed("面对面同步完成：上传 ${summary.uploaded}，下载 ${summary.downloaded}，删除 ${summary.deleted}"))
        return p
    }

    private fun finishFailed(message: String): P2pProgress {
        val p = P2pProgress.Failed(message)
        _progress.value = p
        resultNotifier.publish(SyncResultEvent.Failed("面对面同步失败：$message"))
        return p
    }

    private fun md5Hex(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        java.io.FileInputStream(file).use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
```

实现注意事项：
- `applyPeerMeta` 通过 `applyMedia` 走完整落地路径（FakeStore 中直接以 entry 覆盖），保证行为一致；注意真实 `AndroidP2pLocalStore.applyMedia` 会尝试移动传入的 tmp 文件——纯元数据更新时传入空临时文件，`renameTo` 成功即可，旧媒体文件不受影响（uri 未变时 `existing.uri != uri` 不成立，不删旧文件；uri 变了说明 entry.file 扩展名不同，属极端情况可接受）。
- 测试中 `哈希校验失败拉取失败不中断整体` 断言 `applied.isEmpty()`：`receiveOneFile` 捕获 IOException 跳过该文件，会话仍 Done。
- `SyncResultNotifier` 与 `SyncPackageCodec` 从 `data/sync` 引用，方向为 `data/p2p → data/sync`，允许（同为 data 层；若坚持包间隔离，可将 `SyncResultNotifier` 用法保持现状——它已在 `data/sync` 且无 Android 依赖）。

- [ ] **Step 4: 运行测试确认通过**

Run: 同 Step 2。Expected: PASS（7 个用例）。若出现死锁（管道缓冲不足），确认两个协程分别跑在 `Dispatchers.IO` 且收发交替；不要在测试里用 `runBlocking` 直接顺序调用两端。

- [ ] **Step 5: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt app/src/test/java/com/shiguang/baby/data/p2p/P2pSyncEngineTest.kt
git commit -m "功能：新增面对面同步会话引擎"
```

---

### Task 12: NsdDiscoverer + LocalAddresses + DeviceNames

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/data/p2p/NsdDiscoverer.kt`
- Test: `app/src/test/java/com/shiguang/baby/data/p2p/LocalAddressesTest.kt`

- [ ] **Step 1: 写 LocalAddresses 失败测试**

```kotlin
package com.shiguang.baby.data.p2p

import kotlin.test.Test
import kotlin.test.assertTrue

class LocalAddressesTest {
    @Test
    fun `返回的本机IPv4格式合法`() {
        val addrs = LocalAddresses.get()
        for (a in addrs) {
            val parts = a.split(".")
            assertTrue(parts.size == 4 && parts.all { it.toInt() in 0..255 }, "非法地址: $a")
            assertTrue(!a.startsWith("127."), "不应包含回环: $a")
        }
    }

    @Test
    fun `设备名格式正确`() {
        val name = DeviceNames.generate("Pixel 9 Pro")
        assertTrue(name.startsWith("拾光·"))
        assertTrue(name.contains("Pixel 9 Pro"))
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat testDebugUnitTest --tests "com.shiguang.baby.data.p2p.LocalAddressesTest"`
Expected: 编译失败。

- [ ] **Step 3: 实现**

```kotlin
package com.shiguang.baby.data.p2p

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.net.Inet4Address
import java.net.NetworkInterface

/** 本机局域网 IPv4 地址（回环除外），用于页面展示手动连接地址。 */
object LocalAddresses {
    fun get(): List<String> {
        val out = mutableListOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return out
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        out += addr.hostAddress ?: continue
                    }
                }
            }
        }
        return out.distinct()
    }
}

/** NSD 服务名 = 设备展示名。 */
object DeviceNames {
    fun generate(model: String): String = "拾光·" + model.trim().take(20)
}

data class P2pDevice(
    val serviceName: String,
    val host: String,
    val port: Int
)

/** NsdManager 封装：注册自己 + 发现对方。NSD 在 JVM 不可测，编译 + 模拟器实测兜底。 */
class NsdDiscoverer(private val context: Context) {

    private val nsdManager: NsdManager? by lazy {
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    }

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    fun startRegister(serviceName: String, port: Int): Boolean {
        val manager = nsdManager ?: return false
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
            this.serviceType = SERVICE_TYPE
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
        }
        registrationListener = listener
        return try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun stopRegister() {
        val listener = registrationListener ?: return
        registrationListener = null
        runCatching { nsdManager?.unregisterService(listener) }
    }

    /** 发现并解析对端设备；解析完成的设备通过 flow 发射（累积去重，掉线检测本期不做）。 */
    fun discover(): Flow<List<P2pDevice>> = callbackFlow {
        val manager = nsdManager
        if (manager == null) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val found = linkedMapOf<String, P2pDevice>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                trySend(emptyList())
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                val resolveListener = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress ?: return
                        found[info.serviceName] = P2pDevice(info.serviceName, host, info.port)
                        trySend(found.values.toList())
                    }
                }
                runCatching { manager.resolveService(serviceInfo, resolveListener) }
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                found.remove(serviceInfo.serviceName)
                trySend(found.values.toList())
            }
        }
        discoveryListener = listener
        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            trySend(emptyList())
        }
        awaitClose {
            runCatching { discoveryListener?.let { manager.stopServiceDiscovery(it) } }
            discoveryListener = null
        }
    }

    fun stopDiscover() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        runCatching { nsdManager?.stopServiceDiscovery(listener) }
    }

    companion object {
        const val SERVICE_TYPE = "_shiguang._tcp."
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: 同 Step 2。Expected: PASS（2 个用例）。

- [ ] **Step 5: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/data/p2p/NsdDiscoverer.kt app/src/test/java/com/shiguang/baby/data/p2p/LocalAddressesTest.kt
git commit -m "功能：新增NSD发现与设备名地址工具"
```

---

### Task 13: ViewModel + Screen + 路由 + 设置入口 + 装配

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncViewModel.kt`
- Create: `app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncScreen.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/navigation/AppNavigation.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/settings/SettingsScreen.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ShiGuangApp.kt`

- [ ] **Step 1: ViewModel**

```kotlin
package com.shiguang.baby.ui.p2p

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shiguang.baby.ShiGuangApp
import com.shiguang.baby.data.p2p.DeviceNames
import com.shiguang.baby.data.p2p.NsdDiscoverer
import com.shiguang.baby.data.p2p.P2pClient
import com.shiguang.baby.data.p2p.P2pConnection
import com.shiguang.baby.data.p2p.P2pDevice
import com.shiguang.baby.data.p2p.P2pProgress
import com.shiguang.baby.data.p2p.P2pServer
import com.shiguang.baby.data.p2p.P2pSyncEngine
import com.shiguang.baby.data.p2p.P2pSyncSummary
import com.shiguang.baby.domain.sync.SyncConflict
import com.shiguang.baby.domain.sync.SyncResultEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference

enum class F2FPhase {
    Discovering,        // 广播+扫描+手动入口
    Connecting,         // 已点击设备/输入地址，建立 TCP
    AwaitingAccept,     // 被连接方：确认弹窗 + 显示配对码
    Pairing,            // 发起方：输入配对码
    Syncing,
    Done,
    Failed
}

data class FaceToFaceUiState(
    val phase: F2FPhase = F2FPhase.Discovering,
    val devices: List<P2pDevice> = emptyList(),
    val localAddress: String = "",
    val serverPort: Int = 0,
    val myDeviceName: String = "",
    val manualHost: String = "",
    val manualPort: String = "",
    val pairCode: String? = null,          // 被连接方显示
    val pairCodeInput: String = "",        // 发起方输入
    val incomingDeviceName: String? = null,// 被连接方：请求方设备名（占位：连接建立后显示）
    val progress: P2pProgress = P2pProgress.Idle,
    val conflicts: List<SyncConflict> = emptyList(),
    val summary: P2pSyncSummary? = null,
    val message: String? = null,
    val errorMessage: String? = null
)

class FaceToFaceSyncViewModel(
    app: Application,
    private val engine: P2pSyncEngine,
    resultEvents: Flow<SyncResultEvent>
) : AndroidViewModel(app) {

    private val nsd = NsdDiscoverer(app)
    private val server = P2pServer()
    private val deviceId = android.provider.Settings.Secure.getString(
        app.contentResolver, android.provider.Settings.Secure.ANDROID_ID
    ) ?: "unknown"
    private val myDeviceName = DeviceNames.generate(Build.MODEL ?: "Android")

    private val _uiState = MutableStateFlow(
        FaceToFaceUiState(myDeviceName = myDeviceName)
    )
    val uiState: StateFlow<FaceToFaceUiState> = _uiState.asStateFlow()

    private var acceptJob: Job? = null
    private var syncJob: Job? = null
    private val sessionLock = Semaphore(1)
    private val pendingConflicts = AtomicReference<Map<String, String>>(emptyMap())

    val results: Flow<SyncResultEvent> = resultEvents

    init {
        startListening()
    }

    /** 启动广播 + 发现 + 服务端监听。 */
    private fun startListening() {
        viewModelScope.launch {
            val port = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { server.start() }.getOrDefault(-1)
            }
            if (port > 0) {
                nsd.startRegister(myDeviceName, port)
                _uiState.update {
                    val ip = com.shiguang.baby.data.p2p.LocalAddresses.get().firstOrNull() ?: ""
                    it.copy(serverPort = port, localAddress = if (ip.isBlank()) "" else "$ip:$port")
                }
            }
            nsd.discover().collect { devices ->
                _uiState.update { it.copy(devices = devices) }
            }
        }
        // 服务端 accept 循环：有连接进来 → AwaitingAccept + 生成配对码
        acceptJob = viewModelScope.launch {
            while (kotlin.coroutines.coroutineContext[Job]?.isActive == true) {
                val conn = try { server.accept() } catch (_: Exception) { break }
                val code = generatePairCode()
                _uiState.update { it.copy(phase = F2FPhase.AwaitingAccept, pairCode = code) }
                // 等待用户点「接受同步」后运行 responder
                awaitAcceptance { accepted ->
                    if (accepted) runResponder(conn, code) else conn.close()
                }
            }
        }
    }

    /** UI 通知用户是否接受（Screen 层用 AlertDialog 回调 resumeAcceptance）。 */
    private var acceptanceCallback: ((Boolean) -> Unit)? = null
    private suspend fun awaitAcceptance(callback: (Boolean) -> Unit) {
        acceptanceCallback = callback
        // 挂起直到 UI 调用 respondAcceptance；无超时，用户退出页面即取消
        kotlinx.coroutines.currentCoroutineContext()[Job]?.join()
    }

    fun respondAcceptance(accepted: Boolean) {
        acceptanceCallback?.invoke(accepted)
        acceptanceCallback = null
    }

    private fun runResponder(conn: P2pConnection, code: String) {
        syncJob = viewModelScope.launch {
            _uiState.update { it.copy(phase = F2FPhase.Syncing, progress = P2pProgress.Idle) }
            val result = engine.runResponder(conn, code, myDeviceName, deviceId)
            applyEngineResult(result)
        }
    }

    /** 发起方：点击发现的设备。 */
    fun connectDevice(device: P2pDevice) = connectTo(device.host, device.port)

    /** 发起方：手动输入地址连接。 */
    fun connectManual() {
        val host = _uiState.value.manualHost.trim()
        val port = _uiState.value.manualPort.trim().toIntOrNull() ?: return
        connectTo(host, port)
    }

    fun updateManualHost(v: String) = _uiState.update { it.copy(manualHost = v) }
    fun updateManualPort(v: String) = _uiState.update { it.copy(manualPort = v) }
    fun updatePairCodeInput(v: String) = _uiState.update { it.copy(pairCodeInput = v.filter { c -> c.isDigit() }.take(6)) }

    private fun connectTo(host: String, port: Int) {
        viewModelScope.launch {
            _uiState.update { it.copy(phase = F2FPhase.Connecting, errorMessage = null) }
            val conn = try {
                P2pClient.connect(host, port)
            } catch (e: Exception) {
                _uiState.update { it.copy(phase = F2FPhase.Discovering, errorMessage = "连接失败：${e.message ?: "无法连接"}") }
                return@launch
            }
            _uiState.update { it.copy(phase = F2FPhase.Pairing) }
            pendingConn = conn
        }
    }

    private var pendingConn: P2pConnection? = null

    /** 发起方：输入配对码后开始同步。 */
    fun startInitiatorSync() {
        val conn = pendingConn ?: return
        val code = _uiState.value.pairCodeInput
        if (code.length != 6) {
            _uiState.update { it.copy(errorMessage = "请输入 6 位配对码") }
            return
        }
        syncJob = viewModelScope.launch {
            _uiState.update { it.copy(phase = F2FPhase.Syncing, errorMessage = null) }
            val result = engine.runInitiator(conn, code, myDeviceName, deviceId) { conflicts ->
                _uiState.update { it.copy(conflicts = conflicts) }
                // 等待 UI 逐项裁决（resolveConflict 提交到 pendingConflicts）
                while (pendingConflicts.get().size < conflicts.size) {
                    kotlinx.coroutines.delay(200)
                }
                val choices = pendingConflicts.get()
                _uiState.update { it.copy(conflicts = emptyList()) }
                choices
            }
            applyEngineResult(result)
        }
    }

    /** 冲突裁决（发起方 UI 调用；keep 为 P2pProtocol.KEEP_LOCAL / KEEP_PEER）。 */
    fun resolveConflict(uuid: String, keep: String) {
        pendingConflicts.updateAndGet { it + (uuid to keep) }
        _uiState.update { s -> s.copy(conflicts = s.conflicts.filterNot { it.uuid == uuid }) }
    }

    fun cancel() {
        syncJob?.cancel()
        acceptJob?.cancel()
        runCatching { pendingConn?.close() }
        pendingConn = null
        _uiState.update { it.copy(phase = F2FPhase.Failed, errorMessage = "已取消") }
    }

    fun retry() {
        pendingConflicts.set(emptyMap())
        _uiState.update {
            FaceToFaceUiState(myDeviceName = myDeviceName)
        }
        startListening()
    }

    fun consumeMessage() = _uiState.update { it.copy(message = null) }

    private fun applyEngineResult(result: P2pProgress) {
        _uiState.update { state ->
            when (result) {
                is P2pProgress.Done -> state.copy(phase = F2FPhase.Done, summary = result.summary, progress = result)
                is P2pProgress.Failed -> state.copy(phase = F2FPhase.Failed, errorMessage = result.message, progress = result)
                else -> state
            }
        }
        pendingConn = null
    }

    private fun generatePairCode(): String {
        val sb = StringBuilder()
        repeat(6) { sb.append((0..9).random()) }
        return sb.toString()
    }

    override fun onCleared() {
        nsd.stopRegister()
        nsd.stopDiscover()
        server.stop()
        runCatching { pendingConn?.close() }
        super.onCleared()
    }

    class Factory(private val resultEvents: Flow<SyncResultEvent>) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val app = ShiGuangApp.instance
            return FaceToFaceSyncViewModel(app, app.p2pSyncEngine, resultEvents) as T
        }
    }
}
```

（`AtomicReference.updateAndGet` 在 minSdk 26 可用；`kotlin.coroutines.coroutineContext` 引用按 IDE 提示修正 import。`awaitAcceptance` 的实现刻意简单——用 `currentCoroutineContext().job.join()` 挂起当前协程直到取消/完成，`respondAcceptance` 在同一协程外回调会启动新逻辑：注意 `runResponder` 应在 `acceptanceCallback` 内用 `viewModelScope.launch` 启动，即把 `runResponder(conn, code)` 包在 launch 里，避免阻塞 accept 循环。按此调整。）

- [ ] **Step 2: Screen**

```kotlin
package com.shiguang.baby.ui.p2p

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shiguang.baby.data.p2p.P2pProgress
import com.shiguang.baby.data.p2p.P2pProtocol
import com.shiguang.baby.ui.theme.OnSurfaceVariant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaceToFaceSyncScreen(
    onBack: () -> Unit,
    viewModel: FaceToFaceSyncViewModel = viewModel(factory = FaceToFaceSyncViewModel.Factory(
        com.shiguang.baby.ShiGuangApp.instance.p2pSyncEngine.resultEvents
    ))
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    // 同步期间保持屏幕常亮
    DisposableEffect(Unit) {
        val window = (context as? android.app.Activity)?.window
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("面对面同步") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (state.phase) {
                F2FPhase.Discovering -> DiscoveringContent(viewModel, state)
                F2FPhase.Connecting -> {
                    Spacer(modifier = Modifier.height(24.dp))
                    CircularProgressIndicator(); Text("正在连接…")
                }
                F2FPhase.AwaitingAccept -> {
                    Spacer(modifier = Modifier.height(24.dp))
                    Text("对方请求同步", style = MaterialTheme.typography.titleMedium)
                    Text("确认后向对方展示配对码")
                    state.pairCode?.let {
                        Text(
                            it.chunked(3).joinToString(" "),
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row {
                        Button(onClick = { viewModel.respondAcceptance(true) }, shape = RoundedCornerShape(12.dp)) {
                            Text("接受同步")
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        OutlinedButton(onClick = { viewModel.respondAcceptance(false) }, shape = RoundedCornerShape(12.dp)) {
                            Text("拒绝")
                        }
                    }
                }
                F2FPhase.Pairing -> {
                    Spacer(modifier = Modifier.height(24.dp))
                    Text("输入对方手机上显示的 6 位配对码", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = state.pairCodeInput,
                        onValueChange = viewModel::updatePairCodeInput,
                        label = { Text("配对码") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(onClick = viewModel::startInitiatorSync, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("开始同步")
                    }
                }
                F2FPhase.Syncing -> SyncingContent(state)
                F2FPhase.Done -> {
                    Spacer(modifier = Modifier.height(24.dp))
                    Text("同步完成", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    state.summary?.let {
                        Text("上传 ${it.uploaded} · 下载 ${it.downloaded} · 删除 ${it.deleted} · 冲突 ${it.conflictCount}")
                    }
                    Button(onClick = viewModel::retry, shape = RoundedCornerShape(12.dp)) { Text("再同步一次") }
                    OutlinedButton(onClick = onBack, shape = RoundedCornerShape(12.dp)) { Text("返回") }
                }
                F2FPhase.Failed -> {
                    Spacer(modifier = Modifier.height(24.dp))
                    Text("同步失败", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                    Text(state.errorMessage ?: "未知错误", color = MaterialTheme.colorScheme.error)
                    Button(onClick = viewModel::retry, shape = RoundedCornerShape(12.dp)) { Text("重试") }
                }
            }
            if (state.phase == F2FPhase.Syncing) {
                OutlinedButton(onClick = viewModel::cancel) { Text("取消同步") }
            }
            state.errorMessage?.takeIf { state.phase == F2FPhase.Discovering }?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    // 冲突裁决弹窗（发起方）
    if (state.conflicts.isNotEmpty()) {
        val conflict = state.conflicts.first()
        AlertDialog(
            onDismissRequest = { },
            title = { Text(conflict.title) },
            text = {
                Column {
                    Text("本机：${conflict.localSummary}")
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("对方：${conflict.remoteSummary}")
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.resolveConflict(conflict.uuid, P2pProtocol.KEEP_LOCAL) }) {
                    Text("保留本机")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.resolveConflict(conflict.uuid, P2pProtocol.KEEP_PEER) }) {
                    Text("保留对方")
                }
            }
        )
    }
}

@Composable
private fun DiscoveringContent(viewModel: FaceToFaceSyncViewModel, state: FaceToFaceUiState) {
    Spacer(modifier = Modifier.height(8.dp))
    Text("发现的设备", style = MaterialTheme.typography.titleMedium)
    if (state.devices.isEmpty()) {
        Text("正在扫描…请确认两台手机都打开了此页面、连着同一个 Wi-Fi", color = OnSurfaceVariant)
    } else {
        state.devices.forEach { device ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(device.serviceName)
                    Text("${device.host}:${device.port}", style = MaterialTheme.typography.bodySmall, color = OnSurfaceVariant)
                }
                Button(onClick = { viewModel.connectDevice(device) }, shape = RoundedCornerShape(12.dp)) {
                    Text("连接")
                }
            }
            HorizontalDivider()
        }
    }
    Spacer(modifier = Modifier.height(12.dp))
    Text("或手动连接", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.manualHost,
            onValueChange = viewModel::updateManualHost,
            label = { Text("IP 地址") },
            singleLine = true,
            modifier = Modifier.weight(2f)
        )
        OutlinedTextField(
            value = state.manualPort,
            onValueChange = viewModel::updateManualPort,
            label = { Text("端口") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f)
        )
    }
    Button(onClick = viewModel::connectManual, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Text("连接")
    }
    Text(
        "本机地址：${state.localAddress.ifBlank { "未获取到（未连接 Wi-Fi？）" }}",
        style = MaterialTheme.typography.bodySmall,
        color = OnSurfaceVariant
    )
}

@Composable
private fun SyncingContent(state: FaceToFaceUiState) {
    Spacer(modifier = Modifier.height(24.dp))
    when (val p = state.progress) {
        is P2pProgress.Exchanging -> Text("正在交换数据索引…")
        is P2pProgress.Merging -> Text("正在比对…")
        is P2pProgress.Transferring -> {
            Text("${p.label} ${p.current}/${p.total}")
            LinearProgressIndicator(
                progress = { if (p.total == 0) 1f else p.current.toFloat() / p.total },
                modifier = Modifier.fillMaxWidth()
            )
        }
        is P2pProgress.Conflicting -> Text("等待冲突处理…")
        else -> Text("同步中…")
    }
}
```

- [ ] **Step 3: 路由 + 设置入口**

`AppNavigation.kt`：`Routes` 加 `const val FACE_TO_FACE = "faceToFaceSync"`；NavHost 末尾加：

```kotlin
composable(Routes.FACE_TO_FACE) {
    FaceToFaceSyncScreen(onBack = { navController.popBackStack() })
}
```

import 加 `com.shiguang.baby.ui.p2p.FaceToFaceSyncScreen`。

`SettingsScreen.kt`：参数区（65 行附近）加 `onOpenFaceToFaceSync: () -> Unit = {},`；「百度网盘同步」按钮（273-279 行）之后加：

```kotlin
Spacer(modifier = Modifier.height(12.dp))
Button(
    onClick = onOpenFaceToFaceSync,
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(12.dp)
) {
    Text("面对面同步")
}
```

`AppNavigation` 的 `composable(Routes.SETTINGS)` 块加 `onOpenFaceToFaceSync = { navController.navigate(Routes.FACE_TO_FACE) },`。

- [ ] **Step 4: ShiGuangApp 装配**

`onCreate()` 中 `syncCoordinator = ...` 之后加：

```kotlin
val p2pLocalStore = com.shiguang.baby.data.p2p.AndroidP2pLocalStore(
    this, mediaRepository, babyRepository, deleteLogStore
)
p2pSyncEngine = com.shiguang.baby.data.p2p.P2pSyncEngine(p2pLocalStore)
```

类字段声明加：

```kotlin
lateinit var p2pSyncEngine: com.shiguang.baby.data.p2p.P2pSyncEngine
    private set
```

- [ ] **Step 5: 编译验证**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat assembleDebug`
Expected: BUILD SUCCESSFUL。

- [ ] **Step 6: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/ui/p2p app/src/main/java/com/shiguang/baby/ui/navigation/AppNavigation.kt app/src/main/java/com/shiguang/baby/ui/settings/SettingsScreen.kt app/src/main/java/com/shiguang/baby/ShiGuangApp.kt
git commit -m "功能：新增面对面同步页面与入口"
```

---

### Task 14: HomeViewModel 订阅双通道结果

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt`

- [ ] **Step 1: 修改**

构造参数追加（100 行 `private val syncCoordinator: SyncCoordinator` 附近）：

```kotlin
private val p2pResultEvents: Flow<SyncResultEvent> = emptyFlow()
```

`init` 中现有 `syncCoordinator.resultEvents.collect { event -> ... }`（188 行）之外，再订阅一份（把两个 flow 合并处理）。最简做法：新增一个 init 块：

```kotlin
init {
    viewModelScope.launch {
        p2pResultEvents.collect { event ->
            handleResultEvent(event)
        }
    }
}
```

并把现有 188 行的 collect 体提取为 `private fun handleResultEvent(event: SyncResultEvent)`，原 collect 改为调用它（两处逻辑完全一致，DRY）。具体：阅读 HomeViewModel.kt:185-205 现有实现，把 lambda 体搬进 `handleResultEvent`，原 collect 改 `syncCoordinator.resultEvents.collect { handleResultEvent(it) }`。

`Factory`（607-618 行）改为：

```kotlin
class Factory : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val app = ShiGuangApp.instance
        return HomeViewModel(
            app.babyRepository,
            app.mediaRepository,
            app.applicationContext,
            app.syncCoordinator,
            app.p2pSyncEngine.resultEvents
        ) as T
    }
}
```

需要加 import：`kotlinx.coroutines.flow.Flow`、`com.shiguang.baby.domain.sync.SyncResultEvent`（若未有）、`kotlinx.coroutines.flow.emptyFlow`。

- [ ] **Step 2: 编译 + 回归**

Run: `set JAVA_HOME=C:\AI\Android\JDK&& set ANDROID_HOME=C:\AI\Android\SDK&& cd /d C:\AI\giuhub\拾光&& gradlew.bat assembleDebug testDebugUnitTest --tests "com.shiguang.baby.domain.sync.SyncHomePresentationTest"`
Expected: BUILD SUCCESSFUL，测试 PASS。

- [ ] **Step 3: 提交**

```bat
git add app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt
git commit -m "功能：首页订阅面对面同步结果"
```

---

### Task 15: 模拟器双机验证（人工清单）

**Files:** 无新代码；产出验证记录 `docs/superpowers/verification/2026-08-16-face-to-face-sync.md`

- [ ] **Step 1: 构建并安装到两台模拟器**

模拟器手动启动（MCP 插件探测不到 SDK）：

```bat
set ANDROID_HOME=C:\AI\Android\SDK
C:\AI\Android\SDK\emulator\emulator.exe -avd shiguang_test -port 5554
C:\AI\Android\SDK\emulator\emulator.exe -avd <第二台AVD名> -port 5556
adb -s emulator-5554 install -r app\build\outputs\apk\debug\app-debug.apk
adb -s emulator-5556 install -r app\build\outputs\apk\debug\app-debug.apk
```

（第二台 AVD 用 `emulator.exe -list-avds` 选择现有；没有则用 avdmanager 创建。）

- [ ] **Step 2: 打通数据链路**

模拟器间不能直连，用 adb forward + 手动连接模式：

```bat
adb -s emulator-5554 forward tcp:17520 tcp:17520
```

emulator-5554 打开「设置 → 面对面同步」页面（服务端默认监听 17520）；emulator-5556 同页面手动连接 `10.0.2.2:17520`（10.0.2.2 是宿主机）。若两台模拟器直接 NSD 互见则优先走 NSD 路径。

- [ ] **Step 3: 验证用例（逐项记录结果到验证文档）**

1. **新增互传**：A 添加 1 张照片 → 连接同步 → B 出现；B 添加 1 段音频 → 同步 → A 出现。
2. **备注 LWW**：A 改备注（旧时间），B 改备注（新时间）→ 同步 → 两端都是 B 的备注。
3. **删除 A→B**：A 删照片 → 同步 → B 也删除。
4. **删除 B→A**：反向同样验证。
5. **删除冲突（dirty 保留）**：A 删除；B 在删除前先修改该条目备注（制造 dirty）→ 同步 → 条目保留且两端为 B 的版本。
6. **媒体内容冲突**：A、B 各自替换同一 uuid 内容（不同照片）→ 同步 → 发起方弹窗二选一 → 两端一致。
7. **出生日期冲突**：两端改不同出生日期 → 同步 → 弹窗选择 → 两端一致且时间轴重排。
8. **头像同步**：A 换头像 → 同步 → B 头像更新。
9. **取消**：传输中途点取消 → 双方回到初始态，无半成品文件残留（检查 filesDir/Pictures 无孤立 SYNC_*.tmp）。
10. **断开恢复**：传输中一方退出页面 → 另一方提示失败 → 重新发起 → 从差量继续（不重复已传条目）。
11. **配对码错误**：输错码 → 发起方"配对码错误"，双方可重新发起。
12. **百度通道删除传播**：A 删除 → 与 B 面对面同步 → B 再执行百度同步 → 网盘远端对应文件被删除、index 更新（可用 BaiduSyncScreen 结果消息"删除远端 N"确认）。

- [ ] **Step 4: 写验证记录并提交**

```bat
git add docs/superpowers/verification/2026-08-16-face-to-face-sync.md
git commit -m "测试：记录面对面同步双机验证结果"
```

（任一用例失败：回到对应 Task 修复，修复提交用 `修复：` 前缀，再重跑全部用例。）

---

## 计划自审记录

- **规格覆盖**：设计文档各节 → Task 映射：发现与配对（T12/T13）、帧协议与五阶段（T6/T7/T11）、合并与删除（T3/T5/T8）、冲突会话内解决（T11 引擎 resolveConflicts + T13 弹窗）、错误处理/取消/磁盘提示（T11 cancel/哈希跳过 + T13 UI；磁盘空间检查以 HelloAck.freeBytes 采集，暂仅展示不足时提示——引擎在拉取前比较 freeBytes 与待拉总量，超限发 Cancel）、权限零新增（各任务无 Manifest 改动）、验证（T15）。
- **实现选择与设计的差异**（已在 T11 注明）：配对码单次校验失败即断开（严于设计的 3 次）；冲突由发起方统一裁决（设计的"任一方"简化）。
- **类型一致性**：`DeleteLogStore.record/clear/purgeOlderThan/all`、`DeleteLogCodec.encode/decode`、`P2pMessage.*` 字段、`P2pMergePlanner.plan` 八参签名、`P2pLocalStore` 接口方法、`P2pProgress`/`P2pSyncSummary` 在 T1/T3/T5/T7/T8/T10/T11/T13 间已逐一核对一致；`AVATAR_UUID` 常量定义于 `domain/p2p/AvatarMeta.kt`。
- **遗留风险**：`P2pSyncEngine.serveRequest` 内两次调用 `buildSnapshot()`（每个 uuid 一次）在大库下性能不佳——真机验证若慢，改为会话内缓存一次快照（T11 优化项，不阻塞）。
