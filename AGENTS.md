# 拾光 — 宝宝成长相册 App

## 项目概述

原生 Android App（Kotlin + Jetpack Compose），记录宝宝成长的多媒体时间轴。  
以出生日期为原点，按相对时间（"宝宝 X 岁 X 个月"）双向排列照片/视频/音频。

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

# 测试（注意：Kotlin 2.0.21 + AGP 8.7.3 有测试类路径问题，需要修复才能运行）
./gradlew.bat testDebugUnitTest
```

## 架构

```
ShiGuangApp (Application) ── 持有 Repository 实例
  ├── data/                    # 数据层
  │   ├── database/            # Room (SQLite) — Entity, DAO, Database
  │   │   ├── entity/          # BabyInfoEntity, MediaItemEntity
  │   │   └── dao/             # BabyInfoDao, MediaItemDao (Flow)
  │   └── repository/          # BabyRepository, MediaRepository, MediaFileHelper
  ├── domain/                  # 领域层（纯 Kotlin，无 Android 依赖）
  │   ├── model/               # BabyInfo, MediaItem, MediaType, TimelineItem
  │   └── usecase/             # CalculateRelativeTimeUseCase
  └── ui/                      # 表现层（Jetpack Compose）
      ├── theme/               # 配色 (Color.kt) / 字体 (Type.kt) / 主题 (Theme.kt)
      ├── components/          # 可复用组件 (TopBar)
      ├── home/                # 首页时间轴 (Screen + ViewModel + 卡片)
      ├── settings/            # 设置页 (Screen + ViewModel)
      ├── upload/              # 上传 ActionSheet
      └── navigation/          # AppNavigation (NavHost)
```

## 关键规则

### 数据持久化
- **Room** 本地数据库，`shiguang.db`，无云端备份
- `BabyInfo` 表始终只有 1 行（`id=1`），`save()` 时必须先获取已有 id，否则会插入重复行
- `MediaItem` 保存的是 **FileProvider URI**（`content://com.shiguang.baby.fileprovider/...`），不是 `content://media/...` 外部 URI
- 外部 URI 在 App 重启后权限会丢失，必须通过 `MediaFileHelper.copyToInternalStorage()` 复制到 `context.filesDir` 下的子目录

### 文件存储
- 媒体文件保存在 `context.filesDir/Pictures/`、`filesDir/Movies/`、`filesDir/Music/`
- FileProvider 配置在 `res/xml/file_paths.xml`，使用 `files-path` 映射
- **不要用 `getExternalFilesDir()`** — FileProvider 的 `files-path` 映射的是 `context.filesDir`，两者路径不同

### 时间轴核心逻辑
- 以出生日期为原点，`deltaDays = takenDate - birthDate`
- 正数 → 出生后（上方），负数 → 出生前（下方），0 → 出生当天
- 排序：`deltaDays` 降序（最新在上）
- 相对描述：`CalculateRelativeTimeUseCase.generateRelativeDescription()`

### UI / 设计
- 设计风格：现代精致底层 + 贴纸手绘可爱媒体图标（圆润比例、粗软描边、轻微手绘不规则感、粉彩高光与少量腮红/星星细节）
- 品牌色：`#FF7C8C` 温暖粉，背景 `#F8F9FA`
- 媒体图标：照片/相册使用绿色，视频使用靛蓝色，音频使用橙色；统一保留粉色点缀、透明背景和贴纸轮廓，不使用 Emoji 替代图标
- 媒体图标资源：`app/src/main/res/drawable/ic_media_photo.png`、`ic_media_gallery.png`、`ic_media_video.png`、`ic_media_audio.png`
- 所有 UI 使用 **Jetpack Compose** + Material3
- 图片加载使用 **Coil** (`AsyncImage`)

### 已知问题
- **单元测试必须在无中文路径下运行**：项目路径含中文（拾光）会使 Gradle 测试 worker
  类加载失败（ClassNotFoundException，首个测试类即崩），与 Kotlin/AGP 版本无关。
  已建目录联接 `C:\AI\shiguang-ascii` → 本项目；跑测试：
  `cd /c/AI/shiguang-ascii && ./gradlew.bat testDebugUnitTest`。
  assembleDebug 不受影响，可从原目录执行。
- **Windows 路径含中文**：gradle.properties 已设 android.overridePathCheck=true
  （仅解决 AGP 构建期路径检查，不解决上述测试 worker 问题）。

## 文档

- `docs/prd/PRD.md` — 产品需求文档（用户故事、验收标准）
- `docs/design/DESIGN_SYSTEM.md` — 设计系统（配色、组件、布局、动效）
- `AGENTS.md` — 本文件

## 依赖

| 组件 | 用途 |
|------|------|
| Room + KSP | 本地数据库 |
| Navigation Compose | 页面路由（首页 ↔ 设置页） |
| Coil | 图片加载 |
| Media3 ExoPlayer | 音视频播放 |
| Material3 | UI 组件库 |