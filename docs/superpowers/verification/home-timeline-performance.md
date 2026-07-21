# 首页时间轴性能验收记录

## 验收目标

首页在 1,000 条以上、混合照片/视频/音频媒体数据下保持可滚动、可筛选、可导入和可切换密度；时间轴构建、文件复制、MD5 计算、视频元数据读取与缩略图生成不应阻塞主线程。

本次实现的性能边界：

- Room 首页查询使用轻量投影，并按 `taken_at DESC, id DESC` 返回。
- 时间轴快照在 `Dispatchers.Default` 后台构建，筛选变化使用 `mapLatest` 取消过期构建。
- 同日媒体在快照阶段分组，月份索引随快照生成，Compose 不再为每个可见项重复扫描全部媒体。
- 批量导入先在 `Dispatchers.IO` 完成内部复制、哈希和缩略图准备，再一次性 `insertAll()`。
- 首页和详情页使用固定 640px 解码尺寸、稳定 Coil cache key 和持久缩略图；视频没有持久缩略图时才回退到首帧提取。
- Compose 列表提供稳定 `key` / `contentType`；捏合缩放状态停留在 Compose，手势结束后才提交密度设置，避免每个手势事件重建 ViewModel 状态。

## 自动化验收

在 worktree 根目录执行：

```powershell
$env:JAVA_HOME='C:\AI\Android\JDK'
$env:ANDROID_HOME='C:\AI\Android\SDK'
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```

必须通过的回归测试包括：

- `HomeTimelineBuilderTest`：5,000 条媒体的排序、同日分组、出生标记和月份索引。
- `HomeMediaItemRowTest`：首页投影到领域模型的字段完整性。
- `MediaImportPerformanceTest`：缩略图尺寸上限和内容哈希稳定性。
- Room KSP、Debug 编译和 APK 打包。

自动化测试不虚构真机帧率数据；它只验证快照构建和导入准备逻辑的确定性与正确性。

## 1,000 / 5,000 条数据手工流程

建议在 Debug 构建安装到测试设备后准备两组数据：

1. 1,000 条：照片、短视频、音频各占约三分之一，拍摄日期覆盖出生前后多个年份，并包含同一天几十条媒体。
2. 5,000 条：沿用相同比例，增加重复日期、极端长宽比、较大的原始照片和视频。

逐项执行并记录是否出现 ANR、明显白屏、列表跳动、缩略图持续闪烁或内存快速上涨：

- 冷启动首页，等待首屏时间轴完成。
- 连续向上滚动到较新数据，再连续向下滚动回到较旧数据；重复至少 3 轮。
- 在滚动过程中切换“全部 / 照片 / 视频 / 音频”筛选，每种筛选至少切换 3 次。
- 打开月份索引并跳转到首月、中间月份和末月。
- 在列表中进行双指捏合，覆盖紧凑、标准、舒展三种密度；手指抬起后确认只发生一次密度提交。
- 批量导入 50~200 个混合媒体，确认进度可见、首页可继续操作，导入结束后媒体数量和缩略图均正确。
- 打开日期详情页并滚动，确认详情页只在生命周期活跃时收集状态，离开页面后不继续刷新 UI。
- 删除或编辑一条媒体后返回首页，确认排序、分组、缩略图和时间字段仍一致。

## Android Studio 性能检查

### System Trace / CPU Profiler

使用 Android Studio Profiler 或 System Trace，覆盖以下场景：冷启动、连续滚动、筛选、捏合密度切换和批量导入。

检查点：

- 主线程不出现 `ContentResolver.openInputStream`、文件复制、`MessageDigest`/MD5、`MediaMetadataRetriever`、Bitmap 解码或视频首帧提取的长任务。
- 时间轴快照构建位于 `Dispatchers.Default` 工作线程；复制、哈希和缩略图位于 `Dispatchers.IO`。
- 筛选快速连续变化时，旧的时间轴构建应被取消，不应出现多个过期快照依次覆盖最新筛选结果。
- 滚动帧中不应反复创建相同的 Coil `ImageRequest`；相同 URI 和缩略图 URI 应命中稳定的内存/磁盘缓存。
- 观察 GC、分配量和线程数趋势；重点看是否存在随可见列表项线性增长的临时大对象。

### JankStats / 帧时间

接入或临时启用 AndroidX JankStats 后，在 1,000 条数据上连续滚动至少 30 秒，再在 5,000 条数据上重复。记录总帧数、jank 帧数、最长帧和发生场景，按设备型号、系统版本和 Debug/Release 构建分别记录。

本项目不在代码或文档中承诺未经实测的固定 FPS；验收以设备实测结果和“无 ANR、无持续性卡顿、长帧可定位”为准。

## Room 迁移与数据完整性检查

在已有 v4 数据库上安装新 APK，触发 v4 → v5 迁移后检查：

- 原有媒体记录数量、`id`、`uri`、`thumbnailUri`、`takenAt`、`timeSource` 和同步字段保持不变。
- `uri` 仍为应用内部 FileProvider URI，不被改写为外部 `content://media/...` URI。
- 新增的 `taken_at` 和 `(media_type, taken_at)` 索引存在，首页查询仍按确定性排序返回。
- 新导入媒体的原始文件、持久缩略图和数据库 URI 均位于应用内部存储映射范围内。
- 批量导入中途取消或失败时，不出现指向不存在文件的半成品记录；失败项可重试。

## 验收结论模板

```text
设备：
系统版本：
构建类型：Debug / Release
数据量：1,000 / 5,000

冷启动：通过 / 不通过
连续滚动：通过 / 不通过
筛选：通过 / 不通过
批量导入：通过 / 不通过
密度切换：通过 / 不通过
迁移完整性：通过 / 不通过
ANR：无 / 有（附 trace）
JankStats / System Trace：附报告，不填写未经实测的 FPS
```
