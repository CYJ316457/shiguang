# 首页高正可爱手绘视觉统一设计

| 项目 | 内容 |
|------|------|
| 日期 | 2026-07-13 |
| 范围 | 首页（含其直接弹出的上传入口相关图标复用） |
| 风格 | 精致贴纸手绘风 |
| 路线 | A：统一图标系统 + 关键插画 |
| 状态 | 设计已确认，待实现计划 |

## 1. 背景与目标

当前首页视觉不统一：

- 已有可爱贴纸资源：`ic_app_logo`、`ic_media_photo/gallery/video/audio`
- 顶部栏仍大量使用 Material 默认图标
- 出生日、空状态、播放按钮仍使用 Emoji / 字符（🎂 / ✨➕ / ▶）
- 时间轴点线为代码绘制，缺少与贴纸系统一致的质感

目标：把首页做成「现代精致底层 + 精致贴纸手绘点缀」的统一视觉，功能清晰、可爱高正、不幼稚、不喧宾夺主。

## 2. 风格规范

### 2.1 总体气质

- 圆润友好比例
- 粗但柔和的描边，允许轻微手绘不规则感
- 粉彩填充 + 柔和高光
- 少量粉色腮红 / 小星星 / 丝带点缀
- 透明背景，无底板、无文字水印、无厚重投影

### 2.2 配色约束

- 品牌交互：`#FF7C8C`
- 背景：`#F8F9FA`
- 照片：`#4CAF50`
- 视频：`#5C6BC0`
- 音频：`#FFA726`
- 功能图标主色：温暖粉 / 暖灰描边 + 粉彩填充，保证 24dp 可识别

### 2.3 不做的事

- 不把首页铺满贴纸装饰
- 不引入新的 Emoji 作为图标
- 不改动业务逻辑与时间轴排序
- 不重做头像预选 10 张（已完成，仅作风格参考）

## 3. 资产清单与优先级

### 3.1 P0 必做

| 资产 | 现状 | 目标 |
|------|------|------|
| 顶部栏功能图标 | Material Icons | 手绘贴纸功能图标组 |
| 播放按钮 | 文本 `▶` | 统一贴纸播放钮 |
| 出生日 | 🎂 Emoji | `ic_illust_birth` 手绘插画 |
| 空状态 | ✨➕ 文案 | `ic_illust_empty_home` + 引导文案 |

顶部栏功能图标至少覆盖：

- 设置
- 添加
- 筛选
- 日历 / 月份索引
- 密度
- 分享
- 更多
- 关闭
- 全选
- 删除

### 3.2 P1 统一增强

| 资产 | 处理 |
|------|------|
| `ic_media_photo/gallery/video/audio` | 按统一描边/高光规范微调，主体可保留 |
| `ic_app_logo` | 风格偏差时微调，中文「拾光」不可改错 |
| 时间轴圆点 / 竖线 | 圆点可轻微贴纸质感；竖线保持克制渐变 |

### 3.3 本轮不做

- 设置页 / 同步页 / 分享页全量换肤
- 上传 ActionSheet 单独插画页（可复用媒体图标）
- 头像预选重绘

## 4. 资源命名与规格

### 4.1 命名

- 功能图标：`ic_action_settings`、`ic_action_add`、`ic_action_filter`、`ic_action_calendar`、`ic_action_density`、`ic_action_share`、`ic_action_more`、`ic_action_close`、`ic_action_select_all`、`ic_action_delete`
- 播放：`ic_action_play`
- 插画：`ic_illust_birth`、`ic_illust_empty_home`
- 媒体：继续 `ic_media_*`
- Logo：继续 `ic_app_logo`

### 4.2 规格

- 功能图标：512×512 RGBA PNG（或等价 vector），UI 显示 24–28dp
- 播放按钮：512×512，UI 叠加于缩略图中心，约 28–36dp
- 插画：建议 1024 边长内，透明背景；出生日偏方形，空状态可略横向
- 统一 `ContentScale.Fit`，圆形裁切仅用于头像，不用于功能图标

## 5. 组件替换方案

### 5.1 TopBar

- `ShiGuangTopBar` 中 Material `Icons.*` 全部替换为 `painterResource(R.drawable.ic_action_*)`
- Logo 继续 `ic_app_logo`
- 多选模式文案「已选 N 项」保留，不显示 Logo

### 5.2 媒体卡片 / 日聚合

- `MediaCard`、`DayGroupCard`、`DayDetail` 中播放 `▶` 替换为 `ic_action_play`
- 媒体类型标记继续 `MediaTypeIcon`，必要时微调资源

### 5.3 出生日

- `BirthMarker` 去掉 🎂
- 顶部增加 `ic_illust_birth`
- 文案保留：「{宝宝名}的出生日」+ 日期 + 「从这里开始记录时光…」
- 时间轴标签「🎂 出生日」改为纯文案或轻图标，不再依赖 Emoji

### 5.4 空状态

- 无媒体时展示 `ic_illust_empty_home`
- 文案建议：「还没有记录哦」+ 「点右上角添加，留下宝宝的第一个瞬间」
- 去掉 ✨ / ➕ 字符依赖；添加动作仍指向现有右上角添加按钮

### 5.5 上传入口

- `UploadActionSheet` 继续复用 `ic_media_*`
- 若 P1 微调媒体图标，上传入口自动受益

## 6. 生成与接入流程

1. 用 Agnes 按统一 prompt 生成功能图标 / 插画候选
2. 人工筛选：小尺寸识别度、描边一致性、无文字无水印
3. 压缩到合理体积后放入 `app/src/main/res/drawable/`
4. 代码替换引用，删除首页 Emoji / Material 默认图标依赖
5. 模拟器验收：有内容 / 无内容 / 多选 / 视频缩略图 四种状态

推荐 prompt 关键词：

> cute hand-drawn sticker icon, soft pastel, thick soft outline, slight imperfect charm, transparent background, no text, no watermark, high clarity at small size

## 7. 验收标准

- 首页顶部到空状态，不再出现 Material 默认灰图标与 🎂 / ▶ / ✨ 字符图标
- 24dp 功能图标可识别，不糊、不脏、不抢主色
- 出生日与空状态有明确手绘主视觉，但不压过真实媒体内容
- 与现有媒体贴纸、头像预选风格一致
- 不引入业务回归：添加、筛选、月份索引、密度、分享、多选删除均可用

## 8. 风险与控制

- **小尺寸识别失败**：功能图标优先图形语义，少装饰；必要时减腮红/星星
- **风格漂移**：先定 1 套母版（添加 + 设置 + 播放），其余同母版批量生成
- **包体积**：PNG 控制在合理大小；插画不超过 2 张主图
- **过度可爱**：坚持「精致贴纸」而非「满屏手账」

## 9. 后续实现顺序（供 writing-plans）

1. 产出并入库 P0 图标/插画资源
2. 替换 TopBar 功能图标
3. 替换播放按钮
4. 重画出生日 / 空状态组件
5. P1 微调媒体图标与 Logo
6. 时间轴点线微增强
7. 构建安装与四态验收
