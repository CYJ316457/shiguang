# 拾光 4×2 成长卡桌面小组件设计

## 文档信息

| 项目 | 内容 |
|---|---|
| 日期 | 2026-08-02 |
| 状态 | 已确认，待实现 |
| 适用设备 | Android 8.0+，重点验证一加 Ace 3 |
| 实现方式 | Android `RemoteViews` App Widget |
| 首版尺寸 | 固定 4×2 |

## 1. 背景与目标

「拾光」需要在一加 Ace 3 桌面提供一个稳定、低打扰的宝宝成长摘要。首版小组件只展示用户最常查看的信息，不尝试把首页时间轴完整搬到桌面。

目标：

1. 在系统小组件列表中注册「拾光」并可拖入桌面。
2. 以固定 4×2 尺寸展示宝宝头像、姓名、当前年龄和最近一条媒体。
3. 宝宝资料或媒体数据变化后主动刷新。
4. 在没有资料、没有媒体或媒体文件不可读时保持可用的降级状态。
5. 点击小组件进入现有应用首页；未完成资料时复用现有引导流程。

## 2. 范围与非目标

### 2.1 本次范围

- 一个固定 4×2 桌面小组件。
- 正常、暂无媒体、未完成资料三种展示状态。
- 最近媒体的照片缩略图展示。
- 视频、音频和无缩略图媒体显示现有贴纸类型图标。
- 头像预设资源展示和默认头像回退。
- 小组件生命周期刷新、数据写入后的主动刷新和系统周期刷新兜底。
- 点击整个小组件打开 `MainActivity`。

### 2.2 暂不实现

- 多尺寸或可调整大小布局。
- 可滚动时间轴或集合型小组件。
- 视频播放、音频播放和播放控制。
- Widget 配置页面。
- 点击具体媒体后直达预览页面。
- 锁屏小组件和云端媒体读取。

## 3. 已确认的视觉与交互

### 3.1 正常状态

- 左侧：圆角宝宝头像。
- 中间：宝宝姓名、当前年龄、当天日期。
- 右侧：最近照片缩略图；无法展示图片时使用照片、视频或音频贴纸图标。
- 点击整个卡片进入首页。

### 3.2 暂无媒体状态

- 保留头像、姓名和当前年龄。
- 右侧显示“记录第一个瞬间”的轻量引导。
- 点击整个卡片进入首页。

### 3.3 未完成资料状态

- 隐藏媒体展示区域。
- 显示“请先在拾光中填写宝宝资料”。
- 点击打开 `MainActivity`。
- 当前 `AppNavigation` 会根据 `needsOnboarding` 自动进入 `ONBOARDING`，因此首版不新增深链路路由。

### 3.4 布局稳定性

- `resizeMode="none"`，固定 4×2，避免桌面缩放造成文字和媒体区域挤压。
- 姓名设置单行省略。
- 年龄文本预留最长常见文案的空间，不通过动态缩放字体解决溢出。
- 所有图像区域使用固定尺寸和裁切规则，不因图片加载结果改变布局。

## 4. 技术方案

首版使用 `RemoteViews`，不引入 Jetpack Glance。

原因：

- 当前需求是一个固定卡片，`RemoteViews` 的能力足够。
- 项目 `minSdk = 26`，不需要额外引入 Compose Widget 依赖。
- 现有媒体文件是 FileProvider URI，使用传统 `Bitmap` 写入路径更直接。
- 可以保持小组件 XML 布局和 Android 桌面宿主之间的行为可控。

## 5. 组件边界

### 5.1 `GrowthWidgetProvider`

文件：`app/src/main/java/com/shiguang/baby/widget/GrowthWidgetProvider.kt`

职责：

- 处理 `onUpdate()`、`onEnabled()`、`onDeleted()` 和 `onAppWidgetOptionsChanged()`。
- 接收应用内部的显式刷新广播。
- 获取当前已添加的小组件 ID。
- 启动后台读取和渲染任务，并使用 `goAsync()` 延长广播处理时间。

不负责：

- 直接拼接 Room 查询。
- 图片文件解析。
- 业务层时间计算。

### 5.2 `WidgetSnapshot`

文件：`app/src/main/java/com/shiguang/baby/widget/WidgetSnapshot.kt`

表示一次渲染所需的最小数据：

```text
WidgetState: CONFIGURED / NO_MEDIA / UNCONFIGURED
babyName: String
relativeAge: String
avatar: AvatarSource
latestMedia: LatestMediaSource?
todayLabel: String
```

`LatestMediaSource` 包含媒体类型、原始 URI、缩略图 URI 和拍摄时间，不在快照模型中保存大 Bitmap。

### 5.3 `WidgetSnapshotBuilder`

文件：`app/src/main/java/com/shiguang/baby/widget/WidgetSnapshotBuilder.kt`

职责：

- 通过 Repository 的一次性读取接口获取宝宝资料和最近媒体。
- 使用 `CalculateRelativeTimeUseCase` 计算当前年龄。
- 通过 `timelineAgeLines()` 去掉特殊节点文案中的 Emoji 前缀，保持小组件文字简洁。
- 生成三种状态之一。

建议增加 DAO 查询：

```sql
SELECT * FROM media_items
ORDER BY taken_at DESC, id DESC
LIMIT 1
```

这样不需要为小组件读取完整媒体时间轴。

### 5.4 `WidgetRemoteViewsRenderer`

文件：`app/src/main/java/com/shiguang/baby/widget/WidgetRemoteViewsRenderer.kt`

职责：

- 将 `WidgetSnapshot` 写入 `RemoteViews`。
- 根据 `AvatarSource` 设置头像资源。
- 读取缩略图或照片文件并降采样为小尺寸 Bitmap。
- 设置媒体图标、状态文案和点击 `PendingIntent`。
- 对读取失败统一使用占位图标或状态布局。

## 6. 数据与图片读取规则

### 6.1 宝宝资料

- 通过 `BabyRepository.getBabyInfoOnce()` 读取。
- `BabyInfo.avatarUri` 当前主要是 `android.resource://` 形式的头像预设 URI。
- 解析资源 URI 后优先调用 `setImageViewResource()`。
- URI 为空、资源不存在或解析失败时回退到 `avatar_preset_01`。

### 6.2 当前年龄

使用当前时间和 `BabyInfo.birthDate` 调用：

```text
CalculateRelativeTimeUseCase.generateRelativeDescription(now, birthDate)
CalculateRelativeTimeUseCase.timelineAgeLines(description)
```

这样 Widget 与首页继续遵守同一套出生日期计算规则。

### 6.3 最近媒体

展示优先级：

1. `thumbnailUri` 可读：读取缩略图。
2. 媒体为照片且原始 `uri` 可读：读取原图并降采样。
3. 视频、音频或文件读取失败：显示对应 `ic_media_video`、`ic_media_audio` 或 `ic_media_photo`。

现有媒体 URI 保持存储格式不变。Widget 不把 FileProvider URI 直接交给桌面进程读取，而是在应用进程内通过 `MediaFileHelper.resolveFile()` 或 `ContentResolver` 解析后写入 Bitmap。

## 7. 刷新机制

### 7.1 系统生命周期刷新

`GrowthWidgetProvider` 在以下入口调用统一刷新方法：

- `onUpdate()`：首次添加和系统请求更新。
- `onEnabled()`：第一个实例添加后立即刷新。
- `onAppWidgetOptionsChanged()`：为未来尺寸适配保留刷新入口。
- 自定义显式刷新 Action：应用数据成功写入后触发。

所有 Room 读取和 Bitmap 处理运行在 `Dispatchers.IO`。广播处理使用 `goAsync()`，在任务结束后调用 `PendingResult.finish()`。

### 7.2 应用数据变更刷新

新增：`app/src/main/java/com/shiguang/baby/widget/WidgetRefreshScheduler.kt`

刷新调用点：

- `BabyRepository.saveBabyInfo()` 成功后。
- `MediaRepository.insert()` 成功后。
- `MediaRepository.update()` 成功后。
- `MediaRepository.deleteById()` 和 `deleteByIds()` 成功后。
- `MediaRepository.upsertFromSync()` 成功后。

批量删除只触发一次刷新。同步写入使用相同机制，因此本地编辑和百度同步不会产生两套 Widget 更新逻辑。

刷新方式使用显式广播交给 `GrowthWidgetProvider`，Provider 再获取当前实例 ID 并统一更新。不保存小组件业务状态，也不依赖 Compose 的 Flow 收集。

### 7.3 周期刷新兜底

`widget_growth_info.xml` 设置系统周期刷新，用于跨天更新当前年龄和日期。它只是兜底机制，不能替代资料和媒体写入后的主动刷新。

不使用精确闹钟、常驻服务或额外后台进程。

## 8. Android 资源与清单

新增：

```text
app/src/main/res/layout/widget_growth.xml
app/src/main/res/xml/widget_growth_info.xml
```

小组件信息初始配置：

```xml
<appwidget-provider
    android:minWidth="250dp"
    android:minHeight="110dp"
    android:targetCellWidth="4"
    android:targetCellHeight="2"
    android:resizeMode="none"
    android:updatePeriodMillis="1800000"
    android:initialLayout="@layout/widget_growth"
    android:widgetCategory="home_screen" />
```

`AndroidManifest.xml` 注册一个公开的 App Widget Receiver，声明 `APPWIDGET_UPDATE` Action 和 `android.appwidget.provider` 元数据。小组件点击使用不可变的显式 `PendingIntent` 打开 `MainActivity`。

## 9. 失败与降级策略

| 场景 | Widget 展示 |
|---|---|
| 没有宝宝资料 | 未完成资料状态 |
| 有资料但没有媒体 | 暂无媒体状态 |
| 缩略图文件不存在 | 媒体类型贴纸图标 |
| FileProvider URI 无法解析 | 媒体类型贴纸图标 |
| Bitmap 解码失败 | 媒体类型贴纸图标 |
| 头像资源 URI 无效 | 默认头像预设 |
| Room 读取异常 | 稳定文本占位，记录日志，不抛出到桌面 |
| 文本过长 | 单行省略或使用预留的固定区域 |

小组件渲染失败不能影响桌面宿主，也不能让应用进程因单个坏文件崩溃。

## 10. 测试设计

### 10.1 纯 Kotlin / 单元测试

新增 `WidgetSnapshotBuilderTest`，覆盖：

- 空宝宝资料返回 `UNCONFIGURED`。
- 有宝宝资料但无媒体返回 `NO_MEDIA`。
- 最近媒体按 `taken_at DESC, id DESC` 选择。
- 照片、视频、音频的媒体类型映射。
- 出生日、满月、周岁和普通日期的年龄文案。
- 头像 URI 为空或无效时使用回退标记。

渲染器中与 Android API 无关的文案和状态映射应尽量提取为纯 Kotlin 函数并单独测试。

### 10.2 构建验证

```text
./gradlew.bat assembleDebug
./gradlew.bat compileDebugUnitTestKotlin
```

项目已知 Kotlin 2.0.21 + AGP 8.7.3 的测试运行类路径问题仍需单独记录。若测试执行阶段受该问题阻塞，至少保证测试源码编译通过，并在报告中明确说明。

### 10.3 一加 Ace 3 手动验收

1. 安装 debug APK，确认桌面小组件列表出现「拾光」。
2. 添加 4×2 Widget，确认三列布局、文字和图片区域不裁切。
3. 未填写资料时点击，确认进入现有引导页。
4. 填写宝宝资料后，确认 Widget 变为正常状态。
5. 添加照片，确认最近照片和日期更新。
6. 添加视频和音频，确认分别显示对应贴纸图标。
7. 删除最近媒体，确认 Widget 回退到下一条或暂无媒体状态。
8. 修改宝宝姓名和出生日期，确认 Widget 更新。
9. 强制停止应用、重启设备、移除并重新添加 Widget，确认仍能恢复渲染。
10. 模拟缩略图缺失和坏 URI，确认只显示占位图标而不崩溃。

## 11. 实现顺序

1. 增加最近媒体 DAO 查询和 Widget 快照模型。
2. 编写快照构建测试并实现状态映射。
3. 增加 Widget XML 布局、Provider 和 Manifest 注册。
4. 实现 RemoteViews 渲染和头像/媒体 Bitmap 解析。
5. 增加显式刷新调度，并接入 Repository 写入成功路径。
6. 增加点击 PendingIntent，验证现有首页和引导导航。
7. 执行单元测试、APK 构建和一加 Ace 3 手动验收。

## 12. 风险与取舍

- 固定 4×2 能保证当前视觉稳定，但暂时不能覆盖桌面其他尺寸需求。
- Widget 中使用 Bitmap 能绕开 FileProvider 权限问题，但必须严格降采样，避免跨进程传输过大。
- 主动刷新依赖所有数据写入入口都接入调度器；同步写入路径必须与普通编辑路径共用 Repository。
- ColorOS 可能延迟系统周期刷新，因此当前年龄的准确更新依赖主动刷新和系统后续兜底刷新，不承诺精确到午夜瞬时更新。

## 13. 文件范围汇总

### 新增

```text
app/src/main/java/com/shiguang/baby/widget/GrowthWidgetProvider.kt
app/src/main/java/com/shiguang/baby/widget/WidgetRefreshScheduler.kt
app/src/main/java/com/shiguang/baby/widget/WidgetSnapshot.kt
app/src/main/java/com/shiguang/baby/widget/WidgetSnapshotBuilder.kt
app/src/main/java/com/shiguang/baby/widget/WidgetRemoteViewsRenderer.kt
app/src/main/res/layout/widget_growth.xml
app/src/main/res/xml/widget_growth_info.xml
app/src/test/java/com/shiguang/baby/widget/WidgetSnapshotBuilderTest.kt
```

### 修改

```text
app/src/main/AndroidManifest.xml
app/src/main/java/com/shiguang/baby/ShiGuangApp.kt
app/src/main/java/com/shiguang/baby/data/database/dao/MediaItemDao.kt
app/src/main/java/com/shiguang/baby/data/repository/BabyRepository.kt
app/src/main/java/com/shiguang/baby/data/repository/MediaRepository.kt
app/src/main/res/values/strings.xml
```

首版不修改首页 Compose 视觉和时间轴展示逻辑。
