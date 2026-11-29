# P2 第一批动效验收记录

日期：2026-11-29。分支：`feat/p2-motion-feedback`。基线：`d0ca37c4d8d1d34deba3e3f050bdc5f3da15a6f7`。

## 交付范围

1. 导入、百度与面对面同步：180ms 确定进度补间、阶段淡入、一次性完成标记；总数未知时使用不定进度。
2. 成长长图：固定加载提示槽、新结果 200ms 淡入、再次生成保留旧预览、生成期间禁用范围与分享；文件和位图同时替换，失败/取消清理候选文件。
3. 头像预设：140ms 边框与勾号过渡、0.95 按压反馈、单选语义；勾号位于圆内底部，避免裁切。

设计参数已同步到 [设计规范](../../design/DESIGN_SYSTEM.md#6-动效说明)，逐项任务见 [实施计划](../plans/2026-11-29-p2-motion-feedback.md)。

## 构建与测试

在映射到项目目录的 `S:\`（ASCII subst 路径）执行，环境为 `JAVA_HOME=C:\AI\Android\JDK`、`ANDROID_HOME=C:\AI\Android\SDK`：

```powershell
.\gradlew.bat --no-daemon :app:compileDebugKotlin :app:testDebugUnitTest :app:assembleRelease
```

- 结果：`BUILD SUCCESSFUL`，1m38s；XML 汇总 **28 个测试套件，186 项测试，失败 0、错误 0、跳过 0**。
- 本批新增 9 项测试：进度策略 4 项、候选海报生命周期 3 项、输出写入 2 项。
- 输出写入回归测试先复现“写入部分内容后抛 IOException，文件仍存在”（2 项中 1 项失败），添加清理后纳入上述全量通过结果。
- 最后仅调整头像勾号的对齐位置，执行 `:app:compileDebugKotlin :app:assembleRelease` 再次通过（1m35s），并覆盖安装验证该视觉修复。
- 最终 APK：`app/build/outputs/apk/release/app-release.apk`，**1.0.38 / versionCode 39**。
- `apksigner verify --verbose`：`Verifies`，v2/v3 签名均通过；正式证书 SHA-256 与项目记录一致。
- 按现有打包自动自增机制，`version.properties` 已记录下一次打包版本 **1.0.39 / versionCode 40**。
- `git diff --check` 无空白错误；存在 Windows LF→CRLF 提示。AGP 8.7.3 对 compileSdk 36、`android.overridePathCheck` 的提示为现有环境提示。

## 独立代码审查与修复

`review_p2_motion` 完成只读审查：未发现 P0/P1，提出 1 项 P2——renderer 写入失败时文件尚未返回，候选结果 helper 无法清理半成品。

主执行者核对并修复：输出流写入封装为 `writePosterFile`，打开、写入或关闭抛异常时删除文件并重新抛出原异常；renderer 检查压缩返回值，在 `finally` 释放渲染位图。该修复由上述失败复现和全量测试验证，未另起审查轮次。

其余审查结论：阶段 key 不随计数刷新重播；旧阶段内容直接移除；回退/100% 直接定位；文件与解码结果一致后才替换；头像初始选择直接呈现。整张长海报透明度动画的性能需保留真机长图验证项，静态审查未将其判定为缺陷。

## 设备验收

通过 T3 Device 面板及绑定 `agent-device` 操作 `local / emulator-5554`（shiguang_test，Android 15，1080×2400，三键导航），使用正式签名覆盖安装，保留原宝宝资料与 1 张媒体。

| 场景 | 操作与结果 |
|---|---|
| 长图首次/再次生成 | 正常出现预览和分享按钮，再次生成后正常显示新结果；未实际发起对外分享 |
| 范围选择 | 再点当前“全部”保留预览；改成“本月”清空旧预览与分享按钮；可重新生成 |
| 头像连续切换 | 先后切换不同预设，快照均只有一个 radio 选中；返回后原已保存头像保持不变 |
| 勾号裁切 | 验收截图发现旧角落位置被圆形裁切遮挡，改为底部居中后，浅色与深色截图均可完整显示勾号 |
| 深色/大字号 | 使用 dark + extra-extra-large 验证头像、长图与面对面发现页，内容及操作入口可见 |
| 系统动画 0× | 上述深色大字号流程关闭系统动画，头像选中和长图结果正常落到最终状态，无持续透明空白 |
| 同步入口 | 百度页面进入未登录状态，面对面页面正常显示发现中、信任记录与手动连接入口；未改信任记录 |
| 运行日志 | `adb logcat -b crash -d -v brief -t 300` 输出为空 |

操作结束后恢复 **light、text-size large、animations on**，返回首页。测试头像未保存、媒体未新增或删除。

截图（长图与同步截图来自 1.0.36/1.0.37 验收，最终 1.0.38 只调整头像勾号位置；头像截图已刷新为最终版本）：

- [头像浅色](p2-avatar-light.png)
- [头像深色、大字号、动画关闭](p2-avatar-dark-large-zero.png)
- [长图浅色](p2-poster-light.png)
- [长图深色、大字号、动画关闭](p2-poster-dark-large-zero.png)
- [面对面发现页深色、大字号、动画关闭](p2-sync-dark-large-zero.png)

## 验证边界

- 没有可用的百度授权和局域网对端，未实测真实传输、冲突和完成状态的整条动效流程；策略单测与代码审查覆盖进度比例、回退、未知总数和完成边界。
- 本轮未新建多媒体批量导入数据，因此未实时采样导入进度动画。
- 当前样本仅 1 张媒体，生成很快；未逐帧采样生成中旧预览/禁用状态，也未覆盖接近 20 条长海报的 GPU 开销。状态约束已静态复核，取消与失败文件清理有单测。
- 截图和布局检查不能作为帧率结论；本轮未进行真机性能追踪或屏幕阅读器人工测试。
- 功能验收完成时修改保留于 `feat/p2-motion-feedback`；用户随后授权提交、合并主分支并推送。此记录不代表已创建 GitHub Release。
