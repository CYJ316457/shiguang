# 拾光：设置页 GitHub Release 检查更新实施规划

日期：2026-12-05。基线：`main / 9599425`。状态：用户已授权实施、构建 debug 包并提交推送代码；应用更新功能与发布准备工具已编写，debug 1.0.39 / 40 构建通过，未进行测试或设备验收。

本文保留原规划，并在末尾记录实施结果。用户已明确选择“用当前仓库并将其公开”，随后授权实施，以及构建 debug 包并推送代码。代码已接入现有设置页，Kotlin 编译、脚本语法检查及 debug APK 构建通过；未运行测试、未操作设备、未发布正式 Release。下方行为验收清单仍待后续明确授权执行。

## 一、目标与最关键的前提

在设置页“关于「拾光」”的版本行下方增加“检查更新”按钮，实现：

**主动检查 → 展示新版说明 → 用户确认下载 → 下载与校验 → 用户点击安装 → 系统安装确认 → 覆盖升级。**

从用户角度，检查、下载、安装必须形成完整闭环；从实现角度，必须先满足三个条件：普通用户能访问发布资产、新包确实比已安装版本更新、新旧 APK 能由 Android 认定为同一个应用的合法升级。

### 1.1 已确认使用当前公开仓库

2026-12-05 规划初查时，`CYJ316457/shiguang` 为私有仓库。用户随后明确选择继续使用当前仓库并公开，已通过 GitHub API 完成变更，重新查询确认 `visibility=PUBLIC`、`private=false`。

已确定的发布约定：

- 源码和正式安装包都使用 `CYJ316457/shiguang`，更新来源继续使用该仓库的 Release。
- App 匿名读取公开 Release，不需要使用者登录 GitHub，不在 APK 内放 GitHub Token。
- owner/repo 集中配置为 `CYJ316457` / `shiguang`，本次不另建安装包仓库或中转服务。

公开后已进行以下访问核对：

| 核对项 | 结果 | 证据范围 |
| --- | --- | --- |
| 仓库可见性 | GitHub 返回 `PUBLIC` | 变更已生效 |
| 未登录访问 Release 页面 | HTTP 200 | 发布页可匿名访问 |
| 未登录请求 v1.0.25 APK 链接 | 跟随跳转的 HEAD 请求返回 HTTP 200 | 附件链接可匿名访问；未下载或校验完整 APK |
| 未登录调用 latest API | HTTP 403；错误体明确为 API rate limit exceeded，剩余额度为 0 | 当前网络出口限流；本次未取得匿名 API 的成功响应 |

匿名接口的限流与仓库可见性是两个独立条件。保持本文的限流提示和退避设计，不能把限流返回误报为“已是最新”或“仓库仍为私有”。

### 1.2 当前版本与发布情况

| 项目 | 当前已确认事实 | 对方案的影响 |
| --- | --- | --- |
| GitHub 最新正式 Release | `v1.0.25`，2026-11-23 发布；查询前 5 个 Release 实际只返回这一项 | Git 提交、标签和正式 Release 是不同对象 |
| APK 附件 | `shiguang-v1.0.25-release.apk`，23,861,380 字节 | 可沿用统一 APK 命名规则 |
| 校验附件 | 已有同名 `.apk.sha256`；API 的 APK asset 也返回 `sha256:` digest | 能复用现有摘要基础 |
| 远端机器可读清单 | 该 Release 尚无 `update.json` | 后续发布需补齐版本码、最低系统等信息 |
| 本地版本文件 | 下一次打包为 `1.0.39 / versionCode 40` | 不能据此宣称设备或 Release 已经是该版本 |
| 应用标识 | `com.shiguang.baby`；debug/release 共用 | 还必须比较签名，包名相同不足以覆盖升级 |
| 支持系统 | `minSdk 26`，`targetSdk / compileSdk 36` | 需要覆盖 Android 8 起的安装来源授权 |
| 正式签名文件 | 当前工作区没有约定的 `keystore.properties` 和 `keystore/shiguang-release.p12` | 发布环境须恢复原签名材料，不能重新生成另一把钥匙代替 |

正式证书的文档指纹为：

`6A:F2:94:D2:6E:D1:11:F1:EF:47:62:AC:1B:81:54:7D:F7:EE:A6:DD:6E:2C:E1:14:D8:5C:7D:31:93:AE:B4:45`

本轮没有下载 APK 或检查设备；上述证书和 Release versionCode 26 来自已有发布说明。实际发布时必须校验产物。

## 二、首版交互设计

### 2.1 按钮位置

直接在 `SettingsScreen.kt:333` 的版本行之后、说明行之前新增更新区域。仅在普通设置页展示，沿用现有 `!isOnboarding` 条件，首启引导不增加该入口。

- 版本行继续显示当前安装包内的 `BuildConfig.VERSION_NAME`。
- “检查更新”为全宽描边按钮，沿用现有 12dp 圆角、品牌色和 Material3 主题。
- 小字状态紧邻按钮显示，深色模式使用主题令牌。
- 状态变更使用现有进度与阶段反馈风格；按钮的文字和可用性由业务状态立即更新。
- 点击检查才访问网络；进入首页或设置页不自动检查。

### 2.2 用户流程与文案

| 状态 | 界面反馈 | 可执行操作 |
| --- | --- | --- |
| 初始 | 检查更新 | 发起检查 |
| 检查中 | 正在检查更新… | 禁止重复发起 |
| 已是最新 | 当前已是最新版本 | 稍后再次检查 |
| 当前版本高于发布版 | 暂无更新，当前版本高于已发布版本 | 查看发布页；不提供降级 |
| 发现新版 | 弹窗显示当前版本、新版本、发布日期、大小、更新说明 | “稍后”“下载更新”及次要“查看发布页”入口 |
| 下载中 | 百分比、已下载/总大小；未知总量显示不定进度 | “取消下载”“收起” |
| 校验中 | 正在校验安装包… | 暂不允许安装 |
| 准备完成 | 下载完成，可以安装 | “安装更新”“稍后安装” |
| 需要授权 | 请允许拾光安装应用 | “前往设置”“暂不安装” |
| 下载或检查失败 | 明确失败原因 | 对应重试或查看发布页 |
| 已唤起安装界面 | 已交给系统安装 | 用户在系统界面确认或取消 |

更新说明首版以可滚动文本展示，限制展示长度，保留“查看发布页”查看完整内容。直接显示 Release 的文字内容，不加载其 HTML、脚本或远端图片。

下载为用户显式触发，在按钮或说明中显示大小并说明可能使用移动数据。第一版不另外增加联网类型权限，也不实现仅 Wi-Fi 下载设置。

### 2.3 安装前保护设置内容与正在进行的操作

设置页目前兼有宝宝信息编辑功能，`save()` 成功会触发页面导航。安装升级可能结束 App 进程，不能直接丢掉未保存的编辑。

- 用户点击安装时，若 `SettingsUiState.isDirty` 为真，提示“宝宝信息尚未保存”，操作为“保存并继续安装 / 暂不安装”。
- 新增升级专用保存入口，复用现有持久化逻辑，保存成功后不设置用于退出页面的 `saveCompleted=true`；保存失败则显示错误并停留，不能继续安装。
- 若出生日期确认弹窗尚未处理，先完成原有确认或取消流程。
- 已有媒体导入或同步正在进行时，允许检查和下载；点击安装时提示先完成当前任务，保留已下载 APK。通过现有 `HomeUiState.isImporting`、`SyncCoordinator.progress`、`P2pSyncEngine.progress` 读取状态，不建立另一套同步状态。
- 该检查避免在已知任务进行时主动进入安装；Android 系统安装页面打开后，外部进程行为无法由 App 完全控制，不声称提供跨系统的任务锁。

### 2.4 Android 的实际安装边界

普通 Android 应用只能发起安装请求，用户必须在系统安装界面确认。首次使用还可能需要开启“允许来自此来源的应用”。

下载完成保持“安装更新”按钮，由用户点击后启动安装器；后台下载完成不主动弹安装界面。安装器被成功打开不等于安装成功。用户取消后保留已校验 APK，返回设置页可再次安装。

## 三、更新来源与版本规则

### 3.1 使用 GitHub REST API 获取 Release

使用已经确认并公开的当前仓库：

`GET https://api.github.com/repos/CYJ316457/shiguang/releases/latest`

owner/repo 集中配置为 `CYJ316457` / `shiguang`。页面链接供用户查看，程序不解析 GitHub HTML 页面。

请求约定：

- `Accept: application/vnd.github+json`。
- `X-GitHub-Api-Version: 2026-03-10`，依据本轮所查官方文档固定接口版本。
- `User-Agent: ShiGuang/<当前版本>`。
- 匿名请求，不携带 GitHub 或百度网盘凭证。
- 只接收正式版；即使使用 `/latest` 也校验 `draft=false`、`prerelease=false`。
- 读取 `id`、`tag_name`、`name`、`body`、`published_at`、`html_url`、`assets`。
- 发布者负责将用户应升级到的正式版本标为 Latest；不要把“发布日期最大”“版本字符串最大”和 GitHub Latest 等同。

附件选择按确定规则执行：

1. 现代发布先寻找唯一的 `update.json`。
2. 按清单的 `assetName` 精确匹配 `state=uploaded` 的 APK，且必须唯一。
3. 从匹配附件的 `browser_download_url` 获取下载地址，不从文件名自行拼接链接。
4. 首版只发布一个通用 APK，排除 debug、unsigned、AAB、源码 ZIP/TAR；不实现 ABI 多包选择。
5. APK 数量、名称或清单有歧义时显示“发布包信息不完整”，不盲选第一个文件，也不悄悄退到旧 Release。

### 3.2 新增随 Release 上传的 update.json

GitHub 的 `tag_name` 可以表示 `versionName`，但不会直接提供 Android 的 `versionCode`。建议每次发布由准备脚本读取已签名 APK，自动生成清单，与 APK 一起上传。

| 字段 | 类型 | 约束 |
| --- | --- | --- |
| `schemaVersion` | 整数 | 首版为 1，未知版本明确提示不支持 |
| `packageName` | 字符串 | 必须等于 `com.shiguang.baby` |
| `versionName` | 字符串 | 必须与 APK、Release 标签对应 |
| `versionCode` | 整数，客户端按 Long 处理 | 严格大于用户设备当前安装版本才提供升级 |
| `minSdk` | 整数 | 大于设备系统版本时提示不兼容，不下载 |
| `assetName` | 字符串 | 精确对应 Release 的唯一 APK 附件 |
| `size` | 整数，字节 | 正数，必须与附件及实际文件大小一致 |
| `sha256` | 64 位十六进制字符串 | 已签名 APK 的实际 SHA-256 |

清单不包含自由指定的下载域名、安装命令或账号凭证。APK 下载地址只取 GitHub 返回的对应附件地址。清单限制为 64 KiB，Release JSON 限制为 1 MiB，字段非法或超限就失败。

APK asset 提供 SHA-256 digest 时，必须与清单一致；缺少 digest 时使用清单摘要。两者不一致不安装。同名 `.apk.sha256` 继续作为人工下载者的校验附件。

### 3.3 版本比较原则

- 有有效清单：以远端 `versionCode > 已安装 longVersionCode` 为主条件；版本名用于展示，标签/清单/APK 三者需一致。
- 远端版本码相同：已是最新；更小：暂无更新且禁止降级。
- 当前版本读安装包信息或构建时的 BuildConfig，不能读取仓库构建后已经自增的 `version.properties`。
- 成功构建的 APK 才是发布元数据真值。任务执行到后续阶段失败时，版本文件仍可能已递增，不能依赖“文件值减一”推算。

### 3.4 现有旧 Release 的兼容策略

对已有、没有 `update.json` 的 `v1.0.25` 保留有限兼容：

- 只识别规范的 `v主版本.次版本.修订号` 或无 `v` 前缀的三段数字。
- 按数字逐段比较，如 `1.0.10 > 1.0.9`；不能直接比较字符串。
- 只能选择唯一的 `shiguang-v<版本>-release.apk`，优先使用 GitHub 的 `digest`，缺失时读取严格对应的 `.apk.sha256`。
- 标签比较只用于判断“可能有更新”；安装前必须解析 APK，再检查真实 `versionCode`、包名和签名。
- 缺清单且版本标签不规范、缺可信摘要或 APK 有歧义时，引导查看发布页，停止自动安装流程。
- 若新发布已包含 `update.json` 但内容错误，不回退到旧规则掩盖发布错误。
- 从实现本功能的首个正式版开始，发布清单列为必备附件；旧版兼容不用于支持同名版本的反复覆盖发布。
- 实施时将无清单兼容精确限定为已核实的 `v1.0.25`、Release ID `455387304`；其他发布缺清单一律报错。

## 四、下载方案与生命周期

### 4.1 技术方案比较

| 方式 | 优点 | 成本或边界 | 本项目选择 |
| --- | --- | --- | --- |
| OkHttp + 应用私有文件 + FileProvider | 已有依赖；校验、取消和中文错误可控；符合现有内部存储规则 | 进程结束后不能继续下载；首版不实现断点续传 | 推荐首版 |
| 系统 DownloadManager | 系统队列、后台继续下载及通知能力 | 默认应用专属目标涉及外部目录，需调整现有存储约定并处理队列状态、通知与文件交接 | 后续明确要求进程外持续下载时再考虑 |
| 浏览器下载 | 客户端实现量小 | 下载、找文件、安装分散，App 内无法准确反馈进度和结果 | 作为失败后的手动入口 |

首版复用 OkHttp 和协程。更新客户端独立于 `BaiduPanClient` 创建，不复用百度授权、Token、接口或重试逻辑。参考现有 HTTP 响应关闭与 IO 线程模式即可。

### 4.2 文件布局与授权范围

使用应用内部目录：

- `filesDir/updates/<releaseId>-<assetId>.apk.part`：未完成候选文件。
- `filesDir/updates/<releaseId>-<assetId>.apk`：下载与校验完成的 APK。
- `filesDir/update-state/`：更新任务记录及 Release/ETag 缓存；不映射给 FileProvider。

在现有 `file_paths.xml` 中仅增加：

```xml
<files-path name="updates" path="updates/" />
```

避免扩大到应用根目录。内部文件无需申请照片、存储或“所有文件访问”权限。文件名由本地 release/asset ID 生成，不直接把远端附件名当作本地路径。

### 4.3 下载与取消

- `UpdateCoordinator` 由 `ShiGuangApp` 持有，使用独立的应用级 `SupervisorJob + Dispatchers.IO` 作用域和 `StateFlow`。
- 同时只允许一个更新任务；重复点击复用当前任务。每次任务有代号，旧请求或旧校验回调不能覆盖新任务状态。
- UI 使用 `collectAsStateWithLifecycle`；旋转、收起弹窗、切换 App 内页面不会因页面 ViewModel 销毁而主动取消下载。
- 网络流按块写入 `.part`，同时计算 SHA-256；不得将完整 APK 读入内存。
- 进度以 `Long` 累计字节，最多约每 200ms 发布一次。已有进度组件的参数为 `Int`，不能把文件字节直接强转传入；界面使用归一化比例，或转换为固定 0–10000 刻度复用动画。
- 检查接口建议连接超时 10 秒、总调用超时 20 秒；APK 建议连接超时 15 秒、读取停顿超时 60 秒，不用 20 秒限制整个大文件下载。
- 下载前以包大小检查可用空间并预留少量余量；持续检查写入错误和大小上限。该检查不能保证系统安装时一定有足够空间，最终由安装器判断。
- 取消同时调用 OkHttp `Call.cancel()` 并取消协程；`CancellationException` 原样传播。关闭流后删除本任务 `.part`，取消不显示为网络故障。
- 文件下载、大小/摘要和 APK 预检查全部通过后才转为正式 `.apk` 并记录待安装信息。任何一项失败都不能展示“安装更新”。

### 4.4 中断与恢复的明确边界

- App 内切页：下载继续；回设置页显示同一任务。
- App 退到后台：进程存活且系统允许联网时可以继续，但首版不承诺后台必达。
- 进程被杀、重启或强制停止：不自动续传；下次进入更新功能时说明下载中断，清理对应半成品，让用户重新下载。
- 完整 APK 已下载：持久化 release/asset ID、版本、大小、摘要和本地文件名；重启后重新校验，再恢复“安装更新”。不因状态文件写着“完成”而跳过文件检查。
- 权限页或安装器返回：重新检查实际条件，恢复界面，不因 Activity 重建或状态恢复自动反复启动系统页面。
- 旧 APK 在确认当前已安装版本达到目标版本后清理。未安装的缓存保留到用户放弃、选择其他版本或超过 7 天；安装器可能仍在读文件时不得立即删除。
- 启动时只做本地记录核对和必要清理，不自动访问 GitHub、不自动下载、不自动弹出安装。

后续如果用户要求锁屏、退出 App、进程被杀仍保证下载，应单独扩展下载服务或系统下载队列，不把应用级协程描述为持久后台任务。

## 五、安装包校验与系统安装

### 5.1 下载后及安装前的校验

1. 文件存在，大小等于发布清单/asset 的大小；响应不得是 HTML 错误页冒充 APK。
2. SHA-256 等于可信发布信息的摘要。
3. `PackageManager.getPackageArchiveInfo` 可以解析出包信息；无法解析则失败。
4. 包名等于当前应用 `com.shiguang.baby`。
5. APK 的真实版本码严格大于当前已安装版本；清单存在时必须与清单相同，版本名也需匹配。
6. APK 的最低 Android 版本适合当前设备；清单存在时与清单一致。
7. 新旧 APK 当前签名证书集合相同。首版按项目现有固定证书策略处理，不把“签名历史出现过同一证书”当作任意双向兼容。

API 28 及以上使用 `GET_SIGNING_CERTIFICATES` / `SigningInfo` 读取当前签名；API 26–27 使用 `GET_SIGNATURES` / `PackageInfo.signatures`。多签名必须比较完整当前签名集合并忽略排列顺序。签名轮换需要单独设计，不能通过接受远端清单中的新指纹放行。

版本和包信息的 API 分界按官方定义处理：

| 系统版本 | 包信息读取 | 版本码读取 |
| --- | --- | --- |
| API 26–27 | `getPackageArchiveInfo(String, int)`；`getPackageInfo(String, int)` | `versionCode.toLong()` |
| API 28–32 | 上述 int flags 重载；签名 flags 改为 `GET_SIGNING_CERTIFICATES` | `getLongVersionCode()` |
| API 33–36 | 可使用 `PackageInfoFlags.of(long)` 的重载，旧重载仍可用 | `getLongVersionCode()` |

`getPackageArchiveInfo` 接受真实文件路径，不接受 content URI；只有传给系统安装器时才转换为 FileProvider URI。`hasSigningCertificate` 查询的是已安装包及其历史，不能当成两个任意 APK 可覆盖升级的判断函数。

包信息解析和应用自身的证书比较属于安装前预检查，不代替 Android 系统对 APK 签名及升级兼容性的最终验证。

旧 debug 包与正式包使用不同证书时显示“当前安装版本与正式版签名不同，无法覆盖升级”。保留当前应用和数据，不自动卸载或清空。发布前须使用原正式签名包完成升级链路验收。

### 5.2 安装权限与 Intent

- Manifest 增加 `android.permission.REQUEST_INSTALL_PACKAGES`。
- 当前 minSdk 为 26，安装前调用 `PackageManager.canRequestPackageInstalls()`。
- 未授权：用户点击“前往设置”，打开 `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES`，数据为当前应用的 `package:` URI。
- 返回后通过生命周期恢复或 Activity Result 回调重新调用权限检查，不只依赖 resultCode。拒绝时保留文件，允许再次手动授权。
- 授权完成回到“安装更新”状态，用户点击继续安装；避免授权页返回后自动反复跳转。
- 使用既有 authority `${context.packageName}.fileprovider` 和 `FileProvider.getUriForFile` 生成 APK 的 `content://` URI。
- 用 `Intent.ACTION_VIEW`、MIME `application/vnd.android.package-archive`、`FLAG_GRANT_READ_URI_PERMISSION` 调起系统安装器，必要时附带同 URI 的 ClipData。
- 安装动作从前台 Activity 发出，ViewModel/Coordinator 不持有 Activity，不从后台自动启动界面。
- 处理无可用安装器、系统策略禁止、URI 不可读等异常，显示可重试信息；无需申请安装其他应用的查询权限或 `QUERY_ALL_PACKAGES`。
- 不使用系统签名专用的 `INSTALL_PACKAGES`，不申请 root，不尝试静默安装。

### 5.3 结果确认与数据

通过 ACTION_VIEW 打开安装器不能可靠取得“升级成功”的统一结果。记录目标版本，App 下次启动或返回前台时读取自身真实已安装版本，达到目标后清理更新缓存。

覆盖安装遵循 Android 原有的数据保留机制；本功能不改 Room schema、不改媒体位置，不执行清库。未来版本如修改数据库，仍需按项目规则单独提供 Migration。

## 六、状态模型与异常处理

建议统一状态包含：

`Idle → Checking → UpToDate / LocalAhead / Available / CheckFailed`

`Available → Downloading → Verifying → ReadyToInstall`

`ReadyToInstall → NeedsInstallPermission → ReadyToInstall → InstallerOpened`

下载取消返回 Available；失败保留可重试的 Release 摘要；进程恢复后先进入本地核对状态。安装成功不由 InstallerOpened 推断，而由真实安装版本确认。

| 情况 | 处理 |
| --- | --- |
| 无网络、DNS 失败、连接超时 | 明确提示连接失败，允许重试和打开发布页；不显示“已是最新” |
| 404 | 提示未找到可访问的正式版本；可能为私有仓库、地址错误或尚未发布，不能一律归为无更新 |
| 403 / 429 | 根据 `Retry-After`、`X-RateLimit-Remaining/Reset` 和错误体识别限流；不自动连续请求 |
| 一般服务错误 | 提示检查失败；取消重试风暴，用户可稍后重试 |
| 清单损坏、版本非法、多个候选 APK | 提示发布信息异常；提供 Release 页面入口 |
| 当前系统低于 minSdk | 展示最低系统要求，禁止应用内下载与安装 |
| 任务中途发布了更高版本 | 当前下载仍绑定已确认的 release/asset ID，结束后用户可以再次检查；不悄悄切换包 |
| APK 附件被移除、替换或内容不同 | 校验失败，删除候选文件，要求重新检查 |
| 文件不存在或磁盘写入失败 | 不进入待安装状态，允许清理空间后重试 |
| 大小、SHA-256、包名、版本或签名不符 | 停止安装并说明具体原因；校验失败不提供绕过安装按钮 |
| 用户拒绝未知来源授权 | 保留已验证 APK，显示“尚未获得安装授权” |
| 用户取消系统安装 | 返回待安装状态，不重新下载、不报告成功 |
| 多次点击检查、下载或安装 | 单任务互斥；安装触发使用一次性事件，防止 Compose 重组重复启动 |

GitHub 匿名 REST API 的主要限额为每来源 IP 每小时 60 次，共用网络或代理可能共享额度。采用手动触发、请求进行中互斥、成功结果短缓存 60 秒、ETag 条件请求，并尊重服务器退避时间。缓存结果用于显示时标明最近检查时间。ETag 可以减少传输；官方关于 304 不计主要额度的保证附有正确认证条件，不能把它套用到匿名请求。

首次请求失败不能显示缓存为“刚刚成功检查”。本轮未验证国内不同网络访问 GitHub 的速度，重试/浏览器入口也不保证绕过 GitHub 的可达性问题。首版不添加第三方代理；将来若需要国内稳定分发，可在独立决策后增加受控镜像并沿用摘要与签名检查。

网络与路径处理按更新包来源收窄：HTTPS；校验初始 asset 属于配置仓库的 GitHub Release；允许官方 GitHub 资产 CDN 的 HTTPS 重定向、限制跳转次数且拒绝降级 HTTP。不得把下载过程出现的短期签名 CDN URL 当作长期地址存储。无需在日志输出凭证或带签名参数的完整下载 URL。

## 七、代码组织与复用位置

以 `app/src/main/java/com/shiguang/baby/` 为前缀，建议新增以下文件，命名可在实施时随现有惯例微调：

| 文件 | 单一职责 |
| --- | --- |
| `domain/update/UpdateModels.kt` | Release/清单/结果/错误数据类型，纯 Kotlin |
| `domain/update/UpdatePolicy.kt` | 版本判断、旧标签数字解析、附件选择、兼容性决策 |
| `data/update/GitHubReleaseClient.kt` | API、JSON、ETag、错误分类及官方附件地址校验 |
| `data/update/ApkDownloader.kt` | 流式下载、进度、SHA-256、取消和半成品清理 |
| `data/update/ApkVerifier.kt` | 真实 APK/当前安装包的身份、版本和签名预检查 |
| `data/update/UpdateStateStore.kt` | 小型本地任务记录和缓存，不进宝宝数据库 |
| `data/update/UpdateCoordinator.kt` | 单任务协调、应用级生命周期、恢复和状态输出 |
| `ui/settings/AppUpdateViewModel.kt` | 将协调器状态映射为设置页操作，不负责网络或启动 Activity |
| `ui/settings/AppUpdateSection.kt` | 按钮、状态文案和更新/进度弹窗 |
| `util/ApkInstaller.kt` | 权限设置 Intent、FileProvider URI 和安装 Intent 构造 |
| `tools/prepare-release.ps1` | 读取已签名 APK，核验并生成清单、摘要和发布说明材料 |

现有文件改动范围：

- `SettingsScreen.kt`：版本行下接入更新区域，处理保存后安装。
- `SettingsViewModel.kt`：复用现有保存逻辑，增加不离开设置页的保存入口。
- `AppNavigation.kt`：将已有导入状态等安装前条件传入；不新增独立更新路由。
- `ShiGuangApp.kt`：按现有 repository/coordinator 持有模式初始化更新依赖。
- `AndroidManifest.xml`：安装来源权限。
- `res/xml/file_paths.xml`：窄范围 updates 映射。
- `app/build.gradle.kts`：如使用 BuildConfig，增加集中仓库配置；不在这里放 Token。
- `docs/prd/PRD.md`、`docs/design/DESIGN_SYSTEM.md`：实现后同步交互说明。
- `docs/releases/发布流程.md`：增加明确发布契约及正式包检查步骤。

可直接参考的现有模式：

| 位置 | 复用内容 | 不应照搬的部分 |
| --- | --- | --- |
| `SettingsScreen.kt:280,333` | 非首启设置区域、版本行、按钮圆角和主题 | 不把网络请求放进 Composable |
| `SettingsViewModel.kt:104` | 宝宝信息保存与已有 id 处理 | 升级保存不触发原有退出导航 |
| `ShiGuangApp.kt:38,53,93` | 应用级依赖及协程作用域组织 | 不把更新加入媒体同步快照 |
| `BaiduPanClient.kt:21,29,40,144` | OkHttp、IO 调度、响应/流关闭 | 百度 Token、域名和鉴权参数 |
| `ShareHelper.kt:24` | FileProvider URI 与临时读取权限 | 分享用 ACTION_SEND 不能代替 APK 安装 |
| `ProgressMotion.kt:32`、设计系统 6.5 节 | 已有进度样式、阶段变化和动画规则 | 不把 Long 字节计数强转为 Int |
| `AppNavigation.kt:47` | 共享页面状态和设置页参数传递 | 不创建新的全局导航方式 |

## 八、分阶段实施

### 阶段 0：资料核对与发布前提

**产出：** 确认发布仓库、版本/签名契约和允许使用的官方 API。

- 本轮已核对设置页、版本自增、签名配置、Provider、现有依赖及真实 Release 元数据。
- 已完成发布方式选择并公开当前仓库；实施发布流程前仍需确认原正式签名材料位于发布环境，不读取或提交密码。
- 实施时先阅读下方官方参考和上述代码位置，采用已确认 API。

**完成标准：** 发布来源可匿名访问的方式明确；版本码和签名能够从实际产物验证；新发布具备唯一通用 APK 与清单约定。

**防误用：** 不把已登录的 gh 读取成功当作匿名接口验证通过，不把网络限流归因为仓库仍私有，不新建密钥替代旧签名。

### 阶段 1：Release 读取与版本策略

**产出：** UpdateModels、UpdatePolicy、GitHubReleaseClient，以及集中配置。

- 按 GitHub 官方 latest 示例实现请求；读取标准字段及唯一清单。
- 实现版本码比较、旧标签有限兼容、附件精确选择、超时、缓存、限流分类。
- 为后续 UI 提供确定结果，不在该层弹窗或调用安装器。

**资料：** GitHub Release / Rate limit / Best practices 文档；`BaiduPanClient.kt:21–43`。

**完成标准：** 最新、较新、较旧、不可达、清单错误、不兼容等结果均有独立含义；版本来源可追溯。

**防误用：** 不比较原始版本字符串，不解析发布说明中的自然语言 versionCode，不从源码分支判断更新。

### 阶段 2：下载、校验与本地恢复

**产出：** ApkDownloader、ApkVerifier、UpdateStateStore、UpdateCoordinator，Application 接入。

- 实现单任务、流式下载、Long 进度、摘要、取消、候选文件完成转换。
- 实现 APK 真实版本与签名预检查，区分 debug 不兼容。
- 已完成包可恢复；中断包清理后重下；旧回调不能污染当前任务。

**资料：** Android PackageManager / SigningInfo 官方文档；现有应用作用域、HTTP 资源关闭模式。

**完成标准：** 只有校验完成的匹配 APK 能进入 ReadyToInstall；页面消失不误取消，进程结束不冒充后台继续。

**防误用：** 不把整个 APK 放内存，不把 `.part` 交给系统安装，不改媒体目录或数据库，不用 `getExternalFilesDir()`。

### 阶段 3：设置页与安装交互

**产出：** AppUpdateSection、AppUpdateViewModel、ApkInstaller，Manifest 与 Provider 变更。

- 在现有版本行下加按钮和状态，首次引导不展示。
- 完成新版说明、进度、取消、稍后安装、错误重试。
- 串联未保存设置保护、当前任务检查、未知来源授权与安装器。
- 处理旋转、系统设置返回、取消安装、缺安装器等路径。

**资料：** `SettingsScreen.kt:280–343`、`SettingsViewModel.kt:104–131`、`ShareHelper.kt:24–30`、官方安装来源权限与 FileProvider 文档。

**完成标准：** 用户能从检查走到系统安装确认；授权被拒、取消或重进页面时有可继续的状态；本地数据不被主动删除。

**防误用：** 不在重组中重复请求，不自动后台弹安装器，不把启动安装器当成功，不为升级调用原有会退出页面的保存完成事件。

### 阶段 4：发布准备工具与操作文档

**产出：** `tools/prepare-release.ps1`、发布流程文档、更新后的产品与设计说明。

- 脚本接收明确的已签名 APK 路径，使用 Android SDK 工具读取包名、版本码、版本名、minSdk 和签名。
- 校验固定包名、正式签名、非 debuggable、版本合法，再计算 SHA-256 和大小。
- 生成 `shiguang-v<版本>-release.apk`、对应 `.sha256`、`update.json` 和 Release 说明材料。
- 从 APK 读取本次版本，不从已经递增的版本文件推算。
- 首版工具只准备产物；提交、打标签、上传或发布仍按用户指令执行。
- 发布材料准备好后，创建草稿 Release，上传全部附件并核对，最后发布正式版并设为 Latest；这些外部操作须有对应授权。

**资料：** `app/build.gradle.kts:19–78,85–119`、`docs/releases/v1.0.25.md`、AGENTS.md 发布规则。

**完成标准：** Release 标签、说明、清单、APK 真实版本一致；签名缺失或错误时准备工具失败，不把未签名 APK 当正式包。

**防误用：** 不自动生成新签名，不提交私钥/密码，不上传 debug/unsigned，不反复覆盖同一已发布标签的 APK。

### 阶段 5：交付复核与授权验收

**产出：** 与本文对应的静态差异复核和实际执行记录，明确已验证与未验证部分。

- 实施后先核对调用是否匹配官方文档、任务所有权、文件映射及错误分支。
- 下方验收场景需在用户明确要求测试/验证后执行；本轮只是清单，不添加或运行测试。
- 若用户只要求“打包+安装”，按项目约定执行最新 debug 构建、安装并启动，不运行任何测试。
- 真正的 Release 覆盖升级验收需要两个版本的原正式签名 APK；debug 安装结果不能代替该证据。
- 实际安装使用届时已连接的 adb 设备；不沿用旧会话的设备选择。

**完成标准：** 每项行为有对应实现或明确的未验证标记，运行结果有事实证据；所有自动提交均禁止。

## 九、后续验收清单（本轮未执行）

1. 普通设置页版本下有按钮，首启引导无按钮；浅色、深色、大字号下布局清晰。
2. 未点击检查时无 GitHub 网络请求；快速重复点击只产生一个任务。
3. 正常新版本、相同版本、较旧版本结果正确；数字版本 `1.0.10 / 1.0.9` 比较正确。
4. GitHub 草稿/预发布不进入升级；缺清单、坏清单、多个 APK、无 APK 有明确处理。
5. 普通用户匿名读取 Release、清单与 APK 成功；登录的开发账号不参与该路径。
6. 无网络、超时、403/429、404 不显示“已是最新”；退避与缓存逻辑不重复刷请求。
7. 下载进度真实，取消停止网络和写入；磁盘不足、文件中断有可恢复提示。
8. 收起弹窗、旋转、切页不重复下载；杀进程后中断包重新下载，完整包重新校验后可安装。
9. 摘要、包名、版本码、最低系统、签名错误都不能进入安装器。
10. 未保存的宝宝信息成功保存后才能安装；保存失败保持页面；原保存返回行为仍正确。
11. 活跃导入或同步期间推迟安装；完成后可以使用已下载文件继续。
12. 首次未知来源授权的允许、拒绝、返回与重复进入均可恢复，不循环跳转。
13. 用户取消系统安装后仍可再次安装，不重复下载、不报告成功。
14. 同签名正式旧版升级新版成功，照片/视频/音频、宝宝信息、同步配置和小组件数据仍可用。
15. debug → release 签名不匹配时明确提示，不自动卸载；异常 APK 不尝试绕过。
16. Android 8 与 API 28/33/36 等安装和签名 API 分界按实际可用设备或后续获准环境验证；缺少覆盖就记录缺口。
17. 发布工具的输出版本来自 APK；缺正式签名、版本不一致、附件缺失能被发现。
18. 安装器被唤起仅记录为请求发出；升级成功通过真实已安装版本确认，旧缓存再清理。

## 十、首次上线与日常发布

首次带有“检查更新”的正式 APK，用户仍需要手动安装一次，之后才有应用内更新入口。旧版本不会因为 GitHub 上增加了新 Release 自动长出该按钮。

日常发布建议固定为：

1. 完成开发并由用户决定提交代码。
2. 在具备原正式签名的环境中构建 release APK。
3. 从实际 APK 提取版本、包名、minSdk、签名；校验并生成清单与摘要。
4. 确认新 `versionCode` 严格大于已分发的正式版本，版本名不倒退。
5. 创建对应 `vX.Y.Z` 草稿 Release，上传唯一通用 APK、`.sha256`、`update.json`，填写面向用户的更新说明。
6. 确认全部资产就绪后发布并标为 Latest。
7. 在获准验收时从普通用户网络执行匿名检查与覆盖升级验证。

初版范围为手动检查、手动下载、校验后系统安装。启动提醒、强制更新、灰度发布、差分包、静默安装、断点续传和自建下载镜像均不属于本轮建议范围。

## 十一、官方参考与 API 清单

以下为资料发现阶段的参考入口，实施前应阅读对应章节：

- [GitHub：获取最新 Release](https://docs.github.com/en/rest/releases/releases#get-the-latest-release)：`GET /repos/{owner}/{repo}/releases/latest`，正式版、附件字段、公开资源匿名读取。
- [GitHub：REST API 限流](https://docs.github.com/en/rest/using-the-rest-api/rate-limits-for-the-rest-api)：匿名每 IP 60 次/小时、403/429、`Retry-After` 与 `X-RateLimit-Reset`。
- [GitHub：REST API 最佳实践](https://docs.github.com/en/rest/using-the-rest-api/best-practices-for-using-the-rest-api#use-conditional-requests)：ETag、304、认证条件和重试行为。
- [Android：PackageManager](https://developer.android.com/reference/android/content/pm/PackageManager)：`canRequestPackageInstalls()`、`getPackageArchiveInfo()`、`getPackageInfo()`、签名 flags。
- [Android：PackageInfo](https://developer.android.com/reference/android/content/pm/PackageInfo)：已安装版本码、APK 版本及签名字段。
- [Android：SigningInfo](https://developer.android.com/reference/android/content/pm/SigningInfo)：当前签名集合与签名历史的区别。
- [Android：Settings](https://developer.android.com/reference/android/provider/Settings#ACTION_MANAGE_UNKNOWN_APP_SOURCES)：按来源授权安装应用的系统设置页。
- [Android：FileProvider](https://developer.android.com/reference/androidx/core/content/FileProvider)：受限目录、`content://` URI 和临时读取授权。
- [AOSP：Android 13 PackageInstaller Manifest](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android13-release/packages/PackageInstaller/AndroidManifest.xml)：系统安装器接收 ACTION_VIEW、content URI 和 APK MIME 的声明。
- [Android：应用专属存储](https://developer.android.com/training/data-storage/app-specific)：内部持久目录与缓存清理的区别。
- [Android：DownloadManager](https://developer.android.com/reference/android/app/DownloadManager)：仅作为替代方案的后台下载能力参考。

本计划自审重点：公开访问前提、版本文件语义、签名连续性、授权返回、任务中断、未保存设置、清单发布一致性均已纳入；首版下载的进程边界明确。仓库已公开且发布页、APK 链接可匿名访问；匿名 latest API 成功响应仍受当前网络出口限流影响。当前设备、实际 APK 签名及覆盖安装仍未验证。

## 十二、实施记录（2026-12-05）

### 已完成的代码与文档

- 设置页版本下接入 `AppUpdateSection`，覆盖手动检查、说明弹窗、下载进度、取消/收起、安装授权、错误重试和再次检查。
- 新增 `domain/update` 版本和状态模型，以及 `data/update` 的 GitHub 客户端、HTTP 地址约束、下载、校验、本地记录和应用级协调器。
- 元数据使用严格字段校验、正文大小限制、确定的附件选择、版本码判断、60 秒成功结果缓存、ETag 和限流退避。
- APK 使用内部目录、流式下载、SHA-256、真实版本/包名/最低系统/当前完整签名集合检查；文件记录原子写入，坏记录可清理后重新检查。
- 安装入口通过既有 FileProvider 和系统安装器；未保存宝宝信息可原地保存，导入/同步进行时暂缓安装；每次安装前重新校验。
- Manifest 仅增加安装来源权限，Provider 仅增加 `updates/` 目录。
- 新增 `tools/prepare-release.ps1`，从实际 APK 生成三个附件及中文说明材料。脚本使用 UTF-8 BOM 兼容 Windows PowerShell 5.1，上一正式版本码是必填参数。
- 更新产品文档、设计系统与 `docs/releases/发布流程.md`。

### 静态审查处理

- 工程规则侧发现的坏任务记录重试死循环、PowerShell 中文编码问题已修正。
- 规划覆盖侧发现的 AVAILABLE/READY 缺再次检查入口、无清单兼容范围过宽已修正。
- 对同一 release/asset/hash 再次检查时，重新校验现有 APK，成功后保持待安装状态，避免无谓重下。
- 已下载完成后重新检查遇到断网或限流，保留原安装入口和摘要，显示本次失败原因；安装前仍重新校验本地包。

### 实际执行的检查

- `:app:compileDebugKotlin` 通过，包含本轮源码、资源和 Manifest 的编译处理。
- 初次编译因 Maven 依赖 TLS 握手失败中断；处理当前构建网络后，最终以 `-Dhttp.nonProxyHosts=repo.maven.apache.org` 完成编译。未改变工程仓库地址或全局代理配置。
- PowerShell 解析器对发布脚本语法检查通过，未执行发布脚本。
- `git diff --check` 通过；版本文件仍为下一次打包 `1.0.39 / 40`，未发生自增。
- 未添加或运行测试，未下载实际更新 APK，未进行安装授权或覆盖升级设备验收；不能据编译通过宣称完整升级流程已验证。

### 后续发布前仍需满足

- 在发布环境恢复原正式签名材料，并核对实际 APK 签名。
- 用户明确要求打包、安装、验收或发布后再执行对应操作；不自动提交。
- 首个包含本功能的正式 Release 同时提供 APK、SHA-256 和 `update.json`。目前已有远端 Release 不会因为本地实现完成而自动更新。

### debug 构建与提交授权（2026-12-05）

- 用户要求“先给我个debug包，并把代码推送到github上”，授权本次代码提交及推送。
- `:app:assembleDebug` 联网补齐三个运行时依赖后构建成功；没有添加或运行测试，没有操作设备。
- 实际 APK 为 `com.shiguang.baby`、1.0.39、版本码 40，最低 API 26、目标 API 36；debug 签名校验通过。
- 本地副本：`release/debug/v1.0.39/shiguang-v1.0.39-debug.apk`，31,407,641 字节；SHA-256 为 `8f376279660fa8efde0b144459d7c74a9c7491636b0484f5e00ac153a76dbd26`。
- 版本文件自动递增为下一次构建 1.0.40 / 41。本次 debug 包不作为正式更新附件发布。
- 当前缺少 `local.properties` 的百度网盘凭据，该包的云端同步配置不完整；原正式签名文件也仍未恢复。
