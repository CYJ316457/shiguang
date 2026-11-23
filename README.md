# 拾光

> 宝宝成长相册 —— 以出生日期为原点的双向多媒体时间轴

原生 Android App（Kotlin + Jetpack Compose），记录宝宝成长的照片 / 视频 / 音频。时间轴以出生日期为原点，出生后的成长瞬间向上铺展，孕期的珍贵回忆向下沉淀，并自动生成"宝宝 X 岁 X 个月"等相对描述。

## 特色

- **双向时间轴** —— 出生为原点，出生后向上、出生前向下，含百天 / 满月 / 半岁 / 周岁等里程碑文案
- **贴纸手绘风** —— 现代精致底层 + 可爱手绘媒体图标，品牌色温暖粉 `#FF7C8C`
- **多媒体记录** —— 拍照、相册多选、录像、录音；自动读取 EXIF 拍摄时间
- **按天分组** —— 同一天多条媒体聚合为九宫格卡片，密度三档可调（紧凑 / 标准 / 大图）
- **全屏预览** —— 照片可缩放，音视频用 Media3 播放；Motion Photo / HEIC 长按播放内嵌视频
- **双通道同步** —— 百度网盘（云端备份，OAuth + 分块上传）与局域网面对面直传（NSD + TCP）
- **桌面小组件** —— 4×2 / 4×1 / 2×2 三尺寸成长卡，展示相对年龄 + 头像 + 最近媒体
- **成长长图分享** —— 选"本月 / 全部"生成 PNG 海报，经系统分享

## 下载

正式版 APK 见 [GitHub Releases](https://github.com/CYJ316457/shiguang/releases)。

## 快速开始

### 环境要求

- JDK 17+（项目用 `JAVA_HOME` 指向 JDK）
- Android SDK（`ANDROID_HOME`），`compileSdk = 36`，`minSdk = 26`（Android 8.0）
- Android Studio 或命令行 Gradle

### 构建 debug APK

```bash
export JAVA_HOME="/c/AI/Android/JDK"      # 按本机实际路径调整
export ANDROID_HOME="/c/AI/Android/SDK"   # 按本机实际路径调整
cd /c/AI/giuhub/拾光
./gradlew.bat assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

### 安装与启动

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.shiguang.baby/.MainActivity
```

首次启动会引导设置宝宝姓名与出生日期（必填，不可跳过），随后进入时间轴。

## 技术栈

| 组件 | 用途 |
|------|------|
| Kotlin + Jetpack Compose | UI 全 Compose，Material3 |
| Room + KSP | 本地数据库（`shiguang.db`，schema v7） |
| Navigation Compose | 页面路由 |
| Coil (`coil-compose` / `coil-video`) | 图片加载 / 视频首帧缩略图 |
| Media3 ExoPlayer | 音视频播放 |
| OkHttp | 百度网盘 HTTP 客户端 |
| androidx.security-crypto | 百度 token 加密存储 |
| androidx.browser | CustomTabs OAuth 授权页 |
| androidx.exifinterface | EXIF 拍摄时间 / Motion Photo XMP |
| Plus Jakarta Sans + Inter | 可变字体（标题 / 正文） |

## 项目结构

```
ShiGuangApp (Application)
├── data/          # 数据层
│   ├── database/  # Room Entity / DAO / AppDatabase
│   ├── repository/ # BabyRepository / MediaRepository / MediaFileHelper / 导入去重 / 缩略图
│   ├── baidu/     # 百度网盘同步：OAuth、分块上传、Token 加密
│   ├── p2p/       # 面对面同步：NSD 发现、TCP socket、帧协议
│   ├── sync/      # 通用同步协调：SyncCoordinator / Merger、删除日志
│   ├── playback/  # 实况照片内嵌视频读取
│   └── share/     # 成长长图海报渲染
├── domain/        # 领域层（纯 Kotlin）
│   ├── model/     # BabyInfo / MediaItem / MediaType / TimeSource / TimelineItem
│   ├── usecase/   # CalculateRelativeTimeUseCase（含里程碑）
│   ├── p2p / sync # P2P 合并 / 同步合并
├── ui/            # 表现层（Compose）
│   ├── theme/     # 配色 / 字体 / 主题（含跟随系统深色模式）
│   ├── home/      # 时间轴首页 / 按天分组卡 / 出生标记 / 时间轴控制
│   ├── preview/   # 全屏沉浸预览
│   ├── settings/  # 设置页（兼首启引导）/ 头像选择
│   ├── sync/ p2p/ share/ upload/ navigation/
├── widget/        # 桌面成长小组件（三尺寸）
└── util/          # ShareHelper
```

## 文档

| 文档 | 内容 |
|------|------|
| [docs/prd/PRD.md](docs/prd/PRD.md) | 产品需求文档：用户故事、功能列表、数据模型、时间轴规则、验收标准 |
| [docs/design/DESIGN_SYSTEM.md](docs/design/DESIGN_SYSTEM.md) | 设计系统：配色、字体、组件、布局、动效 |
| [AGENTS.md](AGENTS.md) | 开发指引：架构、关键规则、同步机制、已知问题（给协作者 / AI 代理） |

> 深入开发请先读 `AGENTS.md` —— 它记录了数据持久化、文件存储、时间轴逻辑、同步策略等关键约束。

## 已知限制

- **中文路径影响单元测试**：项目路径含中文（拾光），Gradle 测试 worker 类加载会失败。需用 `subst` 虚拟盘符绕过，详见 `AGENTS.md`「已知问题」。`assembleDebug` 不受影响。
- **数据本地化**：Room 本地数据库 + `filesDir` 文件存储，无强制云端；同步为可选（百度网盘 / 面对面）。
- **单宝宝**：MVP 阶段仅支持一个宝宝，`babyId` / `uuid` 为多宝宝与跨设备同步预留。

## 许可

本项目为个人作品，暂未声明开源许可证。
