# 当日媒体弹窗展示（替代查看更多跳转页）

## Goal

当前主页时间轴中，同一天媒体超过 8 条时，点击"更多"格会跳转到一个独立的 `DayDetailScreen` 页面展示当天全部媒体。本次需求将其改为**点击后在主页弹出对话框/弹窗展示当天所有媒体**，不再跳转新页面。

## Background（当前实现）

| 关注点 | 位置 |
|------|------|
| 8 格上限 + "更多"格渲染 | `app/src/main/java/com/shiguang/baby/ui/home/DayGroupCard.kt`（`GRID_MAX_CELLS=8`，`showMore` 逻辑 line 83-88，`MoreThumb` line 330-358） |
| `onClickMore` 接线 → `onOpenDayDetail(dayKey)` | `HomeScreen.kt` line 378-382；`onOpenDayDetail` 参数声明 line 73 |
| 跳转路由 `day/{dayKey}` | `AppNavigation.kt` line 30, 34, 80-83（home→navigate）；line 145-158（destination composable） |
| 独立详情页 | `ui/home/DayDetailScreen.kt`（3 列 `LazyVerticalGrid` + 长按编辑/删除菜单 + 删除确认弹窗） |
| ViewModel 当日数据 | `HomeViewModel.mediaForDay(dayKey)` line 590-604（返回当天全部 `MediaItem`，未截断） |

关键点：
- 当日数据来源 `mediaForDay()` 已在 `HomeViewModel` 中实现，弹窗可直接复用，无需改动 ViewModel 数据层。
- 现有 `DayDetailScreen` 的交互（长按编辑/删除、删除确认、缩略图点击进预览）在弹窗中需保持一致。

## Requirements

### 1. 交互变更
- 点击主页 `DayGroupCard` 的"更多"格（`MoreThumb`）后，**不再导航**到 `DayDetailScreen`，改为在主页弹出**对话框/弹窗**展示当天全部媒体。
- 弹窗标题展示相对时间描述（如"宝宝 X 岁 X 个月"）+ 日期 + 条数，与原 `DayDetailScreen` TopAppBar 一致。
- 弹窗内点击缩略图 → 进入预览页（`onOpenPreview(mediaId)`），与原详情页行为一致。
- 弹窗内长按缩略图 → 弹出编辑/删除下拉菜单，与原详情页行为一致。
- 删除确认弹窗（`AlertDialog`）在主页层级继续工作。
- 非选择模式下才触发弹窗（与现有 `if (!uiState.selectionMode)` 判断一致）。

### 2. 弹窗 UI
- 使用 Material3 对话框组件（`AlertDialog` 或 `BasicAlertDialog` / `Dialog`）承载内容。
- 内容区使用与原详情页一致的 3 列网格（`LazyVerticalGrid` + `GridCells.Fixed(3)`）。
- 缩略图样式（圆角、比例、视频播放图标、音频占位图）复用现有 `DayDetailThumb` / `DayDetailThumbContent`。
- 弹窗可滚动，支持当天媒体数量较多时正常浏览。
- 关闭方式：点击外侧 / 返回键 / 关闭按钮。

### 3. 代码复用与重构
- 将 `DayDetailScreen` 中的网格内容、缩略图、长按菜单逻辑抽取为可复用组件（如 `DayMediaGrid`、`DayMediaThumb`），供弹窗复用。
- 弹窗状态（当前展开的 `dayKey`）由 `HomeScreen` 持有（`remember { mutableStateOf<String?>(null) }`）或下沉到 `HomeViewModel`。
- `HomeViewModel` 已有的 `mediaForDay()`、`onLongPressMedia`、`requestEdit`、`requestDelete`、`confirmDelete`、`cancelDelete` 等方法直接复用，不重复实现。

### 4. 移除跳转页（可选，建议）
- 若 `DayDetailScreen` 不再被任何路由引用，则：
  - 从 `AppNavigation.kt` 移除 `DAY_DETAIL` 路由常量、`dayDetail()` builder、home 的 `onOpenDayDetail` 接线、destination composable 注册。
  - 移除 `HomeScreen` 的 `onOpenDayDetail` 参数。
  - 删除 `DayDetailScreen.kt` 文件（或保留组件供弹窗复用，视抽取情况而定）。
- 若未来仍可能需要独立页（如大屏/横屏），可保留路由但默认不导航——**默认建议直接移除以避免死代码**。

## Acceptance Criteria

- [ ] 主页某天媒体 >8 条时，点击"更多"格弹出弹窗，展示当天全部媒体（不跳转页面）。
- [ ] 弹窗标题展示相对时间 + 日期 + 条数。
- [ ] 弹窗内点击缩略图能进入预览页。
- [ ] 弹窗内长按缩略图能弹出编辑/删除菜单。
- [ ] 点击删除后，主页层级出现删除确认 `AlertDialog`，确认后媒体从时间轴消失。
- [ ] 选择模式下点击"更多"格不触发弹窗（与现有逻辑一致）。
- [ ] 弹窗可通过返回键 / 点击外侧 / 关闭按钮关闭。
- [ ] `HomeViewModel` 数据层无改动（`mediaForDay` 等方法直接复用）。
- [ ] 已移除 `DayDetailScreen` 路由与跳转接线（或明确保留并说明原因）。
- [ ] 构建通过：`./gradlew.bat assembleDebug` 成功。

## Notes

- 弹窗内 `LazyVerticalGrid` 需给定固定高度或 `Dialog` 内约束高度，避免无限高度异常。
- 长按菜单的 `DropdownMenu` 偏移依赖父容器坐标定位，从 `DayDetailScreen` 迁移时注意 `onGloballyPositioned` 逻辑保持一致。
- 缩略图加载使用 Coil `AsyncImage`，与现有实现一致。
- 设计风格遵循 `AGENTS.md`：品牌色 `#FF7C8C`，背景 `#F8F9FA`，Material3 + Compose。
