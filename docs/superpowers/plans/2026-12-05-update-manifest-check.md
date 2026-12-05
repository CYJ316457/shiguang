# 更新检查限流改进计划

## 目标与已确认方案

用户在上一轮确认改进更新检查：优先读取公开 Release 的 `releases/latest/download/update.json`，API 仅作为兼容回退。旧的 API 限流记录不能阻止公开清单检查。保留下载大小、SHA-256、包名、版本、最低系统和签名检查。

## 数据与兼容规则

- 公开清单沿用 schemaVersion 1，必填字段不变；可选增加 `notes`、`publishedAt`。旧清单缺少这些可选字段时正常检查，说明引导用户查看发布页。
- 下载地址只由固定仓库、合法版本和约定 APK 名称构造，不使用清单提供的任意地址。
- 公开清单与 API 使用独立 ETag 缓存。成功结果缓存 60 秒；304 必须有对应缓存，不使用过期缓存伪装联网成功。
- 清单入口不可访问时回退 API；清单返回 200 但内容无效时直接报错，不能用回退掩盖错误。
- API 保留已有退避；公开清单始终在该退避判断之前执行。
- 公开清单不具有 GitHub 内部 Release/asset ID，模型允许缺失 ID，使用摘要命名安装包；旧 API 任务与文件名继续支持。
- 同一安装包跨查询来源匹配版本、大小与摘要，保留已下载文件的原身份，避免重新下载。

## 实施步骤

- [x] 检查现有更新流程、清单、发布工具与测试环境；创建 `codex/update-manifest-check` 分支，运行原测试基线。
- [x] 添加更新元数据存储和 HTTP 的可注入边界，仅用于隔离磁盘与网络；不改变原请求行为。
- [x] 先编写并运行客户端回归测试，确认“已有 API 限流仍能读取公开清单”等场景在原逻辑失败。
- [x] 实现公开清单优先、独立缓存与 API 兼容回退；畸形清单失败关闭。
- [x] 先编写模型/持久化兼容和跨来源下载复用测试，再实现可选 ID 与安全文件清理规则。
- [x] 验证重定向保留 ETag、仅允许官方 HTTPS 目标，跨域不携带凭证。
- [x] 更新发布准备工具，为后续清单写入可选说明与日期；对现有正式 APK 运行工具验证输出，不构建或发布新版本。
- [x] 同步中文发布说明文档；运行全部 release 单测、release lint 和差异检查，记录结果。

## 验证命令

在 `S:`（subst 到项目的 ASCII 路径）运行，避免中文路径造成测试 worker 类加载失败：

```powershell
$env:JAVA_HOME='C:\AI\Android\JDK'
$env:ANDROID_HOME='C:\AI\Android\SDK'
Set-Location S:\
.\gradlew.bat --no-daemon testReleaseUnitTest --tests '*GitHubReleaseClientTest' --console=plain
.\gradlew.bat --no-daemon testReleaseUnitTest lintRelease --console=plain
```

上一轮范围是本地代码改进与验证，不自动提交、推送、打包或创建 GitHub Release。版本文件保持下一次构建的值。

## 后续发布授权

用户随后明确要求将代码推送到 GitHub，并构建、上传最新正式 Release。本轮按 v1.0.50 / 版本码 51 准备发布，复跑 release 单测，使用原正式证书签名并校验 APK，上传安装包、SHA-256 文件和公开更新清单。打包后自动递增的下一次版本号也纳入版本控制。

## 验证记录

- 原测试基线通过。新增 32 项更新相关单测；完整 release 单测共 238 项，失败、错误、跳过均为 0。
- 测试先复现旧逻辑：客户端 17 项中 13 项失败；存储 6 项中 2 项失败；跨来源下载兼容 3 项均失败。改动后对应场景均通过。
- 在忽略目录 `release/manifest-live-check/` 中使用临时 JVM 验收入口执行实际 `GitHubReleaseClient` 与 `UpdateHttp`，预置 API 退避一小时；实际联网成功读取 v1.0.49 / 版本码 50，缓存 ETag，未进入 API 分支。该验收不访问设备、不安装应用、不构建 APK。
- 发布准备工具先验证旧版缺少 `notes` 的失败场景，再对原 v1.0.49 正式 APK 生成材料，说明、已确认的发布时间、文件大小与 SHA-256 均一致；Windows PowerShell 5.1 下不传可选说明/日期也通过。仅在忽略目录准备材料，未上传附件。
- `lintRelease` 已执行，但全量检查未通过：原有 `WidgetGlassBackground.kt:84` 的壁纸权限检查，以及 `AndroidManifest.xml:7` 的相机硬件声明检查，共 2 个 error、132 个 warning。两文件均未修改，lint 报告没有更新模块的发现；未增加特殊权限或屏蔽全量 lint。
- 版本文件仍为下一次构建 1.0.50 / 51，保持原值；未改动原有雪景、小组件和媒体数据逻辑。
