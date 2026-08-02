# 首页千级媒体时间轴性能优化 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (- [ ]) syntax for tracking.

**Goal:** 让首页在 1,000 至 5,000 条混合媒体数据下保持顺滑滚动，并让导入、缩略图和时间轴重建不占用主线程。

**Architecture:** 首页使用只含展示字段的 Room 投影；HomeTimelineBuilder 在 Dispatchers.Default 基于 DAO 的 taken_at DESC 契约线性生成不可变快照。导入在 IO 内复制、生成 JPEG 缩略图、计算哈希，并以单个 Room 批量插入提交；Compose 只对可见项重组并复用图片请求。

**Tech Stack:** Kotlin、Coroutines Flow、Room 2.6、Jetpack Compose Material3、Coil 2、Android Bitmap/MediaMetadataRetriever、JUnit 5。

---

## 文件结构

- Create: app/src/main/java/com/shiguang/baby/ui/home/HomeTimelineBuilder.kt — 线性时间轴和月份快照。
- Create: app/src/test/java/com/shiguang/baby/ui/home/HomeTimelineBuilderTest.kt — 固定时区下的行为和 5,000 条回归测试。
- Create: app/src/main/java/com/shiguang/baby/data/database/entity/HomeMediaItemRow.kt — 首页展示投影。
- Create: app/src/main/java/com/shiguang/baby/data/repository/MediaThumbnailHelper.kt — 640px JPEG 缩略图。
- Modify: app/src/main/java/com/shiguang/baby/data/database/dao/MediaItemDao.kt — 投影查询和批量插入。
- Modify: app/src/main/java/com/shiguang/baby/data/database/entity/MediaItemEntity.kt、AppDatabase.kt — 索引和 4→5 迁移。
- Modify: app/src/main/java/com/shiguang/baby/data/repository/MediaFileHelper.kt、MediaImportHelper.kt、MediaRepository.kt — 缩略图落盘与 IO 操作。
- Modify: app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt、ui/home/HomeViewModel.kt — IO 预处理和一次性写库。
- Modify: app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt、TimelineCard.kt、DayGroupCard.kt、DayDetailScreen.kt、MediaCard.kt、MediaThumbnailModel.kt — 复用、缓存和本地捏合状态。
- Modify: app/build.gradle.kts — JUnit Platform 支持。
- Create: docs/superpowers/verification/home-timeline-performance.md — 真机验收步骤。

### Task 1: 测试优先地建立线性时间轴快照

**Files:**
- Create: app/src/main/java/com/shiguang/baby/ui/home/HomeTimelineBuilder.kt
- Create: app/src/test/java/com/shiguang/baby/ui/home/HomeTimelineBuilderTest.kt
- Modify: app/build.gradle.kts:18-56,86-89

- [ ] **Step 1: 写失败测试**

~~~kotlin
@Test
fun build_groupsAlreadyDescendingRowsAndPlacesBirthMarker() {
    val snapshot = HomeTimelineBuilder(ZoneId.of("UTC")).build(
        listOf(media(3, "2024-01-17T12:00:00Z"), media(2, "2024-01-17T09:00:00Z"), media(1, "2024-01-14T12:00:00Z")),
        BabyInfo(name = "小光", birthDate = instant("2024-01-15T12:00:00Z"))
    )

    assertEquals(listOf(3L, 2L), (snapshot.timelineItems[0] as TimelineItem.DayGroup).mediaItems.map { it.id })
    assertIs<TimelineItem.BirthMarker>(snapshot.timelineItems[1])
    assertEquals(1L, (snapshot.timelineItems[2] as TimelineItem.Media).mediaItem.id)
}

@Test
fun build_preservesAllFiveThousandRowsAndDescendingMonthIndex() {
    val snapshot = HomeTimelineBuilder(ZoneId.of("UTC")).build(sortedFiveThousandRows(), baby())
    val mediaCount = snapshot.timelineItems.sumOf { item -> when (item) {
        is TimelineItem.Media -> 1
        is TimelineItem.DayGroup -> item.mediaItems.size
        is TimelineItem.BirthMarker -> 0
    } }
    assertEquals(5_000, mediaCount)
    assertEquals(snapshot.monthIndex.sortedByDescending { it.key }.map { it.key }, snapshot.monthIndex.map { it.key })
}
~~~

- [ ] **Step 2: 运行测试，确认缺少生产类时失败**

Run: $env:JAVA_HOME='C:\AI\Android\JDK'; $env:ANDROID_HOME='C:\AI\Android\SDK'; .\gradlew.bat testDebugUnitTest --tests com.shiguang.baby.ui.home.HomeTimelineBuilderTest --no-daemon

Expected: 编译失败并指出 HomeTimelineBuilder 不存在。若没有 JUnit Platform，先在 app/build.gradle.kts 加入 testOptions { unitTests.all { it.useJUnitPlatform() } } 与 testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.10.2")，再确认失败原因是生产类缺失。

- [ ] **Step 3: 写最小生产实现**

~~~kotlin
data class HomeTimelineSnapshot(
    val timelineItems: List<TimelineItem>,
    val monthIndex: List<MonthIndexEntry>
)

class HomeTimelineBuilder(private val zoneId: ZoneId = ZoneId.systemDefault()) {
    /** 输入必须由 Room 按 takenAt 降序提供。 */
    fun build(mediaItems: List<MediaItem>, babyInfo: BabyInfo): HomeTimelineSnapshot {
        val buckets = LinkedHashMap<LocalDate, MutableList<MediaItem>>()
        mediaItems.forEach { item ->
            val day = Instant.ofEpochMilli(item.takenAt).atZone(zoneId).toLocalDate()
            buckets.getOrPut(day) { mutableListOf() }.add(item)
        }
        val dayItems = buckets.map { (day, items) -> timelineItemFor(day, items, babyInfo) }
        val withBirth = insertBirthMarker(dayItems, babyInfo)
        return HomeTimelineSnapshot(withBirth, buildMonthIndex(withBirth))
    }
}
~~~

timelineItemFor 只能以桶首条作为相对时间锚点，不能再调用 sortedByDescending；buildMonthIndex 使用 LinkedHashMap 的插入顺序。

- [ ] **Step 4: 验证绿色测试**

Run: $env:JAVA_HOME='C:\AI\Android\JDK'; $env:ANDROID_HOME='C:\AI\Android\SDK'; .\gradlew.bat testDebugUnitTest --tests com.shiguang.baby.ui.home.HomeTimelineBuilderTest --no-daemon

Expected: 分组、出生标记、月份索引、5,000 条数据测试全部通过。

- [ ] **Step 5: 提交**

~~~powershell
git add app/build.gradle.kts app/src/main/java/com/shiguang/baby/ui/home/HomeTimelineBuilder.kt app/src/test/java/com/shiguang/baby/ui/home/HomeTimelineBuilderTest.kt
git commit -m "新增首页时间轴快照构建器"
~~~

### Task 2: 添加首页投影、索引迁移和批量数据库操作

**Files:**
- Create: app/src/main/java/com/shiguang/baby/data/database/entity/HomeMediaItemRow.kt
- Create: app/src/test/java/com/shiguang/baby/data/database/entity/HomeMediaItemRowTest.kt
- Modify: app/src/main/java/com/shiguang/baby/data/database/dao/MediaItemDao.kt:15-25
- Modify: app/src/main/java/com/shiguang/baby/data/database/entity/MediaItemEntity.kt:10-13
- Modify: app/src/main/java/com/shiguang/baby/data/database/AppDatabase.kt:15-18,147-155
- Modify: app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt:18-26,40-50

- [ ] **Step 1: 写失败的投影映射测试**

~~~kotlin
@Test
fun toDomain_keepsOnlyFieldsNeededByHomeRendering() {
    val item = HomeMediaItemRow(
        id = 8, uuid = "u", uri = "content://media", mediaType = "VIDEO", takenAt = 10L,
        mimeType = "video/mp4", fileSize = 20L, durationMs = 30L, thumbnailUri = "content://thumb",
        babyId = 1L, note = "first step", timeSource = "MANUAL"
    ).toDomain()

    assertEquals("content://thumb", item.thumbnailUri)
    assertEquals(TimeSource.MANUAL, item.timeSource)
    assertNull(item.contentHash)
    assertNull(item.remoteFsId)
}
~~~

- [ ] **Step 2: 运行测试，确认缺少 HomeMediaItemRow 时失败**

Run: $env:JAVA_HOME='C:\AI\Android\JDK'; $env:ANDROID_HOME='C:\AI\Android\SDK'; .\gradlew.bat testDebugUnitTest --tests com.shiguang.baby.data.database.entity.HomeMediaItemRowTest --no-daemon

Expected: 编译失败并指出 HomeMediaItemRow 未定义。

- [ ] **Step 3: 实现投影、查询、批量插入和无损迁移**

~~~kotlin
@Query("""
    SELECT id, uuid, uri, media_type, taken_at, mime_type, file_size,
           duration_ms, thumbnail_uri, baby_id, note, time_source
    FROM media_items
    ORDER BY taken_at DESC, id DESC
""")
fun getHomeMediaItems(): Flow<List<HomeMediaItemRow>>

@Insert(onConflict = OnConflictStrategy.REPLACE)
suspend fun insertAll(mediaItems: List<MediaItemEntity>): List<Long>

private val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_taken_at ON media_items(taken_at)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_media_type_taken_at ON media_items(media_type, taken_at)")
    }
}
~~~

实体新增 Index(value = ["taken_at"]) 和 Index(value = ["media_type", "taken_at"])；版本升为 5 并注册 MIGRATION_4_5。HomeMediaItemRow.toDomain 设置 createdAt=0L、updatedAt=0L、contentHash=null、remoteFsId=null、syncDirty=false。

- [ ] **Step 4: 为仓库添加首页 Flow 和 IO 批量 API**

~~~kotlin
fun getHomeMediaItems(): Flow<List<MediaItem>> =
    mediaItemDao.getHomeMediaItems()
        .map { rows -> rows.map(HomeMediaItemRow::toDomain) }
        .flowOn(Dispatchers.Default)

suspend fun insertAll(mediaItems: List<MediaItem>): List<Long> = withContext(Dispatchers.IO) {
    mediaItemDao.insertAll(mediaItems.map { item -> item.withLocalIdentityAndHash(System.currentTimeMillis()) })
}
~~~

withLocalIdentityAndHash 为每项补齐 UUID、时间戳和 MD5。只有首页订阅投影；所有编辑都在 Task 4 里按 id 重新读取完整实体，禁止直接把投影对象保存回数据库。

- [ ] **Step 5: 验证并提交**

Run: $env:JAVA_HOME='C:\AI\Android\JDK'; $env:ANDROID_HOME='C:\AI\Android\SDK'; .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon

Expected: 测试、Room KSP 和 debug APK 编译通过。

~~~powershell
git add app/src/main/java/com/shiguang/baby/data/database app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt app/src/test/java
git commit -m "优化首页媒体查询与批量写入"
~~~

### Task 3: 在 IO 导入链路生成持久缩略图与哈希

**Files:**
- Create: app/src/main/java/com/shiguang/baby/data/repository/MediaThumbnailHelper.kt
- Create: app/src/test/java/com/shiguang/baby/data/repository/MediaImportPerformanceTest.kt
- Modify: app/src/main/java/com/shiguang/baby/data/repository/MediaFileHelper.kt:26-79
- Modify: app/src/main/java/com/shiguang/baby/data/repository/MediaImportHelper.kt:16-75
- Modify: app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt:40-73,128-160
- Modify: app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt:51-97
- Modify: app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt:435-542

- [ ] **Step 1: 写失败的纯 Kotlin 尺寸和 MD5 测试**

~~~kotlin
@Test
fun scaleToMaxEdge_capsBothOrientationsWithoutUpscaling() {
    assertEquals(ThumbnailSize(640, 360), ThumbnailDimensions.scaleToMaxEdge(1920, 1080, 640))
    assertEquals(ThumbnailSize(360, 640), ThumbnailDimensions.scaleToMaxEdge(1080, 1920, 640))
    assertEquals(ThumbnailSize(320, 200), ThumbnailDimensions.scaleToMaxEdge(320, 200, 640))
}

@Test
fun md5_isStableForIdenticalBytes() {
    assertEquals(ContentHasher.md5("baby".byteInputStream()), ContentHasher.md5("baby".byteInputStream()))
}
~~~

- [ ] **Step 2: 运行测试，确认工具类缺失时失败**

Run: $env:JAVA_HOME='C:\AI\Android\JDK'; $env:ANDROID_HOME='C:\AI\Android\SDK'; .\gradlew.bat testDebugUnitTest --tests com.shiguang.baby.data.repository.MediaImportPerformanceTest --no-daemon

Expected: 编译失败并指出 ThumbnailDimensions 或 ContentHasher 未定义。

- [ ] **Step 3: 实现缩略图与文件落盘**

~~~kotlin
data class ThumbnailSize(val width: Int, val height: Int)

object ThumbnailDimensions {
    const val MAX_EDGE_PX = 640
    fun scaleToMaxEdge(width: Int, height: Int, maxEdge: Int = MAX_EDGE_PX): ThumbnailSize {
        require(width > 0 && height > 0)
        val scale = minOf(1f, maxEdge.toFloat() / maxOf(width, height))
        return ThumbnailSize((width * scale).roundToInt(), (height * scale).roundToInt())
    }
}

object ContentHasher {
    fun md5(input: InputStream): String = input.use { stream ->
        val digest = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(8_192)
        generateSequence { stream.read(buffer).takeIf { it > 0 } }
            .forEach { count -> digest.update(buffer, 0, count) }
        digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
}

object MediaThumbnailHelper {
    fun create(context: Context, uri: Uri, mediaType: MediaType): String? = when (mediaType) {
        MediaType.PHOTO -> decodeSampledPhoto(context, uri)
        MediaType.VIDEO -> extractVideoFrame(context, uri)
        MediaType.AUDIO -> null
    }?.let { bitmap -> MediaFileHelper.writeJpegThumbnail(context, bitmap) }
}
~~~

照片先用 inJustDecodeBounds 计算采样率，再按 640px 长边缩放；视频使用 MediaMetadataRetriever 的同步首帧并在 finally 中 release。writeJpegThumbnail 写入 context.filesDir/Pictures/SHIGUANG_THUMB_*.jpg 并返回现有 FileProvider URI。任何缩略图错误返回 null，不阻断原媒体导入。

- [ ] **Step 4: 让预处理和哈希不可能运行在主线程**

~~~kotlin
suspend fun prepareFromUri(
    context: Context,
    sourceUri: Uri,
    defaultMime: String = "image/jpeg",
    defaultTakenAt: Long = System.currentTimeMillis(),
    alreadyInternal: Boolean = false,
    durationOverrideMs: Long? = null
): PrepareResult = withContext(Dispatchers.IO) {
    val mimeType = MediaFileHelper.getMimeType(context, sourceUri).ifEmpty { defaultMime }
    val mediaType = MediaFileHelper.mediaTypeFromMime(mimeType)
    val finalUri = if (alreadyInternal) sourceUri else {
        MediaFileHelper.copyToInternalStorage(context, sourceUri, MediaFileHelper.getExtension(mimeType))
            ?: return@withContext PrepareResult.Failure("保存媒体失败，请重试")
    }
    val thumbnailUri = MediaThumbnailHelper.create(context, finalUri, mediaType)
    PrepareResult.Success(CapturedMedia(
        uri = finalUri.toString(), mediaType = mediaType, takenAt = defaultTakenAt,
        mimeType = mimeType, fileSize = MediaFileHelper.getFileSize(context, finalUri),
        durationMs = durationOverrideMs ?: MediaFileHelper.resolveDurationMs(context, finalUri, mediaType),
        timeSource = TimeSource.NOW, thumbnailUri = thumbnailUri
    ))
}

suspend fun insert(mediaItem: MediaItem): Long = withContext(Dispatchers.IO) {
    mediaItemDao.insert(MediaItemEntity.fromDomain(mediaItem.withLocalIdentityAndHash(System.currentTimeMillis())))
}
~~~

CapturedMedia 新增 thumbnailUri 并完整传入 MediaItem。UploadActionSheet.processMedia 用 rememberCoroutineScope().launch 调用 suspend 预处理。MediaRepository 的 update、ensureContentHashes 和内部文件删除同样包在 Dispatchers.IO。

- [ ] **Step 5: 将批量导入改成先准备、后一次写入**

~~~kotlin
val prepared = mutableListOf<CapturedMedia>()
limited.forEachIndexed { index, uri ->
    updateProgress(index + 1, limited.size)
    when (val result = MediaImportHelper.prepareFromUri(appContext, uri)) {
        is PrepareResult.Success -> prepared += result.media
        is PrepareResult.Failure -> failed++
    }
}
mediaRepository.insertAll(prepared.map { it.toMediaItem(babyInfo.id) })
~~~

批量 DAO 写入失败时清理本批的原文件和 thumbnailUri；单项准备失败不影响其余项，且不会产生每条一次的 Room 失效。

- [ ] **Step 6: 验证并提交**

Run: $env:JAVA_HOME='C:\AI\Android\JDK'; $env:ANDROID_HOME='C:\AI\Android\SDK'; .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon

Expected: 尺寸、MD5 与既有单元测试通过，所有导入调用点都以 suspend API 编译。

~~~powershell
git add app/src/main/java/com/shiguang/baby/data/repository app/src/main/java/com/shiguang/baby/ui/upload/UploadActionSheet.kt app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt app/src/test/java
git commit -m "在导入阶段生成媒体缩略图"
~~~

### Task 4: 后台快照构建和 Compose 复用优化

**Files:**
- Modify: app/src/main/java/com/shiguang/baby/ui/home/HomeViewModel.kt:104-205,548-668
- Modify: app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt:33-118,276-410
- Modify: app/src/main/java/com/shiguang/baby/ui/home/MediaThumbnailModel.kt:11-30
- Modify: app/src/main/java/com/shiguang/baby/ui/home/MediaCard.kt:45-96
- Modify: app/src/main/java/com/shiguang/baby/ui/home/TimelineCard.kt:68-103
- Modify: app/src/main/java/com/shiguang/baby/ui/home/DayGroupCard.kt:83-103,237-245
- Modify: app/src/main/java/com/shiguang/baby/ui/home/DayDetailScreen.kt:70-76,163-185,276-284

- [ ] **Step 1: 写失败的排序回归测试**

~~~kotlin
@Test
fun build_doesNotResortRowsAlreadyOrderedByDao() {
    val rows = listOf(media(3, "2024-02-01T13:00:00Z"), media(2, "2024-02-01T12:00:00Z"), media(1, "2024-02-01T11:00:00Z"))
    val group = HomeTimelineBuilder(ZoneId.of("UTC")).build(rows, baby()).timelineItems.single() as TimelineItem.DayGroup
    assertEquals(listOf(3L, 2L, 1L), group.mediaItems.map { it.id })
}
~~~

- [ ] **Step 2: 运行测试并确认绿色**

Run: $env:JAVA_HOME='C:\AI\Android\JDK'; $env:ANDROID_HOME='C:\AI\Android\SDK'; .\gradlew.bat testDebugUnitTest --tests com.shiguang.baby.ui.home.HomeTimelineBuilderTest --no-daemon

Expected: 测试通过，并防止重新引入 UI 层的 sortedByDescending。

- [ ] **Step 3: 用 mapLatest 和 Default 替换 ViewModel 主线程全量构建**

~~~kotlin
private data class HomeContentSnapshot(
    val babyInfo: BabyInfo?,
    val allMediaCount: Int,
    val filter: MediaTypeFilter,
    val timeline: HomeTimelineSnapshot?
)

private fun HomeUiState.applyContentSnapshot(snapshot: HomeContentSnapshot): HomeUiState =
    if (snapshot.babyInfo == null) {
        copy(
            babyInfo = null, timelineItems = emptyList(), monthIndex = emptyList(),
            isLoading = false, needsOnboarding = true, hasMedia = false
        )
    } else {
        copy(
            babyInfo = snapshot.babyInfo, timelineItems = requireNotNull(snapshot.timeline).timelineItems,
            monthIndex = requireNotNull(snapshot.timeline).monthIndex, isLoading = false,
            needsOnboarding = false, hasMedia = snapshot.allMediaCount > 0,
            mediaTypeFilter = snapshot.filter
        )
    }

combine(babyRepository.getBabyInfo(), mediaRepository.getHomeMediaItems(), filterFlow) { baby, items, filter ->
    Triple(baby, items, filter)
}.mapLatest { (baby, allItems, filter) ->
    withContext(Dispatchers.Default) {
        HomeContentSnapshot(
            babyInfo = baby,
            allMediaCount = allItems.size,
            filter = filter,
            timeline = baby?.let { timelineBuilder.build(allItems.filter(filter::matches), it) }
        )
    }
}.collect { snapshot -> _uiState.update { it.applyContentSnapshot(snapshot) } }
~~~

删除 rawMediaItems、旧 buildTimeline 和 buildMonthIndex。refresh 只显示刷新状态，不再执行 getAllMediaItemsOnce 或手动重建。requestEdit(id) 改为协程中 mediaRepository.getById(id)，再设置 editingMediaItem。

- [ ] **Step 4: 添加稳定 contentType、图片请求缓存和生命周期订阅**

~~~kotlin
// Add the contentType parameter below to the existing LazyColumn items call;
// keep its current three TimelineItem branches and action callbacks unchanged.
contentType = { item: TimelineItem -> item.timelineContentType() }

private fun TimelineItem.stableTimelineKey(): String = when (this) {
    is TimelineItem.Media -> "media_" + mediaItem.id
    is TimelineItem.DayGroup -> "day_" + dayKey
    is TimelineItem.BirthMarker -> "birth_marker"
}

private fun TimelineItem.timelineContentType(): String = when (this) {
    is TimelineItem.Media -> "timeline_media"
    is TimelineItem.DayGroup -> "timeline_day_group"
    is TimelineItem.BirthMarker -> "timeline_birth_marker"
}

@Composable
fun rememberMediaThumbnailModel(mediaItem: MediaItem): Any {
    val context = LocalContext.current
    return remember(context, mediaItem.uri, mediaItem.thumbnailUri, mediaItem.mediaType) {
        mediaThumbnailModel(context, mediaItem)
    }
}
~~~

mediaThumbnailModel 为照片和已有缩略图创建 size(640, 640)、Precision.INEXACT、稳定 memory/disk cache key 的 ImageRequest；只有无缩略图视频附加 videoFrameMillis(0) 兜底。HomeScreen 和 DayDetailScreen 改用 collectAsStateWithLifecycle，两个 Lazy 容器提供稳定 contentType。

- [ ] **Step 5: 让捏合比例和首见动画停留在 Compose**

~~~kotlin
var pinchScale by remember(uiState.density) { mutableFloatStateOf(uiState.density.toScale()) }
var isPinching by remember { mutableStateOf(false) }
// pointerInput 中仅修改 pinchScale；结束时：
val density = TimelineDensity.fromScale(pinchScale)
pinchScale = density.toScale()
viewModel.commitDensity(density)

fun commitDensity(density: TimelineDensity) {
    if (_uiState.value.density == density) return
    persistDensity(density)
    messageEvent.trySend("已切换到「" + density.label + "」")
}
~~~

移除 HomeUiState.isPinching、连续 densityScale 和 onPinchZoom。HomeScreen 使用 displayDensity 渲染可见卡片。屏幕级 remember 集合记录已动画 key，TimelineCard 与 DayGroupCard 仅首见或新 id 动画，重新进入视口直接以 alpha=1 绘制。

- [ ] **Step 6: 验证并提交**

Run: $env:JAVA_HOME='C:\AI\Android\JDK'; $env:ANDROID_HOME='C:\AI\Android\SDK'; .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon

Expected: 全部单元测试、Kotlin/Compose/Room 编译和 debug APK 生成通过。

~~~powershell
git add app/src/main/java/com/shiguang/baby/ui/home app/src/test/java/com/shiguang/baby/ui/home
git commit -m "优化首页时间轴渲染性能"
~~~

### Task 5: 写入真机验收步骤并进行最终验证

**Files:**
- Create: docs/superpowers/verification/home-timeline-performance.md

- [ ] **Step 1: 记录可重复的 1,000/5,000 条验收流程**

~~~markdown
1. 安装 release 或 profileable debug APK，清除应用数据。
2. 导入 1,000 条混合照片、视频和音频，再准备 5,000 条数据集。
3. 连续快速上下滚动两轮，切换三种筛选，执行一次 50 条批量导入和密度切换。
4. 用 Android Studio System Trace 或 JankStats 记录帧时长；60Hz 的 P95 不超过 16.7ms，卡顿帧比例低于 3%。
5. 确认导入 trace 中没有 main 线程文件复制、MD5 或 MediaMetadataRetriever，并确认升级后媒体 URI、thumbnailUri、同步字段不变。
~~~

- [ ] **Step 2: 执行自动化验证**

Run: $env:JAVA_HOME='C:\AI\Android\JDK'; $env:ANDROID_HOME='C:\AI\Android\SDK'; .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon

Expected: 退出码为 0；记录测试数量和 app/build/outputs/apk/debug/app-debug.apk。没有连接设备时不得虚构 Macrobenchmark 数值。

- [ ] **Step 3: 验证中文文档 UTF-8、扫描乱码并提交**

~~~powershell
python -c "from pathlib import Path; p=Path('docs/superpowers/verification/home-timeline-performance.md'); text=p.read_text(encoding='utf-8'); markers=[chr(c) for c in [0x93bc,0x95b9,0x95c1,0x59ab,0x95bf,0x9227,0xfffd]]; assert not any(x in text for x in markers) and (chr(92)+'u') not in text; print('UTF-8 OK')"
git add docs/superpowers/verification/home-timeline-performance.md docs/superpowers/plans/2026-07-20-home-timeline-performance.md
git commit -m "补充首页性能验收说明"
~~~

## 自检

- 覆盖性：Task 1 和 Task 4 处理后台线性快照；Task 2 处理首页投影、索引和迁移；Task 3 处理持久缩略图、IO 哈希和单次批量提交；Task 4 处理 Compose 复用、捏合和动画；Task 5 处理 1,000/5,000 条验收。
- 占位符：每项都有确切文件、测试或验证命令、生产改动和提交命令。
- 类型一致性：首页投影始终映射为展示用 MediaItem；编辑操作重新读取完整实体；CapturedMedia.thumbnailUri 贯穿导入、仓库和图片模型。
