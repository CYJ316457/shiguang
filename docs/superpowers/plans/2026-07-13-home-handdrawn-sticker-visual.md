# 首页高正可爱手绘视觉统一 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 把首页顶部栏、播放钮、出生日、空状态统一成精致贴纸手绘风，去掉 Material 默认图标与 Emoji/字符图标。

**Architecture:** 先用 Agnes 按统一风格生成功能图标与关键插画，压缩入库到 `drawable`；再通过统一资源映射替换 `TopBar` / 媒体卡片 / `BirthMarker` / 空状态中的 Material Icons 与字符图标；媒体色与时间轴业务逻辑保持不变。

**Tech Stack:** Kotlin + Jetpack Compose、Agnes Image 2.1 Flash、PNG drawable、现有 `MediaIcons` 映射模式

**Spec:** `docs/superpowers/specs/2026-07-13-home-handdrawn-sticker-visual-design.md`

**Note:** 当前工作区不是 git 仓库；若后续初始化 git，再按 commit 步骤提交。本计划的验收以构建安装 + 模拟器四态检查为准。单元测试对纯资源替换收益低，本计划用「资源存在性检查 + 源码无残留引用 + 真机/模拟器目视验收」代替强行 TDD。

---

## File map

| 文件 | 职责 |
|------|------|
| `app/src/main/res/drawable/ic_action_*.png` | 顶部栏/操作功能图标 |
| `app/src/main/res/drawable/ic_action_play.png` | 视频播放贴纸钮 |
| `app/src/main/res/drawable/ic_illust_birth.png` | 出生日插画 |
| `app/src/main/res/drawable/ic_illust_empty_home.png` | 空状态插画 |
| `app/src/main/res/drawable/ic_media_*.png` | P1 媒体图标微调（可选覆盖） |
| `app/src/main/res/drawable/ic_app_logo.png` | P1 Logo 微调（可选覆盖） |
| `app/src/main/java/com/shiguang/baby/ui/components/ActionIcons.kt` | 功能图标资源映射 + 可复用 `ActionIcon` |
| `app/src/main/java/com/shiguang/baby/ui/components/TopBar.kt` | 替换 Material Icons |
| `app/src/main/java/com/shiguang/baby/ui/home/MediaCard.kt` | 替换播放 `▶` |
| `app/src/main/java/com/shiguang/baby/ui/home/DayGroupCard.kt` | 替换播放 `▶` |
| `app/src/main/java/com/shiguang/baby/ui/home/DayDetailScreen.kt` | 替换播放 `▶` |
| `app/src/main/java/com/shiguang/baby/ui/home/EditMediaSheet.kt` | 替换播放 `▶`（同源预览） |
| `app/src/main/java/com/shiguang/baby/ui/home/BirthMarker.kt` | 出生日插画 |
| `app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt` | 空状态插画 + 出生日轨标签去 Emoji |
| `docs/design/DESIGN_SYSTEM.md` | 同步设计系统说明 |

---

### Task 1: 生成并入库 P0 功能图标

**Files:**
- Create: `app/src/main/res/drawable/ic_action_settings.png`
- Create: `app/src/main/res/drawable/ic_action_add.png`
- Create: `app/src/main/res/drawable/ic_action_filter.png`
- Create: `app/src/main/res/drawable/ic_action_calendar.png`
- Create: `app/src/main/res/drawable/ic_action_density.png`
- Create: `app/src/main/res/drawable/ic_action_share.png`
- Create: `app/src/main/res/drawable/ic_action_more.png`
- Create: `app/src/main/res/drawable/ic_action_close.png`
- Create: `app/src/main/res/drawable/ic_action_select_all.png`
- Create: `app/src/main/res/drawable/ic_action_delete.png`
- Create: `app/src/main/res/drawable/ic_action_play.png`
- Create (temp): `.zcode/generated/home-icons/`

- [ ] **Step 1: 准备输出目录**

```bash
mkdir -p "/c/AI/giuhub/拾光/.zcode/generated/home-icons"
mkdir -p "/c/AI/giuhub/拾光/app/src/main/res/drawable"
```

- [ ] **Step 2: 用 Agnes 批量生成 11 个功能图标**

对每个图标使用统一母版 prompt，再追加语义主体：

```text
Cute hand-drawn sticker app icon for a baby growth album, refined kawaii sticker style,
soft pastel colors, thick soft outline, slight imperfect hand-drawn charm, soft highlight,
transparent background, no text, no watermark, no heavy shadow, clear silhouette at 24dp,
centered subject, square composition
```

| 文件 stem | 主体语义 |
|-----------|----------|
| `ic_action_settings` | round soft gear |
| `ic_action_add` | rounded plus in soft circle |
| `ic_action_filter` | rounded funnel / filter |
| `ic_action_calendar` | soft calendar page |
| `ic_action_density` | stacked soft cards / list density |
| `ic_action_share` | three dots connected share |
| `ic_action_more` | vertical three soft dots |
| `ic_action_close` | soft rounded X |
| `ic_action_select_all` | soft checklist / select all |
| `ic_action_delete` | soft trash can |
| `ic_action_play` | rounded play triangle in soft circle |

生成脚本参考（PowerShell/Python 均可，沿用 agnes_image.py）：

```bash
python "C:/Users/C/.codex/skills/agnes-image/scripts/agnes_image.py" \
  --prompt "<母版 + 主体>" \
  --size 1024x1024 \
  --format url \
  --output "C:/AI/giuhub/拾光/.zcode/generated/home-icons" \
  --timeout 180
```

- [ ] **Step 3: 压缩为 512×512 并写入 drawable**

```python
from pathlib import Path
from PIL import Image
src = Path(r"C:/AI/giuhub/拾光/.zcode/generated/home-icons")
dst = Path(r"C:/AI/giuhub/拾光/app/src/main/res/drawable")
names = [
  "ic_action_settings","ic_action_add","ic_action_filter","ic_action_calendar",
  "ic_action_density","ic_action_share","ic_action_more","ic_action_close",
  "ic_action_select_all","ic_action_delete","ic_action_play"
]
for name in names:
    # 选择对应候选图后 resize 保存
    img = Image.open(src / f"{name}_raw.png").convert("RGBA").resize((512,512), Image.Resampling.LANCZOS)
    img.save(dst / f"{name}.png", format="PNG", optimize=True)
```

- [ ] **Step 4: 资源存在性检查**

```bash
ls "/c/AI/giuhub/拾光/app/src/main/res/drawable"/ic_action_*.png
```

Expected: 11 个文件，每个体积 > 5KB，且肉眼可识别主体。

- [ ] **Step 5: 可选提交**

```bash
# 若仓库已初始化
git add app/src/main/res/drawable/ic_action_*.png
git commit -m "assets: add hand-drawn home action icons"
```

---

### Task 2: 生成并入库 P0 插画（出生日 + 空状态）

**Files:**
- Create: `app/src/main/res/drawable/ic_illust_birth.png`
- Create: `app/src/main/res/drawable/ic_illust_empty_home.png`
- Create (temp): `.zcode/generated/home-illust/`

- [ ] **Step 1: 生成出生日插画**

Prompt:

```text
Cute hand-drawn sticker illustration of a soft birthday cake with tiny candle and one small balloon,
refined kawaii sticker style for a baby growth album, soft pastel pink and cream, thick soft outline,
slight imperfect charm, transparent background, no text, no watermark, centered, not too busy
```

- [ ] **Step 2: 生成空状态插画**

Prompt:

```text
Cute hand-drawn sticker illustration of an empty photo album moment: soft blank polaroid frame with
tiny heart and star, inviting and gentle, refined kawaii sticker style, soft pastel colors,
thick soft outline, transparent background, no text, no watermark, not crowded
```

- [ ] **Step 3: 压缩入库**

```python
from pathlib import Path
from PIL import Image
dst = Path(r"C:/AI/giuhub/拾光/app/src/main/res/drawable")
for name, src_path in {
  "ic_illust_birth": r"C:/AI/giuhub/拾光/.zcode/generated/home-illust/birth.png",
  "ic_illust_empty_home": r"C:/AI/giuhub/拾光/.zcode/generated/home-illust/empty.png",
}.items():
    img = Image.open(src_path).convert("RGBA")
    img.thumbnail((1024, 1024), Image.Resampling.LANCZOS)
    img.save(dst / f"{name}.png", format="PNG", optimize=True)
```

- [ ] **Step 4: 检查资源**

```bash
ls -la "/c/AI/giuhub/拾光/app/src/main/res/drawable"/ic_illust_*.png
```

Expected: 2 个文件存在，透明背景，无文字。

---

### Task 3: 新增 ActionIcons 映射组件

**Files:**
- Create: `app/src/main/java/com/shiguang/baby/ui/components/ActionIcons.kt`

- [ ] **Step 1: 写入统一映射**

```kotlin
package com.shiguang.baby.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.shiguang.baby.R

object ActionIcons {
    @DrawableRes val settings = R.drawable.ic_action_settings
    @DrawableRes val add = R.drawable.ic_action_add
    @DrawableRes val filter = R.drawable.ic_action_filter
    @DrawableRes val calendar = R.drawable.ic_action_calendar
    @DrawableRes val density = R.drawable.ic_action_density
    @DrawableRes val share = R.drawable.ic_action_share
    @DrawableRes val more = R.drawable.ic_action_more
    @DrawableRes val close = R.drawable.ic_action_close
    @DrawableRes val selectAll = R.drawable.ic_action_select_all
    @DrawableRes val delete = R.drawable.ic_action_delete
    @DrawableRes val play = R.drawable.ic_action_play
}

@Composable
fun ActionIcon(
    @DrawableRes iconRes: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    Image(
        painter = painterResource(iconRes),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}
```

- [ ] **Step 2: 编译确认资源 ID 可解析**

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
cd "/c/AI/giuhub/拾光"
./gradlew.bat :app:compileDebugKotlin
```

Expected: `BUILD SUCCESSFUL`

---

### Task 4: 替换 TopBar Material Icons

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/components/TopBar.kt`

- [ ] **Step 1: 增加 import，删除不再使用的 `Icons.*` import（保留若仍需要则不动）**

在 `TopBar.kt` 顶部增加：

```kotlin
import androidx.compose.foundation.layout.size
import com.shiguang.baby.ui.components.ActionIcon
import com.shiguang.baby.ui.components.ActionIcons
```

- [ ] **Step 2: 替换 navigationIcon / actions 中的每个 Icon**

把以下位置从 `Icon(imageVector = Icons.Default.X, ...)` 改为 `ActionIcon`：

```kotlin
// 退出多选
ActionIcon(
    iconRes = ActionIcons.close,
    contentDescription = "退出多选",
    modifier = Modifier.size(22.dp)
)

// 设置
ActionIcon(
    iconRes = ActionIcons.settings,
    contentDescription = "设置",
    modifier = Modifier.size(22.dp)
)

// 全选
ActionIcon(
    iconRes = ActionIcons.selectAll,
    contentDescription = "全选",
    modifier = Modifier.size(22.dp)
)

// 删除（TextButton 内）
ActionIcon(
    iconRes = ActionIcons.delete,
    contentDescription = null,
    modifier = Modifier.size(18.dp)
)

// 更多
ActionIcon(
    iconRes = ActionIcons.more,
    contentDescription = "更多操作",
    modifier = Modifier.size(22.dp)
)

// DropdownMenu leadingIcon 四项
ActionIcon(ActionIcons.filter, null, Modifier.size(20.dp))
ActionIcon(ActionIcons.calendar, null, Modifier.size(20.dp))
ActionIcon(ActionIcons.density, null, Modifier.size(20.dp))
ActionIcon(ActionIcons.share, null, Modifier.size(20.dp))

// 添加
ActionIcon(
    iconRes = ActionIcons.add,
    contentDescription = "添加",
    modifier = Modifier.size(24.dp)
)
```

注意：删除按钮的红色语义可通过外层文案颜色保持；图标本身用贴纸原色即可，不必强行 tint 破坏手绘质感。

- [ ] **Step 3: 确认 TopBar 中不再引用 `Icons.Default.*`**

```bash
rg -n "Icons\." "app/src/main/java/com/shiguang/baby/ui/components/TopBar.kt"
```

Expected: 无匹配（或仅剩无关 import 已删除）。

- [ ] **Step 4: 编译**

```bash
./gradlew.bat :app:compileDebugKotlin
```

Expected: `BUILD SUCCESSFUL`

---

### Task 5: 替换播放按钮 `▶`

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/MediaCard.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/DayGroupCard.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/DayDetailScreen.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/EditMediaSheet.kt`

- [ ] **Step 1: 在 `MediaCard.kt` 用播放贴纸替换中心 Text("▶")**

```kotlin
import com.shiguang.baby.ui.components.ActionIcon
import com.shiguang.baby.ui.components.ActionIcons

// 原粉色圆底可保留或减弱；推荐保留轻底 + 贴纸播放钮
Box(
    modifier = Modifier
        .align(Alignment.Center)
        .size(if (density == TimelineDensity.COMPACT) 34.dp else 50.dp),
    contentAlignment = Alignment.Center
) {
    ActionIcon(
        iconRes = ActionIcons.play,
        contentDescription = "播放视频",
        modifier = Modifier.size(if (density == TimelineDensity.COMPACT) 28.dp else 40.dp)
    )
}
```

- [ ] **Step 2: 同步 `DayGroupCard.kt`、`DayDetailScreen.kt`、`EditMediaSheet.kt` 中的 `Text("▶"... )`**

每个位置都改为 `ActionIcon(ActionIcons.play, "播放视频", Modifier.size(...))`。

- [ ] **Step 3: 扫描残留**

```bash
rg -n "▶" app/src/main/java/com/shiguang/baby/ui --glob "*.kt"
```

Expected: 首页相关文件无匹配。

- [ ] **Step 4: 编译**

```bash
./gradlew.bat :app:compileDebugKotlin
```

Expected: `BUILD SUCCESSFUL`

---

### Task 6: 重画出生日与空状态

**Files:**
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/BirthMarker.kt`
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt`

- [ ] **Step 1: 改 `BirthMarker.kt`**

去掉 `Text("🎂")`，改为：

```kotlin
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.shiguang.baby.R

Image(
    painter = painterResource(R.drawable.ic_illust_birth),
    contentDescription = "出生日",
    contentScale = ContentScale.Fit,
    modifier = Modifier.size(72.dp)
)
```

保留标题/日期/副文案。

- [ ] **Step 2: 改 `HomeScreen.kt` 时间轴标签**

```kotlin
TimelineRailLabel(
    relativeDescription = "出生日",
    dotSize = 14.dp,
    compact = uiState.density == com.shiguang.baby.domain.model.TimelineDensity.COMPACT,
    modifier = Modifier.fillMaxWidth()
)
```

- [ ] **Step 3: 改空状态区块**

把 `!uiState.hasMedia` 分支替换为插画 + 文案：

```kotlin
if (!uiState.hasMedia) {
    Spacer(Modifier.height(20.dp))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(R.drawable.ic_illust_empty_home),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(140.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "还没有记录哦",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier.height(6.dp))
        Text(
            text = "点右上角添加，留下宝宝的第一个瞬间",
            style = MaterialTheme.typography.bodyMedium,
            color = OnSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
```

需要补充 import：

```kotlin
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.shiguang.baby.R
```

- [ ] **Step 4: 扫描 Emoji 残留**

```bash
rg -n "🎂|✨|➕" app/src/main/java/com/shiguang/baby/ui/home --glob "*.kt"
```

Expected: 无匹配。

- [ ] **Step 5: 编译**

```bash
./gradlew.bat :app:compileDebugKotlin
```

Expected: `BUILD SUCCESSFUL`

---

### Task 7: P1 微调媒体图标 / Logo / 时间轴点

**Files:**
- Modify (optional overwrite): `app/src/main/res/drawable/ic_media_photo.png`
- Modify (optional overwrite): `app/src/main/res/drawable/ic_media_gallery.png`
- Modify (optional overwrite): `app/src/main/res/drawable/ic_media_video.png`
- Modify (optional overwrite): `app/src/main/res/drawable/ic_media_audio.png`
- Modify (optional overwrite): `app/src/main/res/drawable/ic_app_logo.png`
- Modify: `app/src/main/java/com/shiguang/baby/ui/home/HomeScreen.kt`（时间轴 Canvas 仅微调，不改业务）
- Modify: `docs/design/DESIGN_SYSTEM.md`

- [ ] **Step 1: 对照现有媒体图标与新功能图标**

若描边/高光明显不一致，用 Agnes 微调重生成后覆盖；若已足够接近，**跳过覆盖**，在实现记录中写明 “kept existing media icons”。

- [ ] **Step 2: Logo 仅在风格偏差时微调**

硬性约束：中文必须是「拾光」，无英文/APP 字样。

- [ ] **Step 3: 时间轴圆点轻增强（可选）**

在绘制圆点处（`TimelineRailLabel` 或相关组件）保持尺寸与位置不变，仅可：

- 轻微提高填充不透明度
- 或加 1dp 柔和描边

禁止：竖线旁贴满星星/贴纸。

- [ ] **Step 4: 更新设计系统文档**

在 `docs/design/DESIGN_SYSTEM.md` 增加一节：

```markdown
### 首页功能图标与关键插画

- 功能图标：`ic_action_*`（设置/添加/筛选/日历/密度/分享/更多/关闭/全选/删除/播放）
- 出生日插画：`ic_illust_birth`
- 空状态插画：`ic_illust_empty_home`
- 风格：精致贴纸手绘，透明背景，24dp 可识别
- 禁止：Material 默认灰图标、Emoji 充当图标
```

---

### Task 8: 构建安装与四态验收

**Files:**
- 无新代码文件

- [ ] **Step 1: 构建 debug APK**

```bash
export JAVA_HOME="/c/AI/Android/JDK"
export ANDROID_HOME="/c/AI/Android/SDK"
export ANDROID_SDK_ROOT="/c/AI/Android/SDK"
cd "/c/AI/giuhub/拾光"
./gradlew.bat assembleDebug
```

Expected: `BUILD SUCCESSFUL`

- [ ] **Step 2: 安装并启动**

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am force-stop com.shiguang.baby
adb shell am start -n com.shiguang.baby/.MainActivity
```

- [ ] **Step 3: 源码级验收扫描**

```bash
rg -n "Icons\.(Default|AutoMirrored)" app/src/main/java/com/shiguang/baby/ui/components/TopBar.kt || true
rg -n "▶|🎂|✨" app/src/main/java/com/shiguang/baby/ui/home --glob "*.kt" || true
ls app/src/main/res/drawable/ic_action_*.png app/src/main/res/drawable/ic_illust_*.png
```

Expected:

- TopBar 无 Material Icons
- home 包无 `▶` / `🎂` / `✨`
- action/illust 资源齐全

- [ ] **Step 4: 模拟器四态目视验收**

| 状态 | 检查点 |
|------|--------|
| 有媒体时间轴 | 顶部设置/更多/添加为贴纸图标；视频有贴纸播放钮 |
| 无媒体 | 出生日插画 + 空状态插画 + 无 Emoji 文案 |
| 多选模式 | 关闭/全选/删除为贴纸图标，功能可用 |
| 上传入口 | ActionSheet 媒体图标风格协调 |

- [ ] **Step 5: 可选拷贝 APK 到桌面**

```bash
DESKTOP=$(powershell.exe -NoProfile -Command "[Environment]::GetFolderPath('Desktop')" | tr -d '\r')
cp -f app/build/outputs/apk/debug/app-debug.apk "$DESKTOP/拾光-debug.apk"
```

---

## Spec coverage check

| Spec 要求 | 对应任务 |
|-----------|----------|
| P0 顶部栏功能图标 | Task 1 + Task 4 |
| P0 播放按钮 | Task 1 + Task 5 |
| P0 出生日插画 | Task 2 + Task 6 |
| P0 空状态插画 | Task 2 + Task 6 |
| P1 媒体图标/Logo/时间轴 | Task 7 |
| 资源命名 `ic_action_*` / `ic_illust_*` | Task 1–2 |
| 去掉 Material/Emoji | Task 4–6 + Task 8 扫描 |
| 验收四态 | Task 8 |
| 不做全 App 换肤/头像重做 | 全计划未包含 |

## Placeholder / consistency review

- 无 TBD/TODO 步骤
- 资源命名与 spec 一致
- `ActionIcons` 属性名与 TopBar/播放替换处一致
- 当前无 git 仓库，commit 步骤标注为可选

---

## Execution handoff

Plan complete and saved to `docs/superpowers/plans/2026-07-13-home-handdrawn-sticker-visual.md`.

**Two execution options:**

1. **Subagent-Driven（推荐）** — 每个 Task 开新子代理，任务间复查，迭代快  
2. **Inline Execution** — 本会话按 executing-plans 连续执行，设检查点

你要哪一种？
