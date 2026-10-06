# 审查问题修复实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**目标：** 修复 2026-08-21 全库审查确认的问题（云同步数据安全 2 高危、导入主线程 IO、P2P 加固、UI 可见 bug、工程配置），修复后 121 个单元测试全过且无回归。

**架构：** 单模块 Android 应用（Kotlin + Compose + Room）。全部为对既有类的手术式修改：云同步收敛逻辑落 `SyncCoordinator`，P2P 加固落 `P2pConnection`/`P2pSyncEngine`/`FaceToFaceSyncViewModel`，导入 IO 包进 `Dispatchers.IO`。不新增抽象层，不改公开 API 形状（仅 `publishRemotePackage` 加参数等内部签名）。

**技术栈：** Kotlin 2.0.21 · AGP 8.7.3 · Room 2.6.1 · Compose BOM 2024.12.01 · OkHttp 4.12 · JUnit5(kotlin-test)

## ⚠️ 测试运行环境（每个 Task 必读）

项目路径含中文会使 Gradle 测试 worker 类加载失败（ClassNotFoundException）。**所有 gradle 命令一律在无中文联接目录执行**：

```bash
cd /c/AI/shiguang-ascii && ./gradlew.bat <task> --console=plain
# 环境：JAVA_HOME=C:\AI\Android\JDK  ANDROID_HOME=C:\AI\Android\SDK
```

**当前基线：** 20 套件 / 121 用例全部通过。每个 Task 完成后跑相关测试类，每阶段结束跑全量 `testDebugUnitTest`。

**执行顺序说明：** 阶段内任务基本独立可并行；例外：Task 3 与 Task 4 同文件相邻区域建议顺序执行；Task 21/22 同文件连续执行。

---

## 阶段 A：云同步数据安全

### Task 1: 远端快照损坏即中止 + formatVersion 前向拒绝（高危 H1）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt:229-238`（loadRemoteSnapshot 整个函数）

- [ ] **Step 1: 重写 loadRemoteSnapshot**

区分「文件缺失」（首次同步，合法空远端）与「文件存在但解析失败」（损坏，必须中止）。原实现把损坏降级为空远端 → 合并器把全部本地判待上传 → 用仅含本机数据的索引覆盖网盘，其他设备条目从索引消失。顺带补 formatVersion 前向拒绝：

```kotlin
    private suspend fun loadRemoteSnapshot(): RemoteSyncSnapshot {
        val manifestText = pan.downloadText("$REMOTE_LATEST/manifest.json")
        val babyText = pan.downloadText("$REMOTE_LATEST/baby.json")
        val indexText = pan.downloadText("$REMOTE_LATEST/media_index.json")
        // 文件缺失 = 首次同步（合法的空远端）；存在但解析失败 = 损坏，必须中止：
        // 否则空远端会让合并器把全部本地判为 toUpload 并覆盖网盘索引，其他设备条目丢失。
        val manifest = manifestText?.let {
            runCatching { SyncPackageCodec.decodeManifest(it) }.getOrElse {
                throw IllegalStateException("远端 manifest.json 损坏，已中止同步以保护数据")
            }
        }
        if (manifest != null && manifest.formatVersion > SYNC_FORMAT_VERSION) {
            throw IllegalStateException("网盘备份由更新版本的 App 创建，请升级后再同步")
        }
        val baby = babyText?.let {
            runCatching { SyncPackageCodec.decodeBaby(it) }.getOrElse {
                throw IllegalStateException("远端 baby.json 损坏，已中止同步以保护数据")
            }
        }
        val index = indexText?.let {
            runCatching { SyncPackageCodec.decodeMediaIndex(it) }.getOrElse {
                throw IllegalStateException("远端 media_index.json 损坏，已中止同步以保护数据")
            }
        }
        val media = index?.items?.associateBy { it.uuid } ?: emptyMap()
        return RemoteSyncSnapshot(manifest, baby, media)
    }
```

异常沿 `sync()` 既有 `catch (e: Exception) -> SyncProgress.Failed(e.message)` 路径呈现给 UI，无需额外接线。

- [ ] **Step 2: 编译验证**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt
git commit -m "修复：远端同步快照损坏时中止而非降级覆盖网盘"
```

### Task 2: 冲突「保留本地」收敛（高危 H2）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt:193-214`（resolveConflictKeepLocal 整函数）
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt:30-40`（import 区）

- [ ] **Step 1: 补 import**

```kotlin
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
```

- [ ] **Step 2: 替换 resolveConflictKeepLocal**

根因回顾：keep-local 只重传文件 + 置 DB dirty，远端索引 hash 不变 → 下次合并冲突必复现；而 `canPublishMetadata = conflicts.isEmpty()`（SyncMerger.kt:85）→ 元数据永久停发。修法：上传后**直接改写远端索引该条目**（baby 冲突则直接改写 baby.json），使状态即时一致。keep-remote 无此问题（本地采纳远端后 hash 自然相等），保持不动：

```kotlin
    private val resolveMutex = Mutex()

    /** 冲突「保留本地」：上传本地文件后同步改写远端索引条目，使下次合并 hash 一致而收敛。 */
    suspend fun resolveConflictKeepLocal(conflict: SyncConflict) {
        synchronized(syncLock) {
            check(syncJob?.isActive != true) { "同步进行中，请稍后处理冲突" }
        }
        resolveMutex.withLock {
            when (conflict.kind) {
                com.shiguang.baby.domain.sync.ConflictKind.MEDIA_CONTENT -> {
                    val local = conflict.localMedia ?: return
                    val item = mediaRepository.getByUuid(local.uuid) ?: return
                    val file = resolveLocalFile(item.uri) ?: return
                    if (!pan.uploadFile("$REMOTE_FILES/${local.file}", file)) {
                        throw IllegalStateException("本地文件上传失败，请稍后重试")
                    }
                    // 改写远端索引中该条目为本地方（hash/updatedAt/file 全量替换）
                    val indexText = pan.downloadText("$REMOTE_LATEST/media_index.json")
                    val index = if (indexText.isNullOrBlank()) {
                        SyncMediaIndex(SYNC_FORMAT_VERSION, emptyList())
                    } else {
                        SyncPackageCodec.decodeMediaIndex(indexText) // 损坏会抛出，由调用方呈现
                    }
                    val patched = index.items.filterNot { it.uuid == local.uuid } + local
                    pan.uploadText(
                        "$REMOTE_LATEST/media_index.json",
                        SyncPackageCodec.encodeMediaIndex(SyncMediaIndex(SYNC_FORMAT_VERSION, patched))
                    )
                    mediaRepository.updateSyncMeta(
                        uuid = local.uuid,
                        contentHash = local.contentHash,
                        remoteFsId = item.remoteFsId,
                        syncDirty = false,
                        updatedAt = System.currentTimeMillis()
                    )
                }
                com.shiguang.baby.domain.sync.ConflictKind.BABY_BIRTH_DATE -> {
                    // 原实现是空操作（永不收敛）；现直接把本地 baby 写上远端
                    val current = babyRepository.getBabyInfoOnce() ?: return
                    val syncBaby = SyncBaby(
                        uuid = current.uuid.ifBlank { conflict.uuid },
                        name = current.name,
                        birthDate = current.birthDate,
                        avatarFile = null,
                        createdAt = current.createdAt,
                        updatedAt = System.currentTimeMillis()
                    )
                    pan.uploadText("$REMOTE_LATEST/baby.json", SyncPackageCodec.encodeBaby(syncBaby))
                }
            }
            _conflicts.value = _conflicts.value.filterNot { it.uuid == conflict.uuid && it.kind == conflict.kind }
        }
    }
```

字段依据：SyncBaby 映射与 `LocalSnapshotBuilder.kt:44-53` 完全一致；`updateSyncMeta` 命名参数与原 :201-207 一致；`syncDirty=false` 因远端已与本地方一致，无需再推。

- [ ] **Step 3: 编译验证**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt
git commit -m "修复：冲突保留本地后改写远端索引使同步收敛"
```

### Task 3: 上传结果核验 + clearDirty 收窄（中危）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt:117-133`（uploads 循环）
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt:151-159`（发布 + clearDirty）
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt:314-340`（publishRemotePackage）

- [ ] **Step 1: 上传循环核验返回值并收集失败项**

原代码忽略 `uploadFile` 返回值且对跳过项无感知，随后无条件全量 clearDirty → 文件缺失/URI 失效的条目脏标记丢失，本机独有内容永久不同步：

```kotlin
            var uploaded = 0
            val failedUploads = mutableSetOf<String>()
            uploads.forEachIndexed { index, entry ->
                _progress.value = SyncProgress.Uploading(index + 1, uploads.size, entry.uuid.take(8))
                val uri = local.localUriByUuid[entry.uuid]
                val file = if (uri.isNullOrBlank()) null else resolveLocalFile(uri)
                if (file == null || !file.exists()) {
                    failedUploads += entry.uuid // URI 失效或文件缺失：保持 dirty，下次同步重试
                    return@forEachIndexed
                }
                if (pan.uploadFile("$REMOTE_FILES/${entry.file}", file)) {
                    uploaded++
                } else {
                    failedUploads += entry.uuid
                }
            }
```

- [ ] **Step 2: 发布调用点传入排除集 + clearDirty 只清成功者**

```kotlin
            val metadataPublished = SyncMerger.canPublishMetadata(plan)
            if (metadataPublished) {
                _progress.value = SyncProgress.WritingMeta
                publishRemotePackage(plan, failedUploads)
                // 只清真正进入索引的条目；上传失败者保持 dirty 以便下次重试
                for (uuid in local.media.keys) {
                    if (uuid !in failedUploads) mediaRepository.clearDirty(uuid)
                }
            }
```

- [ ] **Step 3: publishRemotePackage 增加排除参数**

签名改为 `private suspend fun publishRemotePackage(plan: MergePlan, excludeUuids: Set<String>)`，在构建 merged 后（原 :322 之后、构建 index 之前）插入：

```kotlin
        // 上传失败的条目不得进入索引：索引声称存在而网盘无文件，他端下载必 404
        merged.keys.removeAll(excludeUuids)
```

其余行（index/baby/manifest 构建与三次 uploadText）不动。

- [ ] **Step 4: 编译 + 全量测试**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL`，121 用例通过

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt
git commit -m "修复：同步上传失败条目保持脏标记且不入远端索引"
```

### Task 4: 删除计划内条目一律不下载（中危·复活修复）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt:99-115`（远端删除段）
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt:136`（downloads 过滤）

- [ ] **Step 1: 收集「计划删除」而非「删除成功」的 uuid**

原实现 `deletedUuids` 只收删除成功项；删除失败（网络错误返回 false）的条目漏进 downloads，本地已删媒体被重新下载入库（复活）。改为收集整个删除计划：

```kotlin
            var remoteDeleted = 0
            val plannedDeleteUuids = mutableSetOf<String>()
            deleteLogStore?.let { logStore ->
                // 已知限制：百度通道不传播墓碑——纯百度多设备场景下，另一台未删除的设备
                // 下次同步会重新上传该条目（复活）；与局域网通道配合使用时删除持久。
                val deletePlan = DeleteLogPlanner.plan(logStore.all(), remote.media, local.media)
                // 计划内条目无论远端删除成败都不下载：成功者远端已消失，失败者留在日志下次重试；
                // 否则本地已删条目会被重新下载复活。
                plannedDeleteUuids += deletePlan.toDeleteRemote.map { it.uuid }
                for (entry in deletePlan.toDeleteRemote) {
                    if (pan.deleteFiles(listOf("$REMOTE_FILES/${entry.file}"))) remoteDeleted++
                }
                logStore.clear(deletePlan.toClearLog)
                deleteLogStore.purgeOlderThan(System.currentTimeMillis() - 30L * 24 * 3600 * 1000)
            }
```

- [ ] **Step 2: downloads 过滤改用新集合**

```kotlin
            val downloads = plan.toDownload.filterNot { it.uuid in plannedDeleteUuids }
```

原 ：100 处「见下方 filterNot」注释已被上面新注释覆盖，删除旧注释行。

- [ ] **Step 3: 编译验证**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/sync/SyncCoordinator.kt
git commit -m "修复：远端删除失败的条目不再回灌本地复活"
```

### Task 5: downloadToFile 内容尺寸校验（中危）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/baidu/BaiduPanClient.kt:136-143`

- [ ] **Step 1: 落盘后对照目录元数据 size 校验**

百度 dlink 出错时可返回 HTTP 200 + JSON 错误体，当前只看 `isSuccessful` + `length>0`，错误体会被当照片入库。`target`（:115 的 `RemoteFile`）已带权威 size，用它兜底：

```kotlin
        http.newCall(dlReq).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext false
            dest.parentFile?.mkdirs()
            resp.body?.byteStream()?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext false
            // dlink 出错时可能 HTTP 200 + JSON 错误体；用目录元数据 size 校验内容完整性
            val ok = dest.exists() && dest.length() > 0 &&
                (target.size <= 0L || dest.length() == target.size)
            if (!ok) dest.delete()
            ok
        }
```

- [ ] **Step 2: 编译验证**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/baidu/BaiduPanClient.kt
git commit -m "修复：网盘下载按元数据尺寸校验防错误体落盘"
```

### Task 6: ensureDir 校验 errno（低危）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/baidu/BaiduPanClient.kt:34-41`

- [ ] **Step 1: 响应体不再丢弃**

原实现 `execute().use { }` 完全吞掉结果，目录创建失败要到后续 precreate/list 才隐晦爆出：

```kotlin
    private suspend fun ensureDir(path: String) {
        val token = auth.getValidAccessToken()
        val url = "https://pan.baidu.com/rest/2.0/xpan/file?method=create&access_token=$token"
        val body = ("path=" + enc(path) + "&isdir=1&rtype=1")
            .toRequestBody("application/x-www-form-urlencoded".toMediaType())
        val req = Request.Builder().url(url).post(body).build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val errno = runCatching { JSONObject(text).optInt("errno", -1) }.getOrDefault(-1)
            if (!resp.isSuccessful || errno != 0) {
                throw IOException("创建网盘目录失败: HTTP ${resp.code} errno=$errno")
            }
        }
    }
```

若文件缺 `import java.io.IOException` 则补上。异常沿 sync() 既有 catch 呈现。

- [ ] **Step 2: 编译验证**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/baidu/BaiduPanClient.kt
git commit -m "修复：网盘目录创建校验响应错误码"
```

### Task 7: DeleteLogStore 写盘失败回调（中危·数据丢失）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/sync/DeleteLogStore.kt:8`（构造器）、`:42-49`（mutate）
- Modify: `app/src/main/java/com/shiguang/baby/ShiGuangApp.kt:51`（构造点）

- [ ] **Step 1: 构造器加 onError 回调**

该类被 JVM 单测覆盖（DeleteLogStoreTest），不能直接引 android.util.Log；用回调保持纯净：

```kotlin
class DeleteLogStore(
    private val storeFile: File,
    /** 写盘失败回调（保持 JVM 纯净，不用 android.util.Log）。 */
    private val onError: (Throwable) -> Unit = {}
) {
```

- [ ] **Step 2: mutate 的 runCatching 接上回调**

```kotlin
            runCatching {
                val tmp = File(storeFile.parentFile, storeFile.name + ".tmp")
                tmp.writeText(DeleteLogCodec.encode(map))
                if (!tmp.renameTo(storeFile)) {
                    tmp.delete()
                    storeFile.writeText(DeleteLogCodec.encode(map))
                }
            }.onFailure(onError)
```

- [ ] **Step 3: ShiGuangApp 构造点接线**

```kotlin
        val deleteLogStore = DeleteLogStore(java.io.File(filesDir, "sync/delete_log.json")) { error ->
            android.util.Log.e("ShiGuangApp", "删除日志写盘失败，墓碑可能丢失", error)
        }
```

- [ ] **Step 4: 全量测试**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL`（默认参数不影响既有 DeleteLogStoreTest）

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/sync/DeleteLogStore.kt app/src/main/java/com/shiguang/baby/ShiGuangApp.kt
git commit -m "修复：删除日志写盘失败不再静默吞掉"
```

### Task 8: TokenStore 损坏自愈 + 降级留痕（中危·安全）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/baidu/BaiduTokenStore.kt:15-30`

- [ ] **Step 1: 类签名持有 context + 初始化改为自愈式工厂**

EncryptedSharedPreferences 最常见故障是 keyset 损坏：删库重建即可自愈；仍失败才降级明文并记日志（原实现静默降级无任何痕迹）：

```kotlin
class BaiduTokenStore(private val context: Context) {

    private val prefs: SharedPreferences = createPrefs()

    /** keyset 损坏时先删库重建自愈一次；仍失败才降级明文（记日志留痕）。 */
    private fun createPrefs(): SharedPreferences {
        fun createEncrypted(): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                "baidu_tokens_enc",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
        return try {
            createEncrypted()
        } catch (first: Exception) {
            try {
                context.deleteSharedPreferences("baidu_tokens_enc")
                createEncrypted()
            } catch (second: Exception) {
                android.util.Log.w("BaiduTokenStore", "加密存储不可用，回退明文保存 token", second)
                context.getSharedPreferences("baidu_tokens", Context.MODE_PRIVATE)
            }
        }
    }
```

其余成员（save/load/clear/isLoggedIn/companion）不动。

- [ ] **Step 2: 编译验证**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/baidu/BaiduTokenStore.kt
git commit -m "修复：令牌加密存储损坏时自愈重建并记录降级"
```

### Task 9: token 刷新单飞（中危·并发）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/baidu/BaiduAuthRepository.kt:119-126`（getValidAccessToken）
- Modify: `app/src/main/java/com/shiguang/baby/data/baidu/BaiduAuthRepository.kt`（import 区）

- [ ] **Step 1: 补 import 与互斥锁字段**

```kotlin
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
```

类成员区（http 声明附近）加：

```kotlin
    private val refreshMutex = Mutex()
```

- [ ] **Step 2: getValidAccessToken 双检单飞**

原实现无锁：两协程同时过期 → 各自 refresh → 后完成者覆盖新 refresh_token；若百度轮换旧令牌，另一路拿到作废凭据被误判 NeedBaiduLogin 并 clear 掉有效登录态：

```kotlin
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
```

- [ ] **Step 3: 阶段 A 收尾——编译 + 全量测试**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL`，121 用例通过

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/baidu/BaiduAuthRepository.kt
git commit -m "修复：令牌刷新加互斥锁防并发覆盖"
```

---

## 阶段 B：数据层与导入

### Task 10: 导入链路移出主线程（中危·ANR）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt:414-428`
- Modify: `app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt:79-110`
- Modify: `app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt:56-68`

背景：`MediaImportHelper.prepareFromUri` 是同步函数（复制最大 500MB 视频 + 解码缩略图），当前两条调用路径都在主线程执行；单条 `insert()` 的全文件 MD5 也在调用方线程。

- [ ] **Step 1: HomeViewModel.importBatch 包 IO**

确保 import `kotlinx.coroutines.withContext`、`kotlinx.coroutines.Dispatchers`（若无），循环体改为：

```kotlin
                limited.forEachIndexed { index, uri ->
                    _uiState.update {
                        it.copy(importCurrent = index + 1, importTotal = limited.size)
                    }
                    val prepared = withContext(Dispatchers.IO) {
                        MediaImportHelper.prepareFromUri(
                            context = appContext,
                            sourceUri = uri,
                            defaultMime = "image/jpeg",
                            alreadyInternal = false
                        )
                    }
                    when (prepared) {
                        is MediaImportHelper.PrepareResult.Success -> preparedMedia += prepared.media
                        is MediaImportHelper.PrepareResult.Failure -> failed++
                    }
                }
```

- [ ] **Step 2: UploadActionSheet.processMedia 移入协程 + IO**

补 import：`androidx.compose.runtime.rememberCoroutineScope`、`kotlinx.coroutines.launch`、`kotlinx.coroutines.withContext`、`kotlinx.coroutines.Dispatchers`。函数上方加作用域，函数体整体改造：

```kotlin
    val sheetScope = rememberCoroutineScope()

    fun processMedia(
        sourceUri: Uri,
        defaultMime: String = "image/jpeg",
        defaultTakenAt: Long = System.currentTimeMillis(),
        alreadyInternal: Boolean = false,
        durationOverrideMs: Long? = null
    ) {
        sheetScope.launch {
            val result = withContext(Dispatchers.IO) {
                MediaImportHelper.prepareFromUri(
                    context = context,
                    sourceUri = sourceUri,
                    defaultMime = defaultMime,
                    defaultTakenAt = defaultTakenAt,
                    alreadyInternal = alreadyInternal,
                    durationOverrideMs = durationOverrideMs
                )
            }
            when (result) {
                is MediaImportHelper.PrepareResult.Success -> onMediaCapturedState(result.media)
                is MediaImportHelper.PrepareResult.Failure -> {
                    if (alreadyInternal) {
                        MediaFileHelper.deleteCaptureUri(context, sourceUri)
                    }
                    onErrorState(result.message)
                }
            }
        }
    }
```

调用方（cameraLauncher/photoPicker 等回调）无需改动——它们只是调 `processMedia(...)`。

- [ ] **Step 3: MediaRepository.insert 包 IO**

对照 `insertAll`（:70 已包 IO），单条路径同样处理：

```kotlin
    suspend fun insert(mediaItem: MediaItem): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val withIdentity = mediaItem.copy(
            uuid = mediaItem.uuid.ifBlank { UUID.randomUUID().toString() },
            createdAt = if (mediaItem.createdAt > 0) mediaItem.createdAt else now,
            updatedAt = if (mediaItem.updatedAt > 0) mediaItem.updatedAt else now,
            syncDirty = true,
            contentHash = mediaItem.contentHash ?: computeContentHash(mediaItem.uri)
        )
        mediaItemDao.insert(MediaItemEntity.fromDomain(withIdentity)).also {
            onDataChanged()
        }
    }
```

注意：Task 11 会在其中插入 uuid 防御行——若两任务顺序执行，以 Task 11 的最终形态为准。

- [ ] **Step 4: 编译验证**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt
git commit -m "修复：媒体导入与单条插入移出主线程"
```

### Task 11: insert() uuid 冲突防御（低危·埋雷）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt:56-68`（Task 10 之后的新 insert）

- [ ] **Step 1: 插入前查重，响亮失败**

`@Insert(REPLACE)` + `Index(uuid, unique=true)` 组合下，uuid 碰撞会静默删旧行插新行。导入路径 uuid 均新生成，碰撞即程序错误，宁可抛出：

```kotlin
        if (mediaItemDao.getByUuid(withIdentity.uuid) != null) {
            throw IllegalArgumentException("媒体 uuid 已存在：${withIdentity.uuid}")
        }
```

插在 `mediaItemDao.insert(...)` 调用之前。

- [ ] **Step 2: 全量测试**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL`（现有导入路径 uuid 均新生成，不受影响）

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt
git commit -m "修复：插入媒体前校验 uuid 冲突防 REPLACE 吞行"
```

### Task 12: 视频缩略图降采样解码（低危）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/repository/MediaThumbnailHelper.kt:67-75`

- [ ] **Step 1: API 27+ 用 getScaledFrameAtTime**

照片路径已用 inSampleSize 控内存（:55-64），视频路径却先取原始分辨率帧再缩（4K 帧 ≈33MB 峰值）。补 import `android.os.Build` 后替换：

```kotlin
    private fun extractVideoFrame(context: Context, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            if (Build.VERSION.SDK_INT >= 27) {
                // 直接按目标尺寸取帧，避免原始分辨率帧的峰值内存
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                if (w != null && h != null && w > 0 && h > 0) {
                    val size = ThumbnailDimensions.scaleToMaxEdge(w, h)
                    retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size.width, size.height)
                } else {
                    retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let(::scale)
                }
            } else {
                retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let(::scale)
            }
        } finally {
            retriever.release()
        }
    }
```

- [ ] **Step 2: 编译验证**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/repository/MediaThumbnailHelper.kt
git commit -m "修复：视频缩略图按目标尺寸取帧降低峰值内存"
```

### Task 13: 开启 Room schema 导出（低坏味道）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/database/AppDatabase.kt:18`
- Modify: `app/build.gradle.kts`（文件末尾）

- [ ] **Step 1: 注解改 true**

```kotlin
    exportSchema = true
```

- [ ] **Step 2: build.gradle.kts 加 ksp 参数（文件末尾追加）**

```kotlin
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
```

- [ ] **Step 3: 构建并提交生成的 schema**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:kspDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`；生成 `app/schemas/com.shiguang.baby.data.database.AppDatabase/5.json`

确认 `.gitignore` 未忽略 `app/schemas/`，随后：

```bash
git add app/schemas app/build.gradle.kts app/src/main/java/com/shiguang/baby/data/database/AppDatabase.kt
git commit -m "改进：导出 Room schema 支持迁移回归测试"
```

---

## 阶段 C：P2P 面对面同步加固

### Task 14: socket 读超时分阶段（中危·永久挂起）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/p2p/P2pConnection.kt`（构造器/companion/accept/connect）
- Modify: `app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt:127、199`（两处锚点）

背景：全链路无 `setSoTimeout`，对端静默失联时阻塞读永不返回，UI 卡死在 Syncing。类注释自认「取消必须 close 解除」，但挂起时无人调 close。超时必须分阶段：握手期要等用户输入配对码（可能数十秒），配对通过后帧间隔应很短。

- [ ] **Step 1: P2pConnection 持有 socket + 动态超时**

```kotlin
class P2pConnection(
    private val input: InputStream,
    private val output: OutputStream,
    /** 原始 socket，用于动态调整读超时；管道构造（测试）传 null。 */
    private val socket: Socket? = null,
    private val onClosed: () -> Unit = {}
) {
```

close() 前任意位置加方法与常量：

```kotlin
    /** 配对通过后调短读超时：正常帧间隔远小于此值；超时视为对端失联，解除无限阻塞。 */
    fun setReadTimeout(ms: Int) {
        runCatching { socket?.soTimeout = ms }
    }

    companion object {
        /** 握手/配对阶段读超时：覆盖用户输入配对码的等待窗口。 */
        const val HANDSHAKE_TIMEOUT_MS = 180_000
        /** 会话阶段帧间读超时。 */
        const val TRANSFER_TIMEOUT_MS = 30_000
    }
```

- [ ] **Step 2: 服务端/客户端建连即设握手超时并传 socket**

P2pServer.accept：

```kotlin
    suspend fun accept(): P2pConnection = withContext(Dispatchers.IO) {
        val socket = serverSocket?.accept() ?: throw IOException("服务端未启动")
        socket.tcpNoDelay = true
        socket.soTimeout = P2pConnection.HANDSHAKE_TIMEOUT_MS
        P2pConnection(socket.getInputStream(), socket.getOutputStream(), socket) { runCatching { socket.close() } }
    }
```

P2pClient.connect 尾部同构改造：

```kotlin
            socket.tcpNoDelay = true
            try {
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            } catch (e: Exception) {
                runCatching { socket.close() }
                throw e
            }
            socket.soTimeout = P2pConnection.HANDSHAKE_TIMEOUT_MS
            P2pConnection(socket.getInputStream(), socket.getOutputStream(), socket) { runCatching { socket.close() } }
```

（原 connect 内 `socket.tcpNoDelay = true` 在 try 之前已有，保持一处即可。）

- [ ] **Step 3: 会话开始时切换到短超时**

响应方——runResponder 中 `onPaired()` 行（:199）之后追加：

```kotlin
            conn.setReadTimeout(P2pConnection.TRANSFER_TIMEOUT_MS)
```

发起方——runInitiator 中 `ensureSpace(pullList)` 行（:127）之前插入：

```kotlin
            conn.setReadTimeout(P2pConnection.TRANSFER_TIMEOUT_MS)
```

- [ ] **Step 4: 全量测试**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL`。回环测试用管道流构造（socket=null），`setReadTimeout` 为无害 no-op，121 用例应全过。

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/p2p/P2pConnection.kt app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt
git commit -m "修复：P2P连接分阶段设置读超时防永久挂起"
```

### Task 15: 接收文件体大小上限（中危·安全）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt:313-353`（receiveFileBody/skipFileBody）
- Modify: `app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt` 文件末尾（类外常量）

- [ ] **Step 1: 文件末尾加常量（类外，避免与既有 companion 冲突）**

```kotlin
/** 接收流大小上限：有声明用声明值+松量；头像与未声明场景兜底，防对端虚报写满磁盘。 */
private const val P2P_SIZE_SLACK_BYTES = 1L * 1024 * 1024
private const val P2P_MAX_AVATAR_BYTES = 20L * 1024 * 1024
private const val P2P_MAX_UNKNOWN_BYTES = 600L * 1024 * 1024 // 媒体单文件上限 500MB
```

- [ ] **Step 2: receiveFileBody 计数封顶**

```kotlin
    private suspend fun receiveFileBody(conn: P2pConnection, entry: SyncMediaEntry, metaHash: String? = null): Boolean {
        val expectedHash = metaHash ?: entry.contentHash
        val tmp = File.createTempFile("p2p_", ".tmp")
        val maxBytes = when {
            entry.uuid == AVATAR_UUID -> P2P_MAX_AVATAR_BYTES
            entry.fileSize > 0 -> entry.fileSize + P2P_SIZE_SLACK_BYTES
            else -> P2P_MAX_UNKNOWN_BYTES
        }
        return try {
            FileOutputStream(tmp).use { out ->
                var written = 0L
                while (true) {
                    val frame = conn.receiveFrame() ?: throw P2pProtocolException("连接中断")
                    if (frame.type == FrameCodec.TYPE_TEXT) {
                        val end = P2pProtocol.decode(String(frame.payload, Charsets.UTF_8)) as? P2pMessage.FileEnd
                            ?: throw P2pProtocolException("期望 FileEnd")
                        if (end.uuid != entry.uuid && entry.uuid != AVATAR_UUID) {
                            throw P2pProtocolException("文件流 uuid 不匹配")
                        }
                        break
                    }
                    written += frame.payload.size
                    if (written > maxBytes) {
                        throw P2pProtocolException("接收数据超过上限(${maxBytes / 1024 / 1024}MB)，中止会话")
                    }
                    out.write(frame.payload)
                }
            }
            val actual = md5Hex(tmp)
            if (!expectedHash.isNullOrBlank() && actual != expectedHash) {
                false // 哈希不符：跳过（tmp 由 finally 清理）
            } else {
                if (entry.uuid == AVATAR_UUID) {
                    store.applyAvatar(tmp, AvatarMeta(expectedHash, extensionOf(entry.file), entry.updatedAt, entry.file))
                } else {
                    store.applyMedia(entry, tmp)
                }
                true
            }
        } finally {
            tmp.delete()
        }
    }
```

- [ ] **Step 3: skipFileBody 同样封顶**

```kotlin
    /** 消费并丢弃一个文件体（CHUNK…→FileEnd），用于 FilePush 元数据损坏时保持帧对齐。 */
    private fun skipFileBody(conn: P2pConnection) {
        var discarded = 0L
        while (true) {
            val frame = conn.receiveFrame() ?: throw P2pProtocolException("连接中断")
            if (frame.type == FrameCodec.TYPE_TEXT) break
            discarded += frame.payload.size
            if (discarded > P2P_MAX_UNKNOWN_BYTES) throw P2pProtocolException("丢弃流超过上限，中止会话")
        }
    }
```

- [ ] **Step 4: 全量测试（含 P2pSyncEngineTest 回环）**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt
git commit -m "修复：P2P接收文件体增加大小上限"
```

### Task 16: markSynced 推迟到双向 Done 之后（中危·脏标记不一致）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt:71-74、136-138、157-163`（发起方）
- Modify: `app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt:184-186、226-230、255-257`（响应方）

根因：推送/服务完立即清 dirty，随后任一步失败（对端落地失败、Done 握手断开、取消）→ 本端 dirty 已清而对端未落地，两端分叉且无自愈。

- [ ] **Step 1: 发起方——收集代替立即清**

计数变量区（downloaded=0 附近）加 `val pendingMark = mutableListOf<String>()`；推送段改为：

```kotlin
            val pushed = pushFiles(conn, pushList)
            uploaded += pushed.size
            pendingMark += pushed // Done 双向确认后再清 dirty，中途失败保持 dirty 可重推
```

最终 Done 校验的 `when` 块之后、`finishDone(summary)` 之前插入：

```kotlin
            if (pendingMark.isNotEmpty()) store.markSynced(pendingMark)
```

- [ ] **Step 2: 响应方——同样收集，Done 分支 break 后统一清**

变量区加同名 `val pendingMark = mutableListOf<String>()`；FileRequest 分支改为：

```kotlin
                    is P2pMessage.FileRequest -> {
                        val served = serveRequest(conn, msg.uuids)
                        uploaded += served.size
                        pendingMark += served // 待发起方 Done 到达后统一清
                    }
```

serve 循环结束（`loop@ while` 闭合后）、`// 应用本地` 注释之前插入：

```kotlin
            if (pendingMark.isNotEmpty()) store.markSynced(pendingMark)
```

- [ ] **Step 3: 全量测试**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL`（FakeStore 的 markSynced 时序变化不影响现有断言；若有断言失败按「Done 后才可 markSynced」语义修正测试）

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/p2p/P2pSyncEngine.kt
git commit -m "修复：P2P脏标记推迟到双向Done确认后清理"
```

### Task 17: connectTo 相位守卫扩展（中危）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncViewModel.kt:180`

- [ ] **Step 1: 除初始发现/失败态外一律拒绝再发起**

原守卫只挡 Syncing；AwaitingAccept（入站连接挂起在 acceptance.await()）时仍可出站连接 → activeConn 被覆盖、入站连接泄漏、两会话串扰同一引擎进度流：

```kotlin
        // 除初始发现与失败态外的任何相位都意味着已有连接/会话在途，禁止再发起
        if (_uiState.value.phase !in listOf(F2FPhase.Discovering, F2FPhase.Failed)) return
```

- [ ] **Step 2: 编译验证**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncViewModel.kt
git commit -m "修复：面对面同步发起守卫覆盖全部占用相位"
```

### Task 18: NSD 注册失败透出（低危）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/p2p/NsdDiscoverer.kt:83-88`
- Modify: `app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncViewModel.kt:86-94`（init）

- [ ] **Step 1: NsdDiscoverer 暴露错误流**

补 import `kotlinx.coroutines.flow.MutableStateFlow`，类成员加：

```kotlin
    /** 注册失败原因（null=无）。UI 收集呈现，否则用户无从排查“扫不到我”。 */
    val registrationError = MutableStateFlow<String?>(null)
```

空回调改为：

```kotlin
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                registrationError.value = "本机服务注册失败(code=$errorCode)，对方设备可能发现不了本机"
            }
```

- [ ] **Step 2: ViewModel init 收集呈现**

init 中既有 progress 收集器之后追加：

```kotlin
        viewModelScope.launch {
            nsd.registrationError.collect { err ->
                if (!err.isNullOrBlank()) _uiState.update { it.copy(errorMessage = err) }
            }
        }
```

- [ ] **Step 3: 编译验证 + Commit**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

```bash
git add app/src/main/java/com/shiguang/baby/data/p2p/NsdDiscoverer.kt app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncViewModel.kt
git commit -m "改进：NSD注册失败原因透出到界面"
```

### Task 19: 展示地址优先物理网卡（低危）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/data/p2p/NsdDiscoverer.kt:15-29`（LocalAddresses.get 整函数）

- [ ] **Step 1: VPN/蜂窝虚拟接口排后**

```kotlin
object LocalAddresses {
    fun get(): List<String> {
        val preferred = mutableListOf<String>()
        val others = mutableListOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name.lowercase()
                // VPN(tun/tap/ppp) 与蜂窝(rmnet)虚拟接口排后：展示给对方的地址应优先真实局域网网卡
                val deprioritize = name.startsWith("tun") || name.startsWith("tap") ||
                    name.startsWith("ppp") || name.startsWith("rmnet")
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        addr.hostAddress?.let {
                            if (deprioritize) others += it else preferred += it
                        }
                    }
                }
            }
        }
        return (preferred + others).distinct()
    }
}
```

- [ ] **Step 2: 跑 LocalAddressesTest**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest --tests "com.shiguang.baby.data.p2p.LocalAddressesTest" --console=plain`
Expected: `BUILD SUCCESSFUL`。若该测试断言了含虚拟接口时的具体顺序，按「物理网卡优先」新契约修正断言。

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/data/p2p/NsdDiscoverer.kt app/src/test/java/com/shiguang/baby/data/p2p/LocalAddressesTest.kt
git commit -m "改进：手动连接地址优先展示物理局域网网卡"
```

### Task 20: 同步中返回需确认（高危降级缓解）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncScreen.kt:57-58 之后`

背景：会话协程绑定 viewModelScope，返回退出页面即中断传输。彻底解耦到 Application 级 scope 需重构 acceptance 门禁（风险大），本轮以「误触拦截」缓解；旋转已被 MainActivity configChanges 缓解。

- [ ] **Step 1: 补 import**

```kotlin
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
```

（getValue 已有；AlertDialog/TextButton 已 import。）

- [ ] **Step 2: state 声明之后插入确认逻辑**

```kotlin
    var showExitConfirm by remember { mutableStateOf(false) }
    BackHandler(enabled = state.phase == F2FPhase.Syncing) { showExitConfirm = true }
    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text("退出面对面同步？") },
            text = { Text("同步正在进行，退出将中断本次传输。") },
            confirmButton = {
                TextButton(onClick = {
                    showExitConfirm = false
                    viewModel.cancel()
                    onBack()
                }) { Text("退出") }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) { Text("继续同步") }
            }
        )
    }
```

注：Application 级会话解耦列为后续独立任务（需把 acceptance/conflictResolution 门禁一并迁出 VM），不在本计划范围。

- [ ] **Step 3: 编译验证 + Commit**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

```bash
git add app/src/main/java/com/shiguang/baby/ui/p2p/FaceToFaceSyncScreen.kt
git commit -m "改进：面对面同步进行中返回需二次确认"
```

---

## 阶段 D：UI 可见问题

### Task 21: 换媒体后缩略图失效（高危 H3）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/EditMediaSheet.kt:261-275`（保存按钮 onClick）
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/MediaThumbnailModel.kt:30-37`

背景：换图后 `copy()` 不重置 thumbnailUri → 列表仍读旧缩略图文件；Coil 缓存键只有 id → 即使重建请求也命中旧缓存。仓库侧无需改动——`MediaRepository.update()` 在 uri/thumbnailUri 变化时已删除旧物理文件（:105-110）。

- [ ] **Step 1: 保存时按需置空 thumbnailUri**

```kotlin
                Button(
                    onClick = {
                        val mediaChanged = draftUri != mediaItem.uri
                        onSave(
                            mediaItem.copy(
                                uri = draftUri,
                                mediaType = draftMediaType,
                                takenAt = draftTakenAt,
                                mimeType = draftMimeType,
                                fileSize = draftFileSize,
                                durationMs = draftDurationMs,
                                thumbnailUri = if (mediaChanged) null else mediaItem.thumbnailUri,
                                note = draftNote.trim(),
                                timeSource = draftTimeSource
                            )
                        )
                    },
```

置空后加载走 `thumbnailUri ?: uri` 新原图重解码，旧缩略图文件由 update() 删除。

- [ ] **Step 2: 缓存键纳入数据源标识**

```kotlin
        // 缓存键必须含数据源标识：换媒体后 id 不变而 uri 变，仅以 id 作键会命中旧缓存
        .memoryCacheKey("${mediaItem.id}_${source}_$sizePx")
        .diskCacheKey("${mediaItem.id}_${source}_$sizePx")
```

`rememberMediaThumbnailModel` 的 remember keys 已含 uri/thumbnailUri，无需改。

- [ ] **Step 3: 编译验证**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/ui/home/EditMediaSheet.kt app/src/main/java/com/shiguang/baby/ui/home/MediaThumbnailModel.kt
git commit -m "修复：更换媒体后缩略图失效并更新缓存键"
```

### Task 22: EditMediaSheet 草稿孤儿文件清理（中危·存储泄漏）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/EditMediaSheet.kt:64-105、113-118、256-260`

背景：applySelectedMedia 立即复制进内部存储；取消不回收；连续换图每次都留一份；被替换的旧文件由 Task 21 的 update() 兜底删除。

- [ ] **Step 1: 加草稿所有权管理（draft 声明区之后）**

```kotlin
    val originalUri = remember(mediaItem.id) { mediaItem.uri }

    // 草稿文件所有权：未保存前属本 sheet；取消/被替换时回收，保存后随新 uri 由仓库接管
    fun discardDraft() {
        if (draftUri != originalUri) {
            MediaFileHelper.deleteInternalUri(context, draftUri)
            draftUri = originalUri
        }
    }

    fun handleDismiss() {
        discardDraft()
        onDismiss()
    }
```

- [ ] **Step 2: 换图先回收上一张草稿**

applySelectedMedia 中 `draftUri = internalUri.toString()` 之前插入：

```kotlin
        if (draftUri != originalUri) {
            MediaFileHelper.deleteInternalUri(context, draftUri)
        }
```

- [ ] **Step 3: 两处关闭路径走 handleDismiss**

取消按钮（原 :257）：`onClick = onDismiss` 改为 `onClick = { handleDismiss() }`；
ModalBottomSheet 的 `onDismissRequest`（约 :113-118，grep `onDismissRequest` 定位）：其中直接调 `onDismiss()` 的改为调 `handleDismiss()`。

- [ ] **Step 4: 编译验证 + Commit**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

```bash
git add app/src/main/java/com/shiguang/baby/ui/home/EditMediaSheet.kt
git commit -m "修复：编辑弹窗草稿文件取消与换图时回收"
```

### Task 23: 全出生前时 BirthMarker 插入末尾（中危）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeTimelineBuilder.kt:37、67-73`
- Test: Modify: `app/src/test/java/com/shiguang/baby/ui/home/HomeTimelineBuilderTest.kt`

- [ ] **Step 1: 先写失败测试（复用文件内 baby()/media() 辅助）**

在测试类末尾（sortedFiveThousandRows 之后、私有辅助之前）追加：

```kotlin
    @Test
    fun build_placesBirthMarkerAtEndWhenAllRowsBeforeBirth() {
        val snapshot = HomeTimelineBuilder(ZoneId.of("UTC")).build(
            listOf(media(2, "2024-01-14T12:00:00Z"), media(1, "2024-01-13T12:00:00Z")),
            baby("2024-01-15T12:00:00Z")
        )
        assertIs<TimelineItem.BirthMarker>(snapshot.timelineItems.last())
        assertEquals(2L, (snapshot.timelineItems.first() as TimelineItem.Media).mediaItem.id)
    }
```

- [ ] **Step 2: 运行确认失败**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest --tests "com.shiguang.baby.ui.home.HomeTimelineBuilderTest" --console=plain`
Expected: FAIL（BirthMarker 位于 index 0 而非末尾）

- [ ] **Step 3: 实现修复**

:37 初始化改为哨兵：

```kotlin
        var birthMarkerIndex = -1 // -1 = 尚未出现任何出生当天及之后的记录
```

:64 更新逻辑不变；插入处（:67-73）改为：

```kotlin
        timelineItems.add(
            if (birthMarkerIndex == -1) timelineItems.size else birthMarkerIndex,
            TimelineItem.BirthMarker(
                birthDate = babyInfo.birthDate,
                babyName = babyInfo.name
            )
        )
```

混合列表语义不变（首个 deltaDays>=0 桶之后的位置持续被更新为最后一个未来桶之后）。

- [ ] **Step 4: 重跑该测试类确认通过，再跑全量**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/ui/home/HomeTimelineBuilder.kt app/src/test/java/com/shiguang/baby/ui/home/HomeTimelineBuilderTest.kt
git commit -m "修复：全出生前记录时出生日标记置于时间轴末尾"
```

### Task 24: 分享长图预览降采样与资源清理（中危）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/share/ShareTimelineScreen.kt:73-77、105-131`
- Modify: `app/src/main/java/com/shiguang/baby/data/share/TimelinePosterRenderer.kt:156`

- [ ] **Step 1: 预览降采样解码（文件内加私有顶层函数）**

海报上限 1080×20000 ARGB_8888 ≈86MB，全尺寸预览低端机易 OOM：

```kotlin
/** 预览用降采样解码：限高约 4096px，足够屏显且内存可控。 */
private fun decodePreview(file: File): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    var sample = 1
    while (bounds.outHeight / (sample * 2) >= 4096) sample *= 2
    return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
}
```

- [ ] **Step 2: generate() 内替换位图管理（原 :122-124）**

```kotlin
                posterFile?.delete() // 回收上一张临时文件
                posterFile = file
                previewBitmap = decodePreview(file) // 不手动 recycle：组合可能仍引用旧图，交 GC
```

- [ ] **Step 3: 离开页面清理临时文件（状态声明区之后）**

补 import：`androidx.compose.runtime.DisposableEffect`、`androidx.compose.runtime.rememberUpdatedState`。插入：

```kotlin
    val currentPoster by rememberUpdatedState(posterFile)
    DisposableEffect(Unit) {
        onDispose { currentPoster?.delete() }
    }
```

- [ ] **Step 4: 渲染器早退分支不再泄漏缩略图**

TimelinePosterRenderer :155-156 的提前截断会跳过 :200 的 `thumb?.recycle()`。把循环体首行改为带回收的 continue 形态——将：

```kotlin
        items.forEachIndexed { index, item ->
            if (y > MAX_HEIGHT - 200) return@forEachIndexed
```

改为（绘制调用包进条件，保证走到行尾 recycle）：

```kotlin
        items.forEachIndexed { index, item ->
            val thumb = loadThumb(item) // 原有取缩略图语句保持在此处
            if (y > MAX_HEIGHT - 200) {
                thumb?.recycle()
                return@forEachIndexed
            }
```

同时删除循环尾部原有的 `val thumb = ...` 取值行（避免双重加载），行尾 `thumb?.recycle()` 保持。若实际代码中缩略图获取语句名不同（grep `thumb` 定位），保持其赋值目标名为 `thumb` 即可对齐。

- [ ] **Step 5: 编译验证 + Commit**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

```bash
git add app/src/main/java/com/shiguang/baby/ui/share/ShareTimelineScreen.kt app/src/main/java/com/shiguang/baby/data/share/TimelinePosterRenderer.kt
git commit -m "修复：分享长图预览降采样并清理临时资源"
```

### Task 25: 移除 RECENT 冗余分享选项（低危·功能混淆）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/share/ShareTimelineScreen.kt:56-71、86-103`

- [ ] **Step 1: 枚举删 RECENT，默认改 ALL**

```kotlin
private enum class ShareRange(val label: String) {
    THIS_MONTH("本月"),
    ALL("全部(最多20)")
}
```

```kotlin
    var range by remember { mutableStateOf(ShareRange.ALL) }
```

- [ ] **Step 2: filtered() 删除 RECENT 分支**

```kotlin
        return when (range) {
            ShareRange.THIS_MONTH -> {
                val cal = Calendar.getInstance()
                val year = cal.get(Calendar.YEAR)
                val month = cal.get(Calendar.MONTH)
                sorted.filter {
                    val c = Calendar.getInstance().apply { timeInMillis = it.takenAt }
                    c.get(Calendar.YEAR) == year && c.get(Calendar.MONTH) == month
                }.take(20)
            }
            ShareRange.ALL -> sorted.take(20)
        }
```

- [ ] **Step 3: 编译验证 + Commit**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

```bash
git add app/src/main/java/com/shiguang/baby/ui/share/ShareTimelineScreen.kt
git commit -m "改进：移除与全部行为重复的最近20条分享选项"
```

### Task 26: 当日弹窗状态可恢复（低危）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt:84`

- [ ] **Step 1: remember → rememberSaveable**

补 import `androidx.compose.runtime.saveable.rememberSaveable` 后：

```kotlin
    var dayDialogKey by rememberSaveable { mutableStateOf<String?>(null) }
```

（旋转已被 MainActivity configChanges 缓解，此处覆盖深色模式/语言/分屏等其他配置变化。）

- [ ] **Step 2: 编译验证 + Commit**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

```bash
git add app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt
git commit -m "修复：当日媒体弹窗状态跨配置变化保留"
```

### Task 27: 删除 DayGroupCard 死代码（低坏味道）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/DayGroupCard.kt:125-133`

- [ ] **Step 1: 整块删除未使用的 rows 构建**

渲染实际走 :136 的 `cells = buildList`；以下代码构建后从未使用：

删除范围（自注释行起至 if(showMore) 块闭合止）：

```kotlin
                // 最多两行四列
                val rows = visibleItems.chunked(GRID_COLUMNS).toMutableList()
                if (showMore) {
                    // 保证最后一行有「更多」占位：用 null 表示 more cell
                    if (rows.isEmpty()) {
                        rows.add(emptyList())
                    }
                    // 在网格末尾追加 more 标记 —— 用单独渲染逻辑
                }
```

- [ ] **Step 2: 编译验证 + Commit**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

```bash
git add app/src/main/java/com/shiguang/baby/ui/home/DayGroupCard.kt
git commit -m "清理：删除宫格卡片未使用的rows死代码"
```

### Task 28: emoji 占位替换为插画资源（约定违背）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/settings/SettingsScreen.kt:164-166`
- Modify: `app/src/main/java/com/shiguang/baby/data/share/TimelinePosterRenderer.kt:152`

- [ ] **Step 1: 头像空态用既有插画**

补 import：`androidx.compose.foundation.Image`、`androidx.compose.ui.res.painterResource`、`com.shiguang.baby.R`。else 分支改为：

```kotlin
                } else {
                    Image(
                        painter = painterResource(R.drawable.ic_illust_birth),
                        contentDescription = null,
                        modifier = Modifier.size(80.dp)
                    )
                }
```

- [ ] **Step 2: 海报文本去 emoji**

```kotlin
        canvas.drawText("出生日 ${dateFmt.format(Date(input.birthDate))}", SIDE + 28f, y + 68f, bodyPaint)
```

- [ ] **Step 3: 编译验证 + Commit**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

```bash
git add app/src/main/java/com/shiguang/baby/ui/settings/SettingsScreen.kt app/src/main/java/com/shiguang/baby/data/share/TimelinePosterRenderer.kt
git commit -m "修复：头像占位与海报文案移除emoji改用插画"
```

### Task 29: refresh() 意图注释（低坏味道）

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt:217`（函数上方）

- [ ] **Step 1: 注释说明刻意行为**

```kotlin
    /**
     * 下拉刷新指示器。时间轴数据由 Room Flow 自动推送（仓库增删改均触发 onDataChanged），
     * 此处刻意不做数据操作，仅维持最短 450ms 指示时长避免闪烁；未来若数据源改为被动拉取，
     * 应在此触发真实刷新。
     */
    fun refresh() {
```

- [ ] **Step 2: 编译验证 + Commit**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

```bash
git add app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt
git commit -m "文档：注明下拉刷新依赖Room流推送的设计意图"
```

---

## 阶段 E：工程与文档

### Task 30: 更正 AGENTS.md 已知问题定性

**Files:**
- Modify: `AGENTS.md`（「已知问题」小节）

- [ ] **Step 1: 替换错误结论**

2026-08-21 实验证实：测试类编译产物位置正确（`build/tmp/kotlin-classes/debugUnitTest` 在 testClassesDirs 中），失败根因是中文项目路径使测试 worker 类加载失败，与 Kotlin/AGP 版本组合无关。该小节替换为：

```markdown
### 已知问题
- **单元测试必须在无中文路径下运行**：项目路径含中文（拾光）会使 Gradle 测试 worker
  类加载失败（ClassNotFoundException，首个测试类即崩），与 Kotlin/AGP 版本无关。
  已建目录联接 `C:\AI\shiguang-ascii` → 本项目；跑测试：
  `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest`。
  assembleDebug 不受影响，可从原目录执行。
- **Windows 路径含中文**：gradle.properties 已设 android.overridePathCheck=true
  （仅解决 AGP 构建期路径检查，不解决上述测试 worker 问题）。
```

- [ ] **Step 2: Commit**

```bash
git add AGENTS.md
git commit -m "文档：更正单元测试失败根因为中文项目路径"
```

### Task 31: .gitignore 排除 .learnings/

**Files:**
- Modify: `.gitignore`（末尾追加）

- [ ] **Step 1: 追加条目**

```gitignore
# 开发笔记（外部工具生成）
.learnings/
```

- [ ] **Step 2: Commit**

```bash
git add .gitignore
git commit -m "chore：忽略外部工具生成的learnings目录"
```

### Task 32: 关闭全局备份（隐私）

**Files:**
- Modify: `app/src/main/AndroidManifest.xml:16`

- [ ] **Step 1: allowBackup 改 false**

PRD 定位「Room 本地数据库，无云端备份」；allowBackup=true 会把数据库与内部存储媒体纳入系统备份/换机迁移面，且 EncryptedSharedPreferences 的 keyset 不随备份迁移，恢复后反而打不开。改为：

```xml
        android:allowBackup="false"
```

- [ ] **Step 2: 编译验证 + Commit**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat :app:compileDebugKotlin --console=plain`
Expected: `BUILD SUCCESSFUL`

```bash
git add app/src/main/AndroidManifest.xml
git commit -m "安全：关闭全局备份保护宝宝媒体隐私"
```

### Task 33: 小组件刷新改进程内直调（低危·安全）

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/widget/GrowthWidgetRefresher.kt`
- Modify: `app/src/main/java/com/shiguang/baby/widget/BaseGrowthWidgetProvider.kt:32-37、49-73`
- Modify: `app/src/main/java/com/shiguang/baby/widget/WidgetRefreshScheduler.kt`

背景：三个 receiver 因 APPWIDGET_UPDATE 必须 exported，但 onReceive 额外响应自定义 ACTION_REFRESH 且无来源校验——任意应用可显式广播反复触发刷新。刷新本就是进程内需求，改直调，广播通道整体移除。

- [ ] **Step 1: 新建 GrowthWidgetRefresher**

```kotlin
package com.shiguang.baby.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 应用内直刷三个小组件。原实现经 exported receiver 的自定义 action 广播，
 *  任意应用可显式触发；改为进程内直调后广播通道整体移除。 */
object GrowthWidgetRefresher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun requestRefresh(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val manager = AppWidgetManager.getInstance(appContext)
            listOf(
                GrowthWidgetProvider::class.java to WidgetVariant.FOUR_BY_TWO,
                GrowthWidgetCompactProvider::class.java to WidgetVariant.FOUR_BY_ONE,
                GrowthWidgetSquareProvider::class.java to WidgetVariant.TWO_BY_TWO
            ).forEach { (cls, variant) ->
                runCatching {
                    val ids = manager.getAppWidgetIds(ComponentName(appContext, cls))
                    if (ids.isNotEmpty()) BaseGrowthWidgetProvider.updateWidgets(appContext, ids, variant)
                }
            }
        }
    }
}
```

- [ ] **Step 2: BaseGrowthWidgetProvider 抽共享更新 + 移除自定义 action**

渲染逻辑提为 companion 共享（onUpdate 与直调共用）：

```kotlin
    companion object {
        /** 快照重建 + RemoteViews 渲染 + 提交系统。onUpdate 与应用内直刷共用。 */
        internal suspend fun updateWidgets(context: Context, ids: IntArray, variant: WidgetVariant) {
            val app = context.applicationContext as ShiGuangApp
            val snapshot = WidgetSnapshotBuilder(
                loadBabyInfo = app.babyRepository::getBabyInfoOnce,
                loadLatestMedia = app.mediaRepository::getLatestMediaItemOnce
            ).build()
            val views = WidgetRemoteViewsRenderer(context.applicationContext).render(snapshot, variant)
            AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
        }
    }
```

实例方法 refresh 改为调用共享实现：

```kotlin
    private fun refresh(context: Context, ids: IntArray) {
        if (ids.isEmpty()) return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                updateWidgets(context, ids, variant)
            } catch (error: Exception) {
                Log.e(TAG, "更新${variant.name}成长卡小组件失败", error)
            } finally {
                pendingResult.finish()
            }
        }
    }
```

整体删除 onReceive override（含 ACTION_REFRESH 分支）。

- [ ] **Step 3: Scheduler 改为委托（保持仓库回调签名不变）**

```kotlin
package com.shiguang.baby.widget

import android.content.Context

object WidgetRefreshScheduler {
    /** 兼容入口（仓库数据变化回调）。进程内直刷，不再发广播。 */
    fun request(context: Context) = GrowthWidgetRefresher.requestRefresh(context)
}
```

ACTION_REFRESH 常量随广播一并移除；grep 确认无其他引用：

Run: `grep -rn "ACTION_REFRESH" app/src/main/java`
Expected: 无输出

- [ ] **Step 4: 编译 + 全量测试**

Run: `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest --console=plain`
Expected: `BUILD SUCCESSFUL`（WidgetSnapshotBuilderTest 不受影响）

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/shiguang/baby/widget/
git commit -m "安全：小组件刷新改进程内直调移除自定义广播"
```

---

## 收尾验证（阶段 E 完成后）

- [ ] **全量单元测试**：`cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest --console=plain` → `BUILD SUCCESSFUL`，用例数 ≥ 122（新增 BirthMarker 1 例）
- [ ] **完整构建**：`./gradlew.bat assembleDebug --console=plain` → `BUILD SUCCESSFUL`
- [ ] **真机冒烟（有设备时）**：`adb install -r app/build/outputs/apk/debug/app-debug.apk` 后依次验证：导入 1 张照片（UI 不卡顿）、编辑换图（列表立即更新为新图）、发起面对面同步（返回键弹确认框）、百度同步页手动同步（正常完成或明确报错）
- [ ] **git log 自查**：33 个提交，全部中文 message，无遗漏文件

## 计划自查记录

1. **覆盖核对**：审查确认 27 项 → 本计划 33 任务全部对应；H4（预览页跳回）经核实推翻，无任务；「会话绑定 viewModelScope」以 Task 20 缓解 + 显式声明解耦为后续独立任务。
2. **类型一致性**：`publishRemotePackage(plan, excludeUuids)` 定义（Task 3）与调用点一致；`updateWidgets(context, ids, variant)` 定义（Task 33）与 Refresher 调用一致；`DeleteLogStore(storeFile, onError)` 与 ShiGuangApp 构造一致。
3. **已知风险**：Task 16 若现有 P2pSyncEngineTest 断言了 markSynced 即时性，按新语义修测试（Step 3 已注明）；Task 19 若 LocalAddressesTest 断言虚拟接口顺序，按新契约修断言（Step 2 已注明）。

## 执行方式

**方案一：子代理驱动（推荐）** — 每个 Task 派发独立子代理执行，任务间两阶段审查，迭代快、上下文干净。

**方案二：本会话内联执行** — 用 executing-plans 技能按检查点批量执行。
