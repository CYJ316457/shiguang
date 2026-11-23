# 拾光

> 宝宝成长相册 —— 以出生日期为原点的双向多媒体时间轴

原生 Android App（Kotlin + Jetpack Compose），记录宝宝成长的照片 / 视频 / 音频。时间轴以出生日期为原点，出生后的成长瞬间向上铺展，孕期的珍贵回忆向下沉淀，并自动生成"宝宝 X 岁 X 个月"等相对描述。

## 特色

- **双向时间轴** —— 出生为原点，出生后向上、出生前向下，含百天 / 满月 / 半岁 / 周岁等里程碑文案
- **贴纸手绘风** —— 现代精致底层 + 可爱手绘媒体图标，品牌色温暖粉 `#FF7C8C`
- **多媒体记录** —— 拍照、相册多选、录像、录音；自动读取 EXIF 拍摄时间
- **按天分组** —— 同一天多条媒体聚合为九宫格卡片，密度三档可调（紧凑 / 标准 / 大图）
- **全屏预览** —— 照片可缩放，音视频用 Media3 播放；Motion Photo / HEIC 长按播放内嵌视频
- **自定义头像** —— 内置手绘预设，或从相册选图后正方形裁剪，支持拖动定位与 1–5 倍缩放
- **双通道同步** —— 百度网盘（云端备份，OAuth + 分块上传）与局域网面对面直传（NSD + TCP）
- **桌面小组件** —— 4×2 / 4×1 / 2×2 成长卡，另有只展示最近照片 / 视频首帧的 2×2 纯图卡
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

## 许可

本项目为个人作品，暂未声明开源许可证。
