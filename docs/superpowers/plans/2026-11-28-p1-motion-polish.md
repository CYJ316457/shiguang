# P1 交互动效优化实施计划

> **执行说明：** 使用 executing-plans 技能逐项实施，步骤用复选框跟踪。默认在当前会话按顺序执行；本计划本身不要求委派子代理。

**执行状态（2026-11-29）：** 已完成计划审查和 P1 实现，编译、177 项单元测试、Release 构建及单条照片样本的设备验收通过。未覆盖的压力与边界项目见文末及验证记录。

**目标：** 为多选模式、主要入口按压和页面导航增加轻柔、及时的动画反馈，保留时间轴浏览和媒体操作的流畅性。

**架构：** 动效状态留在 Compose 层，继续由现有 ViewModel 状态驱动业务。统一常用时长与按压效果，卡片保留现有手势识别，导航转场集中定义在 AppNavigation。

**技术栈：** Kotlin、Jetpack Compose Animation、Material3、Navigation Compose 2.8.5。优先使用现有依赖，不增加第三方动画库。

**范围依据：** 本轮覆盖动效审查中的三个 P1：多选模式、按压反馈、页面转场。时间轴增删补位、密度变化、同步进度、共享元素预览属于后续工作。

---

## 一、动效规格

| 场景 | 目标效果 | 参数起点 |
|---|---|---|
| 多选顶栏 | Logo 与已选数量淡入淡出，标题最多移动 6dp；左右按钮区域淡入淡出 | 180ms，保持顶栏高度 |
| 多选底栏 | 从下方进入并淡入，退出反向 | 进入 200ms，退出 160ms |
| 多选标记 | 模式切换时淡入淡出；选中颜色平滑变化，勾号轻微放大落定 | 显隐 140ms，颜色 140ms，勾号 0.85 → 1 |
| 已选数量 | 只切换数字，不推动整行文字 | 120ms，短距离垂直变化 |
| 顶部主要图标 | 按下缩小，松开恢复 | 缩放到 0.95，按下 80ms、恢复 140ms |
| 上传选项 | 选项行保持原尺寸，图标按压缩小；保留原有点击反馈 | 图标缩放到 0.95 |
| 媒体卡片 / 缩略图 | 按下轻微缩小，松开或手势取消后恢复 | 缩放到 0.98，按下 80ms、恢复 140ms |
| 常规页面前进 | 新页从右侧进入，原页向左退出约四分之一宽度 | 240ms，FastOutSlowInEasing |
| 常规页面返回 | 当前页向右退出，下层页从左侧四分之一宽度恢复 | 240ms，FastOutSlowInEasing |
| 媒体预览 | 进入和返回均短淡入淡出，避免大幅移动媒体 | 180ms |
| 首启引导跳转 | 短淡入淡出，避免把首次配置表现为普通页面前进 | 150ms |

以上参数作为第一版基准，设备验收时只在这些局部调整。缩放默认不超出 1，减少贴纸边缘被裁切以及列表视觉晃动。

## 二、文件分工

所有源码路径均相对 `app/src/main/java/com/shiguang/baby/`。

| 文件 | 变更责任 |
|---|---|
| 新建 `ui/theme/Motion.kt` | 定义常用动效时长与缩放比例 |
| 新建 `ui/components/PressFeedback.kt` | 提供只负责绘制缩放的按压 Modifier，不接管点击业务 |
| 新建 `ui/components/SelectionCount.kt` | 固定数字槽宽、数字切换和完整读屏语义 |
| `ui/components/TopBar.kt` | 多选顶栏过渡、数量动画、顶部图标按压 |
| `ui/home/HomeScreen.kt` | 多选底栏显隐动画 |
| `ui/home/TimelineControls.kt` | 底栏数字变化，保留原有删除按钮可用规则 |
| `ui/home/TimelineCard.kt` | 单卡按压、多选标记、选中边框动画 |
| `ui/home/DayGroupCard.kt` | 缩略图及“更多”按压、多选标记显隐 |
| `ui/upload/UploadActionSheet.kt` | 上传选项图标按压 |
| `ui/navigation/AppNavigation.kt` | 常规页面、预览、首启引导的转场 |
| `docs/design/DESIGN_SYSTEM.md` | 记录实际落地的 P1 动效规则 |
| 新建 `docs/superpowers/verification/p1-motion-polish.md` | 记录构建、设备、手势与性能验收结果 |

不修改数据库、同步协议、媒体导入、播放策略和版本管理逻辑。

## 三、实施任务

### 任务 1：统一动效参数和按压绘制能力

**涉及文件：** 新建 `ui/theme/Motion.kt`、`ui/components/PressFeedback.kt`。

- [x] 提取规格表中的共用参数，例如 `PressInMillis = 80`、`PressOutMillis = 140`、`SelectionMillis = 180`、`NavigationMillis = 240`，避免不同入口各自写一套时长。
- [x] 定义绘制层接口 `@Composable fun Modifier.pressFeedback(pressed: Boolean, pressedScale: Float): Modifier`，内部用 `animateFloatAsState` 和 `graphicsLayer` 更新缩放，不改变测量尺寸和触摸区域。
- [x] 使用 `tween` 实现有限动画，沿用 Compose 系统动效时长缩放；不增加轮询系统设置或永久运行的动画。
- [x] 编译验证公共组件可被现有 UI 引用。

**实现要点：** 点击何时发生仍由调用方决定。这个 Modifier 不包含 `clickable` 或额外手势监听，防止与现有长按、滚动和双指操作重复消费事件。

### 任务 2：多选模式过渡

**涉及文件：** `ui/components/TopBar.kt`、`ui/home/HomeScreen.kt`、`ui/home/TimelineControls.kt`、`ui/home/TimelineCard.kt`、`ui/home/DayGroupCard.kt`。

- [x] 用 `AnimatedContent(targetState = selectionMode)` 分别处理顶栏标题、导航图标和操作区域；内容从动画传入的目标状态读取，顶栏容器保持固定高度。
- [x] 将“已选”“数字”“项”拆为稳定排列的文本；对数字使用短距离切换。顶栏和底栏文字保持原有含义，删除数量和可用状态继续读取实时选择结果。
- [x] 退出中的旧按钮在业务状态不再匹配时禁止响应；快速进入、退出时，避免过渡层残留按钮触发删除或退出操作。
- [x] 用 `AnimatedVisibility` 包裹多选底栏，使用 `slideInVertically + fadeIn` 与反向退出；完成退出动画后再移除内容。
- [x] 在单卡和分组缩略图中用 `AnimatedVisibility` 控制选框显隐；选中底色、边框颜色使用 `animateColorAsState`，勾号使用短淡入和 0.85 → 1 缩放。
- [x] 选中动画只随用户选择变化触发；卡片滚动重新进入 composition 时直接显示既有选中状态，避免重复弹跳。
- [x] 设备核验长按菜单 → 多选 → 点选 → 全选 → 取消 → 批量删除确认及取消，检查最终布局及底栏安全间距。过渡中间帧与大数据滚动性能另列待验。

**验收：** 连续快速切换 10 次没有顶栏重叠、底栏残留、选中数错位或重复业务事件；数量覆盖 0、1、9、10、99、100；大字号下仍可操作。

### 任务 3：主要图标和上传选项按压反馈

**涉及文件：** `ui/components/TopBar.kt`、`ui/upload/UploadActionSheet.kt`。

- [x] 顶栏设置、添加、更多、退出多选、全选等 `IconButton` 使用各自的 `MutableInteractionSource`，通过 `collectIsPressedAsState()` 驱动图标缩放。
- [x] 保留按钮原有点击区域、语义、禁用规则与 Material3 ripple；只缩放图标绘制层。
- [x] 上传选项将同一个 interactionSource 传入原有 `clickable`，仅缩放其媒体图标，文字和整行点击范围保持稳定。
- [ ] 手工核验按住、拖出、松开、打开弹层后返回以及禁用状态，确认缩放不会卡在按下状态、一次点击只触发一次操作。

**验收：** 图标按下即可见反馈，滑出取消时恢复；没有为了播放动画而延迟打开页面或媒体选择器。

### 任务 4：媒体卡片和“更多”按压反馈

**涉及文件：** `ui/home/TimelineCard.kt`、`ui/home/DayGroupCard.kt`。

- [x] 单卡和分组缩略图保留现有 `detectTapGestures` 的 `onTap`、`onLongPress`，在同一识别器的 `onPress` 内设置局部按压状态，使用 `tryAwaitRelease()` 等待结束，并在 `finally` 中复位。
- [x] 按压状态按媒体 id 保存；手势被取消、媒体被移除、`enableLongPress` 或模式变化导致识别器重启时，都应能回到正常缩放。
- [x] 对显示媒体的容器调用 `pressFeedback(pressed, 0.98f)`；列表轨道、日期标签、点击区域和菜单定位测量保持稳定。
- [x] 分组“更多”入口补上同样的取消和恢复行为，维持现有弹窗打开逻辑。
- [ ] 实测长按菜单坐标、上下滚动、双指捏合、多选点击，以及快速点击打开预览再返回；发现手势冲突时先修正消费与取消逻辑。

**验收：** 上下滚动与捏合时无粘滞缩放、无误点；长按只弹一次菜单、松手不额外打开预览；返回后卡片比例正常。保持现有列表进场动画关闭、缩略图 crossfade 关闭的性能策略。

### 任务 5：页面转场

**涉及文件：** `ui/navigation/AppNavigation.kt`。

- [x] 在 `NavHost` 配置 `enterTransition`、`exitTransition`、`popEnterTransition`、`popExitTransition`，使用规格表的 240ms 横向前进和返回效果。
- [x] 通过 `initialState.destination.route` 与 `targetState.destination.route` 判定特殊路径；任一端是 `Routes.PREVIEW` 时，双方均使用 180ms 淡入淡出，避免一边横移、一边淡入。
- [x] 任一端是 `Routes.ONBOARDING` 时，双方均使用 150ms 淡入淡出；原有 `popUpTo`、`launchSingleTop`、状态驱动引导逻辑保持原样。
- [x] 核验首页 ↔ 设置、设置 ↔ 头像选择、设置 ↔ 百度同步、设置 ↔ 面对面同步、首页/设置 ↔ 长图分享、首页 ↔ 预览。
- [ ] 核验首次配置完成、未完成配置返回受限、媒体播放中返回、系统返回键与返回手势。常规返回方向须与前进相反；不额外承诺当前导航版本未提供的预测性返回能力。

**验收：** 没有白屏、重复页面、栈层级变化或返回后列表滚动位置丢失；媒体加载和播放不等待动画结束。共享元素转场不纳入本轮。

### 任务 6：构建、设备验收与文档

**涉及文件：** `docs/design/DESIGN_SYSTEM.md`、`docs/superpowers/verification/p1-motion-polish.md`。

- [x] 在 ASCII subst 路径运行编译与现有单元测试，保存实际结果。本轮为纯表现层变更，不新增只检查动画常量、镜像实现的 JVM 测试。
- [x] 如设备或模拟器工具可用，先通过 `device_list` / `device_open` 连接测试设备，再执行交互验收；无可用设备时明确记录待验项，不把源码检查写成真机通过。
- [ ] 用同一设备、同一构建类型和同一组至少 1,000 条记录比较改动前后连续滚动、多选与捏合的表现；只有观察到卡顿或无法判断时，再抓 System Trace 定位。
- [x] 覆盖浅色、深色、大字号、动画时长缩放 1× 和 0×。0× 下直接到最终状态，页面可返回、点击与长按均可正常完成。
- [x] 更新设计文档第 6 节：写入落地的 P1 规格，并说明历史列表逐项进场方案当前未启用，避免与代码性能策略冲突。
- [x] 记录完成范围、实际设备、自动化结果、手势验收结果与未验证项；逐项检查差异后再汇报实现结果。

**PowerShell 验证命令：**

```powershell
# 先检查 S: 是否已映射到当前工作副本；若已占用且不是本项目，改用其他空闲盘符。
subst
# 以下映射命令仅在 S: 空闲时执行；隔离工作副本时使用该副本的真实目录。
subst S: 'C:\AI\giuhub\拾光'
$env:JAVA_HOME='C:\AI\Android\JDK'
$env:ANDROID_HOME='C:\AI\Android\SDK'
Set-Location S:\
.\gradlew.bat --no-daemon :app:compileDebugKotlin :app:testDebugUnitTest
```

预期：`BUILD SUCCESSFUL`，现有单元测试通过。上述任务不触发打包版本自增；如设备安装需要另行 `assembleDebug`，应保留并说明自动产生的 `version.properties` 变更。

## 四、执行顺序与提交建议

顺序：任务 1 → 任务 2 → 任务 3 → 任务 4 → 任务 5 → 任务 6。

实现时按独立可回退的范围组织提交，提交说明使用中文：

1. `优化：增加多选模式过渡动画`
2. `优化：增加主要入口和媒体卡片按压反馈`
3. `优化：统一页面前进与返回转场`
4. `文档：补充 P1 动效规范与验收记录`

## 五、审查结论与实施调整

计划审查后已按用户授权执行，工作分支为 `feat/p1-motion-polish`。实现及复核未发现阻塞项，补充了以下约束：

1. 顶栏退出中的按钮禁用并检查实时模式；同步状态指示器移到过渡容器外，避免重复循环动画。
2. 底栏同时展开/收起高度，随 Scaffold 可用高度变化；设备截图发现底部间距不足后补入 `navigationBarsPadding()`。
3. 媒体卡片只缩放内层内容，外层菜单坐标、触摸区域和原手势识别器保持稳定。
4. 代码复核发现品牌字体的“0”比“8”更宽。数量组件改为测量 0～9 的最大宽度，使用等宽数字特性及固定槽宽，覆盖常见三位数量。
5. 特殊导航路径同时检查起点和终点，双方统一淡入淡出。

已验证：0/1 点选、全选、删除确认取消、退出多选、连续 10 次进入/退出、浅色与深色、大字号、系统动画 1×/0×、照片预览、主要页面往返、上传照片选择器返回、双指切换密度。

待扩展验收：过渡帧内连续操作、多位数量（9/10/99/100 等）、长列表滚动与选中项回收、分组缩略图/更多、拖出按钮取消、视频播放返回、首启引导和系统返回手势。现有模拟器仅一条照片，未执行千条数据前后性能对比，不能据此声称帧率提升。

完整结果见 [P1 动效验证记录](../verification/p1-motion-polish.md)。按用户确认，集成目标为主分支 `main` 并推送至 GitHub；打包触发的版本自增已保留，APK 发布另行处理。
