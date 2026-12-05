# 拾光 — 宝宝成长相册 App

## 项目概述

原生 Android App（Kotlin + Jetpack Compose），记录宝宝成长的多媒体时间轴。  
以出生日期为原点，按相对时间（"宝宝 X 岁 X 个月"）双向排列照片/视频/音频。

在 MVP 时间轴之外，当前版本已实现：媒体编辑与全屏预览播放（含实况照片 / HEIC）、按天分组与密度控制、桌面成长小组件（多尺寸 / 纯图）、成长长图分享，以及两条同步通道——百度网盘（云端备份）与局域网面对面直传。

## 构建与运行

```bash
# 构建 debug APK
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
cd /c/AI/giuhub/拾光
./gradlew.bat assembleDebug

# 安装到模拟器/设备
adb install -r app/build/outputs/apk/debug/app-debug.apk

# 启动
adb shell am start -n com.shiguang.baby/.MainActivity

# 清除数据
adb shell pm clear com.shiguang.baby

# 测试（必须在 ASCII 路径下运行，见下方"已知问题"的 subst 方案；直接在本目录跑会因中文路径崩）
./gradlew.bat testDebugUnitTest
```

**版本号自动管理**：版本由根目录 `version.properties` 驱动（`VERSION_MAJOR/MINOR/PATCH/VERSION_CODE`），每次 `assemble` / `bundle` / `package` / `install` 打包任务成功后自动 PATCH 与 VERSION_CODE +1（`*Classes` / `*Resources` / `*UnitTest` 任务已排除，编译与单测不会误增）。该文件记录的是「下一次打包将产出的版本」，需纳入版本控制；重置版本号请手动编辑该文件。

**正式签名与发布**：
- 签名密钥：`keystore/shiguang-release.p12`（RSA 4096，有效期至 2054-04-10）
- 密码与别名：根目录 `keystore.properties`（`storeFile` / `storePassword` / `keyAlias` / `keyPassword`）
- 两者均已被 `.gitignore` 排除，**严禁提交**；请离线备份密钥与密码，丢失后将无法覆盖升级已发布版本
- 证书 SHA-256：`6A:F2:94:D2:6E:D1:11:F1:EF:47:62:AC:1B:81:54:7D:F7:EE:A6:DD:6E:2C:E1:14:D8:5C:7D:31:93:AE:B4:45`
- `app/build.gradle.kts` 检测到上述文件时会自动为 release 变体签名；缺失时回退为未签名 APK
- 发布流程：`assembleRelease` → apksigner 校验 → 复制 APK 到 `release/` → 打 `vX.Y.Z` 标签 → 创建 GitHub Release

## 架构

```
ShiGuangApp (Application) ── 持有 Repository / SyncCoordinator 实例
  ├── data/                          # 数据层
  │   ├── database/                  # Room (SQLite, v7) — Entity / DAO / AppDatabase
  │   │   ├── entity/                # BabyInfoEntity, MediaItemEntity, HomeMediaItemRow(投影)
  │   │   └── dao/                   # BabyInfoDao, MediaItemDao (Flow)
  │   ├── repository/                # BabyRepository, MediaRepository, MediaFileHelper,
  │   │                              #   MediaImportHelper/Deduplicator, MediaThumbnailHelper,
  │   │                              #   MotionPhotoParser, HeicMotionPhotoParser / HeicBoxReader
  │   ├── baidu/                     # 百度网盘同步：OAuth 授权、分块上传、Token 加密存储、DNS 重试
  │   ├── p2p/                       # 面对面局域网同步：NSD 发现、TCP socket、协议 v2、信任设备白名单、同步引擎
  │   ├── sync/                      # 通用同步协调：SyncCoordinator / Merger、删除日志、快照、编解码
  │   ├── playback/                  # MotionPhotoDataSource（实况照片内嵌视频读取）
  │   └── share/                     # TimelinePosterRenderer（成长长图海报）
  ├── domain/                        # 领域层（纯 Kotlin，无 Android 依赖）
  │   ├── model/                     # BabyInfo, MediaItem, MediaType, TimeSource, TimelineItem, TimelineDensity
  │   ├── usecase/                   # CalculateRelativeTimeUseCase（含百天/满月/半岁/周岁里程碑）
  │   ├── p2p/                       # P2pMergePlanner, AvatarMeta
  │   └── sync/                      # SyncMerger, DeleteLogPlanner, SyncModels, SyncHomePresentation
  ├── ui/                            # 表现层（Jetpack Compose）
  │   ├── theme/                     # Color / Type / Theme（已启用跟随系统的深色模式）
  │   ├── components/                # TopBar, MediaIcons, ActionIcons, SyncStatusAction
  │   ├── home/                      # 时间轴：HomeScreen/ViewModel、DayGroupCard、BirthMarker、
  │   │                              #   TimelineControls(密度/月份索引/筛选/多选)、EditMediaSheet、DayMediaDialog
  │   ├── preview/                   # MediaPreviewScreen（全屏沉浸播放，Media3）+ MediaPlaybackPolicy
  │   ├── settings/                  # SettingsScreen/ViewModel（兼首启引导）、AvatarPickerScreen、
  │   │                              #   AvatarCropScreen/Processor/Geometry、AvatarPresets
  │   ├── sync/                      # BaiduSyncScreen/ViewModel
  │   ├── p2p/                       # FaceToFaceSyncScreen/ViewModel（信任设备列表 / 免配对码）
  │   ├── share/                     # ShareTimelineScreen
  │   ├── upload/                    # 上传 ActionSheet
  │   └── navigation/                # AppNavigation (NavHost)
  ├── widget/                        # 桌面成长小组件（4×2 / 4×1 / 2×2 / 2×2 纯图 / 4×2 第 N 天）
  └── util/                          # ShareHelper（统一分享 Intent）
```

## 关键规则

### 数据持久化
- **Room** 本地数据库 `shiguang.db`，当前 **版本 7**；改表结构必须递增版本并补 `Migration`（已注册 `MIGRATION_1_2 … 6_7`），不要改历史迁移
- `BabyInfo` 表始终只有 1 行（`id=1`），`save()` 时必须先获取已有 id，否则会插入重复行
- `MediaItem` 保存的是 **FileProvider URI**（`content://com.shiguang.baby.fileprovider/...`），不是 `content://media/...` 外部 URI
- 外部 URI 在 App 重启后权限会丢失，必须通过 `MediaFileHelper.copyToInternalStorage()` 复制到 `context.filesDir` 下的子目录
- 同步相关字段（domain 与 entity 一一对应，entity 里枚举以 String 落库）：
  - `uuid` — 全局唯一 ID，跨设备同步的对齐主键（DB 唯一索引）
  - `contentHash` — 文件内容 MD5，用于导入去重 + 同步内容冲突检测；老数据可能为 null，启动时由 `ShiGuangApp.ensureContentHashes()` 幂等回填
  - `syncDirty` — 标记未上传的本地改动，上传失败保持 dirty 以便下次重试
  - `timeSource` — `EXIF / FILE / NOW / MANUAL`，拍摄时间的来源
  - `motionVideoOffset / motionVideoLength` — 实况照片(Motion Photo)内嵌 MP4 的字节区间（JPEG 走 XMP/尾部 `ftyp` 扫描；HEIC 走 ISOBMFF `iloc` 解析）；属派生数据，预览页补解析经 `updateMotionOffset()` 回写时不触碰 `updated_at`/`sync_dirty`（不引发同步），但会随同步快照传播

### 文件存储
- 媒体文件保存在 `context.filesDir/Pictures/`、`filesDir/Movies/`、`filesDir/Music/`
- 自定义头像经 `AvatarCropProcessor` 裁成 512×512 JPEG，写入 `filesDir/Pictures/` 并以 FileProvider URI 保存
- FileProvider 配置在 `res/xml/file_paths.xml`：`files-path` 映射 Pictures/Movies/Music，另有 `cache-path share/` 仅用于长图等导出分享
- **不要用 `getExternalFilesDir()`** — FileProvider 的 `files-path` 映射的是 `context.filesDir`，两者路径不同

### 时间轴核心逻辑
- 以出生日期为原点，`deltaDays = takenDate - birthDate`（按本地日历日差，忽略时分秒）
- 正数 → 出生后（上方），负数 → 出生前（下方），0 → 出生当天
- 数据源排序：DB 按 `taken_at DESC, id DESC` 取回（最新在上）
- `HomeTimelineBuilder` 线性扫描按 **本地日历日分桶**：当日 1 条 → `TimelineItem.Media`；多条 → `TimelineItem.DayGroup`（九宫格卡片，>8 折叠为"更多 +N"）
- 相对描述：`CalculateRelativeTimeUseCase.generateRelativeDescription()`，用 `Period.between` **日历精确**计算（非近似 30/365），并对里程碑特判：出生日 🎂 / 百天 🎉 / 满月 🌕 / 半岁 ✨ / 周岁
- 视图控制：`TimelineDensity`（紧凑/标准/大图，控制照片高度与备注行数）、`MediaTypeFilterBar` 按类型筛选、`MonthIndexSheet` 按月份快速跳转（构建月/年索引）

### 同步机制
- 两条通道共用 `SyncMerger` + `LocalSnapshotBuilder`，合并策略 = **LWW（按 `updatedAt`）+ `contentHash` 冲突裁决**；有未决冲突时不写远端索引。出生日期冲突按**日历日**比较（`SyncMerger.sameDay`，同一天毫秒不同不算冲突，配合设置页保存出生日期时归零到当天 00:00）
- **百度网盘**（`SyncCoordinator` + `data/baidu/`）：授权码 OAuth（CustomTabs + `shiguang://baidu/oauth` 回调），token 存 `EncryptedSharedPreferences`；媒体分块(4MB)上传到 `/apps/拾光/latest/`。**不传播删除墓碑**（避免多设备下已删条目被另一台重新上传而"复活"）
- **面对面局域网**（`data/p2p/`）：NSD/mDNS 发现（`_shiguang._tcp.`）+ 局域网 TCP socket，协议 v2；单驱动模型，交换快照后镜像算计划，逐条拉取/推送，**完整传播删除**；同步媒体、宝宝信息与头像。首次配对可勾选「信任此设备」，双方写入 `filesDir/sync/trusted_devices.json`，之后同一对设备免配对码，但仍保留每次「接受同步」人工确认；协议 v1 与 v2 不互通
- 删除日志 `DeleteLogStore`：`uuid→deletedAt` 墓碑，原子写入，30 天 TTL

### UI / 设计
- 设计风格：现代精致底层 + 贴纸手绘可爱媒体图标（圆润比例、粗软描边、轻微手绘不规则感、粉彩高光与少量腮红/星星细节）
- 品牌色：`#FF7C8C` 温暖粉，背景 `#F8F9FA`
- 媒体图标：照片/相册使用绿色，视频使用靛蓝色，音频使用橙色；统一保留粉色点缀、透明背景和贴纸轮廓，不使用 Emoji 替代图标
- 媒体图标资源：`app/src/main/res/drawable/ic_media_photo.png`、`ic_media_gallery.png`、`ic_media_video.png`、`ic_media_audio.png`
- 所有 UI 使用 **Jetpack Compose** + Material3
- 图片加载使用 **Coil** (`AsyncImage`)；视频首帧缩略图用 `coil-video`
- **深色模式已启用**：`ShiGuangTheme(darkTheme = isSystemInDarkTheme())`，`Color.kt` 里有完整 `Dark*` 令牌，改配色需同步深浅两套
- 启动图标：`res/drawable/ic_launcher_shiguang`；宝宝头像预设：`avatar_preset_01..10`（`AvatarPresets`）
- 自定义头像：相册选图后进入 `AvatarCropScreen` 正方形裁剪，支持拖动定位、双指缩放与 1–5 倍滑杆；显示仍统一圆形裁切
- 桌面小组件：`widget/` 下 4×2、4×1、2×2 三尺寸成长卡（昵称 / 相对年龄 / 圆形头像 / 最近媒体缩略图），以及 2×2「拾光瞬间」纯图卡（无头像文字，仅最近照片或视频首帧；最新一条为音频时向前找最近视觉媒体）、4×2「第 N 天」照片封面卡（出生日算第 1 天，叠加头像 / 年龄 / 日期与超大天数，出生前显示「距离见面还有 N 天」）、2×2「萌趣拍立得」相纸卡（`ViewFlipper` 轮播最近 3 张照片/视频首帧，淡入淡出间隔 5s；底部相纸签区压印头像、昵称与相对年龄）；数据变化经 `GrowthWidgetRefresher` 进程内直调刷新
- RemoteViews 布局只能使用受支持的控件（`FrameLayout` / `LinearLayout` / `ImageView` / `TextView` 等），**禁止使用 `<View>` / `Space`**，否则桌面加载会报 `Class not allowed to be inflated`；遮罩与边框用 `ImageView`，占位与间隔用 `TextView`

### 已知问题
- **单元测试必须在无中文路径下运行**：项目路径含中文（拾光）会使 Gradle 测试 worker
  类加载失败（ClassNotFoundException，首个测试类即崩），与 Kotlin/AGP 版本无关。
  注意：目录联接 `C:\AI\shiguang-ascii` 已失效（Java 会把 junction 规范回中文真实路径）。
  有效做法是用 subst 虚拟盘符（规范路径保持 ASCII）：
  `powershell -NoProfile -Command "subst S: 'C:\AI\giuhub\拾光'"`，然后
  `cd /s && ./gradlew.bat --no-daemon testDebugUnitTest`。
  subst 映射重启后失效，需重建。assembleDebug 不受影响，可从原目录执行。
- **Windows 路径含中文**：gradle.properties 已设 android.overridePathCheck=true
  （仅解决 AGP 构建期路径检查，不解决上述测试 worker 问题）。

## 文档

- `docs/prd/PRD.md` — 产品需求文档（用户故事、验收标准）
- `docs/design/DESIGN_SYSTEM.md` — 设计系统（配色、组件、布局、动效）
- `AGENTS.md` — 本文件

## 依赖

| 组件 | 用途 |
|------|------|
| Room + KSP | 本地数据库（schema v7） |
| Navigation Compose | 页面路由（首页 ↔ 设置/预览/同步/分享等） |
| Coil (`coil-compose` / `coil-video`) | 图片加载 / 视频首帧缩略图 |
| Media3 ExoPlayer | 音视频播放 |
| Material3 + material-icons-extended | UI 组件库与图标 |
| Lifecycle runtime-compose / viewmodel-compose | Compose 状态收集与 ViewModel |
| OkHttp | 百度网盘 HTTP 客户端 |
| androidx.security-crypto | 百度 token 加密存储（EncryptedSharedPreferences） |
| androidx.browser | CustomTabs 打开百度 OAuth 授权页 |
| androidx.exifinterface | 读取 EXIF 拍摄时间 / Motion Photo XMP |
